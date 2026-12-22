package com.retroplay.feature.game.achievements

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.retroplay.R
import com.retroplay.domain.achievements.RetroAchievements
import com.retroplay.domain.system.SystemId
import com.retroplay.feature.achievements.AchievementsAccount
import com.retroplay.feature.achievements.AchievementsServer
import com.swordfish.libretrodroid.Cheevos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File

/**
 * Conquistas dentro do jogo: entra com o token, reconhece o jogo, mostra os avisos e cuida das
 * regras do modo desafio. Os avisos chegam da linha do jogo e do HTTP: só repassa para a tela.
 */
class GameAchievements(
    private val context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    /** O rcheevos pediu para reiniciar o jogo (modo desafio ligado no meio). */
    private val onResetRequested: () -> Unit,
) : Cheevos.Listener {

    enum class Kind { START, UNLOCK, MASTERY, INFO }

    data class Popup(val kind: Kind, val title: String, val text: String, val imageUrl: String = "", val points: Int = 0)

    /** Aviso na tela agora (um por vez). */
    var popup by mutableStateOf<Popup?>(null)
        private set

    /** Resumo do jogo (null = sem conquistas neste jogo, ou ainda carregando). */
    var summary by mutableStateOf<RetroAchievements.Summary?>(null)
        private set

    /** Modo desafio valendo nesta partida. */
    var hardcore = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Popup>()
    private var showing: Job? = null
    private var ready: Deferred<String?>? = null
    private var login: CompletableDeferred<Pair<Int, String>>? = null
    private var server: AchievementsServer? = null
    private var idleJob: Job? = null
    private var closed = false

    /**
     * Antes do núcleo abrir. true = conquistas ligadas neste jogo (console com conquistas, conta
     * conectada, arquivo de verdade no aparelho).
     */
    fun prepare(system: SystemId, file: File?, account: AchievementsAccount.Account?): Boolean {
        val console = RetroAchievements.consoleId(system)
        if (console == 0 || file == null || account == null) return false
        server = AchievementsServer(client)
        Cheevos.setListener(this)
        hardcore = account.hardcore
        Cheevos.setHardcore(account.hardcore)
        Cheevos.prepareConsole(console)
        ready = scope.async(Dispatchers.IO) {
            val hash = runCatching { Cheevos.hashFile(console, file.absolutePath) }.getOrDefault("")
            if (hash.isEmpty() || !login(account)) null else hash
        }
        return true
    }

    private suspend fun login(account: AchievementsAccount.Account): Boolean {
        val current = RetroAchievements.parseUser(Cheevos.userInfo())
        if (current != null && current.username.equals(account.user, ignoreCase = true)) return true
        if (current != null) Cheevos.logout()
        val wait = CompletableDeferred<Pair<Int, String>>().also { login = it }
        Cheevos.loginWithToken(account.user, account.token)
        val (result, _) = withTimeoutOrNull(30_000) { wait.await() } ?: (-1 to "")
        if (result != 0) post { show(Popup(Kind.INFO, context.getString(R.string.ra_login_again), "")) }
        return result == 0
    }

    /** Depois do primeiro quadro (a memória do console já está ligada no motor). */
    fun start(paused: () -> Boolean) {
        val pending = ready ?: return
        scope.launch {
            val hash = pending.await() ?: return@launch
            if (closed) return@launch
            withContext(Dispatchers.IO) { Cheevos.loadGame(hash) }
        }
        // Com o jogo parado (menu aberto) o rcheevos ainda precisa de um empurrão de vez em quando.
        idleJob = scope.launch {
            while (isActive) {
                delay(1_000)
                if (paused() && Cheevos.isActive()) withContext(Dispatchers.IO) { Cheevos.idle() }
            }
        }
    }

    /** Lista para a página "Conquistas" do menu (lê fora da linha da tela). */
    suspend fun list(): List<RetroAchievements.Achievement> =
        if (summary == null) emptyList() else withContext(Dispatchers.IO) { RetroAchievements.parseList(Cheevos.achievementList()) }

    /** Abrir o menu no modo desafio: o RetroAchievements às vezes não deixa pausar logo em seguida. */
    fun canPause(): Boolean = !hardcore || summary == null || Cheevos.canPause()

    /** Algo que o modo desafio não aceita (carregar estado no começo): a partida segue no modo normal. */
    fun leaveHardcore() {
        if (!hardcore) return
        hardcore = false
        Cheevos.setHardcore(false)
    }

    fun close() {
        closed = true
        idleJob?.cancel()
        showing?.cancel()
        queue.clear()
        if (ready != null) {
            ready?.cancel()
            Cheevos.setListener(null)
        }
    }

    // ---- Avisos (outras linhas)
    private fun post(block: () -> Unit) {
        main.post { if (!closed) block() }
    }

    override fun onServerCall(id: Long, url: String, postData: String, contentType: String) {
        val s = server
        if (s == null) Cheevos.serverResponse(id, Cheevos.RESPONSE_CLIENT_ERROR, "") else s.call(id, url, postData, contentType)
    }

    override fun onLogin(result: Int, error: String) {
        login?.complete(result to error)
    }

    override fun onGameLoaded(result: Int, error: String) {
        if (result != 0) return
        scope.launch(Dispatchers.IO) {
            val s = RetroAchievements.parseSummary(Cheevos.gameSummary()) ?: return@launch
            post {
                summary = s
                if (s.total > 0) {
                    val text = context.getString(R.string.ra_start, s.unlocked, s.total, s.pointsUnlocked, s.pointsTotal) +
                        if (hardcore) " · " + context.getString(R.string.ra_hardcore_short) else ""
                    show(Popup(Kind.START, s.title, text, s.imageUrl))
                }
            }
        }
    }

    override fun onEvent(type: Int, id: Int, title: String, description: String, points: Int, imageUrl: String, extra: String) {
        when (type) {
            Cheevos.EVENT_ACHIEVEMENT_TRIGGERED -> post {
                summary = summary?.let { it.copy(unlocked = (it.unlocked + 1).coerceAtMost(it.total), pointsUnlocked = it.pointsUnlocked + points) }
                show(Popup(Kind.UNLOCK, title, description, imageUrl, points))
            }
            Cheevos.EVENT_GAME_COMPLETED -> post {
                show(Popup(Kind.MASTERY, context.getString(if (hardcore) R.string.ra_mastered else R.string.ra_completed), title, imageUrl))
            }
            Cheevos.EVENT_LEADERBOARD_STARTED -> post { show(Popup(Kind.INFO, context.getString(R.string.ra_board_started), title)) }
            Cheevos.EVENT_LEADERBOARD_SUBMITTED -> post { show(Popup(Kind.INFO, context.getString(R.string.ra_board_sent), "$title · $extra")) }
            Cheevos.EVENT_DISCONNECTED -> post { show(Popup(Kind.INFO, context.getString(R.string.ra_offline), "")) }
            Cheevos.EVENT_RECONNECTED -> post { show(Popup(Kind.INFO, context.getString(R.string.ra_online), "")) }
            Cheevos.EVENT_SERVER_ERROR -> post { show(Popup(Kind.INFO, context.getString(R.string.ra_server_error), extra)) }
            Cheevos.EVENT_RESET -> post { onResetRequested() }
        }
    }

    private fun show(p: Popup) {
        queue.addLast(p)
        if (showing?.isActive == true) return
        showing = scope.launch {
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                popup = next
                if (next.kind == Kind.UNLOCK || next.kind == Kind.MASTERY) com.retroplay.ui.feel.UiFeel.success()
                delay(if (next.kind == Kind.INFO) 3_000 else 4_500)
                popup = null
                delay(250)
            }
        }
    }
}
