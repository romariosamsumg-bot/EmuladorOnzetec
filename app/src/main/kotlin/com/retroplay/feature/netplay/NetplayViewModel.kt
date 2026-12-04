package com.retroplay.feature.netplay

import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.netplay.BeaconListener
import com.retroplay.domain.netplay.BeaconSender
import com.retroplay.domain.netplay.LobbyClient
import com.retroplay.domain.netplay.LobbyClientState
import com.retroplay.domain.netplay.LobbyHost
import com.retroplay.domain.netplay.LobbyPlayer
import com.retroplay.domain.netplay.Netplay
import com.retroplay.domain.netplay.NetplayStart
import com.retroplay.domain.netplay.RejectReason
import com.retroplay.domain.netplay.RoomInfo
import com.retroplay.domain.netplay.RoomScanner
import com.retroplay.domain.profile.ProfileRepository
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemId
import com.retroplay.feature.play.LaunchRequest
import com.retroplay.feature.play.PlayLauncher
import com.retroplay.navigation.NetplayRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Uma sala encontrada, já dizendo se é do mesmo jogo deste celular. */
data class RoomUi(val room: RoomInfo, val sameGame: Boolean, val full: Boolean)

enum class NetplayMode { BROWSE, HOSTING, JOINING, JOINED }

/** Por que não deu para entrar ou criar a sala. */
enum class NetplayProblem { DIFFERENT_GAME, FULL, VERSION, STARTED, UNREACHABLE, CLOSED, NO_GAME, PORT_BUSY, UNSUPPORTED }

/** Quem quer entrar não tem o jogo da sala: o aviso recomenda o jogo certo. */
data class MissingGame(
    val title: String,
    val systemName: String,
    /** Tem um jogo com o mesmo nome, mas o arquivo é de outra versão (região, revisão…). */
    val otherVersion: Boolean,
)

data class NetplayUi(
    val game: Game? = null,
    val system: GameSystem? = null,
    /** O arquivo do jogo foi lido (impressão digital pronta). */
    val ready: Boolean = false,
    val mode: NetplayMode = NetplayMode.BROWSE,
    val rooms: List<RoomUi> = emptyList(),
    val code: String = "",
    val players: List<LobbyPlayer> = emptyList(),
    val myIndex: Int = 0,
    val hostName: String = "",
    val problem: NetplayProblem? = null,
    val localAddress: String? = null,
    val missing: MissingGame? = null,
    /** Android 17+: o usuário já deixou o app falar com aparelhos do Wi-Fi. */
    val localNetwork: Boolean = true,
    /** Jogos da biblioteca que dá para jogar em grupo (para criar a sala sem abrir um jogo antes). */
    val games: List<Game> = emptyList(),
)

/**
 * "Jogar com amigos": acha salas no Wi-Fi, cria a sala (anfitrião) ou entra numa (convidado) e,
 * quando o anfitrião começa, abre o jogo em todos os celulares com o mesmo combinado.
 */
private const val SCAN_EVERY_MS = 3_000L
private const val SCAN_EXPIRE_MS = 8_000L

