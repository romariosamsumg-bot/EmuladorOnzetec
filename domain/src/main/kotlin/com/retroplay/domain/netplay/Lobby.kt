package com.retroplay.domain.netplay

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Um jogador na sala (perfil: nome, cor e avatar). */
data class LobbyPlayer(
    val index: Int,
    val name: String,
    val color: String = "",
    val avatar: String = "",
    /** Tempo de ida e volta até o anfitrião (ms); null = ainda medindo ou é o anfitrião. */
    val rttMs: Int? = null,
)

/** Uma sala anunciada na rede. */
data class RoomInfo(
    val address: String,
    val code: String,
    val hostName: String,
    val title: String,
    /** Impressão digital do arquivo do jogo: só entra quem tem o mesmo arquivo. */
    val fingerprint: String,
    val system: String,
    val players: Int,
    val maxPlayers: Int,
    val protocol: Int,
    val port: Int = Netplay.LOBBY_PORT,
) {
    fun toMessage() = ControlMessage.of(
        LobbyMsg.ROOM, "code" to code, "host" to hostName, "title" to title, "fp" to fingerprint,
        "sys" to system, "n" to players, "max" to maxPlayers, "proto" to protocol, "port" to port,
    )

    companion object {
        fun from(address: String, m: ControlMessage): RoomInfo? {
            if (m.type != LobbyMsg.ROOM) return null
            return RoomInfo(
                address = address,
                code = m["code"] ?: return null,
                hostName = m["host"].orEmpty(),
                title = m["title"].orEmpty(),
                fingerprint = m["fp"].orEmpty(),
                system = m["sys"].orEmpty(),
                players = m.int("n", 1),
                maxPlayers = m.int("max", Netplay.MAX_PLAYERS),
                protocol = m.int("proto"),
                port = m.int("port", Netplay.LOBBY_PORT),
            )
        }
    }
}

object LobbyMsg {
    const val ROOM = "ROOM"
    /** Pergunta "tem sala aqui?" (busca direta, quando o anúncio por broadcast não chega). */
    const val INFO = "INFO"
    const val JOIN = "JOIN"
    const val WELCOME = "WELCOME"
    const val REJECT = "REJECT"
    const val PLAYERS = "PLAYERS"
    const val PING = "PING"
    const val PONG = "PONG"
    const val RTT = "RTT"
    const val START = "START"
    const val LEAVE = "LEAVE"
    const val CLOSED = "CLOSED"
}

/** Por que um convidado não pôde entrar. */
enum class RejectReason { FULL, DIFFERENT_GAME, VERSION, STARTED, UNKNOWN }

/** Combinado para começar a partida (o mesmo em todos os celulares). */
data class NetplayStart(val session: Int, val delay: Int, val players: List<LobbyPlayer>)

fun playersMessage(type: String, players: List<LobbyPlayer>): ControlMessage {
    val fields = LinkedHashMap<String, String>()
    fields["n"] = players.size.toString()
    players.forEachIndexed { i, p ->
        fields["i$i"] = p.index.toString()
        fields["name$i"] = p.name
        fields["color$i"] = p.color
        fields["avatar$i"] = p.avatar
        p.rttMs?.let { fields["rtt$i"] = it.toString() }
    }
    return ControlMessage(type, fields)
}

fun playersFrom(m: ControlMessage): List<LobbyPlayer> = (0 until m.int("n")).mapNotNull { i ->
    val index = m["i$i"]?.toIntOrNull() ?: return@mapNotNull null
    LobbyPlayer(index, m["name$i"].orEmpty(), m["color$i"].orEmpty(), m["avatar$i"].orEmpty(), m["rtt$i"]?.toIntOrNull())
}

/**
 * Sala do anfitrião: aceita até 3 convidados com o mesmo jogo, mede o tempo de ida e volta de cada
 * um e, ao começar, combina com todos a sessão e o atraso de entrada.
 */
