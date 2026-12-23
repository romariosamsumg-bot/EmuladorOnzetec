package com.retroplay.feature.details

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.graphicsLayer
import com.retroplay.ui.components.flyFrom
import com.retroplay.ui.components.keepWhole
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import com.retroplay.ui.tv.Surface
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.retroplay.feature.settings.PinDialog
import com.retroplay.feature.settings.TextInputDialog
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
import com.retroplay.domain.core.CoreInstallState
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.CoverUrls
import com.retroplay.domain.library.DeleteResult
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.library.RomsetStatus
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.system.GameSystem
import com.retroplay.feature.console.coreErrorMessage
import com.retroplay.feature.home.genreName
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.ui.components.GameCover
import com.retroplay.ui.components.rememberInitialFocus
import com.retroplay.core.ui.R as UiR

@Composable
fun GameDetailsEntry(
    onBack: () -> Unit,
    onOpenSettings: (Long) -> Unit = {},
    /** Jogar com amigos com este jogo (TV); null = sem o botão. */
    onFriends: ((Long) -> Unit)? = null,
    /** "Ler na Revista" do "Você sabia?". */
    onOpenArticle: ((String) -> Unit)? = null,
    /** Outro jogo ("Mais como este"); null = sem a fileira. */
    onOpenGame: ((Game) -> Unit)? = null,
    viewModel: GameDetailsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deletePin by viewModel.deletePin.collectAsStateWithLifecycle()
    val download by viewModel.launcher.coreDownload.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val compat by viewModel.compat.collectAsStateWithLifecycle()
    val didYouKnow by viewModel.didYouKnow.collectAsStateWithLifecycle()
    val fetching by viewModel.fetching.collectAsStateWithLifecycle()
    val similar by viewModel.similar.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    LaunchedEffect(viewModel) {
        viewModel.coreSwitched.collect { name -> Toast.makeText(context, context.getString(R.string.compat_switched, name), Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(viewModel) {
        viewModel.deleteResults.collect { result ->
            val msg = when (result) {
                DeleteResult.DELETED -> R.string.delete_done
                DeleteResult.NO_PERMISSION -> R.string.delete_no_permission
                DeleteResult.NOT_FOUND -> R.string.delete_not_found
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            if (result != DeleteResult.NO_PERMISSION) onBack()
        }
    }
    var copying by remember { mutableStateOf(false) }
    var matching by remember { mutableStateOf(false) }
    when (val s = state) {
        DetailsState.Loading -> Box(Modifier.fillMaxSize())
        DetailsState.Missing -> LaunchedEffect(Unit) { onBack() }
        is DetailsState.Ready -> {
        val canCopy = rememberCanCopySave(s.game, viewModel)
        GameDetailsScreen(
            game = s.game,
            system = s.system,
            coreDownload = download,
            latestSave = s.latestSave,
            onContinue = { s.latestSave?.let { viewModel.continueFrom(s.game, it) } },
            onPlay = { viewModel.play(s.game) },
            onToggleFavorite = { viewModel.toggleFavorite(s.game) },
            onSetCompleted = { viewModel.setCompleted(s.game, it) },
            compat = compat,
            onRate = { viewModel.rate(s.game, s.system, it) },
            didYouKnow = didYouKnow,
            onReadArticle = onOpenArticle,
            onSetCover = { viewModel.setCover(s.game, it) },
            onDelete = { viewModel.delete(s.game) },
            deletePin = deletePin,
            onOpenSettings = { onOpenSettings(s.game.id) },
            onRename = { viewModel.rename(s.game, it) },
            summary = summary,
            onTrailer = { openTrailer(context, s.game.title, s.system.displayName) },
            onFriends = onFriends?.takeIf { com.retroplay.domain.netplay.Netplay.supports(s.system.id) }?.let { f -> { f(s.game.id) } },
            onCopySave = if (canCopy) ({ copying = true }) else null,
            fetching = fetching,
            onMatch = if (s.system.identification == com.retroplay.domain.system.IdentificationStrategy.ARCADE_ROMSET) null else ({ matching = true }),
            similar = similar,
            onOpenGame = onOpenGame,
        )
        if (copying) CopySaveFlow(s.game, viewModel) { copying = false }
        if (matching) MatchGameFlow(s.game, viewModel) { matching = false }
        }
    }
}

/** Linhas de "Sobre o jogo" com o quadro fechado. */
private const val AboutLines = 3

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameDetailsScreen(
    game: Game,
    system: GameSystem,
    coreDownload: CoreInstallState?,
    latestSave: SaveSlot? = null,
    onContinue: () -> Unit = {},
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetCover: (CoverType?) -> Unit,
    onDelete: () -> Unit,
    deletePin: String? = null,
    onOpenSettings: () -> Unit = {},
    onRename: (String?) -> Unit = {},
    /** Resumo (ex.: Wikipédia); null = sem resumo. */
    summary: com.retroplay.domain.library.GameSummary? = null,
    onTrailer: () -> Unit = {},
    onFriends: (() -> Unit)? = null,
    /** "Eu zerei!": marca (true) ou desmarca (false). */
    onSetCompleted: (Boolean) -> Unit = {},
    /** Selo de compatibilidade e "Como rodou?". */
    compat: com.retroplay.domain.library.CompatBadge? = null,
    onRate: (com.retroplay.domain.library.CompatLevel) -> Unit = {},
    /** "Você sabia?" da Revista. */
    didYouKnow: com.retroplay.domain.magazine.Trivia? = null,
    onReadArticle: ((String) -> Unit)? = null,
    /** Copiar o save para outro perfil; null = sem save ou sem outro perfil. */
    onCopySave: (() -> Unit)? = null,
    /** Buscando a ficha na internet (mostra "Buscando informações…"). */
    fetching: Boolean = false,
    /** "Não é esse jogo?"; null = sem a opção (arcade). */
    onMatch: (() -> Unit)? = null,
    /** "Mais como este": jogos parecidos (com o console de cada um); null = ainda procurando. */
    similar: List<Pair<Game, GameSystem>>? = emptyList(),
    /** Abre outro jogo (da fileira "Mais como este"); null = sem a fileira. */
    onOpenGame: ((Game) -> Unit)? = null,
) {
    val playFocus = rememberInitialFocus()
    // Se o item focado sumir (ex.: voltou de um jogo e os botões mudaram), o foco volta ao Jogar/Continuar.
    com.retroplay.ui.components.FocusFallback { runCatching { playFocus.requestFocus() }.getOrDefault(false) }
    var showCompleted by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var askPin by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // UI otimista: o botão de favorito muda na hora; o banco confirma em seguida.
    var favorite by remember(game.id, game.isFavorite) { mutableStateOf(game.isFavorite) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val orange = Color(0xFFFF8124)
    var scene by remember(game.id) { mutableStateOf<CoverType?>(null) }
    var expanded by remember(game.id) { mutableStateOf(false) }
    val scenes = listOf(CoverType.TITLE, CoverType.SNAP).filter { it in game.availableCovers }
    // Capa "voando" do cartão escolhido: enquanto ela voa, o resto da página aparece suavemente.
    val animations = com.retroplay.core.ui.theme.LocalRetroUiPrefs.current.animations
    val flyFrom = remember(game.id) {
        com.retroplay.ui.components.FlyingCover.take(game.id)
            ?.takeIf { animations != com.retroplay.core.ui.theme.AnimationLevel.DESLIGADAS }
    }
    val reveal = remember(game.id) { Animatable(if (flyFrom != null) 0f else 1f) }
    LaunchedEffect(game.id) {
        if (reveal.value < 1f) {
            kotlinx.coroutines.delay(REVEAL_DELAY_MS)
            reveal.animateTo(1f, tween(REVEAL_MS))
        }
    }
    // Transparência aplicada a cada desenho (sem camada fora da tela): o fade não pesa na TV Box.
    val revealed = Modifier.graphicsLayer {
        alpha = reveal.value
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).testTag("screen_details")) {
        val small = maxWidth < 760.dp || maxHeight < 455.dp
        val padH = if (small) 20.dp else 34.dp
        val poster = (maxWidth * .26f).coerceAtMost(262.dp)
        // Estilo cinema: a primeira tela é o jogo; "Mais como este" aparece na beirada de baixo,
        // avisando que a página continua. O espaço é o mesmo antes de a fileira carregar (e sem ela
        // aparecem as cenas): nada muda de lugar depois que a tela abriu.
        val showMore = onOpenGame != null && similar?.isEmpty() != true
        val peek = if (onOpenGame != null) MorePeek else 0.dp
        val heroHeight = (maxHeight - peek).coerceAtLeast(300.dp)
        val posterHeight = minOf(heroHeight * .7f, 310.dp)
        Box(Modifier.fillMaxSize().then(revealed)) { DetailArt(game, system, colors.background, true) }
        val scroll = rememberScrollState()
        val viewport = constraints.maxHeight
        val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.roundToPx() }
        // As fileiras (horizontais) continuam com a rolagem de antes; só a página muda.
        val rowScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides com.retroplay.ui.components.MinimalScroll,
        ) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = heroHeight)
                    // Foco nos botões ou no resumo: a página fica (ou volta) inteira no topo.
                    .keepWhole(viewport)
                    .padding(start = padH, end = padH, top = if (small) 16.dp else 26.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (small) 18.dp else 40.dp),
            ) {
                Column(Modifier.weight(1f).then(revealed)) {
                    Text(system.displayName, style = type.titleSmall, color = orange, modifier = Modifier.testTag("details_system"))
                    val long = small || game.title.length > 30
                    Text(game.title, style = type.headlineLarge, fontSize = if (long) 28.sp else 40.sp,
                        lineHeight = if (long) 32.sp else 44.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).testTag("details_title"))
                    val players = game.players?.let { pluralStringResource(R.plurals.players, it, it) }
                    val meta = listOfNotNull(game.year, game.genre?.let { genreName(it) }, players, game.developer).joinToString("  ·  ")
                    if (meta.isNotBlank()) Text(meta, style = type.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurface.copy(.82f), modifier = Modifier.padding(top = 8.dp).testTag("details_meta"))
                    FlowRow(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = if (latestSave != null) onContinue else onPlay,
                            modifier = Modifier.focusRequester(playFocus).testTag(if (latestSave != null) "details_continue" else "details_play"),
                            colors = ButtonDefaults.colors(containerColor = Color(0xFF4B2B18), contentColor = Color.White,
                                focusedContainerColor = orange, focusedContentColor = Color.Black)) {
                            Icon(painterResource(UiR.drawable.ic_play), null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (latestSave != null) R.string.ficha_continue else R.string.play))
                        }
                        OutlinedButton(onClick = { favorite = !favorite; onToggleFavorite() }, modifier = Modifier.testTag("details_favorite")) {
                            Icon(painterResource(if (favorite) R.drawable.ic_ui_star else R.drawable.ic_ui_star_outline), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(if (favorite) R.string.ficha_saved else R.string.ficha_favorite))
                        }
                        OutlinedButton(onClick = { showOptions = true }, modifier = Modifier.testTag("details_options")) {
                            Icon(painterResource(R.drawable.ic_ui_more), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(stringResource(R.string.ficha_options))
                        }
                        OutlinedButton(onClick = {
                            if (game.completedAt == null) { com.retroplay.ui.feel.UiFeel.toggle(true); onSetCompleted(true) }
                            showCompleted = true
                        }, modifier = Modifier.testTag("details_completed")) {
                            Text(stringResource(if (game.completedAt == null) R.string.completed_mark else R.string.completed_done))
                        }
                    }
                    Column(Modifier.padding(top = 14.dp).widthIn(max = 680.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (coreDownload) {
                            is CoreInstallState.Downloading -> Text(
                                stringResource(R.string.details_core_downloading, ((coreDownload.fraction ?: 0f) * 100).toInt()),
                                style = type.bodyMedium, color = colors.primary, modifier = Modifier.testTag("details_core"),
                            )
                            CoreInstallState.Queued -> Text(stringResource(R.string.core_queued), style = type.bodyMedium, modifier = Modifier.testTag("details_core"))
                            is CoreInstallState.Failed -> Text(
                                stringResource(coreErrorMessage(coreDownload.error)),
                                style = type.bodyMedium, color = colors.error, modifier = Modifier.testTag("details_core"),
                            )
                            else -> Unit
                        }
                        game.basedOn?.let { original ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("details_based_on")) {
                                Text(
                                    stringResource(R.string.details_variant),
                                    style = type.labelMedium, color = colors.onPrimary,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(colors.primary).padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                                Text(stringResource(R.string.details_based_on, original), style = type.titleSmall, color = colors.onSurfaceVariant)
                            }
                        }
                        if (game.status == IdentStatus.UNIDENTIFIED) {
                            Text(stringResource(R.string.details_unidentified), style = type.bodyMedium, color = colors.onSurfaceVariant)
                            if (onMatch != null) OutlinedButton(onClick = onMatch, modifier = Modifier.testTag("details_find_match")) {
                                Text(stringResource(R.string.details_find_match))
                            }
                        }
                        romsetMessage(game)?.let {
                            Text(it, style = type.bodyMedium, color = colors.error, modifier = Modifier.testTag("details_romset"))
                        }
                        // O quadro tem sempre a mesma altura: o texto chega sem empurrar o título e os botões.
                        val about = aboutText(game, system, summary, fetching)
                        var hasMore by remember(about.text) { mutableStateOf(false) }
                        Surface(onClick = { if (hasMore) expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag("details_read"),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                            colors = ClickableSurfaceDefaults.colors(containerColor = colors.surface.copy(.42f), focusedContainerColor = colors.surfaceVariant,
                                contentColor = colors.onSurface, focusedContentColor = colors.onSurface)) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    listOfNotNull(stringResource(R.string.ficha_about), about.source).joinToString("  ·  ") +
                                        if (!hasMore) "" else if (expanded) "  −" else "  +",
                                    style = type.labelLarge, color = orange, maxLines = 1,
                                )
                                Text(about.text, style = type.bodyMedium, minLines = AboutLines, maxLines = if (expanded) 10 else AboutLines,
                                    overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { if (!expanded && it.hasVisualOverflow) hasMore = true },
                                    modifier = Modifier.testTag("details_summary"))
                            }
                        }
                        if (latestSave != null || game.lastPlayedAt != null || game.playTimeMs > 0) {
                            ProgressLine(game, latestSave, small)
                        }
                    }
                }
                Box(Modifier.width(poster), contentAlignment = Alignment.Center) {
                    DetailCover(game, system, poster, posterHeight, latestSave?.thumbnailPath,
                        modifier = Modifier.flyFrom(flyFrom, animations)) {
                        Text("✓ " + stringResource(R.string.completed_done), color = Color.Black, style = type.labelMedium)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().then(revealed)
                    .background(Brush.verticalGradient(0f to Color.Transparent, .1f to colors.background.copy(.88f), 1f to colors.background))
                    .padding(start = padH, end = padH, top = 6.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (showMore) Column(
                    // Com o foco na fileira, ela aparece inteira (título, capas e o nome embaixo).
                    Modifier.fillMaxWidth().keepWhole(viewport),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.details_more_like_this), style = type.titleMedium, modifier = Modifier.testTag("details_more_title"))
                    if (similar == null) Spacer(Modifier.height(MoreLoading))
                    else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowScroll) {
                    androidx.compose.foundation.lazy.LazyRow(
                        Modifier.fillMaxWidth().testTag("details_more"),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        items(similar.size, key = { similar[it].first.id }) { i ->
                            val (g, sys) = similar[i]
                            com.retroplay.ui.components.GameCard(sys, g, g.title, onClick = { onOpenGame?.invoke(g) },
                                width = 104.dp, testTag = "more_${g.id}")
                        }
                    }
                    }
                }
                Column(Modifier.keepWhole(viewport, margin), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.details_scenes), style = type.titleSmall)
                Row(Modifier.fillMaxWidth().testTag("details_scenes"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MediaTile(scenes.firstOrNull()?.let { CoverUrls.url(system, game, it) }, true,
                        Modifier.weight(1.35f).height(if (small) 90.dp else 112.dp).testTag("details_trailer"), onTrailer)
                    scenes.forEach { t ->
                        MediaTile(CoverUrls.url(system, game, t), false, Modifier.weight(1f).height(if (small) 90.dp else 112.dp)) { scene = t }
                    }
                }
                }
                // "Você sabia?": curiosidade da Revista, com a matéria que conta mais.
                if (didYouKnow != null) {
                    Column(Modifier.keepWhole(viewport, margin).padding(top = 6.dp).testTag("details_trivia")) {
                        Text(stringResource(R.string.magazine_did_you_know), style = type.titleSmall, color = colors.primary)
                        Text(didYouKnow.text, style = type.bodyLarge, modifier = Modifier.padding(top = 2.dp))
                        val articleId = didYouKnow.articleId
                        if (articleId != null && onReadArticle != null) {
                            OutlinedButton(onClick = { onReadArticle(articleId) }, modifier = Modifier.padding(top = 8.dp).testTag("details_trivia_read")) {
                                Text(stringResource(R.string.magazine_read_more))
                            }
                        }
                    }
                }
                // Selo de compatibilidade e "Como rodou?" (o relato do jogador vira o selo do jogo).
                Column(Modifier.keepWhole(viewport, margin), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    listOfNotNull(stringResource(R.string.compat_title), compat?.let { compatText(it) }).joinToString(" · "),
                    style = type.titleSmall, color = colors.onSurfaceVariant,
                    modifier = Modifier.testTag("compat_badge"),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("compat_rate")) {
                    com.retroplay.domain.library.CompatLevel.entries.forEach { level ->
                        val mine = compat?.source == com.retroplay.domain.library.CompatSource.MINE && compat.level == level
                        val tag = "compat_${level.key}"
                        if (mine) Button(onClick = { onRate(level) }, modifier = Modifier.testTag(tag)) { Text(stringResource(compatLabel(level))) }
                        else OutlinedButton(onClick = { onRate(level) }, modifier = Modifier.testTag(tag)) { Text(stringResource(compatLabel(level))) }
                    }
                }
                }
            }
        }
        }
    }
    scene?.let { selected ->
        com.retroplay.ui.components.CenteredDialog(onDismissRequest={ scene=null }) {
            val close=rememberInitialFocus()
            Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
                AsyncImage(CoverUrls.url(system,game,selected),game.title,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                Button(onClick={ scene=null },modifier=Modifier.align(Alignment.TopEnd).padding(22.dp).focusRequester(close)) {
                    Text(stringResource(R.string.ficha_close))
                }
            }
        }
    }
    if (showCompleted) {
        // "Eu zerei!": o cartão (na TV não há para onde compartilhar; o celular tem o botão).
        val card = com.retroplay.feature.completed.rememberCompletedCard(game, system)
        val closeFocus = remember { FocusRequester() }
        com.retroplay.feature.completed.CompletedDialog(card, onDismiss = { showCompleted = false }) {
            Button(onClick = { showCompleted = false }, modifier = Modifier.focusRequester(closeFocus).testTag("completed_close")) {
                Text(stringResource(R.string.completed_close))
            }
            OutlinedButton(onClick = { onSetCompleted(false); showCompleted = false }, modifier = Modifier.testTag("completed_undo")) {
                Text(stringResource(R.string.completed_undo))
            }
        }
        LaunchedEffect(Unit) { runCatching { kotlinx.coroutines.delay(100); closeFocus.requestFocus() } }
    }
    if (showOptions) {
        OptionsDialog(
            game, system,
            onRestart = if (latestSave != null) ({ showOptions=false; onPlay() }) else null,
            source = summary?.source,
            onRemove = { showOptions=false; if(deletePin!=null) askPin=true else confirmDelete=true },
            onSetCover = { onSetCover(it); showOptions = false },
            onOpenSettings = { showOptions = false; onOpenSettings() },
            onRename = { showOptions = false; renaming = true },
            onFriends = onFriends?.let { f -> { showOptions = false; f() } },
            onCopySave = onCopySave?.let { c -> { showOptions = false; c() } },
            onMatch = onMatch?.let { m -> { showOptions = false; m() } },
            onDismiss = { showOptions = false },
        )
    }
    if (renaming) {
        RenameDialog(game.title, onSave = { onRename(it); renaming = false }, onDismiss = { renaming = false })
    }
    if (askPin && deletePin != null) {
        com.retroplay.feature.family.FamilyPinDialog(
            onOk = { askPin = false; confirmDelete = true },
            onDismiss = { askPin = false },
        )
    }
    if (confirmDelete) {
        ConfirmDeleteDialog(game, onConfirm = { confirmDelete = false; onDelete() }, onDismiss = { confirmDelete = false })
    }
}

