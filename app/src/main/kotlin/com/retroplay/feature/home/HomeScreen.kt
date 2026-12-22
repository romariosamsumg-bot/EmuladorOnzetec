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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.togetherWith
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.wrapContentWidth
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
import com.retroplay.ui.components.shelfPlank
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
import com.retroplay.ui.components.requestFocusSoon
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
    CrashRecoveryEffect(viewModel)
    val crash by viewModel.crash.collectAsStateWithLifecycle()
    com.retroplay.feature.update.WhatsNewEffect(enabled = crash == null)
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

    // Onde está o foco. Mover o foco entre os cards só escreve aqui: a tela não se recompõe a
    // cada passo; só o destaque e o fundo mudam, quando o foco para.
    // Voltando de um jogo, já começa no card em que o foco vai cair (o destaque não passa por outro jogo).
    val focus = remember { HomeFocus().apply { startAt(memory.lastFocused, state.rows) } }
    val inRows = focus.inRows
    val expanded = !inRows

    // O destaque troca só depois de o foco parar (~280 ms): segurar o direcional não pisca nada.
    val heroNow by androidx.compose.runtime.rememberUpdatedState(state.hero)
    val shown = remember { mutableStateOf(focus.game ?: state.hero) }
    androidx.compose.runtime.LaunchedEffect(focus, animations) {
        androidx.compose.runtime.snapshotFlow { ((if (focus.inRows) focus.game else heroNow) ?: heroNow) to !focus.inRows }
            .collectLatest { (target, exp) ->
                val current = shown.value
                // Mesmo jogo com dados novos (ex.: favoritou): atualiza sem esperar.
                if (current != null && current.id != target?.id && !exp && animations != AnimationLevel.DESLIGADAS) kotlinx.coroutines.delay(280)
                shown.value = target
            }
    }
    // Fundo "vivo" (aproximação lenta) só com a tela parada: navegando, nada anima por trás.
    // Lido só dentro do fundo: ligar/desligar não recompõe a tela (nem as fileiras).
    val idle = remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(focus) {
        androidx.compose.runtime.snapshotFlow { focus.moves }.collectLatest {
            idle.value = false
            kotlinx.coroutines.delay(IdleAfterMs)
            idle.value = true
        }
    }

    fun goTop() {
        focus.inRows = false
        scope.launch {
            listState.scrollToItem(0)
            heroPlay.requestFocusSoon()
        }
    }

    // Voltar em degraus: 1º volta ao início da fileira; 2º sobe para o destaque.
    androidx.activity.compose.BackHandler(enabled = inRows) {
        val row = state.rows.getOrNull(focus.row)
        if (row != null && focus.index > 0) {
            val first = row.games.first()
            scope.launch {
                rowStates[row.type.key]?.scrollToItem(0)
                memory.requester("${row.type.key}/${first.id}").requestFocusSoon()
            }
        } else {
            goTop()
        }
    }

    Box(Modifier.fillMaxSize().testTag("screen_home")) {
        ShownBackdrop(shown, catalog, idle)
        Column(Modifier.fillMaxSize()) {
            update?.let { u ->
                androidx.compose.animation.AnimatedVisibility(visible = expanded) {
                    com.retroplay.feature.update.TvUpdateBanner(u, Modifier.padding(start = 48.dp, end = 48.dp, top = 12.dp))
                }
            }
            ShownSpotlight(
                shown = shown,
                catalog = catalog,
                hero = state.hero,
                canResume = state.resume != null,
                expanded = expanded,
                memory = memory,
                playRequester = heroPlay,
                onPlay = onPlay,
                onToggleFavorite = onToggleFavorite,
                loadSummary = loadSummary,
                onHeroFocused = { focus.inRows = false },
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
                                e.key == androidx.compose.ui.input.key.Key.DirectionUp && focus.inRows && focus.row == 0
                            ) { goTop(); true } else false
                        },
                    contentPadding = PaddingValues(top = 4.dp, bottom = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(state.rows, key = { _, r -> r.type.key }, contentType = { _, r -> if (r.type == RowType.ContinuePlaying) "continue" else "games" }) { rowIndex, row ->
                        // As miniaturas só interessam à fileira "Continuar jogando": as outras não se recompõem
                        // quando elas mudam.
                        GameRow(row, catalog, memory, onOpenGame, onOpenConsole, if (row.type == RowType.ContinuePlaying) state.continueThumbs else emptyMap(), rowStates) { game, index ->
                            focus.moved(game, rowIndex, index)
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
/** Tempo parado na Início até o fundo voltar a se mover devagar. */
private const val IdleAfterMs = 4_000L

/**
 * Foco da Início. Só [inRows] (destaque × fileiras) e [game] são observados, e apenas pelo
 * efeito que troca o destaque; [row] e [index] são lidos nos tratadores de tecla.
 */
@androidx.compose.runtime.Stable
internal class HomeFocus {
    var inRows by mutableStateOf(false)
    var game by mutableStateOf<Game?>(null)
    /** Conta os passos do foco (para saber quando a tela está parada). */
    var moves by androidx.compose.runtime.mutableIntStateOf(0)
    var row = -1
    var index = 0

    fun moved(game: Game, row: Int, index: Int) {
        this.game = game
        this.row = row
        this.index = index
        inRows = true
        moves++
    }

    /** [key] é a do card na memória de foco: "fileira/jogo". Sem ele na tela, começa no destaque. */
    fun startAt(key: String?, rows: List<HomeRow>) {
        val r = rows.indexOfFirst { key != null && key.startsWith(it.type.key + "/") }
        val games = rows.getOrNull(r)?.games ?: return
        val i = games.indexOfFirst { "${rows[r].type.key}/${it.id}" == key }
        if (i >= 0) moved(games[i], r, i)
    }
}

/** Fundo do jogo em destaque; lê o estado aqui dentro (quem muda é só esta parte). */
@Composable
private fun ShownBackdrop(shown: androidx.compose.runtime.State<Game?>, catalog: SystemCatalog, idle: androidx.compose.runtime.State<Boolean>) {
    val game = shown.value
    Backdrop(game, game?.systemId?.let { catalog.byId(it) }, idle.value, keyArt = true)
}

@Composable
private fun ShownSpotlight(
    shown: androidx.compose.runtime.State<Game?>,
    catalog: SystemCatalog,
    hero: Game?,
    canResume: Boolean,
    expanded: Boolean,
    memory: FocusMemory,
    playRequester: FocusRequester,
    onPlay: (Game) -> Unit,
    onToggleFavorite: (Game) -> Unit,
    loadSummary: suspend (Game) -> com.retroplay.domain.library.GameSummary?,
    onHeroFocused: () -> Unit,
) {
    val game = shown.value
    Spotlight(game, game?.systemId?.let { catalog.byId(it) }, hero, canResume, expanded, memory, playRequester, onPlay, onToggleFavorite, loadSummary, onHeroFocused)
}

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
                shelfDistance(offset, size, containerSize, px)
        }
    }
}

private const val DriftMin = 1.04f
private const val DriftMax = 1.10f
private const val DriftMid = 1.06f
private const val DriftMs = 14_000

/** Fundo da tela: a capa do jogo ampliada, desfocada e escurecida, com um toque da cor do console. */
@Composable
internal fun Backdrop(game: Game?, system: GameSystem?, idleOrNull: Boolean? = null, keyArt: Boolean = false) {
    // Sem informação de quem chama (ex.: Biblioteca): parado = o jogo do fundo não mudou há 4 s.
    var stillSince by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(game?.id) {
        stillSince = false
        kotlinx.coroutines.delay(IdleAfterMs)
        stillSince = true
    }
    val idle = idleOrNull ?: stillSince
    val background = MaterialTheme.colorScheme.background
    val prefs = LocalRetroUiPrefs.current
    val drift = prefs.animations == AnimationLevel.COMPLETAS && prefs.heroAnimated
    // Aproximação lentíssima, só com a tela parada: enquanto o jogador navega a arte fica imóvel
    // (sem redesenhar a tela toda a cada quadro) e continua de onde parou depois.
    val zoom = remember { androidx.compose.animation.core.Animatable(DriftMid) }
    androidx.compose.runtime.LaunchedEffect(drift && idle) {
        if (!(drift && idle)) return@LaunchedEffect
        val loop: suspend () -> Unit = {
            while (true) {
                for (to in floatArrayOf(DriftMax, DriftMin)) {
                    val ms = (kotlin.math.abs(to - zoom.value) / (DriftMax - DriftMin) * DriftMs).toInt().coerceAtLeast(1)
                    zoom.animateTo(to, tween(ms, easing = LinearEasing))
                }
            }
        }
        // Animação sem fim: avisa a política do sistema (testes e "remover animações" a param).
        val policy = coroutineContext[androidx.compose.ui.platform.InfiniteAnimationPolicy]
        if (policy != null) policy.onInfiniteOperation { loop() } else loop()
    }
    // clipToBounds: a arte ampliada (aproximação lenta) não pode vazar para baixo do menu lateral.
    // Camada própria (Offscreen): o fundo tem ~5 camadas de tela cheia (cor, arte, degradês); numa
    // TV Box a GPU teria de pintar todas a cada quadro em que as fileiras rolam. Assim elas são
    // pintadas uma vez numa imagem guardada e, enquanto o fundo não muda, cada quadro só a copia.
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .background(background).testTag("home_backdrop"),
    ) {
        androidx.compose.animation.Crossfade(
            targetState = game?.let { g -> system?.let { s -> BackdropArt(g, s, com.retroplay.ui.components.CoverLibrary.first(s,g)) } },
            animationSpec = tween(if (prefs.animations == AnimationLevel.DESLIGADAS) 0 else 450),
            label = "backdrop",
        ) { art ->
            if (art == null) return@Crossfade
            val sys = art.system
            val url = art.url
            Box(Modifier.fillMaxSize()) {
                // Cor ambiente: o tom da capa (calculado uma vez e guardado); sem ele, a cor do console.
                // Lida só no desenho: a troca de cor não recompõe nada.
                val tint = ambientTint(url, Color(sys.accentColor), prefs.animations)
                Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.linearGradient(listOf(tint.value.copy(alpha = 0.55f), background))) })
                if (url != null) {
                    // Imagem pequena ampliada já sai desfocada: "de graça" e leve até em TV Box
                    // fraca (sem efeito de desfoque calculado a cada quadro).
                    AsyncImage(
                        model = coil3.request.ImageRequest.Builder(coil3.compose.LocalPlatformContext.current).data(url).size(64).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // Lido só no desenho: a aproximação não recompõe nada.
                                val s = zoom.value
                                scaleX = s
                                scaleY = s
                                alpha = 0.55f
                            },
                    )
                }
                if (keyArt) KeyArt(art.game, sys, zoom)
            }
        }
        // Escurece: forte à esquerda (texto) e embaixo (fileiras).
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to background.copy(alpha = 0.92f), 0.45f to background.copy(alpha = 0.6f), 1f to background.copy(alpha = 0.15f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to background.copy(alpha = 0.35f), 0.62f to background.copy(alpha = 0.85f), 1f to background)))
    }
}

