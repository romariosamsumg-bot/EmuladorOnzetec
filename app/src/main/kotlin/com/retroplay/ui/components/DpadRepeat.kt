package com.retroplay.ui.components

import android.view.Choreographer
import android.view.KeyEvent
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.onPreviewKeyEvent

/**
 * Segurar o direcional da TV: o Android repete a tecla ~20 vezes por segundo. Numa TV Box fraca
 * cada passo (foco, rolagem, destaque) não termina antes do próximo, os passos se acumulam e a
 * tela continua andando depois de soltar o botão (parece pesada).
 *
 * Aqui a repetição acelera com o tempo segurando (como na Netflix): começa calma, para dar para
 * parar no jogo certo, e vai ficando rápida para atravessar listas grandes. E só passa um novo
 * passo depois que a tela desenhou o anterior ([caughtUp]): numa TV fraca ela anda no ritmo que
 * consegue, sem acumular. O primeiro toque passa sempre, na hora.
 */
class DpadRepeatGate {
    private var last = Long.MIN_VALUE / 2

    /** true: deixa a tecla seguir; false: descarta esta repetição. */
    fun accept(repeatCount: Int, eventTime: Long, downTime: Long = eventTime, caughtUp: Boolean = true): Boolean {
        val ok = repeatCount == 0 || (caughtUp && eventTime - last >= intervalFor(eventTime - downTime))
        if (ok) last = eventTime
        return ok
    }

    companion object {
        const val SLOW_MS = 110L
        const val MEDIUM_MS = 75L
        const val FAST_MS = 50L
        const val MEDIUM_AFTER_MS = 600L
        const val FAST_AFTER_MS = 1_500L

        /** Intervalo mínimo entre passos conforme há quanto tempo a seta está segurada. */
        fun intervalFor(heldMs: Long): Long = when {
            heldMs < MEDIUM_AFTER_MS -> SLOW_MS
            heldMs < FAST_AFTER_MS -> MEDIUM_MS
            else -> FAST_MS
        }

        fun isDpad(keyCode: Int) = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
    }
}

/**
 * Sabe se a tela já desenhou depois do último passo: espera dois quadros (o do passo e o seguinte),
 * assim o passo anterior já foi composto e desenhado antes de aceitar outro.
 */
private class FrameWatch : Choreographer.FrameCallback {
    var caughtUp = true
        private set
    private var frames = 0

    fun stepped() {
        caughtUp = false
        frames = 0
        runCatching { Choreographer.getInstance().postFrameCallback(this) }.onFailure { caughtUp = true }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (++frames >= 2) caughtUp = true else Choreographer.getInstance().postFrameCallback(this)
    }
}

/** Aplica o [DpadRepeatGate] a tudo que está dentro (a interface da TV inteira). */
fun Modifier.dpadRepeatGate(): Modifier = composed {
    val gate = remember { DpadRepeatGate() }
    val frames = remember { FrameWatch() }
    onPreviewKeyEvent { e ->
        val n = e.nativeKeyEvent
        if (n.action != KeyEvent.ACTION_DOWN || !DpadRepeatGate.isDpad(n.keyCode)) return@onPreviewKeyEvent false
        val accepted = gate.accept(n.repeatCount, n.eventTime, n.downTime, frames.caughtUp)
        if (accepted) frames.stepped()
        !accepted
    }
}