class LobbyHost(
    private val code: String,
    private val title: String,
    private val fingerprint: String,
    private val system: String,
    me: LobbyPlayer,
    private val port: Int = Netplay.LOBBY_PORT,
    /** Núcleo do anfitrião: todos usam o mesmo (núcleos diferentes não rodam igual). */
    private val core: String = "",
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
    private val channels = ConcurrentHashMap<Int, ControlChannel>()
    private val _players = MutableStateFlow(listOf(me.copy(index = 0)))
    val players: StateFlow<List<LobbyPlayer>> = _players.asStateFlow()
    private val me0 = me.copy(index = 0)

    val localPort: Int get() = server.localPort

    init {
        thread(name = "lobby-accept", isDaemon = true) {
            while (!closed.get()) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(name = "lobby-guest", isDaemon = true) { runCatching { handle(ControlChannel(socket)) } }
            }
        }
    }

    /** O anúncio desta sala (vai por broadcast). */
    fun room(): RoomInfo = RoomInfo(
        address = "", code = code, hostName = me0.name, title = title, fingerprint = fingerprint,
        system = system, players = _players.value.size, maxPlayers = Netplay.MAX_PLAYERS, protocol = Netplay.PROTOCOL, port = localPort,
    )

    private fun handle(ch: ControlChannel) {
        val join = (ch.read() as? ControlIncoming.Message)?.message
        if (join?.type == LobbyMsg.INFO) {
            runCatching { ch.send(room().toMessage()) }
            ch.close()
            return
        }
        if (join?.type != LobbyMsg.JOIN) { ch.close(); return }
        val reject = when {
            join.int("proto") != Netplay.PROTOCOL -> RejectReason.VERSION
            join["fp"] != fingerprint -> RejectReason.DIFFERENT_GAME
            started.get() -> RejectReason.STARTED
            else -> null
        }
        val index = if (reject == null) synchronized(this) {
            val used = _players.value.map { it.index }.toSet()
            (1 until Netplay.MAX_PLAYERS).firstOrNull { it !in used }?.also { i ->
                channels[i] = ch
                _players.update { list -> (list + LobbyPlayer(i, join["name"].orEmpty(), join["color"].orEmpty(), join["avatar"].orEmpty())).sortedBy { it.index } }
            }
        } else null
        if (index == null) {
            // Junto vai o jogo da sala: quem não tem o arquivo certo vê qual jogo precisa.
            runCatching {
                ch.send(ControlMessage.of(LobbyMsg.REJECT, "why" to (reject ?: RejectReason.FULL).name, "title" to title, "sys" to system, "fp" to fingerprint))
            }
            ch.close()
            return
        }
        ch.send(ControlMessage.of(LobbyMsg.WELCOME, "i" to index, "core" to core))
        broadcastPlayers()
        try {
            while (!closed.get()) {
                val msg = (ch.read() as? ControlIncoming.Message)?.message ?: continue
                when (msg.type) {
                    LobbyMsg.PING -> ch.send(ControlMessage(LobbyMsg.PONG, msg.fields))
                    LobbyMsg.RTT -> {
                        val rtt = msg.int("ms")
                        _players.update { list -> list.map { if (it.index == index) it.copy(rttMs = rtt) else it } }
                    }
                    LobbyMsg.LEAVE -> break
                }
            }
        } catch (_: Throwable) {
        }
        if (!started.get()) drop(index)
    }

    private fun drop(index: Int) {
        channels.remove(index)?.close()
        _players.update { list -> list.filter { it.index != index } }
        broadcastPlayers()
    }

    private fun broadcastPlayers() {
        val msg = playersMessage(LobbyMsg.PLAYERS, _players.value)
        channels.forEach { (i, ch) -> runCatching { ch.send(msg) }.onFailure { if (!started.get()) drop(i) } }
    }

    /**
     * Começa: escolhe o atraso pelo pior tempo de ida e volta, avisa todos e fecha a sala.
     * null se ainda não há convidados.
     */
    fun start(random: kotlin.random.Random = kotlin.random.Random.Default): NetplayStart? {
        val list = _players.value
        if (list.size < 2 || !started.compareAndSet(false, true)) return null
        val worst = list.mapNotNull { it.rttMs }.maxOrNull() ?: 20
        val start = NetplayStart(session = random.nextInt(1, Int.MAX_VALUE), delay = Netplay.inputDelayFor(worst), players = list)
        val msg = playersMessage(LobbyMsg.START, list).let { m ->
            ControlMessage(m.type, m.fields + mapOf("session" to start.session.toString(), "delay" to start.delay.toString()))
        }
        channels.values.forEach { ch -> runCatching { ch.send(msg) } }
        closeQuietly(sendClosed = false)
        return start
    }

    override fun close() = closeQuietly(sendClosed = true)

    private fun closeQuietly(sendClosed: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        channels.values.forEach { ch ->
            if (sendClosed) runCatching { ch.send(ControlMessage(LobbyMsg.CLOSED)) }
            ch.close()
        }
        runCatching { server.close() }
    }
}

