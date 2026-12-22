package com.retroplay.feature.game.perf

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import androidx.annotation.RequiresApi
import java.io.File

/**
 * "Aviso de carga" ao Android (ADPF, Android 12+): conta, a cada quadro, quanto tempo o jogo
 * levou e qual é a meta do conteúdo. Quando o jogo começa a atrasar, o Android sobe a velocidade
 * do processador antes de o quadro perder a hora; quando sobra tempo, economiza bateria.
 * Vale para as linhas do jogo: a do desenho e as mais ocupadas do núcleo (o PS2 usa várias).
 */
class PerfBoost private constructor(
    private val manager: PerformanceHintManager,
    private var session: PerformanceHintManager.Session,
    private var tids: IntArray,
    private var targetNanos: Long,
) {
    @Volatile private var closed = false

    /** Tempo de trabalho de um quadro (chamado na linha do desenho). */
    fun report(nanos: Long) {
        if (closed || nanos <= 0) return
        runCatching { session.reportActualWorkDuration(nanos) }
    }

    /** Discos PAL e NTSC têm metas diferentes. Nunca pede 60 Hz para um jogo de 50 Hz. */
    @Synchronized
    fun followContent(rate: Double) {
        val budget = frameBudget(rate)
        if (closed || targetNanos == budget || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (runCatching { session.updateTargetWorkDuration(budget) }.isSuccess) targetNanos = budget
    }

    /** Junta outras linhas do núcleo (as mais ocupadas). */
    @Synchronized
    fun addThreads(extra: IntArray) {
        val all = (tids.toList() + extra.toList()).distinct().toIntArray()
        if (closed || all.contentEquals(tids)) return
        if (Build.VERSION.SDK_INT >= 34) {
            if (runCatching { session.setThreads(all) }.isSuccess) { tids = all; return }
        }
        val next = runCatching { manager.createHintSession(all, targetNanos) }.getOrNull() ?: return
        val old = session
        session = next
        tids = all
        runCatching { old.close() }
    }

    fun close() {
        closed = true
        runCatching { session.close() }
    }

    companion object {
        fun frameBudget(fps: Double): Long =
            if (fps in 45.0..65.0) (1_000_000_000.0 / fps + 0.5).toLong() else 16_666_667L

        /** null = aparelho sem suporte (Android 11 ou antes, ou fabricante que não implementou). */
        fun start(context: Context, tids: IntArray, targetNanos: Long = 16_666_667L): PerfBoost? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || tids.isEmpty()) return null
            return create(context, tids, targetNanos)
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun create(context: Context, tids: IntArray, target: Long): PerfBoost? {
            val manager = context.getSystemService(PerformanceHintManager::class.java) ?: return null
            if (manager.preferredUpdateRateNanos < 0) return null
            val session = runCatching { manager.createHintSession(tids, target) }.getOrNull() ?: return null
            return PerfBoost(manager, session, tids, target)
        }

        /**
         * Linhas do app que mais trabalharam entre duas leituras (tempo de processador de cada uma,
         * de /proc/self/task). [before] = leitura anterior (tid → tempo).
         */
        fun busiest(before: Map<Int, Long>, after: Map<Int, Long>, max: Int = 4, skip: Set<Int> = emptySet()): IntArray =
            after.mapNotNull { (tid, t) -> before[tid]?.let { tid to (t - it) } }
                .filter { (tid, d) -> d > 0 && tid !in skip }
                .sortedByDescending { it.second }
                .take(max)
                .map { it.first }
                .toIntArray()

        /** Tempo de processador (utime + stime) de cada linha do app. */
        fun threadTimes(): Map<Int, Long> = File("/proc/self/task").listFiles().orEmpty().mapNotNull { dir ->
            val tid = dir.name.toIntOrNull() ?: return@mapNotNull null
            val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: return@mapNotNull null
            cpuTime(stat)?.let { tid to it }
        }.toMap()

        /** utime + stime de uma linha de /proc/.../stat (o nome entre parênteses pode ter espaços). */
        fun cpuTime(stat: String): Long? {
            val rest = stat.substringAfterLast(')', "").trim().split(' ')
            // Depois do nome vêm o estado (campo 3) e os demais: utime é o campo 14 e stime o 15.
            val utime = rest.getOrNull(11)?.toLongOrNull() ?: return null
            val stime = rest.getOrNull(12)?.toLongOrNull() ?: return null
            return utime + stime
        }
    }
}
