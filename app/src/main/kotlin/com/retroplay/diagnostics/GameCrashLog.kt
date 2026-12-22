package com.retroplay.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File

/**
 * Fechamentos do jogo causados pelo núcleo nativo (um erro em C/C++ não passa pelo registro de
 * travamentos do Kotlin, então o registro ficava vazio).
 *
 * - Durante o jogo, o processo ":game" grava o próprio log (inclusive as mensagens do núcleo) em
 *   `logs/game-log.txt`, com o `logcat` do Android filtrado por este processo.
 * - Na próxima vez que o app abre (ou ao exportar o registro), [collect] lê os motivos de saída
 *   do Android (ApplicationExitInfo) e, se o jogo fechou por erro, junta ao registro de erros:
 *   o motivo, o jogo e o núcleo, o final do log do jogo e o resumo do "tombstone" (o relatório
 *   do erro nativo).
 */
object GameCrashLog {
    private const val LAUNCH = "logs/game-launch.txt"
    private const val GAME_LOG = "logs/game-log.txt"
    /** O jogo aberto agora (para voltar a ele se fechar sozinho); apagado ao sair normalmente. */
    private const val RESUME = "logs/game-resume.properties"
    /** O jogo fechou sozinho: a Início oferece voltar de onde parou. */
    private const val PENDING = "logs/game-crashed.properties"
    private const val PREFS = "game_crash_log"
    private const val LAST_SEEN = "last_seen"
    private const val TAIL_LINES = 120
    private const val TOMBSTONE_LINES = 80

    @Volatile private var logcat: java.lang.Process? = null

    /** O jogo que estava aberto: o suficiente para abrir de novo (console, núcleo, arquivo). */
    data class Recovery(
        val system: String,
        val core: String,
        val rom: String,
        val fileName: String,
        val title: String,
        val gameId: Long,
    ) {
        fun encode(): String {
            val p = java.util.Properties()
            p["system"] = system; p["core"] = core; p["rom"] = rom
            p["file"] = fileName; p["title"] = title; p["game"] = gameId.toString()
            return java.io.StringWriter().also { p.store(it, null) }.toString()
        }

        companion object {
            fun decode(text: String): Recovery? = runCatching {
                val p = java.util.Properties().apply { load(java.io.StringReader(text)) }
                Recovery(
                    p.getProperty("system")!!, p.getProperty("core")!!, p.getProperty("rom")!!,
                    p.getProperty("file")!!, p.getProperty("title") ?: p.getProperty("file")!!,
                    p.getProperty("game")?.toLongOrNull() ?: -1L,
                )
            }.getOrNull()
        }
    }

    /** Chamado pelo jogo antes de carregar o núcleo: guarda o contexto e começa a gravar o log. */
    fun startGame(context: Context, description: String, recovery: Recovery? = null) {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        runCatching { File(context.filesDir, LAUNCH).writeText(description) }
        // Um jogo novo foi aberto: o aviso de um fechamento anterior não vale mais.
        runCatching {
            File(context.filesDir, PENDING).delete()
            val resume = File(context.filesDir, RESUME)
            if (recovery != null) resume.writeText(recovery.encode()) else resume.delete()
        }
        val out = File(context.filesDir, GAME_LOG)
        runCatching {
            out.delete()
            stop()
            logcat = ProcessBuilder("logcat", "-v", "time", "--pid", Process.myPid().toString(), "-f", out.absolutePath)
                .directory(dir)
                .redirectErrorStream(true)
                .start()
        }
    }

    /** Jogo fechado normalmente: para de gravar e apaga o contexto. */
    fun finishGame(context: Context) {
        stop()
        runCatching { File(context.filesDir, LAUNCH).delete() }
        runCatching { File(context.filesDir, RESUME).delete() }
    }

