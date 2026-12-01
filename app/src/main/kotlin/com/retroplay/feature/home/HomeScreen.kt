package com.retroplay.feature.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.ui.tv.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.retroplay.ui.tv.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.retroplay.R
import com.retroplay.core.ui.theme.AnimationLevel
import com.retroplay.core.ui.theme.LocalRetroUiPrefs
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.CoverUrls
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.HomeRow
import com.retroplay.domain.library.RowType
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.feature.transfer.PhoneTransferPanel
import com.retroplay.domain.transfer.IncomingFile
import com.retroplay.domain.transfer.PhoneTransferState
import androidx.lifecycle.compose.LifecycleStartEffect
import com.retroplay.ui.components.FocusMemory
import com.retroplay.ui.components.GameCard
import com.retroplay.ui.components.RestoreOrInitialFocus
import com.retroplay.ui.components.SystemCard
import com.retroplay.ui.components.rememberFocus
import com.retroplay.ui.components.rememberFocusMemory
import com.retroplay.core.ui.R as UiR

@Composable
fun HomeEntry(
    onOpenTransfer: () -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
    onOpenGame: (Game) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    if (state.loaded && state.rows.isEmpty()) {
        val phoneState by viewModel.phone.state.collectAsStateWithLifecycle()
        val incoming by viewModel.phone.incoming.collectAsStateWithLifecycle()
        // Biblioteca vazia também é tela de importação: o QR code do celular fica ativo aqui.
        LifecycleStartEffect(viewModel.phone) {
            viewModel.phone.acquire()
            onStopOrDispose { viewModel.phone.release() }
        }
        EmptyHome(viewModel.systems, phoneState, incoming, onOpenTransfer, onOpenConsole)
    } else {
        HomeScreen(
            state = state,
            catalog = SystemRegistry,
            onPlay = viewModel::play,
            onToggleFavorite = viewModel::toggleFavorite,
            onOpenGame = onOpenGame,
            loadSummary = viewModel::summary,
            onOpenConsole = onOpenConsole,
            update = com.retroplay.feature.update.rememberUpdateBanner(androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()),
        )
    }
}

/**
 * Início da TV, no estilo dos apps de streaming:
 * - ao fundo, a arte (capa) do jogo em foco, ampliada, desfocada e escurecida;
 * - no topo, o destaque desse jogo (capa nítida, nome, informações, resumo). Com o foco nos
 *   botões ele é grande e tem Jogar/Favoritos; nas fileiras ele encolhe;
 * - a fileira em foco fica sempre na mesma altura e a de baixo aparece pela metade (dá para ver
 *   que há mais); na fileira, o card em foco fica parado na esquerda e a fileira anda;
 * - Voltar em degraus: início da fileira → topo → (menu/sair, pelo app).
 */