@Composable
internal fun romsetMessage(game: Game): String? = when (game.romsetStatus) {
    RomsetStatus.INCOMPLETE -> pluralStringResource(R.plurals.romset_incomplete, game.missingFiles, game.missingFiles)
    RomsetStatus.WRONG_VERSION -> stringResource(R.string.romset_wrong_version)
    RomsetStatus.NEEDS_PARENT -> stringResource(R.string.romset_needs_parent)
    RomsetStatus.UNKNOWN_SET -> stringResource(R.string.romset_unknown)
    else -> null
}

/** Nome do selo de compatibilidade. */
internal fun compatLabel(level: com.retroplay.domain.library.CompatLevel): Int = when (level) {
    com.retroplay.domain.library.CompatLevel.PERFECT -> R.string.compat_perfect
    com.retroplay.domain.library.CompatLevel.PLAYABLE -> R.string.compat_playable
    com.retroplay.domain.library.CompatLevel.ISSUES -> R.string.compat_issues
}

/** "Perfeito (pelo seu relato)". */
@Composable
internal fun compatText(badge: com.retroplay.domain.library.CompatBadge): String = stringResource(
    if (badge.source == com.retroplay.domain.library.CompatSource.MINE) R.string.compat_badge_mine else R.string.compat_badge_list,
    stringResource(compatLabel(badge.level)),
)

