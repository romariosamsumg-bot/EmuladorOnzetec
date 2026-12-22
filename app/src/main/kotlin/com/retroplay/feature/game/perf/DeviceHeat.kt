package com.retroplay.feature.game.perf

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/**
 * Temperatura do aparelho: avisa quando ele começa a esquentar (antes de o Android reduzir a
 * velocidade do processador sozinho) e quando esfriou. Usa o estado térmico (Android 10+) e a
 * "folga térmica" prevista para os próximos 10 s (Android 11+), conferida a cada 10 s.
 */
class DeviceHeat(context: Context, private val onChange: (hot: Boolean) -> Unit) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var status = 0
    var hot = false
        private set
    private var stopped = false
    private var listener: PowerManager.OnThermalStatusChangedListener? = null

    private val poll = object : Runnable {
        override fun run() {
            if (stopped) return
            evaluate()
            handler.postDelayed(this, POLL_MS)
        }
    }

    fun start() {
        if (power == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            status = runCatching { power.currentThermalStatus }.getOrDefault(0)
            evaluate()
            val l = PowerManager.OnThermalStatusChangedListener { s -> status = s; handler.post { evaluate() } }
            if (runCatching { power.addThermalStatusListener(l) }.isSuccess) listener = l
        }
        handler.postDelayed(poll, POLL_MS)
    }

    fun stop() {
        stopped = true
        handler.removeCallbacks(poll)
        val l = listener ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching { power?.removeThermalStatusListener(l) }
        listener = null
    }

    private fun evaluate() {
        if (stopped) return
        val headroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { power?.getThermalHeadroom(10) ?: Float.NaN }.getOrDefault(Float.NaN) else Float.NaN
        val next = decide(hot, status, headroom)
        if (next != hot) {
            hot = next
            onChange(next)
        }
    }

    companion object {
        private const val POLL_MS = 10_000L

        /**
         * Esquentou: estado "moderado" ou pior, ou folga prevista acima de 95%. Esfriou (com folga
         * para não ficar trocando): estado "leve" ou melhor e folga abaixo de 80% (ou desconhecida).
         * Estados: 0 nenhum, 1 leve, 2 moderado, 3 grave...
         */
        fun decide(wasHot: Boolean, status: Int, headroom: Float): Boolean {
            val known = !headroom.isNaN() && headroom > 0f
            return if (!wasHot) status >= 2 || (known && headroom >= 0.95f)
            else !(status <= 1 && (!known || headroom < 0.8f))
        }
    }
}