@HiltViewModel
class NetplayViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val catalog: SystemCatalog,
    private val profiles: ProfileRepository,
    launcherFactory: PlayLauncher.Factory,
) : ViewModel() {
    private val gameId = runCatching { savedStateHandle.toRoute<NetplayRoute>().gameId }.getOrDefault(-1L)
    val launcher = launcherFactory.create(viewModelScope)

    private val _ui = MutableStateFlow(NetplayUi())
    val ui: StateFlow<NetplayUi> = _ui.asStateFlow()

    private var fingerprint: String? = null
    private var listener: BeaconListener? = null
    private var beacon: BeaconSender? = null
    private var host: LobbyHost? = null
    private var client: LobbyClient? = null
    private var clientJob: Job? = null
    private var hostJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    /** Salas achadas pela busca direta (endereço → sala e quando respondeu). */
    private val scanned = java.util.concurrent.ConcurrentHashMap<String, Pair<RoomInfo, Long>>()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            val game = if (gameId > 0) library.game(gameId) else null
            val system = game?.systemId?.let { catalog.byId(it) }
            _ui.update { it.copy(game = game, system = system, localAddress = BeaconSender.localAddresses().firstOrNull()) }
            if (game != null) {
                fingerprint = withContext(Dispatchers.IO) { RomFingerprint.of(context, game.uri, game.sizeBytes) }
            }
            _ui.update { it.copy(ready = true, localNetwork = LocalNetwork.granted(context)) }
            if (_ui.value.localNetwork) startListening()
            val playable = withContext(Dispatchers.IO) {
                runCatching { library.observeAll().first() }.getOrDefault(emptyList())
                    .filter { g -> g.systemId?.let { Netplay.supports(it) } == true }
                    .sortedBy { it.title.lowercase() }
            }
            _ui.update { it.copy(games = playable) }
        }
    }

    /** A permissão de rede local foi concedida (Android 17+): só agora dá para achar salas. */
    fun onLocalNetworkGranted() {
        if (_ui.value.localNetwork && listener != null) return
        _ui.update { it.copy(localNetwork = true, localAddress = BeaconSender.localAddresses().firstOrNull()) }
        startListening()
    }

    private fun startListening() {
        if (listener != null) return
        multicastLock = runCatching {
            (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("onzetec-netplay").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        // 1) Anúncio por broadcast (rápido, mas muitos roteadores e celulares o descartam).
        val l = runCatching { BeaconListener() }.getOrNull()
        listener = l
        // 2) Busca direta: pergunta a cada vizinho da rede se tem sala (funciona mesmo sem broadcast).
        scanJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                if (_ui.value.mode == NetplayMode.BROWSE) {
                    val found = runCatching { RoomScanner.scan() }.getOrDefault(emptyList())
                    val now = System.currentTimeMillis()
                    found.forEach { scanned[it.address] = it to now }
                    scanned.entries.removeIf { now - it.value.second > SCAN_EXPIRE_MS }
                    publishRooms()
                }
                delay(SCAN_EVERY_MS)
            }
        }
        if (l != null) viewModelScope.launch { l.rooms.collectLatest { publishRooms() } }
    }

    /** Junta as salas achadas pelo anúncio e pela busca direta (uma por endereço). */
    private fun publishRooms() {
        val byAddress = LinkedHashMap<String, RoomInfo>()
        listener?.rooms?.value.orEmpty().forEach { byAddress[it.address] = it }
        scanned.values.forEach { (room, _) -> byAddress.putIfAbsent(room.address, room) }
        val fp = fingerprint
        _ui.update { s ->
            s.copy(rooms = byAddress.values.sortedBy { it.hostName.lowercase() }.map { r ->
                RoomUi(r, sameGame = fp == null || r.fingerprint == fp, full = r.players >= r.maxPlayers)
            })
        }
    }

    fun dismissProblem() = _ui.update { it.copy(problem = null, missing = null) }

    /** Escolhe o jogo da sala (quando a tela foi aberta pela Início, sem jogo). */
    fun pickGame(game: Game) {
        val system = game.systemId?.let { catalog.byId(it) } ?: return
        viewModelScope.launch {
            _ui.update { it.copy(game = game, system = system, ready = false) }
            fingerprint = withContext(Dispatchers.IO) { RomFingerprint.of(context, game.uri, game.sizeBytes) }
            refreshRooms()
            _ui.update { it.copy(ready = true) }
            createRoom()
        }
    }

    private fun refreshRooms() {
        val fp = fingerprint
        _ui.update { s -> s.copy(rooms = s.rooms.map { it.copy(sameGame = fp == null || it.room.fingerprint == fp) }) }
    }

    // ------------------------------------------------------------------ anfitrião

    fun createRoom() {
        val s = _ui.value
        if (!s.localNetwork) return
        val game = s.game ?: return
        val system = s.system ?: return
        if (!Netplay.supports(system.id)) { _ui.update { it.copy(problem = NetplayProblem.UNSUPPORTED) }; return }
        val fp = fingerprint ?: return _ui.update { it.copy(problem = NetplayProblem.NO_GAME) }
        viewModelScope.launch {
            val me = me()
            val core = launcher.coreFor(system, game.fileName, game.coreHint)
            val code = Netplay.roomCode()
            val lobby = withContext(Dispatchers.IO) {
                runCatching { LobbyHost(code, game.title, fp, system.id.value, me, core = core.id) }.getOrNull()
            }
            if (lobby == null) { _ui.update { it.copy(problem = NetplayProblem.PORT_BUSY) }; return@launch }
            host = lobby
            beacon = runCatching { BeaconSender({ lobby.room() }) }.getOrNull()
            _ui.update { it.copy(mode = NetplayMode.HOSTING, code = code, myIndex = 0, hostName = me.name, problem = null) }
            hostJob = viewModelScope.launch { lobby.players.collect { list -> _ui.update { it.copy(players = list) } } }
        }
    }

    fun startGame() {
        val lobby = host ?: return
        val s = _ui.value
        val game = s.game ?: return
        val system = s.system ?: return
        viewModelScope.launch {
            val start = withContext(Dispatchers.IO) { lobby.start() } ?: return@launch
            beacon?.close(); beacon = null
            hostJob?.cancel()
            host = null
            _ui.update { it.copy(mode = NetplayMode.BROWSE, code = "") }
            val core = launcher.coreFor(system, game.fileName, game.coreHint)
            launcher.play(
                LaunchRequest(system, core, game.uri, game.fileName, game.title, game.id, coreHint = game.coreHint,
                    netplay = NetplayLaunch(true, "", start.session, start.delay, 0, start.players)),
            )
        }
    }

    // ------------------------------------------------------------------ convidado

    /**
     * Entra numa sala achada no Wi-Fi. Se o jogo aberto não for o da sala, procura na biblioteca o
     * mesmo arquivo; se não houver, mostra qual jogo é preciso ter.
     */
    fun join(room: RoomInfo) {
        viewModelScope.launch {
            val current = _ui.value.game
            if (current != null && fingerprint == room.fingerprint) {
                connect(room.address, room.port, current, room.fingerprint)
                return@launch
            }
            val found = findGame(SystemId(room.system), room.fingerprint)
            if (found != null) connect(room.address, room.port, found, room.fingerprint)
            else showMissing(room.title, room.system)
        }
    }

    /** Entra pelo endereço (quando a sala não aparece na lista). */
    fun joinAddress(address: String, port: Int = Netplay.LOBBY_PORT) {
        val target = address.trim()
        if (target.isEmpty() || !_ui.value.localNetwork) return
        _ui.value.rooms.firstOrNull { it.room.address == target }?.let { return join(it.room) }
        viewModelScope.launch {
            val game = _ui.value.game
            // Sem jogo escolhido: a sala recusa e diz qual é o jogo; aí procuramos na biblioteca.
            connect(target, port, game, if (game != null) fingerprint.orEmpty() else "")
        }
    }

    private suspend fun showMissing(title: String, systemId: String) {
        val system = catalog.byId(SystemId(systemId))
        val norm = title.normalized()
        val other = norm.isNotEmpty() && withContext(Dispatchers.IO) {
            runCatching { library.observeAll().first() }.getOrDefault(emptyList()).any { g -> g.systemId?.value == systemId && g.title.normalized() == norm }
        }
        leaveQuietly()
        _ui.update {
            it.copy(
                mode = NetplayMode.BROWSE, players = emptyList(), problem = null,
                missing = MissingGame(title.ifBlank { "?" }, system?.displayName.orEmpty(), other),
            )
        }
    }

    private fun connect(target: String, port: Int, game: Game?, fp: String) {
        viewModelScope.launch {
            val me = me()
            val system = game?.systemId?.let { catalog.byId(it) }
            if (system != null && !Netplay.supports(system.id)) { _ui.update { it.copy(problem = NetplayProblem.UNSUPPORTED) }; return@launch }
            leaveQuietly()
            if (game != null && game.id != _ui.value.game?.id) fingerprint = fp
            _ui.update { it.copy(game = game ?: it.game, system = system ?: it.system, mode = NetplayMode.JOINING, problem = null, missing = null, players = emptyList()) }
            val c = withContext(Dispatchers.IO) { LobbyClient(target, me, fp, port) }
            client = c
            clientJob = viewModelScope.launch {
                launch { c.players.collect { list -> _ui.update { it.copy(players = list, hostName = list.firstOrNull { p -> p.index == 0 }?.name.orEmpty()) } } }
                var core = ""
                c.state.collect { st ->
                    when (st) {
                        LobbyClientState.Connecting -> Unit
                        is LobbyClientState.Joined -> { core = st.core; _ui.update { it.copy(mode = NetplayMode.JOINED, myIndex = st.index) } }
                        is LobbyClientState.Rejected -> if (st.reason == RejectReason.DIFFERENT_GAME && st.fingerprint.isNotEmpty()) {
                            leaveQuietly()
                            val found = findGame(SystemId(st.system), st.fingerprint)
                            if (found != null) connect(target, port, found, st.fingerprint) else showMissing(st.title, st.system)
                        } else fail(
                            when (st.reason) {
                                RejectReason.DIFFERENT_GAME -> NetplayProblem.DIFFERENT_GAME
                                RejectReason.FULL -> NetplayProblem.FULL
                                RejectReason.VERSION -> NetplayProblem.VERSION
                                RejectReason.STARTED -> NetplayProblem.STARTED
                                RejectReason.UNKNOWN -> NetplayProblem.UNREACHABLE
                            },
                        )
                        LobbyClientState.Closed -> fail(NetplayProblem.CLOSED)
                        LobbyClientState.Failed -> fail(NetplayProblem.UNREACHABLE)
                        is LobbyClientState.Started -> launchGuest(target, st.index, st.start, core)
                    }
                }
            }
        }
    }

    private fun launchGuest(address: String, index: Int, start: NetplayStart, coreId: String) {
        val s = _ui.value
        val game = s.game ?: return
        val system = s.system ?: return
        client = null
        clientJob?.cancel()
        _ui.update { it.copy(mode = NetplayMode.BROWSE, players = emptyList()) }
        val core = system.cores.firstOrNull { it.id == coreId } ?: system.defaultCore
        launcher.play(
            LaunchRequest(system, core, game.uri, game.fileName, game.title, game.id, coreHint = game.coreHint,
                netplay = NetplayLaunch(false, address, start.session, start.delay, index, start.players)),
        )
    }

    private fun fail(problem: NetplayProblem) {
        leaveQuietly()
        _ui.update { it.copy(mode = NetplayMode.BROWSE, problem = problem, players = emptyList()) }
    }

    /** Sai da sala (convidado) ou fecha a sala (anfitrião). */
    fun leave() {
        leaveQuietly()
        _ui.update { it.copy(mode = NetplayMode.BROWSE, players = emptyList(), code = "") }
    }

    private fun leaveQuietly() {
        clientJob?.cancel(); clientJob = null
        client?.close(); client = null
        hostJob?.cancel(); hostJob = null
        beacon?.close(); beacon = null
        host?.let { h -> Thread { h.close() }.start() }
        host = null
    }

    private suspend fun findGame(system: SystemId, fp: String): Game? = withContext(Dispatchers.IO) {
        val size = fp.substringBefore('-').toLongOrNull() ?: return@withContext null
        runCatching { library.observeGames(system).first() }.getOrDefault(emptyList())
            .filter { it.sizeBytes == size }
            .firstOrNull { RomFingerprint.of(context, it.uri, it.sizeBytes) == fp }
    }

    /** Nome sem região/revisão e pontuação, para achar "o mesmo jogo, outra versão". */
    private fun String.normalized(): String =
        lowercase().replace(Regex("[(\\[].*?[)\\]]"), " ").replace(Regex("[^a-z0-9]+"), " ").trim()

    private suspend fun me(): LobbyPlayer {
        val p = runCatching { profiles.active.first() }.getOrNull()
        return LobbyPlayer(index = -1, name = p?.name.orEmpty(), color = p?.accent.orEmpty(), avatar = p?.avatar.orEmpty())
    }

    override fun onCleared() {
        scanJob?.cancel()
        leaveQuietly()
        listener?.close()
        runCatching { multicastLock?.release() }
    }
}
