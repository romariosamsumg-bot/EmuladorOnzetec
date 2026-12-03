package com.retroplay.feature.netplay

import android.os.SystemClock
import android.util.Log
import com.retroplay.domain.netplay.DesyncMonitor
import com.retroplay.domain.netplay.GuestLink
import com.retroplay.domain.netplay.HostLink
import com.retroplay.domain.netplay.LockstepEngine
import com.retroplay.domain.netplay.NetplayEvents
import com.retroplay.domain.netplay.NetplayLink
import com.swordfish.libretrodroid.LibretroDroid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** O que a tela de jogo mostra sobre a partida em grupo. */
data class NetplayStatus(
    /** Ainda esperando os outros celulares abrirem o jogo. */
    val connecting: Boolean = true,
    /** Jogadores por quem o jogo está esperando agora (nomes). */
    val waitingFor: List<String> = emptyList(),
    /** Quem abriu o menu (o jogo de todos fica parado). */
    val pausedBy: List<String> = emptyList(),
    val rttMs: Int? = null,
    val players: Int = 1,
    /** O anfitrião saiu (convidado): a partida acabou. */
    val hostLeft: Boolean = false,
    /** Aviso rápido (ex.: "Fulano saiu"), com um número para repetir o mesmo texto. */
    val notice: Pair<Long, String>? = null,
)

/**
 * A partida em grupo dentro da tela de jogo: liga o motor (gancho por quadro) à rede.
 *
 * - Todos rodam o quadro 0 sozinhos. Antes do quadro 1 o anfitrião espera todos conectarem e manda
 *   o estado do jogo dele; os convidados carregam esse estado e todos seguem juntos.
 * - A cada ~2 s comparam o resumo da memória; se um convidado se separar, pede o estado de novo.
 * - O anfitrião, ao carregar um save ou reiniciar, manda o estado novo a todos ([forceResync]).
 */