@Composable
fun HomeScreen(
    state: HomeState,
    catalog: SystemCatalog,
    onPlay: (Game) -> Unit,
    onToggleFavorite: (Game) -> Unit,
    onOpenGame: (Game) -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
    loadSummary: suspend (Game) -> com.retroplay.domain.library.GameSummary? = { null },
    /** Aviso de versão nova (no topo). */
    update: com.retroplay.feature.update.UpdateBannerModel? = null,
) {
    val memory = rememberFocusMemory()
    val heroPlay = remember { FocusRequester() }
    RestoreOrInitialFocus(memory, heroPlay, ready = state.loaded)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    val animations = LocalRetroUiPrefs.current.animations

    // Onde está o foco: nas fileiras (qual fileira e qual card) ou no destaque.
    var inRows by remember { mutableStateOf(false) }
    var focusedGame by remember { mutableStateOf<Game?>(null) }
    var focusedRow by remember { mutableStateOf(-1) }
    var focusedIndex by remember { mutableStateOf(0) }
    val expanded = !inRows

    // O destaque troca só depois de o foco parar (~280 ms): segurar o direcional não pisca nada.
    val target = (if (expanded) state.hero else focusedGame) ?: state.hero
    var shown by remember { mutableStateOf(target) }
    androidx.compose.runtime.LaunchedEffect(target?.id, expanded) {
        if (shown != null && shown?.id != target?.id && !expanded && animations != AnimationLevel.DESLIGADAS) kotlinx.coroutines.delay(280)
        shown = target
    }
    // Mesmo jogo com dados novos (ex.: favoritou): atualiza sem esperar.
    if (target != null && target.id == shown?.id && target != shown) shown = target
    val shownSystem = shown?.systemId?.let { catalog.byId(it) }

    fun goTop() {
        inRows = false
        scope.launch {
            listState.scrollToItem(0)
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            runCatching { heroPlay.requestFocus() }
        }
    }

    // Voltar em degraus: 1º volta ao início da fileira; 2º sobe para o destaque.
    androidx.activity.compose.BackHandler(enabled = inRows) {
        val row = state.rows.getOrNull(focusedRow)
        if (row != null && focusedIndex > 0) {
            val first = row.games.first()
            scope.launch {
                rowStates[row.type.key]?.scrollToItem(0)
                androidx.compose.runtime.withFrameNanos { }
                runCatching { memory.requester("${row.type.key}/${first.id}").requestFocus() }
            }
        } else {
            goTop()
        }
    }

    Box(Modifier.fillMaxSize().testTag("screen_home")) {
        Backdrop(shown, shownSystem)
        Column(Modifier.fillMaxSize()) {
            update?.let { u ->
                androidx.compose.animation.AnimatedVisibility(visible = expanded) {
                    com.retroplay.feature.update.TvUpdateBanner(u, Modifier.padding(start = 48.dp, end = 48.dp, top = 12.dp))
                }
            }
            Spotlight(
                game = shown,
                system = shownSystem,
                hero = state.hero,
                expanded = expanded,
                memory = memory,
                playRequester = heroPlay,
                onPlay = onPlay,
                onToggleFavorite = onToggleFavorite,
                loadSummary = loadSummary,
                onHeroFocused = { inRows = false },
            )
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberPivot(RowLead),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("home_rows")
                        // ↑ na primeira fileira sobe para o destaque (que cresce de novo).
                        .onPreviewKeyEvent { e ->
                            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                                e.key == androidx.compose.ui.input.key.Key.DirectionUp && inRows && focusedRow == 0
                            ) { goTop(); true } else false
                        },
                    contentPadding = PaddingValues(top = 4.dp, bottom = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(state.rows, key = { _, r -> r.type.key }) { rowIndex, row ->
                        GameRow(row, catalog, memory, onOpenGame, onOpenConsole, state.continueThumbs, rowStates) { game, index ->
                            focusedGame = game
                            focusedRow = rowIndex
                            focusedIndex = index
                            inRows = true
                        }
                    }
                }
            }
        }
    }
}

/** Distância do topo da fileira até os cards (título + respiro): é onde a fileira em foco para. */
private val RowLead = 40.dp
/** Altura do destaque: com Jogar/Favoritos (foco nele) e compacto (foco nas fileiras). */
private val SpotlightTall = 270.dp
private val SpotlightShort = 184.dp
/** Margem esquerda das fileiras: o card em foco fica parado aqui. */
private val RowStart = 48.dp

/**
 * Rolagem "pivô" (como Netflix/Google TV): em vez de rolar só o mínimo para o item aparecer,
 * deixa o item em foco sempre a [lead] do começo. Na vertical, a fileira em foco fica no mesmo
 * lugar e a de baixo aparece pela metade; na horizontal, o card em foco fica parado na esquerda.
 */
@Composable
internal fun rememberPivot(lead: androidx.compose.ui.unit.Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { lead.toPx() }
    return remember(px) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                // Item maior que a área: comportamento padrão (mostra o começo dele).
                if (size > containerSize - px) offset else offset - px
        }
    }
}

/** Fundo da tela: a capa do jogo ampliada, desfocada e escurecida, com um toque da cor do console. */
@Composable
internal fun Backdrop(game: Game?, system: GameSystem?) {
    val background = MaterialTheme.colorScheme.background
    val prefs = LocalRetroUiPrefs.current
    val drift = prefs.animations == AnimationLevel.COMPLETAS && prefs.heroAnimated
    Box(Modifier.fillMaxSize().background(background).testTag("home_backdrop")) {
        androidx.compose.animation.Crossfade(
            targetState = game?.let { g -> system?.let { s -> Triple(g.id, s, CoverUrls.url(s, g)) } },
            animationSpec = tween(if (prefs.animations == AnimationLevel.DESLIGADAS) 0 else 450),
            label = "backdrop",
        ) { art ->
            if (art == null) return@Crossfade
            val (_, sys, url) = art
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(sys.accentColor).copy(alpha = 0.55f), background))))
                if (url != null) {
                    // Aproximação lentíssima (só no desenho: não recompõe a tela).
                    val scale = if (drift) {
                        rememberInfiniteTransition(label = "drift").animateFloat(1.04f, 1.10f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "s")
                    } else null
                    // Imagem pequena ampliada já sai desfocada: "de graça" e leve até em TV Box
                    // fraca (sem efeito de desfoque calculado a cada quadro).
                    AsyncImage(
                        model = coil3.request.ImageRequest.Builder(coil3.compose.LocalPlatformContext.current).data(url).size(64).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val s = scale?.value ?: 1.06f
                                scaleX = s
                                scaleY = s
                                alpha = 0.55f
                            },
                    )
                }
            }
        }
        // Escurece: forte à esquerda (texto) e embaixo (fileiras).
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to background.copy(alpha = 0.92f), 0.45f to background.copy(alpha = 0.6f), 1f to background.copy(alpha = 0.15f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to background.copy(alpha = 0.35f), 0.62f to background.copy(alpha = 0.85f), 1f to background)))
    }
}