/** Situação de um convidado na sala. */
sealed interface LobbyClientState {
    data object Connecting : LobbyClientState
    data class Joined(val index: Int, val core: String = "") : LobbyClientState
    /** Recusado; [title], [system] e [fingerprint] dizem qual é o jogo da sala. */
    data class Rejected(val reason: RejectReason, val title: String = "", val system: String = "", val fingerprint: String = "") : LobbyClientState
    data class Started(val index: Int, val start: NetplayStart) : LobbyClientState
    /** A sala fechou ou a conexão caiu. */
    data object Closed : LobbyClientState
    data object Failed : LobbyClientState
}

/** Convidado: entra na sala do anfitrião em [address] e espera ele começar. */
class LobbyClient(
    private val address: String,
    me: LobbyPlayer,
    fingerprint: String,
    private val port: Int = Netplay.LOBBY_PORT,
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val _state = MutableStateFlow<LobbyClientState>(LobbyClientState.Connecting)
    val state: StateFlow<LobbyClientState> = _state.asStateFlow()
    private val _players = MutableStateFlow<List<LobbyPlayer>>(emptyList())
    val players: StateFlow<List<LobbyPlayer>> = _players.asStateFlow()
    @Volatile private var channel: ControlChannel? = null

    init {
        thread(name = "lobby-client", isDaemon = true) {
            val ch = runCatching {
                val s = Socket()
                s.connect(InetSocketAddress(address, port), 4_000)
                ControlChannel(s)
            }.getOrNull()
            if (ch == null) { _state.value = LobbyClientState.Failed; return@thread }
            channel = ch
            var index = -1
            try {
                ch.send(
                    ControlMessage.of(
                        LobbyMsg.JOIN, "proto" to Netplay.PROTOCOL, "fp" to fingerprint,
                        "name" to me.name, "color" to me.color, "avatar" to me.avatar,
                    ),
                )
                thread(name = "lobby-ping", isDaemon = true) {
                    while (!closed.get() && channel != null) {
                        runCatching { channel?.send(ControlMessage.of(LobbyMsg.PING, "t" to System.nanoTime())) }
                        Thread.sleep(700)
                    }
                }
                while (!closed.get()) {
                    val msg = (ch.read() as? ControlIncoming.Message)?.message ?: continue
                    when (msg.type) {
                        LobbyMsg.WELCOME -> { index = msg.int("i", -1); _state.value = LobbyClientState.Joined(index, msg["core"].orEmpty()) }
                        LobbyMsg.REJECT -> {
                            _state.value = LobbyClientState.Rejected(
                                runCatching { RejectReason.valueOf(msg["why"].orEmpty()) }.getOrDefault(RejectReason.UNKNOWN),
                                msg["title"].orEmpty(), msg["sys"].orEmpty(), msg["fp"].orEmpty(),
                            )
                            break
                        }
                        LobbyMsg.PLAYERS -> _players.value = playersFrom(msg)
                        LobbyMsg.PONG -> {
                            val rtt = ((System.nanoTime() - msg.long("t")) / 1_000_000).toInt()
                            runCatching { ch.send(ControlMessage.of(LobbyMsg.RTT, "ms" to rtt)) }
                        }
                        LobbyMsg.START -> {
                            val players = playersFrom(msg)
                            _players.value = players
                            _state.value = LobbyClientState.Started(index, NetplayStart(msg.int("session"), msg.int("delay", Netplay.MIN_DELAY), players))
                            break
                        }
                        LobbyMsg.CLOSED -> { _state.value = LobbyClientState.Closed; break }
                    }
                }
            } catch (_: Throwable) {
                if (_state.value !is LobbyClientState.Started && _state.value !is LobbyClientState.Rejected) _state.value = LobbyClientState.Closed
            }
            channel = null
            ch.close()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        channel?.let { ch -> runCatching { ch.send(ControlMessage(LobbyMsg.LEAVE)) }; ch.close() }
        channel = null
    }
}

/** Anuncia a sala na rede local a cada segundo (broadcast UDP em todas as redes do aparelho). */
class BeaconSender(private val room: () -> RoomInfo, private val port: Int = Netplay.DISCOVERY_PORT) : Closeable {
    private val closed = AtomicBoolean(false)
    private val socket = DatagramSocket().apply { broadcast = true }

    init {
        thread(name = "beacon-send", isDaemon = true) {
            while (!closed.get()) {
                val bytes = room().toMessage().encode().toByteArray(Charsets.UTF_8)
                broadcastAddresses().forEach { a -> runCatching { socket.send(DatagramPacket(bytes, bytes.size, a, port)) } }
                runCatching { Thread.sleep(1_000) }
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) runCatching { socket.close() }
    }

    companion object {
        /** Endereços de broadcast de cada rede (Wi-Fi, roteador do celular) + o geral. */
        fun broadcastAddresses(): List<InetAddress> {
            val list = mutableListOf<InetAddress>()
            runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                    .flatMap { it.interfaceAddresses }
                    .mapNotNull { it.broadcast }
                    .forEach { if (it !in list) list += it }
            }
            runCatching { list += InetAddress.getByName("255.255.255.255") }
            return list
        }

        /**
         * IPv4 do aparelho nas redes locais, Wi-Fi primeiro (wlan, roteador do celular, cabo).
         * Ficam de fora dados móveis (rmnet, ccmni…), VPN (tun) e redes internas do Android.
         */
        fun localAddresses(): List<String> = localNetworks().map { it.first.hostAddress.orEmpty() }

        /** Redes locais deste aparelho: (IPv4, tamanho do prefixo), Wi-Fi primeiro. */
        fun localNetworks(): List<Pair<Inet4Address, Int>> = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
                .filter { lanPriority(it.name) < 9 }
                .sortedBy { lanPriority(it.name) }
                .flatMap { nif ->
                    nif.interfaceAddresses.mapNotNull { a ->
                        (a.address as? Inet4Address)?.takeIf { it.isSiteLocalAddress }
                            ?.let { it to a.networkPrefixLength.toInt() }
                    }
                }
        }.getOrDefault(emptyList())

        /** Menor = mais provável de ser a rede onde estão os amigos. 9 = não é rede local. */
        fun lanPriority(name: String): Int {
            val n = name.lowercase()
            return when {
                n.startsWith("wlan") || n.startsWith("swlan") -> 0
                n.startsWith("ap") || n.startsWith("softap") || n.startsWith("wigig") -> 1
                n.startsWith("p2p") -> 2
                n.startsWith("eth") || n.startsWith("en") -> 3
                n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("v4-") ||
                    n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("dummy") || n.startsWith("ip6") -> 9
                else -> 5
            }
        }
    }
}

