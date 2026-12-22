package com.retroplay.feature.home

import kotlin.math.abs

/** Alinha a seleção ao pivô mesmo se a capa já couber inteira na fileira.
 * A lista rola em pixels inteiros. Não pedir outra correção por uma fração de pixel.
 */
internal fun shelfDistance(start: Float, size: Float, viewport: Float, inset: Float): Float {
    val target = if (size > viewport - inset) 0f else inset
    val distance = start - target
    return if (abs(distance) < 1f) 0f else distance
}