/**
 * Arte nítida do jogo no canto superior direito (como a Netflix): a tela de título do
 * libretro-thumbnails e, se não houver, uma captura do jogo. Pixels nítidos (sem suavizar) e
 * bordas esquerda/de baixo dissolvidas no fundo. Sem nenhuma das duas, fica só o fundo desfocado.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.KeyArt(game: Game, system: GameSystem, zoom: androidx.compose.animation.core.Animatable<Float, *>) {
    var type by remember(game.id) { mutableStateOf<CoverType?>(CoverType.TITLE) }
    val url = type?.let { CoverUrls.url(system, game, it) } ?: return
    AsyncImage(
        model = coil3.request.ImageRequest.Builder(coil3.compose.LocalPlatformContext.current)
            .data(url)
            .size(coil3.size.Size.ORIGINAL)
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
        onError = { type = if (type == CoverType.TITLE) CoverType.SNAP else null },
        modifier = Modifier
            .align(Alignment.TopEnd)
            .fillMaxWidth(KeyArtWidth)
            .fillMaxHeight(KeyArtHeight)
            .testTag("home_key_art")
            // Camada própria: a máscara é desenhada uma vez e a aproximação do fundo não a refaz.
            .graphicsLayer {
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                alpha = 0.85f
                // Aproximação lenta (como nos apps de streaming), junto com o fundo e só com a tela
                // parada. Lida só no desenho: a imagem pronta da camada é ampliada, sem refazer nada.
                val k = 1f + (zoom.value - DriftMin) * KeyArtDrift
                scaleX = k
                scaleY = k
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.7f, 0.35f)
            }
            .drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(0.05f to Color.Transparent, 0.6f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                drawRect(Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            },
    )
}

/** Cor ambiente da capa [url], com transição suave; [fallback] enquanto não há (ou se a capa é cinza). */
@Composable
private fun ambientTint(url: String?, fallback: Color, animations: AnimationLevel): androidx.compose.runtime.State<Color> {
    val context = androidx.compose.ui.platform.LocalContext.current
    var color by remember(url) { mutableStateOf(url?.let { AmbientColors.cached(it) }) }
    if (url != null && color == null) {
        androidx.compose.runtime.LaunchedEffect(url) { color = AmbientColors.load(context, url) }
    }
    val target = color?.takeIf { it != 0 }?.let { Color(it) } ?: fallback
    return androidx.compose.animation.animateColorAsState(target, tween(if (animations == AnimationLevel.DESLIGADAS) 0 else 350), label = "ambient")
}