/** Escuta os anúncios de salas; cada sala some se ficar 4 s sem anunciar. */
class BeaconListener(private val port: Int = Netplay.DISCOVERY_PORT, private val expireMs: Long = 4_000) : Closeable {
    private val closed = AtomicBoolean(false)
    private val seen = ConcurrentHashMap<String, Pair<RoomInfo, Long>>()
    private val _rooms = MutableStateFlow<List<RoomInfo>>(emptyList())
    val rooms: StateFlow<List<RoomInfo>> = _rooms.asStateFlow()
    private val socket = DatagramSocket(null).apply {
        reuseAddress = true
        broadcast = true
        soTimeout = 1_000
        bind(InetSocketAddress(port))
    }

    init {
        thread(name = "beacon-listen", isDaemon = true) {
            val buf = ByteArray(2048)
            while (!closed.get()) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val msg = ControlMessage.decode(String(packet.data, 0, packet.length, Charsets.UTF_8))
                    val room = msg?.let { RoomInfo.from(packet.address.hostAddress, it) }
                    if (room != null) seen[room.address] = room to System.currentTimeMillis()
                } catch (_: SocketTimeoutException) {
                } catch (_: Throwable) {
                    if (closed.get()) break
                }
                val now = System.currentTimeMillis()
                seen.entries.removeIf { now - it.value.second > expireMs }
                val list = seen.values.map { it.first }.sortedBy { it.hostName.lowercase() }
                if (list != _rooms.value) _rooms.value = list
            }
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) runCatching { socket.close() }
    }
}

