package com.retroplay.domain.remotepad

import com.retroplay.domain.netplay.BeaconSender
import com.retroplay.domain.netplay.ControlChannel
import com.retroplay.domain.netplay.ControlIncoming
import com.retroplay.domain.netplay.ControlMessage
import com.retroplay.domain.netplay.RoomScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Situação do celular-controle. */
sealed interface RemoteClientState {
    data object Connecting : RemoteClientState

    data class Connected(
        val tvName: String,
        val player: Int,
        val game: TvGame,
        /** Tempo de ida e volta até a TV (ms); null = ainda medindo. */
        val rttMs: Int? = null,
    ) : RemoteClientState

    /** A conexão caiu: tentando de novo sozinho. */
    data object Reconnecting : RemoteClientState

    data class Rejected(val reason: RemoteReject) : RemoteClientState
}

/**
 * O lado do celular: conecta na TV, mantém a conexão (volta sozinho se o Wi-Fi piscar) e manda o
 * estado do controle por UDP a cada mudança e a cada [RemotePad.KEEPALIVE_MS].
 * [send] pode ser chamado da thread da tela: o envio acontece numa thread própria.
 */
class RemotePadClient(
    address: String,
    port: Int = RemotePad.CONTROL_PORT,
    private val id: String,
    private val name: String,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val _state = MutableStateFlow<RemoteClientState>(RemoteClientState.Connecting)
    val state: StateFlow<RemoteClientState> = _state.asStateFlow()
    private val _rumble = MutableStateFlow(0f)
    /** Vibração pedida pelo jogo (0 a 1; 0 = parado). */
    val rumble: StateFlow<Float> = _rumble.asStateFlow()

    /** Endereço da TV; muda com [retarget] quando a TV troca de IP (o roteador deu outro). */
    @Volatile var address: String = address
        private set
    @Volatile var port: Int = port
        private set
    /** Mensagens de controle (teclas, texto) saem numa thread própria, na ordem. */
    private val outbox = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "remotepad-out").apply { isDaemon = true } }

    @Volatile private var channel: ControlChannel? = null
    @Volatile private var token = 0
    @Volatile private var target: InetSocketAddress? = null
    @Volatile private var latest = RemoteInput()
    private val queue = LinkedBlockingQueue<RemoteInput>()
    private var seq = 0

    init {
        thread(name = "remotepad-client", isDaemon = true) { connectLoop() }
        thread(name = "remotepad-send", isDaemon = true) { sendLoop() }
        thread(name = "remotepad-ping", isDaemon = true) {
            while (!closed.get()) {
                runCatching { Thread.sleep(1_000) }
                channel?.let { ch -> runCatching { ch.send(ControlMessage.of(RemoteMsg.PING, "t" to System.nanoTime())) } }
            }
        }
    }

    /** Tecla do controle remoto (Início da TV). Pode chamar da thread da tela. */
    fun sendKey(key: MenuKey) = post(ControlMessage.of(RemoteMsg.KEY, "k" to key.name))

    /** Texto do teclado do celular para o campo com foco na TV. Pode chamar da thread da tela. */
    fun sendText(text: String) {
        if (text.isNotEmpty()) post(ControlMessage.of(RemoteMsg.TEXT, "t" to text.take(RemotePadServer.MAX_TEXT)))
    }

    private fun post(msg: ControlMessage) {
        if (closed.get()) return
        runCatching { outbox.execute { channel?.let { ch -> runCatching { ch.send(msg) } } } }
    }

    /** A TV mudou de endereço: a próxima tentativa de conexão vai para o novo. */
    fun retarget(newAddress: String, newPort: Int) {
        if (newAddress == address && newPort == port) return
        address = newAddress
        port = newPort
        channel?.close()
    }

    /** Estado novo do controle: sai na hora. */
    fun send(input: RemoteInput) {
        latest = input
        queue.offer(input)
    }

    private fun connectLoop() {
        while (!closed.get()) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address, port), 2_000)
                    val ch = ControlChannel(socket)
                    ch.send(ControlMessage.of(RemoteMsg.HELLO, "proto" to RemotePad.PROTOCOL, "id" to id, "name" to name))
                    val first = (ch.read() as? ControlIncoming.Message)?.message ?: return@use
                    if (first.type == RemoteMsg.REJECT) {
                        val why = runCatching { RemoteReject.valueOf(first["why"].orEmpty()) }.getOrDefault(RemoteReject.FULL)
                        _state.value = RemoteClientState.Rejected(why)
                        // Cheio: tenta de novo depois (alguém pode sair). Versão diferente: não adianta.
                        if (why == RemoteReject.VERSION) closed.set(true)
                        return@use
                    }
                    if (first.type != RemoteMsg.WELCOME) return@use
                    token = first.int("token")
                    target = InetSocketAddress(socket.inetAddress, first.int("udp", RemotePad.INPUT_PORT))
                    channel = ch
                    _state.value = RemoteClientState.Connected(
                        tvName = first["tv"].orEmpty(),
                        player = first.int("player", first.int("slot") + 1),
                        game = TvGame.from(first),
                    )
                    // O que já estava apertado (ex.: reconectou com o dedo no botão) vai de novo.
                    queue.offer(latest)
                    while (!closed.get()) {
                        val m = (ch.read() as? ControlIncoming.Message)?.message ?: continue
                        when (m.type) {
                            RemoteMsg.GAME -> update { it.copy(game = TvGame.from(m)) }
                            RemoteMsg.RUMBLE -> _rumble.value = (m.int("s") / 100f).coerceIn(0f, 1f)
                            RemoteMsg.PLAYER -> update { it.copy(player = m.int("n", it.player)) }
                            RemoteMsg.PONG -> {
                                val rtt = ((System.nanoTime() - m.long("t")) / 1_000_000).toInt()
                                if (rtt in 0..10_000) update { it.copy(rttMs = rtt) }
                            }
                            RemoteMsg.BYE -> break
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            channel = null
            target = null
            _rumble.value = 0f
            if (closed.get()) break
            if (_state.value !is RemoteClientState.Rejected) _state.value = RemoteClientState.Reconnecting
            runCatching { Thread.sleep(if (_state.value is RemoteClientState.Rejected) 3_000 else 700) }
        }
    }

    private fun update(change: (RemoteClientState.Connected) -> RemoteClientState.Connected) =
        _state.update { s -> if (s is RemoteClientState.Connected) change(s) else s }

    private fun sendLoop() {
        val socket = runCatching { DatagramSocket() }.getOrNull() ?: return
        try {
            while (!closed.get()) {
                val next = runCatching { queue.poll(RemotePad.KEEPALIVE_MS, TimeUnit.MILLISECONDS) }.getOrNull()
                // Vários estados na fila: só o último importa.
                var input = next ?: latest
                while (true) input = queue.poll() ?: break
                val to = target ?: continue
                val bytes = RemoteInputCodec.encode(token, ++seq, input)
                runCatching { socket.send(DatagramPacket(bytes, bytes.size, to)) }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        channel?.let { ch -> runCatching { ch.send(ControlMessage(RemoteMsg.BYE)) }; ch.close() }
        channel = null
        _rumble.value = 0f
        queue.offer(RemoteInput())
        outbox.shutdown()
    }
}

/**
 * Procura TVs com o Onzetec aberto: ouve os anúncios (broadcast) e, como muitos roteadores
 * descartam broadcast, também pergunta direto a cada vizinho da rede ([scan]).
 * Cada TV some da lista se ficar [expireMs] sem aparecer.
 */
class TvFinder(
    private val port: Int = RemotePad.DISCOVERY_PORT,
    private val expireMs: Long = 4_000,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val seen = ConcurrentHashMap<String, Pair<TvInfo, Long>>()
    private val _tvs = MutableStateFlow<List<TvInfo>>(emptyList())
    val tvs: StateFlow<List<TvInfo>> = _tvs.asStateFlow()

    init {
        thread(name = "tvfinder-listen", isDaemon = true) {
            val socket = runCatching {
                DatagramSocket(null).apply { reuseAddress = true; broadcast = true; soTimeout = 1_000; bind(InetSocketAddress(port)) }
            }.getOrNull()
            val buf = ByteArray(2048)
            while (!closed.get()) {
                if (socket == null) {
                    runCatching { Thread.sleep(1_000) }
                } else try {
                    val p = DatagramPacket(buf, buf.size)
                    socket.receive(p)
                    ControlMessage.decode(String(p.data, 0, p.length, Charsets.UTF_8))
                        ?.let { TvInfo.from(p.address.hostAddress.orEmpty(), it) }
                        ?.let { found(it) }
                } catch (_: SocketTimeoutException) {
                } catch (_: Throwable) {
                    if (closed.get()) break
                }
                publish()
            }
            runCatching { socket?.close() }
        }
    }

    /** Uma TV achada (anúncio, busca direta ou endereço digitado). */
    fun found(tv: TvInfo) {
        seen[tv.address] = tv to System.currentTimeMillis()
        publish()
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        seen.entries.removeIf { now - it.value.second > expireMs }
        val list = seen.values.map { it.first }.sortedBy { it.name.lowercase() }
        if (list != _tvs.value) _tvs.value = list
    }

    /** Busca direta na rede local (alguns segundos; chame fora da thread da tela). */
    fun scan(addresses: List<String> = RoomScanner.candidates(BeaconSender.localNetworks()), controlPort: Int = RemotePad.CONTROL_PORT) {
        if (addresses.isEmpty()) return
        val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(48, addresses.size)) { r -> Thread(r, "tvfinder-scan").apply { isDaemon = true } }
        try {
            addresses.map { a -> pool.submit { probe(a, controlPort)?.let(::found) } }.forEach { runCatching { it.get() } }
        } finally {
            pool.shutdownNow()
        }
    }

    override fun close() {
        closed.set(true)
    }

    companion object {
        /** Pergunta a um endereço se tem TV ali. */
        fun probe(address: String, port: Int = RemotePad.CONTROL_PORT, connectTimeoutMs: Int = 350, readTimeoutMs: Int = 900): TvInfo? =
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(InetAddress.getByName(address), port), connectTimeoutMs)
                    socket.soTimeout = readTimeoutMs
                    val ch = ControlChannel(socket)
                    ch.send(ControlMessage.of(RemoteMsg.INFO))
                    val msg = (ch.read() as? ControlIncoming.Message)?.message ?: return@use null
                    TvInfo.from(address, msg)
                }
            }.getOrNull()
    }
}