/** Arte do fundo: igual (sem esmaecer de novo) enquanto for o mesmo jogo e a mesma capa. */
private class BackdropArt(val game: Game, val system: GameSystem, val url: String?) {
    override fun equals(other: Any?) = other is BackdropArt && other.game.id == game.id && other.system.id == system.id && other.url == url
    override fun hashCode() = (game.id.hashCode() * 31 + system.id.hashCode()) * 31 + url.hashCode()
}

private const val KeyArtWidth = 0.6f
/** Quanto a arte nítida acompanha a aproximação do fundo (até ~4%). */
private const val KeyArtDrift = 0.6f
private const val KeyArtHeight = 0.75f

/**
 * Destaque do topo: capa nítida + nome, console · ano · gênero · empresa, "Jogado há…", resumo.
 * Grande (com Jogar/Favoritos) quando o foco está nele; compacto quando o foco desce às fileiras.
 */
@Composable
private fun Spotlight(
    game: Game?,
    system: GameSystem?,
    hero: Game?,
    canResume: Boolean,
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
    // Os tamanhos animados são lidos só na medição: durante a transição (foco descendo para as
    // fileiras ou voltando) o destaque não se recompõe a cada quadro.
    val coverH = androidx.compose.animation.core.animateDpAsState(if (expanded) 210.dp else 132.dp, spec, label = "coverH")
    // Altura fixa (não depende do tamanho do texto): as fileiras nunca pulam de lugar.
    val height = androidx.compose.animation.core.animateDpAsState(if (expanded) SpotlightTall else SpotlightShort, spec, label = "spotH")
    Row(
        Modifier.fillMaxWidth().animatedHeight(height).clipToBounds().padding(start = RowStart, end = 48.dp, top = if (expanded) 28.dp else 20.dp, bottom = 8.dp)
            .testTag(if (expanded) "hero" else "focus_info"),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (game != null && system != null) {
            androidx.compose.animation.AnimatedContent(game to system, label = "cover", contentKey = { it.first.id }, transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(220)) }) { (g, sys) ->
                Box(
                    Modifier.coverSize(coverH, sys.coverAspect)
                        .graphicsLayer { shadowElevation = 18f; shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp); clip = true },
                ) {
                    com.retroplay.ui.components.GameCover(sys, g, g.title, Modifier.fillMaxSize())
                }
            }
        }
        Column(Modifier.weight(1f).widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (game != null && system != null) {
                androidx.compose.animation.AnimatedContent(game to system, label = "info", contentKey = { it.first.id }, contentAlignment = Alignment.TopStart, transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(220)) }) { (g, sys) ->
                    SpotlightInfo(g, sys, expanded, isHero = expanded && hero?.id == g.id, loadSummary, canResume)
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
                        Text(stringResource(if (canResume) R.string.resume_play else R.string.play))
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

/** Como `height(h)`, mas lendo a altura animada só na medição (sem recompor). */
private fun Modifier.animatedHeight(h: androidx.compose.runtime.State<androidx.compose.ui.unit.Dp>): Modifier =
    layout { measurable, constraints ->
        val px = h.value.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
        layout(placeable.width, px) { placeable.place(0, 0) }
    }

/**
 * Tamanho da capa do destaque a partir da altura animada, lida só na medição. Capa em pé: altura
 * cheia; deitada (ex.: SNES): limitada pela largura.
 */
private fun Modifier.coverSize(coverH: androidx.compose.runtime.State<androidx.compose.ui.unit.Dp>, aspect: Float): Modifier =
    layout { measurable, constraints ->
        val full = coverH.value
        val w = if (aspect > 1f) full else full * aspect
        val wPx = w.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
        val hPx = (w / aspect).roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(wPx, hPx))
        layout(wPx, hPx) { placeable.place(0, 0) }
    }

