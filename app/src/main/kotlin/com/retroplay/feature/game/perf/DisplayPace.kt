package com.retroplay.feature.game.perf

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import kotlin.math.abs

/**
 * Tela no ritmo do jogo (celulares de 90/120/144 Hz).
 *
 * Os consoles antigos rodam a ~60 quadros por segundo. Numa tela de 120 Hz o emulador não consegue
 * seguir a tela (vsync) e marca o tempo pelo relógio: cada quadro fica 1, 2 ou 3 atualizações da
 * tela, e o movimento dá pequenos trancos (em 90 Hz, o tempo todo). Durante o jogo pedimos ao Android
 * o modo de 60 Hz da tela (mesma resolução; a troca é instantânea nos celulares) e avisamos o motor
 * a cada mudança de frequência, para ele voltar a seguir a tela: movimento liso e menos bateria.
 *
 * Seguro: se o Android não trocar (economia de bateria, fabricante), nada muda. Se a tela ficar
 * trocando de frequência, o pedido é desfeito e o jogo volta ao jeito de antes.
 */
class DisplayPace(private val activity: Activity, private val onRate: (Float) -> Unit) : DisplayManager.DisplayListener {
    private val displays = activity.getSystemService(DisplayManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var display: Display? = null
    private var lastRate = 0f
    private var changes = 0
    private var requested = false
    private var started = false

    /** [contentFps] = quadros por segundo do jogo (0 = desconhecido). */
    fun start(contentFps: Double) {
        if (started || displays == null) return
        val d = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        }.getOrNull() ?: return
        started = true
        display = d
        lastRate = d.refreshRate
        runCatching {
            val current = d.mode
            val modes = d.supportedModes.map { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }
            val pick = pickMode(modes, Mode(current.modeId, current.physicalWidth, current.physicalHeight, current.refreshRate), contentFps)
            if (pick != null) {
                val window = activity.window
                window.attributes = window.attributes.also { it.preferredDisplayModeId = pick }
                requested = true
            }
        }
        runCatching { displays.registerDisplayListener(this, handler) }
        // O motor leu a frequência ao abrir o jogo; confirma a de agora (igual = nada muda).
        onRate(lastRate)
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { displays?.unregisterDisplayListener(this) }
    }

    override fun onDisplayChanged(displayId: Int) {
        val d = display ?: return
        if (!started || displayId != d.displayId) return
        val rate = runCatching { d.refreshRate }.getOrNull() ?: return
        if (abs(rate - lastRate) < 0.01f) return
        lastRate = rate
        onRate(rate)
        // A tela não para numa frequência (outro app/sistema disputando): desfaz o pedido.
        if (requested && ++changes > MAX_CHANGES) {
            requested = false
            runCatching {
                val window = activity.window
                window.attributes = window.attributes.also { it.preferredDisplayModeId = 0 }
            }
        }
    }

    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit

    data class Mode(val id: Int, val width: Int, val height: Int, val rate: Float)

    companion object {
        /** Mesma margem do motor: até 5 Hz de diferença o jogo segue a tela. */
        private const val TOLERANCE = 5.0
        private const val MAX_CHANGES = 4

        /**
         * O modo da tela a pedir, ou null para deixar como está: só quando a tela está mais rápida
         * que o jogo e existe um modo da mesma resolução no ritmo do jogo (o mais próximo).
         */
        fun pickMode(modes: List<Mode>, current: Mode, contentFps: Double): Int? {
            if (contentFps !in 45.0..75.0) return null
            if (abs(current.rate - contentFps) < TOLERANCE) return null
            return modes
                .filter { it.width == current.width && it.height == current.height && abs(it.rate - contentFps) < TOLERANCE }
                .minByOrNull { abs(it.rate - contentFps) }
                ?.id
                ?.takeIf { it != current.id }
        }
    }
}