    /** O jogo que fechou sozinho, se a Início ainda não ofereceu voltar a ele. */
    fun pendingRecovery(context: Context): Recovery? =
        File(context.filesDir, PENDING).takeIf { it.isFile }?.let { runCatching { Recovery.decode(it.readText()) }.getOrNull() }

    fun clearRecovery(context: Context) {
        runCatching { File(context.filesDir, PENDING).delete() }
    }

    private fun stop() {
        logcat?.let { runCatching { it.destroy() } }
        logcat = null
    }

    /** Junta ao registro de erros os fechamentos do jogo que ainda não foram registrados. */
    @Synchronized
    fun collect(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong(LAST_SEEN, 0L)
        val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 16) }.getOrNull() ?: return
        val news = exits.filter { it.timestamp > lastSeen && it.processName.endsWith(":game") && it.reason in REASONS }
        if (exits.isNotEmpty()) prefs.edit().putLong(LAST_SEEN, maxOf(lastSeen, exits.maxOf { it.timestamp })).apply()
        if (news.isEmpty()) return
        // O último jogo aberto fechou sozinho: guarda para oferecer voltar de onde parou.
        runCatching {
            val resume = File(context.filesDir, RESUME)
            if (resume.isFile) {
                if (news.maxOf { it.timestamp } >= resume.lastModified()) resume.renameTo(File(context.filesDir, PENDING))
                resume.delete()
            }
        }
        val launch = File(context.filesDir, LAUNCH).takeIf { it.isFile }?.readText()?.trim()
        val gameLog = File(context.filesDir, GAME_LOG).takeIf { it.isFile }?.readLines()?.takeLast(TAIL_LINES)
        news.sortedBy { it.timestamp }.forEachIndexed { i, e ->
            val isLast = i == news.lastIndex
            val text = buildString {
                append("O JOGO FECHOU (").append(reasonName(e.reason)).append(")")
                e.description?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
                append('\n')
                append("Quando: ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(e.timestamp))).append('\n')
                append("Sinal/estado: ").append(e.status).append(" · memória do processo: ").append(e.pss / 1024).append(" MB\n")
                // O contexto e o log são do último jogo aberto: só valem para o fechamento mais recente.
                if (isLast && launch != null) append("Jogo: ").append(launch).append('\n')
                if (e.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT >= 31) {
                    tombstone(e)?.let { append("--- Relatório do erro nativo (resumo) ---\n").append(it).append('\n') }
                }
                if (isLast && !gameLog.isNullOrEmpty()) {
                    append("--- Últimas linhas do log do jogo ---\n")
                    gameLog.forEach { append(it).append('\n') }
                }
            }
            ErrorLog.record(context.filesDir, text.trimEnd())
        }
        runCatching { File(context.filesDir, LAUNCH).delete() }
    }

    /**
     * O tombstone (Android 12+) vem em protobuf; em vez de decodificar tudo, pega os textos
     * legíveis (mensagem de abort, bibliotecas e funções da pilha), na ordem, sem repetir.
     */
    private fun tombstone(e: ApplicationExitInfo): String? = runCatching {
        val bytes = e.traceInputStream?.use { it.readBytes() } ?: return null
        val seen = LinkedHashSet<String>()
        val cur = StringBuilder()
        fun flush() {
            if (cur.length >= 6) seen += cur.toString().trim()
            cur.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) cur.append(c.toChar()) else flush()
            if (seen.size >= TOMBSTONE_LINES * 4) break
        }
        flush()
        seen.filter { it.isNotBlank() }.take(TOMBSTONE_LINES).joinToString("\n")
    }.getOrNull()

    private val REASONS = setOf(
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "erro nativo no núcleo"
        ApplicationExitInfo.REASON_CRASH -> "erro no app"
        ApplicationExitInfo.REASON_ANR -> "travou sem responder"
        ApplicationExitInfo.REASON_SIGNALED -> "encerrado por sinal"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "falta de memória"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "falha ao iniciar"
        else -> "motivo $r"
    }
}
