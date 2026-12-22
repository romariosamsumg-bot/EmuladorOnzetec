package com.retroplay.ui.components

import com.retroplay.domain.library.CoverUrls
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import com.retroplay.ui.feel.springFocusScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import com.retroplay.ui.tv.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.core.ui.theme.AnimationLevel
import com.retroplay.core.ui.theme.LocalRetroUiPrefs
import com.retroplay.domain.library.Game
import com.retroplay.domain.system.GameSystem
import kotlinx.coroutines.delay

private val CardShape = RoundedCornerShape(10.dp)

/** Proporções (largura/altura) das capas já carregadas, por endereço. Só em memória. */
object CoverAspects {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun get(url: String): Float? = map[url]
    fun put(url: String, ratio: Float) { map[url] = ratio }
    /** Evita cards absurdos com imagens estranhas (faixas muito finas ou muito largas). */
    fun clamp(ratio: Float): Float = ratio.coerceIn(0.5f, 2.0f)
}

/**
 * Card de jogo que se ajusta à capa encontrada: começa na proporção típica do console (SNES
 * deitado; Mega Drive, Master System e Arcade em pé) e assume a da imagem quando ela carrega. Nas fileiras todos os cards têm a mesma altura
 * ([fillWidth] = false); nas grades o card ocupa a largura da célula.
 * Ao receber foco: cresce ~1.1x, ganha borda e mostra o nome numa etiqueta destacada.
 */
@Composable
fun GameCard(
    system: GameSystem,
    game: Game?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    width: Dp = 150.dp,
    fillWidth: Boolean = false,
    /** Grade com consoles misturados: a capa cabe numa caixa de célula × 1,3 (altura igual). */
    mixedGrid: Boolean = false,
    /**
     * Resultados da busca: todas as capas no mesmo tamanho (3:4, a capa inteira dentro) e o nome
     * sempre visível embaixo.
     */
    uniform: Boolean = false,
    /** Proporção comum no modo [uniform] (ex.: a do console na página dele); padrão 3:4. */
    uniformRatio: Float = UNIFORM_RATIO,
    /** false: sem a etiqueta com o nome embaixo (quem mostra o nome é outra parte da tela). */
    focusLabel: Boolean = true,
    testTag: String? = null,
) {
    if (!focusLabel && !mixedGrid && !fillWidth) {
        // O tamanho da fileira é decidido antes do download. GameCover usa Fit.
        GameCardBody(system, game, title, onClick, modifier, cardModifier, width, false,
            system.coverAspect, {}, testTag, label = false)
        return
    }
    if (uniform) {
        GameCardBody(system, game, title, onClick, modifier, cardModifier, width, true, uniformRatio, {}, testTag, alwaysTitle = true)
        return
    }
    // Proporção da capa: a típica do console até a imagem chegar; depois, a da imagem encontrada
    // (guardada em memória, então ao rolar de volta o card já nasce no tamanho certo).
    val url = game?.let { CoverLibrary.first(system,it) }
    var ratio by remember(url) { mutableStateOf(url?.let(CoverAspects::get) ?: system.coverAspect) }
    val onAspect: (Float) -> Unit = { r ->
        val clamped = CoverAspects.clamp(r)
        if (url != null) CoverAspects.put(url, clamped)
        ratio = clamped
    }
    if (mixedGrid) {
        BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            val boxH = maxWidth * 1.3f
            val w = if (maxWidth / boxH > ratio) boxH * ratio else maxWidth
            Box(Modifier.fillMaxWidth().height(boxH + 58.dp), contentAlignment = Alignment.BottomCenter) {
                GameCardBody(system, game, title, onClick, Modifier.width(w), cardModifier, width, true, ratio, onAspect, testTag)
            }
        }
    } else {
        GameCardBody(system, game, title, onClick, modifier, cardModifier, width, fillWidth, ratio, onAspect, testTag, label = focusLabel)
    }
}