class NetplayGameSession(
    val launch: NetplayLaunch,
    private val leftText: (String) -> String,
) : LibretroDroid.NetplayHook, NetplayEvents, Closeable {
    private val engine = LockstepEngine(launch.isHost, launch.player, launch.players.map { it.index }, launch.delay)
    private val monitor = DesyncMonitor()
    private val closed = AtomicBoolean(false)
    private val guests = launch.players.map { it.index }.filter { it != 0 }.toSet()
    private val link: NetplayLink = if (launch.isHost) {
        HostLink(launch.session, engine, guests, this)
    } else {
        GuestLink(launch.session, engine, launch.hostAddress, this)
    }

    private val _status = MutableStateFlow(NetplayStatus(players = launch.players.size))
    val status: StateFlow<NetplayStatus> = _status.asStateFlow()

    @Volatile private var pendingState: Pair<Int, ByteArray>? = null
    private val resyncFor = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var resyncAll = false
    private var started = false
    private var lastCheck = -1
    private val createdAt = SystemClock.elapsedRealtime()
    private var lastStatusAt = 0L
    private var noticeId = 0L
    private val paused = ConcurrentHashMap.newKeySet<Int>()

    val isHost: Boolean get() = launch.isHost

    /** Anfitrião: depois de carregar um save ou reiniciar, todos recebem o estado novo. */
    fun forceResync() {
        resyncAll = true
    }

    /** Este jogador abriu (ou fechou) o menu: o jogo de todos fica parado. */
    fun setPaused(value: Boolean) {
        if (closed.get()) return
        runCatching { link.sendPause(value) }
    }

    // ------------------------------------------------------------------ thread do jogo

    override fun onFrame(local: IntArray, all: IntArray): Boolean {
        if (closed.get()) return false
        try {
            if (launch.isHost) {
                val host = link as HostLink
                if (!started && engine.nextFrame() >= 1) {
                    if (!host.allConnected()) {
                        // Quem não abriu o jogo em 60 s fica de fora (a partida segue com os outros).
                        if (SystemClock.elapsedRealtime() - createdAt > CONNECT_TIMEOUT_MS) host.dropMissing()
                        publish(force = false)
                        return false
                    }
                    sendState(host.connectedGuests())
                    started = true
                }
                if (started && (resyncAll || resyncFor.isNotEmpty())) {
                    val targets = if (resyncAll) host.connectedGuests() else resyncFor.toSet()
                    resyncAll = false
                    resyncFor.removeAll(targets)
                    sendState(targets)
                }
            } else {
                // Só depois do 1º quadro: alguns núcleos não carregam estado antes de rodar uma vez.
                if (engine.nextFrame() >= 1) pendingState?.let { (frame, data) ->
                    pendingState = null
                    if (LibretroDroid.netplayUnserializeState(data)) {
                        engine.applyState(frame)
                        started = true
                    } else {
                        Log.w(TAG, "Estado do anfitrião não carregou (quadro $frame)")
                        requestResync()
                    }
                }
                if (!started && engine.nextFrame() >= 1) {
                    link.pump()
                    publish(force = false)
                    return false
                }
            }
            val frame = engine.nextFrame()
            if (started && monitor.isCheckFrame(frame) && frame != lastCheck) {
                lastCheck = frame
                val sum = LibretroDroid.netplayChecksum()
                if (launch.isHost) (link as HostLink).sendChecksum(frame, sum)
                else if (monitor.onLocal(frame, sum)) requestResync()
            }
            val ok = engine.localFrame(local, all, waitMs = WAIT_MS)
            link.pump()
            publish(force = false)
            return ok
        } catch (t: Throwable) {
            Log.e(TAG, "Netplay: erro no quadro", t)
            return false
        }
    }

    private fun sendState(targets: Collection<Int>) {
        if (targets.isEmpty()) return
        val state = LibretroDroid.netplaySerializeState() ?: return
        val frame = engine.nextFrame()
        // Manda fora da thread do jogo (o estado pode ter alguns MB no PS1).
        Thread({ (link as HostLink).sendState(targets, frame, state) }, "netplay-state").apply { isDaemon = true }.start()
    }

    private fun requestResync() {
        (link as? GuestLink)?.requestResync()
    }

    /** Atualiza o que a tela mostra (no máximo 4 vezes por segundo). */
    private fun publish(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastStatusAt < 250) return
        lastStatusAt = now
        val waiting = engine.waitingFor()
            .filter { it != launch.player && it !in paused }
            .map { launch.nameOf(it) }
        _status.update {
            it.copy(
                connecting = !started,
                waitingFor = if (started) waiting else emptyList(),
                pausedBy = paused.map { p -> launch.nameOf(p) },
                players = engine.activePlayers().size,
            )
        }
    }

    // ------------------------------------------------------------------ rede

    override fun onPlayerLeft(player: Int) {
        paused.remove(player)
        notice(leftText(launch.nameOf(player)))
    }

    override fun onHostLeft() {
        if (closed.get()) return
        _status.update { it.copy(hostLeft = true) }
    }

    override fun onState(frame: Int, data: ByteArray) {
        pendingState = frame to data
    }

    override fun onHostChecksum(frame: Int, sum: Long) {
        if (monitor.onHost(frame, sum)) requestResync()
    }

    override fun onResyncRequest(player: Int) {
        resyncFor += player
    }

    override fun onPause(player: Int, paused: Boolean) {
        if (paused) this.paused += player else this.paused -= player
        publish(force = true)
    }

    override fun onRtt(ms: Int) {
        _status.update { it.copy(rttMs = ms) }
    }

    private fun notice(text: String) {
        _status.update { it.copy(notice = (++noticeId) to text) }
        publish(force = true)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { link.close() }
    }

    private companion object {
        const val TAG = "Netplay"
        const val WAIT_MS = 4L
        const val CONNECT_TIMEOUT_MS = 60_000L
    }
}
