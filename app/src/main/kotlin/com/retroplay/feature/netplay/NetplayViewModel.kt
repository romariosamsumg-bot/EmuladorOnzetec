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
)

/**
 * "Jogar com amigos": acha salas no Wi-Fi, cria a sala (anfitrião) ou entra numa (convidado) e,
 * quando o anfitrião começa, abre o jogo em todos os celulares com o mesmo combinado.
 */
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

    init {
        viewModelScope.launch {
            val game = if (gameId > 0) library.game(gameId) else null
            val system = game?.systemId?.let { catalog.byId(it) }
            _ui.update { it.copy(game = game, system = system, localAddress = BeaconSender.localAddresses().firstOrNull()) }
            if (game != null) {
                fingerprint = withContext(Dispatchers.IO) { RomFingerprint.of(context, game.uri, game.sizeBytes) }
            }
            _ui.update { it.copy(ready = true) }
            startListening()
        }
    }

    private fun startListening() {
        multicastLock = runCatching {
            (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("onzetec-netplay").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        val l = runCatching { BeaconListener() }.getOrNull() ?: return
        listener = l
        viewModelScope.launch {
            l.rooms.collectLatest { rooms ->
                val fp = fingerprint
                _ui.update { s ->
                    s.copy(rooms = rooms.map { r ->
                        RoomUi(r, sameGame = fp == null || r.fingerprint == fp, full = r.players >= r.maxPlayers)
                    })
                }
            }
        }
    }

    fun dismissProblem() = _ui.update { it.copy(problem = null) }

    // ------------------------------------------------------------------ anfitrião

    fun createRoom() {
        val s = _ui.value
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

    fun join(room: RoomInfo) = joinAddress(room.address, room.port, room.system)

    fun joinAddress(address: String, port: Int = Netplay.LOBBY_PORT, systemHint: String? = null) {
        val target = address.trim()
        if (target.isEmpty()) return
        viewModelScope.launch {
            // Sem jogo aberto (procurando salas): acha na biblioteca o arquivo igual ao da sala.
            val me = me()
            val game = _ui.value.game ?: systemHint?.let { sys ->
                val room = _ui.value.rooms.firstOrNull { it.room.address == target }?.room
                room?.let { findGame(SystemId(sys), it.fingerprint) }
            }
            val fp = (if (_ui.value.game != null) fingerprint else game?.let { g -> withContext(Dispatchers.IO) { RomFingerprint.of(context, g.uri, g.sizeBytes) } })
            if (game == null || fp == null) { _ui.update { it.copy(problem = NetplayProblem.NO_GAME) }; return@launch }
            val system = game.systemId?.let { catalog.byId(it) } ?: return@launch
            if (!Netplay.supports(system.id)) { _ui.update { it.copy(problem = NetplayProblem.UNSUPPORTED) }; return@launch }
            leaveQuietly()
            _ui.update { it.copy(game = game, system = system, mode = NetplayMode.JOINING, problem = null, players = emptyList()) }
            val c = withContext(Dispatchers.IO) { LobbyClient(target, me, fp, port) }
            client = c
            clientJob = viewModelScope.launch {
                launch { c.players.collect { list -> _ui.update { it.copy(players = list, hostName = list.firstOrNull { p -> p.index == 0 }?.name.orEmpty()) } } }
                var core = ""
                c.state.collect { st ->
                    when (st) {
                        LobbyClientState.Connecting -> Unit
                        is LobbyClientState.Joined -> { core = st.core; _ui.update { it.copy(mode = NetplayMode.JOINED, myIndex = st.index) } }
                        is LobbyClientState.Rejected -> fail(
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
        library.observeGames(system).first()
            .filter { it.sizeBytes == size }
            .firstOrNull { RomFingerprint.of(context, it.uri, it.sizeBytes) == fp }
    }

    private suspend fun me(): LobbyPlayer {
        val p = runCatching { profiles.active.first() }.getOrNull()
        return LobbyPlayer(index = -1, name = p?.name.orEmpty(), color = p?.accent.orEmpty(), avatar = p?.avatar.orEmpty())
    }

    override fun onCleared() {
        leaveQuietly()
        listener?.close()
        runCatching { multicastLock?.release() }
    }
}