@Composable
private fun GameCardBody(
    system: GameSystem,
    game: Game?,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier,
    cardModifier: Modifier,
    width: Dp,
    fillWidth: Boolean,
    ratio: Float,
    onAspect: (Float) -> Unit,
    testTag: String?,
    /** Nome sempre visível (sem foco: texto simples; com foco: a etiqueta colorida). */
    alwaysTitle: Boolean = false,
    label: Boolean = true,
) {
    val animations = LocalRetroUiPrefs.current.animations
    val scale = LocalRetroUiPrefs.current.cardScale
    var focused by remember { mutableStateOf(false) }
    var showTitle by remember { mutableStateOf(false) }
    if (label) LaunchedEffect(focused) {
        showTitle = false
        if (focused) {
            if (animations != AnimationLevel.DESLIGADAS) delay(200)
            showTitle = true
        }
    }
    // Altura comum das fileiras: a de um card em pé de [width] de largura (3:4) × 0,9.
    val rowHeight = width * scale * 1.2f
    val outer = if (fillWidth) modifier.fillMaxWidth() else modifier.width(rowHeight * ratio)
    // Onde o card está na tela (para a capa "voar" até os detalhes); guardado sem estado do Compose.
    val place = remember { CardPlace() }
    // Brilho do foco: o progresso só é lido no desenho; o modificador da capa nunca muda (a capa
    // não se recompõe por causa dele).
    val shine = remember { mutableFloatStateOf(-1f) }
    if (focused && animations == AnimationLevel.COMPLETAS) LaunchedEffect(Unit) {
        try {
            delay(SHINE_DELAY_MS)
            androidx.compose.animation.core.animate(0f, 1f, animationSpec = tween(SHINE_MS, easing = androidx.compose.animation.core.LinearOutSlowInEasing)) { v, _ ->
                shine.floatValue = v
            }
        } finally {
            shine.floatValue = -1f
        }
    }
    val coverModifier = remember(shine) { Modifier.fillMaxSize().cardShine { shine.floatValue } }
    Column(outer, horizontalAlignment = Alignment.CenterHorizontally) {
        Card(
            onClick = {
                if (game != null && animations != AnimationLevel.DESLIGADAS) FlyingCover.mark(game.id, place.bounds())
                onClick()
            },
            modifier = cardModifier
                .let { if (fillWidth) it.fillMaxWidth().aspectRatio(ratio) else it.size(rowHeight * ratio, rowHeight) }
                .onFocusChanged { focused = it.isFocused }
                .let { if (label) it.springFocusScale(focused) else it.homeFocusZoom(focused, animations) }
                // Depois do zoom de foco: a posição guardada é a do card como aparece (crescido).
                .trackPlace(place)
                .let { if (testTag != null) it.testTag(testTag) else it },
            shape = CardDefaults.shape(CardShape),
            scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 0.95f),
            border = CardDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape = CardShape),
            ),
            colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            GameCover(system, game, title, coverModifier, onAspect = onAspect)
        }
        // Espaço fixo (o card crescido não cobre a etiqueta) e etiqueta só com foco.
        if (label) Box(Modifier.fillMaxWidth().height(58.dp).padding(top = 16.dp), contentAlignment = Alignment.TopCenter) {
            val alphaState = animateFloatAsState(
                targetValue = if (showTitle) 1f else 0f,
                animationSpec = tween(if (animations == AnimationLevel.COMPLETAS) 150 else 0),
                label = "title",
            )
            // A transparência só é lida no desenho; a composição só olha "visível ou não", então o
            // card não se recompõe a cada quadro do fade.
            val visible by remember { derivedStateOf { alphaState.value > 0f } }
            if (alwaysTitle && !showTitle && !visible) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().let { if (testTag != null) it.testTag("${testTag}_name") else it },
                )
            }
            if (showTitle || visible) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    // Transparência aplicada no desenho: o fade não recompõe o texto a cada quadro.
                    modifier = Modifier
                        .widthIn(min = 96.dp)
                        .graphicsLayer { this.alpha = alphaState.value }
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .let { if (testTag != null) it.testTag("${testTag}_title") else it },
                )
            }
        }
    }
}

/**
 * Brilho leve que atravessa a capa uma vez quando o card recebe foco (como na Apple TV).
 * Só no desenho (não recompõe) e só depois de um instante parado: passar rápido pela fileira não
 * dispara nada.
 */
private fun Modifier.cardShine(progress: () -> Float): Modifier = drawWithContent {
    drawContent()
    val p = progress()
    if (p < 0f || p >= 1f) return@drawWithContent
    val band = size.width * 0.5f
    val x = -band + (size.width + band * 2) * p
    drawRect(
        androidx.compose.ui.graphics.Brush.linearGradient(
            0f to androidx.compose.ui.graphics.Color.Transparent,
            0.5f to androidx.compose.ui.graphics.Color.White.copy(alpha = 0.2f),
            1f to androidx.compose.ui.graphics.Color.Transparent,
            start = androidx.compose.ui.geometry.Offset(x - band, 0f),
            end = androidx.compose.ui.geometry.Offset(x + band, size.height * 0.5f),
        ),
    )
}

private const val SHINE_DELAY_MS = 280L
private const val SHINE_MS = 750

/** Proporção única das capas na busca (a capa inteira cabe dentro, com sobras escuras). */
private const val UNIFORM_RATIO = 3f / 4f

// Mantém o zoom da Início sem ultrapassar o tamanho de destino nem remedir a fileira.
@Composable
private fun Modifier.homeFocusZoom(focused: Boolean, animations: AnimationLevel): Modifier {
    if (animations == AnimationLevel.DESLIGADAS) return this
    val zoom = animateFloatAsState(
        targetValue = if (focused) 1.1f else 1f,
        animationSpec = tween(if (animations == AnimationLevel.COMPLETAS) 175 else 100,
            easing = androidx.compose.animation.core.LinearOutSlowInEasing),
        label = "homeFocusZoom",
    )
    return graphicsLayer {
        scaleX = zoom.value
        scaleY = zoom.value
    }
}