/**
 * Busca direta: pergunta a cada endereço da rede local (porta da sala) se tem sala ali.
 * Resolve roteadores e celulares que descartam o anúncio por broadcast (bem comum no Android).
 */
object RoomScanner {
    /** Endereços vizinhos deste aparelho: a faixa /24 de cada rede local (no máximo 254 por rede). */
    fun candidates(networks: List<Pair<Inet4Address, Int>> = BeaconSender.localNetworks()): List<String> {
        val out = LinkedHashSet<String>()
        for ((ip, _) in networks.take(2)) {
            val b = ip.address
            val prefix = "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}."
            val mine = b[3].toInt() and 0xFF
            // Primeiro os endereços mais comuns de quem cria a sala no roteador do celular (.1) e vizinhos.
            (listOf(1) + (1..254)).filter { it != mine }.forEach { out += prefix + it }
        }
        return out.toList()
    }

    /** Pergunta em paralelo; devolve as salas que responderam. */
    fun scan(
        addresses: List<String> = candidates(),
        port: Int = Netplay.LOBBY_PORT,
        connectTimeoutMs: Int = 350,
        readTimeoutMs: Int = 900,
        parallel: Int = 48,
    ): List<RoomInfo> {
        if (addresses.isEmpty()) return emptyList()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(parallel, addresses.size)) { r ->
            Thread(r, "room-scan").apply { isDaemon = true }
        }
        return try {
            addresses.map { a -> pool.submit<RoomInfo?> { probe(a, port, connectTimeoutMs, readTimeoutMs) } }
                .mapNotNull { runCatching { it.get() }.getOrNull() }
        } finally {
            pool.shutdownNow()
        }
    }

    fun probe(address: String, port: Int = Netplay.LOBBY_PORT, connectTimeoutMs: Int = 350, readTimeoutMs: Int = 900): RoomInfo? =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(address, port), connectTimeoutMs)
                socket.soTimeout = readTimeoutMs
                val ch = ControlChannel(socket)
                ch.send(ControlMessage.of(LobbyMsg.INFO))
                val msg = (ch.read() as? ControlIncoming.Message)?.message ?: return@use null
                RoomInfo.from(address, msg)
            }
        }.getOrNull()
}
