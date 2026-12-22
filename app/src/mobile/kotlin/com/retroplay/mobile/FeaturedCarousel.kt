package com.retroplay.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import coil3.compose.AsyncImage
import com.retroplay.domain.library.Game
import com.retroplay.domain.system.*
import com.retroplay.feature.store.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlin.random.Random

data class FeaturedSlide(val system: GameSystem, val game: StoreEntry?, val detail: String = "")

@HiltViewModel
class FeaturedViewModel @Inject constructor(private val store: GameStore, systems: SystemCatalog,
    @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context) : ViewModel() {
    private val prefs = context.getSharedPreferences("featured_rotation", android.content.Context.MODE_PRIVATE)
    private val visit = MutableStateFlow(prefs.getInt("visit", 0))
    fun onEnter() {
        val next = (visit.value + 1) and Int.MAX_VALUE
        visit.value = next
        prefs.edit().putInt("visit", next).apply()
        store.refresh()
    }
    val slides = combine(store.catalog, visit) { state, sequence ->
        if (state !is StoreCatalogState.Ready) return@combine emptyList()
        val games = state.entries.filterNot { it.referenceOnly }.groupBy { it.system }
        systems.all.map { console ->
            val candidates = games[console.id].orEmpty()
            val curated = candidates.filter { it.curiosity != null }
            val pool = if (curated.isEmpty() || sequence % 5 == 0) candidates else curated
            val ordered = pool.sortedBy { it.id }.shuffled(Random(console.id.value.hashCode()))
            val index = if (pool === curated) sequence - sequence / 5 - 1 else sequence / 5
            val game = ordered.takeIf { it.isNotEmpty() }?.let { it[Math.floorMod(index, it.size)] }
            val detail = game?.let {
                it.curiosity ?: when {
                    it.year != null && it.developer != null -> "Lançado em ${it.year}, este jogo é da ${it.developer}."
                    !it.description.isNullOrBlank() -> it.description.take(170)
                    it.genre != null -> "Explore a seleção de ${it.genre.lowercase()} deste console."
                    else -> "Conheça este jogo na loja de ${console.displayName}."
                }
            }.orEmpty()
            FeaturedSlide(console, game, detail)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

}

private val LocalCardTextAlpha = staticCompositionLocalOf<() -> Float> { { 1f } }

@Composable
fun FeaturedCarousel(slides: List<FeaturedSlide>, resume: Game?, onStore: (String,String) -> Unit,
                     onAdd: () -> Unit, resumeCard: @Composable () -> Unit) {
    val offset = if (resume != null) 1 else 0
    val count = slides.size + offset
    if (count == 0) return
    key(count, offset) {
        val loops = count > 1
        val middle = Int.MAX_VALUE / 2
        val pager = rememberPagerState(initialPage = if (loops) middle - middle % count else 0) {
            if (loops) Int.MAX_VALUE else 1
        }
        var paused by rememberSaveable { mutableStateOf(false) }
        val life by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val dragging by pager.interactionSource.collectIsDraggedAsState()
        LaunchedEffect(count, paused, life, dragging) {
            if (!paused && !dragging && count > 1 && life == Lifecycle.State.RESUMED) {
                while (true) {
                    delay(3000)
                    if (!pager.isScrollInProgress) {
                        pager.animateScrollToPage(pager.settledPage + 1)
                    }
                }
            }
        }
        Column {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = if (loops) 8.dp else 0.dp
                val inset = if (loops) maxWidth * 0.1f + gap else 16.dp
                val height = with(LocalDensity.current) { 116.sp.toDp() + 108.dp }
                HorizontalPager(
                    state = pager, modifier = Modifier.fillMaxWidth().height(height),
                    contentPadding = PaddingValues(horizontal = inset), pageSpacing = gap,
                ) { page ->
                    val i = page % count
                    // Nas bordas aparecem apenas as artes. O texto surge ao trazer o cartão para o centro.
                    CompositionLocalProvider(LocalCardTextAlpha provides {
                        (1f - kotlin.math.abs(pager.getOffsetDistanceInPages(page))).coerceIn(0f, 1f)
                    }) {
                        if (i < offset) resumeCard() else {
                            val slide = slides[i - offset]
                            val game = slide.game
                            val uri = LocalUriHandler.current
                            FeaturedCard(slide.system.displayName, game?.title ?: "Explore este console",
                                if (game == null) "Adicione o primeiro jogo deste console." else slide.detail,
                                artwork = {
                                    ConsoleArt(slide.system, Modifier.fillMaxSize())
                                    game?.let { com.retroplay.ui.components.StorePoster(it,Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.5f)) }
                                },
                                actions = {
                                    Button(onClick = { if (game == null) onAdd() else onStore(slide.system.id.value, game.title) }) {
                                        Text(if (game == null) "Adicionar jogo" else "Ver na loja", maxLines = 1)
                                    }
                                    game?.curiositySource?.let { link ->
                                        TextButton(onClick = { runCatching { uri.openUri(link) }; Unit }) { Text("Fonte", color = Color.White) }
                                    }
                                })
                        }
                    }
                }
            }
            if (loops) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { paused = !paused }) { Text(if (paused) "Retomar carrossel" else "Pausar carrossel") }
            }
        }
    }
}

/** Mesma hierarquia e mesma posição do botão em todos os destaques da página inicial. */
@Composable
internal fun FeaturedCard(label: String, title: String, detail: String, modifier: Modifier = Modifier,
    artwork: @Composable BoxScope.() -> Unit, actions: @Composable RowScope.() -> Unit) {
    Box(modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Color(0xff101821))) {
        Box(Modifier.matchParentSize(), content = artwork)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            listOf(Color.Black.copy(alpha = .91f), Color.Black.copy(alpha = .70f), Color.Black.copy(alpha = .56f)))))
        val textAlpha = LocalCardTextAlpha.current
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = textAlpha() }.padding(16.dp)) {
            Text(label, color = Color(0xffffb477), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = Color.White, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}
