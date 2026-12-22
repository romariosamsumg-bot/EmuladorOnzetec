package com.retroplay.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.util.lerp
import com.retroplay.core.ui.theme.AnimationLevel

/**
 * A capa "voa" do cartão escolhido até a capa da tela de detalhes (TV).
 *
 * O cartão guarda onde estava na tela ao ser clicado ([mark]); a tela de detalhes pega essa posição
 * uma vez ([take]) e anima só a própria capa (translação e escala no desenho: nada é remedido).
 * Sem posição recente do mesmo jogo (busca, Loja, animações desligadas) a tela abre como antes.
 */
object FlyingCover {
    private class Launch(val gameId: Long, val bounds: Rect, val at: Long)

    /** Depois disso o clique é considerado antigo (ex.: o cartão abriu outra coisa). */
    private const val FRESH_MS = 1_500L
    const val FLY_MS = 420

    @Volatile private var launch: Launch? = null

    fun mark(gameId: Long, bounds: Rect?) {
        launch = bounds?.takeIf { it.width > 1f && it.height > 1f }?.let { Launch(gameId, it, SystemClock.uptimeMillis()) }
    }

    /** Há um voo esperando: a tela de detalhes entra sem o fade (quem faz a transição é a capa). */
    fun pending(): Boolean = launch?.let { SystemClock.uptimeMillis() - it.at < FRESH_MS } == true

    /** A posição do cartão de [gameId], se o clique foi agora há pouco. Só pode ser usada uma vez. */
    fun take(gameId: Long): Rect? {
        val l = launch ?: return null
        launch = null
        return l.bounds.takeIf { l.gameId == gameId && SystemClock.uptimeMillis() - l.at < FRESH_MS }
    }

    fun clear() { launch = null }
}

/** Guarda onde o cartão está, sem estado do Compose (não recompõe nada ao rolar a fileira). */
class CardPlace {
    var coords: LayoutCoordinates? = null
    fun bounds(): Rect? = coords?.takeIf { it.isAttached }?.boundsInWindow()
}

fun Modifier.trackPlace(place: CardPlace): Modifier = onPlaced { place.coords = it }

/**
 * Capa de destino: parte de [from] (a posição do cartão, na janela) e chega ao próprio lugar.
 * Escala igual nos dois eixos (a capa não se deforma), do centro do cartão ao centro dela.
 */
@Composable
fun Modifier.flyFrom(from: Rect?, animations: AnimationLevel): Modifier {
    if (from == null) return this
    val progress = remember(from) { Animatable(0f) }
    var target by remember(from) { mutableStateOf<Rect?>(null) }
    val ready = target != null
    LaunchedEffect(from, ready) {
        if (ready) progress.animateTo(1f, tween(if (animations == AnimationLevel.COMPLETAS) FlyingCover.FLY_MS else FlyingCover.FLY_MS * 2 / 3, easing = FastOutSlowInEasing))
    }
    return this
        .onPlaced { if (progress.value < 1f) target = it.boundsInWindow() }
        .graphicsLayer {
            val p = progress.value
            if (p >= 1f) return@graphicsLayer
            val dst = target
            if (dst == null || dst.height <= 0f) {
                alpha = 0f
                return@graphicsLayer
            }
            val start = from.height / dst.height
            val s = lerp(start, 1f, p)
            transformOrigin = TransformOrigin.Center
            scaleX = s
            scaleY = s
            translationX = lerp(from.center.x - dst.center.x, 0f, p)
            translationY = lerp(from.center.y - dst.center.y, 0f, p)
        }
}