/**
 * Destaque do topo: capa nítida + nome, console · ano · gênero · empresa, "Jogado há…", resumo.
 * Grande (com Jogar/Favoritos) quando o foco está nele; compacto quando o foco desce às fileiras.
 */
@Composable
private fun Spotlight(
    game: Game?,
    system: GameSystem?,
    hero: Game?,
    expanded: Boolean,
    memory: FocusMemory,
    playRequester: FocusRequester,
    onPlay: (Game) -> Unit,
    onToggleFavorite: (Game) -> Unit,
    loadSummary: suspend (Game) -> com.retroplay.domain.library.GameSummary?,
    onHeroFocused: () -> Unit,
) {
    val animations = LocalRetroUiPrefs.current.animations
    val spec = tween<androidx.compose.ui.unit.Dp>(if (animations == AnimationLevel.DESLIGADAS) 0 else 260)
    val coverH by androidx.compose.animation.core.animateDpAsState(if (expanded) 210.dp else 132.dp, spec, label = "coverH")
    // Altura fixa (não depende do tamanho do texto): as fileiras nunca pulam de lugar.
    val height by androidx.compose.animation.core.animateDpAsState(if (expanded) SpotlightTall else SpotlightShort, spec, label = "spotH")
    Row(
        Modifier.fillMaxWidth().height(height).clipToBounds().padding(start = RowStart, end = 48.dp, top = if (expanded) 28.dp else 20.dp, bottom = 8.dp)
            .testTag(if (expanded) "hero" else "focus_info"),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (game != null && system != null) {
            androidx.compose.animation.AnimatedContent(game to system, label = "cover", contentKey = { it.first.id }, transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(220)) }) { (g, sys) ->
                // Capa em pé: altura cheia; deitada (ex.: SNES): limitada pela largura.
                val w = if (sys.coverAspect > 1f) coverH else coverH * sys.coverAspect
                Box(
                    Modifier.height(w / sys.coverAspect).width(w)
                        .graphicsLayer { shadowElevation = 18f; shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp); clip = true },
                ) {
                    com.retroplay.ui.components.GameCover(sys, g, g.title, Modifier.fillMaxSize())
                }
            }
        }
        Column(Modifier.weight(1f).widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (game != null && system != null) {
                androidx.compose.animation.AnimatedContent(game to system, label = "info", contentKey = { it.first.id }, contentAlignment = Alignment.TopStart, transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(220)) }) { (g, sys) ->
                    SpotlightInfo(g, sys, expanded, isHero = expanded && hero?.id == g.id, loadSummary)
                }
            }
            androidx.compose.animation.AnimatedVisibility(visible = expanded && hero != null) {
                hero ?: return@AnimatedVisibility
                Row(
                    Modifier.padding(top = 8.dp).onFocusChanged { if (it.hasFocus) onHeroFocused() },
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Button(
                        onClick = { onPlay(hero) },
                        modifier = Modifier.focusRequester(playRequester).rememberFocus(memory, "hero_play").testTag("hero_play"),
                    ) {
                        Icon(painterResource(UiR.drawable.ic_play), null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.play))
                    }
                    // UI otimista: muda na hora, o banco confirma depois.
                    var favorite by remember(hero.id, hero.isFavorite) { mutableStateOf(hero.isFavorite) }
                    OutlinedButton(
                        onClick = { favorite = !favorite; onToggleFavorite(hero) },
                        modifier = Modifier.rememberFocus(memory, "hero_fav").testTag("hero_favorite"),
                    ) {
                        Text(stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite))
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightInfo(game: Game, system: GameSystem, expanded: Boolean, isHero: Boolean, loadSummary: suspend (Game) -> com.retroplay.domain.library.GameSummary?) {
    // O resumo só é buscado depois de o foco parar no jogo (rolar não dispara buscas).
    val summary by androidx.compose.runtime.produceState<com.retroplay.domain.library.GameSummary?>(null, game.id) {
        value = null
        kotlinx.coroutines.delay(450)
        value = loadSummary(game)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isHero) {
            Text(
                stringResource(if (game.lastPlayedAt != null) R.string.hero_continue else R.string.hero_featured),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            game.title,
            style = if (expanded) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            maxLines = if (expanded) 2 else 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.testTag(if (isHero) "hero_title" else "focus_title"),
        )
        Text(
            listOfNotNull(system.displayName, game.year, game.genre?.let { genreName(it) }, game.developer).joinToString(" · "),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        game.lastPlayedAt?.let { at ->
            val ago = android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
            val minutes = game.playTimeMs / 60_000
            val total = if (minutes < 60) stringResource(R.string.duration_minutes, minutes) else stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
            Text(
                stringResource(R.string.spot_played, ago) + " · " + total,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.testTag("spot_played"),
            )
        }
        summary?.let {
            Text(
                it.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 3 else 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.testTag("focus_summary"),
            )
        }
    }
}

@Composable
private fun GameRow(
    row: HomeRow,
    catalog: SystemCatalog,
    memory: FocusMemory,
    onOpenGame: (Game) -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
    continueThumbs: Map<Long, String> = emptyMap(),
    rowStates: MutableMap<String, androidx.compose.foundation.lazy.LazyListState>,
    onFocusGame: (Game, Int) -> Unit = { _, _ -> },
) {
    val rowSystem = (row.type as? RowType.BySystem)?.let { catalog.byId(it.system) }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.DisposableEffect(row.type.key, rowState) {
        rowStates[row.type.key] = rowState
        onDispose { if (rowStates[row.type.key] === rowState) rowStates.remove(row.type.key) }
    }
    Column(Modifier.testTag("row_${row.type.key}")) {
        Text(
            rowTitle(row.type, rowSystem),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = RowStart, top = 6.dp),
        )
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberPivot(RowStart),
        ) {
            LazyRow(
                state = rowState,
                // Volta ao último card da fileira ao subir/descer entre fileiras.
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(start = RowStart, end = 160.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(row.games, key = { _, g -> g.id }, contentType = { _, _ -> "game" }) { index, game ->
                    val system = game.systemId?.let { catalog.byId(it) } ?: return@itemsIndexed
                    val key = "${row.type.key}/${game.id}"
                    val focusMod = Modifier.onFocusChanged { if (it.isFocused) onFocusGame(game, index) }
                    if (row.type == RowType.ContinuePlaying) {
                        ContinueCard(system, game, continueThumbs[game.id], { onOpenGame(game) }, focusMod.rememberFocus(memory, key), "card_$key")
                        return@itemsIndexed
                    }
                    GameCard(
                        system = system,
                        game = game,
                        title = game.title,
                        onClick = { onOpenGame(game) },
                        cardModifier = focusMod.rememberFocus(memory, key),
                        width = HomeCardWidth,
                        // O nome do jogo em foco aparece no destaque do topo.
                        focusLabel = false,
                        testTag = "card_$key",
                    )
                }
                if (rowSystem != null) {
                    item(key = "all") {
                        Box(Modifier.height(HomeCardWidth * 1.2f), contentAlignment = Alignment.Center) {
                            OutlinedButton(
                                onClick = { onOpenConsole(rowSystem) },
                                modifier = Modifier.rememberFocus(memory, "${row.type.key}/all").testTag("see_all_${rowSystem.id.value}"),
                            ) { Text(stringResource(R.string.see_all)) }
                        }
                    }
                }
            }
        }
    }
}

/** Largura de referência dos cards da Início (altura = 1,2 × isso). */
private val HomeCardWidth = 124.dp

@Composable
internal fun rowTitle(type: RowType, system: GameSystem?): String = when (type) {
    RowType.ContinuePlaying -> stringResource(R.string.row_continue)
    RowType.Favorites -> stringResource(R.string.row_favorites)
    RowType.RecentlyAdded -> stringResource(R.string.row_recent)
    RowType.MostPlayed -> stringResource(R.string.row_most_played)
    RowType.Popular -> stringResource(R.string.row_popular)
    is RowType.BySystem -> system?.displayName.orEmpty()
    is RowType.ByGenre -> genreName(type.genre)
}

/** Gêneros vêm em inglês do libretro-database; traduz os mais comuns. */
@Composable
fun genreName(genre: String): String {
    val res = when (genre.lowercase()) {
        "action" -> R.string.genre_action
        "platform" -> R.string.genre_platform
        "sports" -> R.string.genre_sports
        "racing", "racing / driving" -> R.string.genre_racing
        "puzzle" -> R.string.genre_puzzle
        "role-playing (rpg)", "rpg" -> R.string.genre_rpg
        "shooter", "shoot'em up" -> R.string.genre_shooter
        "fighting", "beat'em up" -> R.string.genre_fighting
        "adventure" -> R.string.genre_adventure
        "strategy" -> R.string.genre_strategy
        "simulation" -> R.string.genre_simulation
        else -> null
    }
    return res?.let { stringResource(it) } ?: genre
}

/** Biblioteca vazia: passo a passo para importar jogos + QR code para enviar pelo celular. */
@Composable
private fun EmptyHome(
    systems: List<GameSystem>,
    phoneState: PhoneTransferState,
    incoming: List<IncomingFile>,
    onOpenTransfer: () -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
) {
    val focus = remember { FocusRequester() }
    val memory = rememberFocusMemory()
    RestoreOrInitialFocus(memory, focus)
    // Lista rolável: a TV tem só ~540 dp de altura; o foco rola até a fileira de consoles.
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("screen_home"),
        contentPadding = PaddingValues(top = 40.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "intro") {
            Row(Modifier.padding(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Logo da marca (tools/brand/logo.png).
                    androidx.compose.foundation.Image(
                        painter = painterResource(R.drawable.logo_onzetec),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier.height(72.dp).testTag("home_logo"),
                    )
                    Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.displaySmall)
                    listOf(R.string.home_step_1, R.string.home_step_2, R.string.home_step_3).forEachIndexed { i, step ->
                        Text(
                            "${i + 1}. " + stringResource(step),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(stringResource(R.string.legal_notice_short), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = onOpenTransfer,
                        modifier = Modifier.focusRequester(focus).rememberFocus(memory, "transfer").testTag("home_transfer"),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(painterResource(UiR.drawable.ic_nav_transfer), contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.nav_transfer))
                        }
                    }
                }
                Column(Modifier.width(420.dp).testTag("home_phone"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.home_phone_title), style = MaterialTheme.typography.titleLarge)
                    PhoneTransferPanel(phoneState, incoming, compact = true)
                }
            }
        }
        item(key = "systems") {
            Column {
                Text(stringResource(R.string.home_supported_systems), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, top = 12.dp))
                LazyRow(
                    modifier = Modifier.focusRestorer().testTag("home_systems_row"),
                    contentPadding = PaddingValues(horizontal = 48.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    items(systems, key = { it.id.value }) { system ->
                        SystemCard(system = system, onClick = { onOpenConsole(system) }, modifier = Modifier.rememberFocus(memory, "sys_${system.id.value}"))
                    }
                }
            }
        }
    }
}

/** Card de "Continuar jogando": miniatura do último save (ou a capa), na altura dos outros cards, com o tempo jogado. */
@Composable
private fun ContinueCard(system: GameSystem, game: Game, thumbnail: String?, onClick: () -> Unit, cardModifier: Modifier, tag: String) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val h = HomeCardWidth * LocalRetroUiPrefs.current.cardScale * 1.2f
    com.retroplay.ui.tv.Card(
        onClick = onClick,
        modifier = cardModifier.height(h).aspectRatio(4f / 3f).testTag(tag),
        shape = androidx.tv.material3.CardDefaults.shape(shape),
        scale = androidx.tv.material3.CardDefaults.scale(focusedScale = 1.08f),
        border = androidx.tv.material3.CardDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape = shape),
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (thumbnail != null) {
                AsyncImage(model = java.io.File(thumbnail), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                com.retroplay.ui.components.GameCover(system, game, game.title, Modifier.fillMaxSize())
            }
            val minutes = game.playTimeMs / 60_000
            Text(
                if (minutes < 60) stringResource(R.string.duration_minutes, minutes) else stringResource(R.string.duration_hours, minutes / 60, minutes % 60),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 6.dp),
            )
        }
    }
}
