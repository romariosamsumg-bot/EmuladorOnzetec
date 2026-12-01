package com.retroplay.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

/**
 * Pede o foco por alguns quadros: depois de rolar uma lista, o item só existe quando ela é
 * desenhada de novo (num aparelho lento, alguns quadros depois).
 */
suspend fun FocusRequester.requestFocusSoon(frames: Int = 20): Boolean {
    repeat(frames) {
        withFrameNanos { }
        if (runCatching { requestFocus(FocusDirection.Enter) }.getOrDefault(false)) return true
    }
    return false
}
