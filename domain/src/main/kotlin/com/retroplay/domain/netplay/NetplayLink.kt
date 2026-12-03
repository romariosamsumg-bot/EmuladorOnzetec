package com.retroplay.domain.netplay

import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Tipos das mensagens de controle durante o jogo. */
object GameMsg {
    const val HELLO = "HELLO"
    const val CHECK = "CHECK"
    const val RESYNC = "RESYNC"
    const val PAUSE = "PAUSE"
    const val RESUME = "RESUME"
    const val LEFT = "LEFT"
    const val PING = "PING"
    const val PONG = "PONG"
    const val BYE = "BYE"
}

/** Avisos da rede durante o jogo (chamados das threads de rede). */
interface NetplayEvents {
    fun onPlayerConnected(player: Int) {}
    fun onPlayerLeft(player: Int) {}
    /** Convidado: o anfitrião saiu (ou a conexão caiu). */
    fun onHostLeft() {}
    /** Convidado: estado do anfitrião para continuar do quadro [frame]. */
    fun onState(frame: Int, data: ByteArray) {}
    fun onHostChecksum(frame: Int, sum: Long) {}
    /** Anfitrião: um convidado se separou e pediu o estado. */
    fun onResyncRequest(player: Int) {}
    fun onPause(player: Int, paused: Boolean) {}
    fun onRtt(ms: Int) {}
}

/** Ligação de rede de uma partida (anfitrião ou convidado). */
sealed class NetplayLink(val session: Int, val engine: LockstepEngine, protected val events: NetplayEvents) : Closeable {
    protected val closed = AtomicBoolean(false)

    /** Manda os botões/quadros agora (chamado a cada quadro, mesmo esperando). */
    abstract fun pump()

    /** Avisa os outros que este jogador abriu/fechou o menu. */
    abstract fun sendPause(paused: Boolean)

    protected fun daemon(name: String, block: () -> Unit) = thread(name = name, isDaemon = true) {
        try { block() } catch (_: Throwable) { }
    }
}

/**
 * Anfitrião: espera os convidados ([guests]) na porta do jogo, recebe os botões por UDP e devolve
 * os quadros confirmados (na hora, para dar menos atraso). Manda o estado e os resumos por TCP.
 */
class HostLink(
    session: Int,
    engine: LockstepEngine,
    private val guests: Set<Int>,
    events: NetplayEvents,
    port: Int = Netplay.GAME_PORT,
) : NetplayLink(session, engine, events) {
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
    private val udp = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(port)) }
    private val channels = ConcurrentHashMap<Int, ControlChannel>()
    private val udpAddress = ConcurrentHashMap<Int, SocketAddress>()
    private val gone = ConcurrentHashMap.newKeySet<Int>()

    val localPort: Int get() = server.localPort

    init {
        daemon("netplay-accept") {
            while (!closed.get()) {
                val socket = server.accept()
                daemon("netplay-guest") { handle(ControlChannel(socket)) }
            }
        }
        daemon("netplay-udp") {
            val buf = ByteArray(PacketCodec.MAX_SIZE * 2)
            while (!closed.get()) {
                val packet = DatagramPacket(buf, buf.size)
                udp.receive(packet)
                val decoded = PacketCodec.decode(packet.data, packet.length) as? PacketCodec.Decoded.Guest ?: continue
                if (decoded.session != session) continue
                val p = decoded.inputs.player
                if (p !in guests || p in gone) continue
                udpAddress[p] = packet.socketAddress
                engine.onGuestInputs(decoded.inputs)
                sendFramesTo(p)
            }
        }
    }

    /** Todos os convidados já conectaram (ou desistiram). */
    fun allConnected(): Boolean = guests.all { channels.containsKey(it) || it in gone }

    fun missing(): Set<Int> = guests.filter { !channels.containsKey(it) && it !in gone }.toSet()

    /** Desiste de quem não apareceu (o jogo segue sem eles). */
    fun dropMissing() = missing().forEach { leave(it) }

    override fun pump() {
        udpAddress.keys.forEach { sendFramesTo(it) }
    }

    private fun sendFramesTo(player: Int) {
        val address = udpAddress[player] ?: return
        val bytes = PacketCodec.encodeHost(session, engine.hostFramesFor(player))
        runCatching { udp.send(DatagramPacket(bytes, bytes.size, address)) }
    }

    fun sendState(players: Collection<Int>, frame: Int, state: ByteArray) {
        players.forEach { p -> channels[p]?.let { ch -> runCatching { ch.sendState(frame, state) }.onFailure { leave(p) } } }
    }

    fun sendChecksum(frame: Int, sum: Long) = broadcast(ControlMessage.of(GameMsg.CHECK, "f" to frame, "s" to sum))

    override fun sendPause(paused: Boolean) =
        broadcast(ControlMessage.of(if (paused) GameMsg.PAUSE else GameMsg.RESUME, "p" to engine.localPlayer))

    fun connectedGuests(): Set<Int> = channels.keys.toSet()

    private fun broadcast(message: ControlMessage, except: Int = -1) {
        channels.forEach { (p, ch) -> if (p != except) runCatching { ch.send(message) }.onFailure { leave(p) } }
    }

    private fun handle(ch: ControlChannel) {
        val hello = (runCatching { ch.read() }.getOrNull() as? ControlIncoming.Message)?.message
        val player = hello?.int("p", -1) ?: -1
        if (hello?.type != GameMsg.HELLO || hello.int("s") != session || player !in guests || channels.containsKey(player) || player in gone) {
            ch.close()
            return
        }
        channels[player] = ch
        events.onPlayerConnected(player)
        try {
            while (!closed.get()) {
                val msg = (ch.read() as? ControlIncoming.Message)?.message ?: continue
                when (msg.type) {
                    GameMsg.RESYNC -> events.onResyncRequest(player)
                    GameMsg.PAUSE, GameMsg.RESUME -> {
                        events.onPause(player, msg.type == GameMsg.PAUSE)
                        broadcast(msg, except = player)
                    }
                    GameMsg.PING -> runCatching { ch.send(ControlMessage(GameMsg.PONG, msg.fields)) }
                    GameMsg.BYE -> break
                }
            }
        } catch (_: Throwable) {
        }
        leave(player)
    }

    private fun leave(player: Int) {
        if (!gone.add(player)) return
        channels.remove(player)?.close()
        udpAddress.remove(player)
        engine.removePlayer(player)
        if (!closed.get()) {
            events.onPlayerLeft(player)
            broadcast(ControlMessage.of(GameMsg.LEFT, "p" to player))
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        channels.values.forEach { ch -> runCatching { ch.send(ControlMessage(GameMsg.BYE)) }; ch.close() }
        runCatching { server.close() }
        runCatching { udp.close() }
    }
}