@Composable
internal fun formatDuration(ms: Long): String {
    if(ms in 1L..59_999L) return stringResource(R.string.ficha_less)
    val minutes = ms / 60_000
    return if (minutes < 60) stringResource(R.string.duration_minutes, minutes)
    else stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
}

@Composable
private fun DialogColumn(tag: String, content: @Composable () -> Unit) {
    Column(
        Modifier.widthIn(max = 560.dp).padding(vertical=24.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState()).padding(28.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun OptionsDialog(
    game: Game,
    system: GameSystem,
    onSetCover: (CoverType?) -> Unit,
    onOpenSettings: () -> Unit,
    onRename: () -> Unit,
    onFriends: (() -> Unit)?,
    onRestart: (() -> Unit)?,
    source: String?,
    onRemove: () -> Unit,
    onCopySave: (() -> Unit)? = null,
    onMatch: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    com.retroplay.ui.components.CenteredDialog(onDismissRequest = onDismiss) {
        val first = rememberInitialFocus()
        DialogColumn("options_dialog") {
            Text(stringResource(R.string.game_options), style = MaterialTheme.typography.headlineSmall)
            Text(game.title,style=MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onOpenSettings, modifier = Modifier.focusRequester(first).testTag("options_settings")) { Text(stringResource(R.string.game_settings)) }
                Button(onClick = onRename, modifier = Modifier.testTag("options_rename")) { Text(stringResource(R.string.rename)) }
            }
            if (onRestart != null) OutlinedButton(onClick=onRestart,modifier=Modifier.fillMaxWidth().testTag("details_play")) {
                Text(stringResource(R.string.play_from_start))
            }
            // Jogar com amigos (sala no Wi-Fi) já com este jogo escolhido.
            if (onFriends != null) Button(onClick = onFriends, modifier = Modifier.fillMaxWidth().testTag("options_friends")) {
                Icon(painterResource(R.drawable.ic_ui_netplay), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.np_play_with_friends))
            }
            if (onCopySave != null) Button(onClick = onCopySave, modifier = Modifier.fillMaxWidth().testTag("options_copy_save")) {
                Text(stringResource(R.string.copy_save))
            }
            if (onMatch != null) Button(onClick = onMatch, modifier = Modifier.fillMaxWidth().testTag("options_match")) {
                Text(stringResource(R.string.match_game))
            }
            Text(stringResource(R.string.options_cover), style = MaterialTheme.typography.titleMedium)
            val coverContext=androidx.compose.ui.platform.LocalContext.current
            val choices = listOf<CoverType?>(null) + game.availableCovers
            choices.forEach { type ->
                val selected = !com.retroplay.ui.components.CoverLibrary.hasCustom(game) && game.coverOverride == type
                Button(
                    onClick = { com.retroplay.ui.components.CoverLibrary.save(coverContext,game,null);onSetCover(type) },
                    modifier = Modifier.fillMaxWidth().testTag("cover_${type?.name ?: "AUTO"}"),
                    colors = ButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Text((if (selected) "✓ " else "") + stringResource(coverLabel(type)))
                }
            }
            com.retroplay.ui.components.CoverPicker(game,system){onSetCover(null)}
            Text(stringResource(R.string.ficha_technical),style=MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.ficha_core,system.defaultCore.displayName),style=MaterialTheme.typography.bodySmall)
            Text(listOfNotNull(game.region,game.fileName).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
            if(source!=null) Text(stringResource(R.string.details_summary_source,source),style=MaterialTheme.typography.bodySmall)
            firstPlayedLine(game)?.let { Text(it,style=MaterialTheme.typography.bodySmall,modifier=Modifier.testTag("details_first_played")) }
            OutlinedButton(onClick=onRemove, modifier=Modifier.fillMaxWidth().testTag("details_delete")) {
                Text(stringResource(R.string.delete),color=MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Renomear: teclado em grade + salvar / voltar ao nome original. */
@Composable
private fun RenameDialog(current: String, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    TextInputDialog(
        stringResource(R.string.rename_title), current,
        onSave = { onSave(it) }, onDismiss = onDismiss, maxLength = 60,
        extraAction = stringResource(R.string.rename_reset) to { onSave(null) },
    )
}

internal fun coverLabel(type: CoverType?) = when (type) {
    null -> R.string.cover_auto
    CoverType.BOXART -> R.string.cover_boxart
    CoverType.TITLE -> R.string.cover_title
    CoverType.SNAP -> R.string.cover_snap
}

@Composable
private fun ConfirmDeleteDialog(game: Game, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    com.retroplay.ui.components.CenteredDialog(onDismissRequest = onDismiss) {
        val cancel = rememberInitialFocus()
        DialogColumn("delete_dialog") {
            Text(stringResource(R.string.delete_title, game.title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.delete_body, game.fileName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Foco inicial em "Cancelar": evita apagar sem querer.
                OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel).testTag("delete_cancel")) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = onConfirm, modifier = Modifier.testTag("delete_confirm")) { Text(stringResource(R.string.delete)) }
            }
        }
    }
}

/**
 * Trailer: não há fonte de vídeos que o app possa embutir sem chave paga; abre a busca do trailer
 * no YouTube da TV (ou no navegador).
 */
fun openTrailer(context: android.content.Context, title: String, system: String) {
    val q = android.net.Uri.encode("$title $system trailer gameplay")
    val uri = android.net.Uri.parse("https://www.youtube.com/results?search_query=$q")
    val intents = listOf(
        android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube.tv"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, uri),
    )
    val opened = intents.any { i ->
        runCatching { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
    if (!opened) Toast.makeText(context, R.string.details_trailer_none, Toast.LENGTH_LONG).show()
}

/**
 * Ficha com memória: "Você jogou pela primeira vez em 14 de dezembro de 2026 · 5 vezes".
 * Null quando a primeira vez não é conhecida (jogos abertos antes da Beta 1.2.35).
 */
@Composable
fun firstPlayedLine(game: com.retroplay.domain.library.Game): String? {
    val first = game.firstPlayedAt ?: return null
    val context = androidx.compose.ui.platform.LocalContext.current
    val date = DateUtils.formatDateTime(context, first, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
    val times = game.playCount.coerceAtLeast(1)
    return stringResource(R.string.details_first_played, date) + " · " +
        androidx.compose.ui.res.pluralStringResource(R.plurals.details_play_count, times, times)
}

@Composable
private fun MediaTile(url:String?, trailer:Boolean, modifier:Modifier, click:()->Unit) {
    val shape=RoundedCornerShape(10.dp)
    Surface(onClick=click, modifier=modifier,shape=ClickableSurfaceDefaults.shape(shape),
        scale=ClickableSurfaceDefaults.scale(focusedScale=1.04f),
        border=ClickableSurfaceDefaults.border(focusedBorder=Border(BorderStroke(3.dp,Color(0xFFFF8124)),shape=shape)),
        colors=ClickableSurfaceDefaults.colors(containerColor=Color(0xFF212129),focusedContainerColor=Color.Black)) {
        if(url!=null) AsyncImage(url,if(trailer) null else stringResource(R.string.ficha_scene),Modifier.fillMaxSize(),
            contentScale=if(trailer) ContentScale.Crop else ContentScale.Fit)
        if(trailer) Column(Modifier.fillMaxSize().background(Color.Black.copy(.55f)),
            verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            Icon(painterResource(UiR.drawable.ic_play),null,Modifier.size(30.dp),tint=Color.White)
            Text(stringResource(R.string.ficha_trailer),style=MaterialTheme.typography.labelLarge,color=Color.White)
        }
    }
}

/** Quanto da fileira "Mais como este" aparece embaixo da primeira tela. */
private val MorePeek = 112.dp
/** Lugar guardado para as capas de "Mais como este" enquanto a fileira carrega (maior que a beirada). */
private val MoreLoading = 170.dp
private const val REVEAL_DELAY_MS = 90L
private const val REVEAL_MS = 320

/** "Seu progresso": tempo de jogo, o save mais recente (com a imagem) e a última partida, numa faixa. */
@Composable
private fun ProgressLine(game: Game, latestSave: SaveSlot?, small: Boolean) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(colors.surface.copy(.62f)).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!small) SavePreview(latestSave, Modifier.width(72.dp).aspectRatio(4f / 3f))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                listOfNotNull(stringResource(R.string.ficha_progress), game.playTimeMs.takeIf { it > 0 }?.let { formatDuration(it) }).joinToString(" · "),
                style = type.titleSmall,
            )
            latestSave?.let { save ->
                Text(stringResource(if (save.isAuto) R.string.ficha_auto else R.string.ficha_manual, detailsDate(save.savedAt), save.slot),
                    style = type.bodySmall, modifier = Modifier.testTag("details_save"))
            }
            game.lastPlayedAt?.let {
                Text(stringResource(R.string.ficha_last, detailsDate(it)), style = type.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.testTag("details_played"))
            }
        }
    }
}