@Composable
private fun SpotlightInfo(game: Game, system: GameSystem, expanded: Boolean, isHero: Boolean, loadSummary: suspend (Game) -> com.retroplay.domain.library.GameSummary?, canResume: Boolean = false) {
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
                modifier = Modifier.testTag(if (canResume) "hero_resume" else "hero_label"),
            )
        }
        Text(
            game.title,
            style = if (expanded) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            maxLines = if (expanded) 2 else 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.testTag(if (isHero) "hero_title" else "focus_title"),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                listOfNotNull(system.displayName, game.year, game.genre?.let { genreName(it) }, game.developer).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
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
    // "Top 10" (como na Netflix): os mais jogados, com o número da posição ao lado da capa.
    val top10 = row.type == RowType.MostPlayed
    val games = if (top10) row.games.take(10) else row.games
    Column(Modifier.testTag("row_${row.type.key}")) {
        Text(
            if (top10) stringResource(R.string.row_top10) else rowTitle(row.type, rowSystem),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = RowStart, top = 6.dp),
        )
        androidx.compose.runtime.CompositionLocalProvider(
            // No Top 10 o card em foco para depois do número, para o número continuar à vista.
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberPivot(if (top10) RowStart + RankWidth else RowStart),
        ) {
            LazyRow(
                state = rowState,
                // Volta ao último card da fileira ao subir/descer entre fileiras.
                // "Minha estante": as caixas ficam de pé numa prateleira de madeira.
                modifier = Modifier.focusRestorer().then(if (row.type == RowType.Shelf) Modifier.fillMaxWidth().shelfPlank(12.dp) else Modifier),
                contentPadding = PaddingValues(start = RowStart, end = 160.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(games, key = { _, g -> g.id }, contentType = { _, _ -> if (top10) "ranked" else "game" }) { index, game ->
                    val system = game.systemId?.let { catalog.byId(it) } ?: return@itemsIndexed
                    val key = "${row.type.key}/${game.id}"
                    val focusMod = Modifier.onFocusChanged { if (it.isFocused) onFocusGame(game, index) }
                    if (row.type == RowType.ContinuePlaying) {
                        ContinueCard(system, game, continueThumbs[game.id], { onOpenGame(game) }, focusMod.rememberFocus(memory, key), "card_$key")
                        return@itemsIndexed
                    }
                    val card = @Composable {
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
                    if (top10) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            RankNumber(index + 1)
                            card()
                        }
                    } else {
                        card()
                    }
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

/** Espaço do número do Top 10, à esquerda da capa. */
private val RankWidth = 80.dp

/**
 * Número do Top 10: grande, só o contorno (como na Netflix). Desenhado uma vez numa camada
 * própria: rolar a fileira só move a imagem pronta (contorno de letra grande é caro de redesenhar).
 */
@Composable
private fun RankNumber(n: Int) {
    Box(Modifier.width(RankWidth), contentAlignment = Alignment.BottomEnd) {
        Text(
            n.toString(),
            style = androidx.compose.ui.text.TextStyle(
                fontSize = 84.sp,
                lineHeight = 84.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                letterSpacing = (-8).sp,
                drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, join = androidx.compose.ui.graphics.StrokeJoin.Round),
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                // "10" é mais largo que o espaço: cresce para a esquerda, sem empurrar a capa.
                .wrapContentWidth(Alignment.End, unbounded = true)
                .padding(end = 4.dp)
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .testTag("rank_$n"),
        )
    }
}

/** Largura de referência dos cards da Início (altura = 1,2 × isso). */
private val HomeCardWidth = 124.dp

@Composable
internal fun rowTitle(type: RowType, system: GameSystem?): String = when (type) {
    RowType.ContinuePlaying -> stringResource(R.string.row_continue)
    RowType.Favorites -> stringResource(R.string.row_favorites)
    RowType.Shelf -> stringResource(R.string.row_shelf)
    RowType.RecentlyAdded -> stringResource(R.string.row_recent)
    RowType.MostPlayed -> stringResource(R.string.row_most_played)
    RowType.Popular -> stringResource(R.string.row_popular)
    is RowType.BySystem -> system?.displayName.orEmpty()
    is RowType.ByGenre -> genreName(type.genre)
    is RowType.Editorial -> when (type.kind) {
        com.retroplay.domain.library.EditorialKind.BECAUSE -> stringResource(R.string.row_ed_because, type.arg)
        com.retroplay.domain.library.EditorialKind.TOGETHER -> stringResource(R.string.row_ed_together)
        com.retroplay.domain.library.EditorialKind.NOT_FINISHED -> stringResource(R.string.row_ed_not_finished)
        com.retroplay.domain.library.EditorialKind.QUICK -> stringResource(R.string.row_ed_quick)
        // 1990 → "anos 90"; 2000 → "anos 2000".
        com.retroplay.domain.library.EditorialKind.DECADE -> stringResource(R.string.row_ed_decade, type.arg.toIntOrNull()?.let { if (it < 2000) (it % 100).toString() else it.toString() } ?: type.arg)
        com.retroplay.domain.library.EditorialKind.UNPLAYED -> stringResource(R.string.row_ed_unplayed)
    }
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

/** "há 5 min", "ontem", "há 3 semanas", "há 2 meses": curto, para caber no card. */
@Composable
private fun playedAgo(at: Long): String {
    val now = System.currentTimeMillis()
    val days = ((now - at) / android.text.format.DateUtils.DAY_IN_MILLIS).toInt()
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    return when {
        days < 7 -> android.text.format.DateUtils.getRelativeTimeSpanString(
            at, now, android.text.format.DateUtils.MINUTE_IN_MILLIS, android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
        days < 30 -> (days / 7).let { res.getQuantityString(R.plurals.ago_weeks, it, it) }
        days < 365 -> (days / 30).let { res.getQuantityString(R.plurals.ago_months, it, it) }
        else -> (days / 365).let { res.getQuantityString(R.plurals.ago_years, it, it) }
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
            val total = if (minutes < 60) stringResource(R.string.duration_minutes, minutes) else stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
            // "há 2 dias · 1 h 20 min" (como o "continuar assistindo" dos apps de streaming).
            val ago = game.lastPlayedAt?.let { playedAgo(it) }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .padding(start = 10.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (ago != null) stringResource(R.string.continue_ago, ago, total) else total,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("${tag}_ago"),
                )
                Icon(painterResource(UiR.drawable.ic_play), null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}