/**
 * Convidado: conecta no anfitrião (tenta de novo enquanto ele carrega o jogo), manda os botões por
 * UDP e recebe os quadros confirmados, o estado e os resumos.
 */
class GuestLink(
    session: Int,
    engine: LockstepEngine,
    private val host: String,
    events: NetplayEvents,
    private val port: Int = Netplay.GAME_PORT,
    connectTimeoutMs: Long = 45_000,
) : NetplayLink(session, engine, events) {
    private val udp = DatagramSocket()
    private val hostUdp: SocketAddress = InetSocketAddress(InetAddress.getByName(host), port)
    @Volatile private var channel: ControlChannel? = null

    val isConnected: Boolean get() = channel != null

    init {
        daemon("netplay-connect") {
            val until = System.currentTimeMillis() + connectTimeoutMs
            var ch: ControlChannel? = null
            while (ch == null && !closed.get() && System.currentTimeMillis() < until) {
                ch = runCatching {
                    val s = Socket()
                    s.connect(InetSocketAddress(host, port), 2_000)
                    ControlChannel(s).also { it.send(ControlMessage.of(GameMsg.HELLO, "s" to session, "p" to engine.localPlayer)) }
                }.getOrNull()
                if (ch == null) Thread.sleep(400)
            }
            if (ch == null) {
                if (!closed.get()) events.onHostLeft()
                return@daemon
            }
            channel = ch
            events.onPlayerConnected(0)
            daemon("netplay-ping") {
                while (!closed.get() && channel != null) {
                    runCatching { channel?.send(ControlMessage.of(GameMsg.PING, "t" to System.nanoTime())) }
                    Thread.sleep(2_000)
                }
            }
            try {
                while (!closed.get()) {
                    when (val incoming = ch.read()) {
                        is ControlIncoming.State -> events.onState(incoming.frame, incoming.data)
                        is ControlIncoming.Message -> {
                            val msg = incoming.message
                            when (msg.type) {
                                GameMsg.CHECK -> events.onHostChecksum(msg.int("f"), msg.long("s"))
                                GameMsg.PAUSE, GameMsg.RESUME -> events.onPause(msg.int("p"), msg.type == GameMsg.PAUSE)
                                GameMsg.LEFT -> events.onPlayerLeft(msg.int("p"))
                                GameMsg.PONG -> events.onRtt(((System.nanoTime() - msg.long("t")) / 1_000_000).toInt())
                                GameMsg.BYE -> break
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            channel = null
            if (!closed.get()) events.onHostLeft()
        }
        daemon("netplay-udp") {
            val buf = ByteArray(PacketCodec.MAX_SIZE * 2)
            while (!closed.get()) {
                val packet = DatagramPacket(buf, buf.size)
                udp.receive(packet)
                val decoded = PacketCodec.decode(packet.data, packet.length) as? PacketCodec.Decoded.Host ?: continue
                if (decoded.session == session) engine.onHostFrames(decoded.frames)
            }
        }
    }

    override fun pump() {
        val bytes = PacketCodec.encodeGuest(session, engine.guestInputs())
        runCatching { udp.send(DatagramPacket(bytes, bytes.size, hostUdp)) }
    }

    fun requestResync() {
        runCatching { channel?.send(ControlMessage(GameMsg.RESYNC)) }
    }

    override fun sendPause(paused: Boolean) {
        runCatching { channel?.send(ControlMessage.of(if (paused) GameMsg.PAUSE else GameMsg.RESUME, "p" to engine.localPlayer)) }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        channel?.let { ch -> runCatching { ch.send(ControlMessage(GameMsg.BYE)) }; ch.close() }
        channel = null
        runCatching { udp.close() }
    }
}
