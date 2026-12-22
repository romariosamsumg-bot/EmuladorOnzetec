package com.retroplay.domain.remotepad

import com.retroplay.domain.netplay.BeaconSender
import com.retroplay.domain.netplay.ControlChannel
import com.retroplay.domain.netplay.ControlIncoming
import com.retroplay.domain.netplay.ControlMessage
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Um celular conectado: a vaga (0 a 3), a identificação fixa do aparelho e o nome. */
data class RemotePhone(val slot: Int, val id: String, val name: String)

/**
 * O lado da TV: anuncia na rede, aceita até [RemotePad.MAX_PHONES] celulares e entrega a entrada
 * de cada um ao [listener] (chamado de threads de rede). Um celular que volta (mesma
 * identificação) fica com a mesma vaga.
 *
 * As portas podem estar ocupadas por um instante (o app abre o jogo noutro processo e a tela de
 * antes ainda está fechando): tenta de novo por alguns segundos, sem travar quem criou.
 */
class RemotePadServer(
    private val tvName: String,
    game: TvGame,
    private val listener: Listener,
    private val controlPort: Int = RemotePad.CONTROL_PORT,
    private val inputPort: Int = RemotePad.INPUT_PORT,
    private val discoveryPort: Int = RemotePad.DISCOVERY_PORT,
    /** Anunciar por broadcast (desligado nos testes). */
    beacon: Boolean = true,
    private val clock: () -> Long = System::currentTimeMillis,
) : Closeable {

    interface Listener {
        fun onConnected(phone: RemotePhone) {}
        fun onDisconnected(phone: RemotePhone) {}
        fun onInput(phone: RemotePhone, input: RemoteInput) {}
        /** Tecla do controle remoto (navegar no Início da TV). */
        fun onKey(phone: RemotePhone, key: MenuKey) {}
        /** Texto digitado no celular. */
        fun onText(phone: RemotePhone, text: String) {}
    }

    private class Conn(val phone: RemotePhone, val channel: ControlChannel, val token: Int) {
        @Volatile var lastSeq = Int.MIN_VALUE
        @Volatile var lastSeen = 0L
        @Volatile var last = RemoteInput()
        @Volatile var rumble = 0
    }

    private val closed = AtomicBoolean(false)
    private val conns = ConcurrentHashMap<Int, Conn>()
    @Volatile private var game = game
    @Volatile private var server: ServerSocket? = null
    @Volatile private var udp: DatagramSocket? = null
    private val random = java.security.SecureRandom()

    /** Porta TCP de fato (útil quando é 0 nos testes); 0 enquanto não abriu. */
    val localControlPort: Int get() = server?.localPort ?: 0
    val localInputPort: Int get() = udp?.localPort ?: 0

    val phones: List<RemotePhone> get() = conns.values.map { it.phone }.sortedBy { it.slot }

    init {
        thread(name = "remotepad-accept", isDaemon = true) {
            val s = retryOpen { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(controlPort)) } } ?: return@thread
            server = s
            if (closed.get()) { runCatching { s.close() }; return@thread }
            while (!closed.get()) {
                val socket = runCatching { s.accept() }.getOrNull() ?: break
                thread(name = "remotepad-phone", isDaemon = true) { runCatching { handle(ControlChannel(socket)) } }
            }
        }
        thread(name = "remotepad-input", isDaemon = true) {
            val u = retryOpen { DatagramSocket(null).apply { reuseAddress = true; soTimeout = 200; bind(InetSocketAddress(inputPort)) } } ?: return@thread
            udp = u
            if (closed.get()) { runCatching { u.close() }; return@thread }
            val buf = ByteArray(64)
            while (!closed.get()) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    u.receive(p)
                    RemoteInputCodec.decode(p.data, p.length)?.let(::onPacket)
                } catch (_: SocketTimeoutException) {
                } catch (_: Throwable) {
                    if (closed.get()) break
                }
                releaseStale()
            }
        }
        if (beacon) thread(name = "remotepad-beacon", isDaemon = true) {
            val socket = runCatching { DatagramSocket().apply { broadcast = true } }.getOrNull() ?: return@thread
            try {
                while (!closed.get()) {
                    if (server != null) {
                        val bytes = info().toMessage().encode().toByteArray(Charsets.UTF_8)
                        BeaconSender.broadcastAddresses().forEach { a -> runCatching { socket.send(DatagramPacket(bytes, bytes.size, a, discoveryPort)) } }
                    }
                    runCatching { Thread.sleep(1_000) }
                }
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    /** O anúncio desta TV. */
    fun info(): TvInfo = TvInfo("", tvName, game.system, game.title, conns.size, RemotePad.PROTOCOL, localControlPort, game.dualShock)

    /** O jogo aberto mudou: avisa os celulares (eles trocam de controle sozinhos). */
    fun setGame(next: TvGame) {
        game = next
        val msg = ControlMessage.of(RemoteMsg.GAME, *next.fields())
        conns.values.forEach { c -> runCatching { c.channel.send(msg) } }
    }

    /** Vibração do jogo para o celular na vaga [slot] (0 = parar). Chame fora da thread da tela. */
    fun rumble(slot: Int, strength: Float) {
        val c = conns[slot] ?: return
        val s = (strength.coerceIn(0f, 1f) * 100).toInt()
        if (s == c.rumble) return
        c.rumble = s
        runCatching { c.channel.send(ControlMessage.of(RemoteMsg.RUMBLE, "s" to s)) }
    }

    /** Número do jogador (1 a 4) do celular na vaga [slot]. */
    fun setPlayer(slot: Int, player: Int) {
        conns[slot]?.let { c -> runCatching { c.channel.send(ControlMessage.of(RemoteMsg.PLAYER, "n" to player)) } }
    }

    private fun handle(ch: ControlChannel) {
        val hello = (ch.read() as? ControlIncoming.Message)?.message
        if (hello?.type == RemoteMsg.INFO) {
            runCatching { ch.send(info().toMessage()) }
            ch.close()
            return
        }
        if (hello?.type != RemoteMsg.HELLO) { ch.close(); return }
        if (hello.int("proto") != RemotePad.PROTOCOL) {
            runCatching { ch.send(ControlMessage.of(RemoteMsg.REJECT, "why" to RemoteReject.VERSION.name)) }
            ch.close()
            return
        }
        val id = hello["id"].orEmpty().ifEmpty { ch.remoteAddress }
        val name = hello["name"].orEmpty()
        val conn = synchronized(conns) {
            // O mesmo celular voltando (o Wi-Fi piscou): fica com a vaga de antes.
            val old = conns.values.firstOrNull { it.phone.id == id }
            val slot = old?.phone?.slot ?: (0 until RemotePad.MAX_PHONES).firstOrNull { it !in conns.keys }
            if (slot == null) null else {
                old?.channel?.close()
                Conn(RemotePhone(slot, id, name), ch, random.nextInt()).also {
                    it.lastSeen = clock()
                    conns[slot] = it
                }
            }
        }
        if (conn == null) {
            runCatching { ch.send(ControlMessage.of(RemoteMsg.REJECT, "why" to RemoteReject.FULL.name)) }
            ch.close()
            return
        }
        val g = game
        ch.send(
            ControlMessage.of(
                RemoteMsg.WELCOME, "slot" to conn.phone.slot, "token" to conn.token, "player" to conn.phone.slot + 1,
                "tv" to tvName, *g.fields(), "udp" to (localInputPort.takeIf { it > 0 } ?: inputPort),
            ),
        )
        listener.onConnected(conn.phone)
        try {
            while (!closed.get()) {
                val msg = (ch.read() as? ControlIncoming.Message)?.message ?: continue
                when (msg.type) {
                    RemoteMsg.PING -> ch.send(ControlMessage(RemoteMsg.PONG, msg.fields))
                    RemoteMsg.KEY -> runCatching { MenuKey.valueOf(msg["k"].orEmpty()) }.getOrNull()?.let { listener.onKey(conn.phone, it) }
                    RemoteMsg.TEXT -> msg["t"]?.take(MAX_TEXT)?.takeIf { it.isNotEmpty() }?.let { listener.onText(conn.phone, it) }
                    RemoteMsg.BYE -> break
                }
            }
        } catch (_: Throwable) {
        }
        val removed = synchronized(conns) { if (conns[conn.phone.slot] === conn) conns.remove(conn.phone.slot) else null }
        ch.close()
        if (removed != null) {
            if (!removed.last.idle) listener.onInput(removed.phone, RemoteInput())
            listener.onDisconnected(removed.phone)
        }
    }

    private fun onPacket(p: InputPacket) {
        // O token (aleatório, entregue pela conexão TCP) identifica o celular.
        val c = conns.values.firstOrNull { it.token == p.token } ?: return
        // Pacote atrasado (chegou depois de um mais novo): ignora.
        if (c.lastSeq != Int.MIN_VALUE && p.seq - c.lastSeq <= 0) return
        c.lastSeq = p.seq
        c.lastSeen = clock()
        if (p.input != c.last) {
            c.last = p.input
            listener.onInput(c.phone, p.input)
        }
    }

    /** Celular calado (sinal caiu, tela apagou): solta o que ele estava apertando. */
    private fun releaseStale() {
        val now = clock()
        conns.values.forEach { c ->
            if (!c.last.idle && now - c.lastSeen > RemotePad.STALE_MS) {
                c.last = RemoteInput()
                listener.onInput(c.phone, c.last)
            }
        }
    }

    private fun <T> retryOpen(open: () -> T): T? {
        repeat(40) {
            if (closed.get()) return null
            runCatching { return open() }
            runCatching { Thread.sleep(250) }
        }
        return null
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        conns.values.forEach { c -> runCatching { c.channel.send(ControlMessage(RemoteMsg.BYE)) }; c.channel.close() }
        conns.clear()
        runCatching { server?.close() }
        runCatching { udp?.close() }
    }

    companion object {
        /** Texto mais longo aceito de uma vez (busca na TV). */
        const val MAX_TEXT = 200
    }
}
