package com.retroplay.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.retroplay.R
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.CoverUrls
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.HomeRow
import com.retroplay.ui.components.shelfPlank
import com.retroplay.domain.library.RowType
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.home.HomeState
import com.retroplay.feature.home.HomeViewModel
import com.retroplay.feature.home.genreName
import com.retroplay.feature.home.rowTitle
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.navigation.TopLevelDestination
import com.retroplay.ui.components.consoleCover
import java.io.File
import com.retroplay.core.ui.R as UiR

@Composable
fun MobileHome(nav: MobileNav, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    com.retroplay.feature.home.CrashRecoveryEffect(viewModel)
    val crash by viewModel.crash.collectAsStateWithLifecycle()
    com.retroplay.feature.update.WhatsNewEffect(enabled = crash == null)
    val update = com.retroplay.feature.update.rememberUpdateBanner(hiltViewModel())
    val featured: FeaturedViewModel = hiltViewModel()
    androidx.compose.runtime.LaunchedEffect(featured) { featured.onEnter() }
    val slides by featured.slides.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    MobileHomeContent(
        slides = slides, onStore = nav::featuredStore,
        update = update,
        onMedia = nav::media,
        state = state,
        onFriends = { nav.netplay() },
        onTvPad = { context.startActivity(android.content.Intent(context, RemotePadActivity::class.java)) },
        onPlay = viewModel::play,
        onOpenGame = { nav.game(it.id) },
        onOpenConsole = { nav.console(it.id.value) },
        onAddGames = nav::library,
        onBrowseConsoles = { nav.tab(TopLevelDestination.LIBRARY) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileHomeContent(
    state: HomeState,
    update: com.retroplay.feature.update.UpdateBannerModel? = null,
    onMedia: () -> Unit = {},
    onFriends: () -> Unit = {},
    onTvPad: () -> Unit = {},
    onPlay: (Game) -> Unit,
    onOpenGame: (Game) -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
    onAddGames: () -> Unit,
    onBrowseConsoles: () -> Unit,
    slides: List<FeaturedSlide> = emptyList(),
    onStore: (String,String) -> Unit = { _,_ -> },
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Image(
                        painterResource(R.drawable.logo_onzetec),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier.height(36.dp).testTag("home_logo"),
                    )
                },
                actions = {
                    IconButton(onClick = onMedia, modifier = Modifier.testTag("home_media")) {
                        Icon(painterResource(UiR.drawable.ic_nav_media), contentDescription = stringResource(R.string.media_title))
                    }
                    IconButton(onClick = onAddGames, modifier = Modifier.testTag("home_add_games")) {
                        Icon(painterResource(UiR.drawable.ic_nav_transfer), contentDescription = stringResource(R.string.mobile_add_games))
                    }
                    // Celular como controle da TV.
                    IconButton(onClick = onTvPad, modifier = Modifier.testTag("home_tv_pad")) {
                        Icon(painterResource(R.drawable.ic_ui_tv_pad), contentDescription = stringResource(R.string.rp_title))
                    }
                    // Jogar com amigos em destaque: círculo na cor do app, no lugar do antigo atalho de perfil.
                    IconButton(onClick = onFriends, modifier = Modifier.testTag("home_friends")) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_ui_netplay), contentDescription = stringResource(R.string.np_play_with_friends),
                                tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().testTag("screen_home")) {
            when {
                !state.loaded -> Unit
                state.rows.isEmpty() -> EmptyLibrary(onAddGames, onOpenConsole) { FeaturedCarousel(slides, null, onStore, onAddGames) {} }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    update?.let { u -> item(key = "update") { MobileUpdateBanner(u) } }
                    item(key = "hero") {
                        val hero = state.hero
                        val system = hero?.systemId?.let(SystemRegistry::byId)
                        FeaturedCarousel(slides, hero?.takeIf { system != null && it.lastPlayedAt != null }, onStore, onAddGames) {
                            if (hero != null && system != null) HeroCard(hero, system, state.resume, onPlay, onOpenGame)
                        }
                    }
                    items(state.rows, key = { it.type.key }) { row ->
                        HomeRowSection(row, state.continueThumbs, onOpenGame, onOpenConsole)
                    }
                    item(key = "browse") {
                        TextButton(onClick = onBrowseConsoles, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.mobile_browse_consoles))
                        }
                    }
                }
            }
        }
    }
}

/** Destaque: cena do jogo de fundo, nome e "Jogar". */
@Composable
private fun HeroCard(game: Game, system: GameSystem, resume: SaveSlot?, onPlay: (Game) -> Unit, onOpenGame: (Game) -> Unit) {
    val background = MaterialTheme.colorScheme.background
    FeaturedCard(
        stringResource(if (game.lastPlayedAt != null) R.string.hero_continue else R.string.hero_featured),
        game.title, listOfNotNull(system.displayName, game.year, game.genre?.let { genreName(it) }).joinToString(" · "),
        modifier = Modifier.clickable { onOpenGame(game) }.testTag("hero"),
        artwork = {
            Box(Modifier.fillMaxSize().systemGradient(system, background))
            // Com save: a cena exata em que o jogador parou; sem: a arte do jogo.
            val shot = resume?.thumbnailPath?.let { File(it) }?.takeIf { it.isFile }
            val art = listOf(CoverType.SNAP, CoverType.TITLE, CoverType.BOXART).firstOrNull { it in game.availableCovers }
            val model: Any? = shot ?: com.retroplay.ui.components.CoverLibrary.first(system,game) ?: art?.let { CoverUrls.url(system, game, it) }
            model?.let { AsyncImage(model = it, contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        },
        actions = {
            Button(onClick = { onPlay(game) }, modifier = Modifier.testTag("hero_play")) {
                Icon(painterResource(UiR.drawable.ic_play), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (resume != null) R.string.resume_play else R.string.play))
            }
        },
    )
}

@Composable
private fun HomeRowSection(row: HomeRow, thumbs: Map<Long, String>, onOpenGame: (Game) -> Unit, onOpenConsole: (GameSystem) -> Unit) {
    val rowSystem = (row.type as? RowType.BySystem)?.let { SystemRegistry.byId(it.system) }
    Column(Modifier.testTag("row_${row.type.key}")) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(rowTitle(row.type, rowSystem), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (rowSystem != null) {
                TextButton(onClick = { onOpenConsole(rowSystem) }, modifier = Modifier.testTag("see_all_${rowSystem.id.value}")) {
                    Text(stringResource(R.string.see_all))
                }
            } else {
                Spacer(Modifier.height(40.dp))
            }
        }
        val shelf = row.type == RowType.Shelf
        LazyRow(
            // "Minha estante": só as caixas, de pé numa prateleira de madeira.
            modifier = if (shelf) Modifier.fillMaxWidth().padding(top = 4.dp).shelfPlank(10.dp) else Modifier,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (shelf) 10.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(if (shelf) 8.dp else 12.dp),
        ) {
            items(row.games, key = { it.id }) { game ->
                val system = game.systemId?.let { SystemRegistry.byId(it) } ?: return@items
                if (shelf) {
                    com.retroplay.ui.components.GameCover(
                        system = system, game = game, title = game.title,
                        modifier = Modifier.width(92.dp).aspectRatio(TILE_RATIO).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .clickable { onOpenGame(game) }.testTag("shelf_${game.id}"),
                    )
                } else if (row.type == RowType.ContinuePlaying) {
                    ContinueTile(game, system, thumbs[game.id]) { onOpenGame(game) }
                } else {
                    GameTile(game, system, onClick = { onOpenGame(game) }, width = 112.dp)
                }
            }
        }
    }
}

/** "Continuar jogando": miniatura do último save (16:9) e o nome. */
@Composable
private fun ContinueTile(game: Game, system: GameSystem, thumbnail: String?, onClick: () -> Unit) {
    Column(Modifier.width(200.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).testTag("continue_${game.id}")) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).systemGradient(system, MaterialTheme.colorScheme.background)) {
            val model: Any? = thumbnail?.let { File(it) } ?: com.retroplay.ui.components.CoverLibrary.first(system,game)
            if (model != null) AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(UiR.drawable.ic_play), null, tint = Color.White, modifier = Modifier.size(22.dp)) }
        }
        Text(game.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Caption(system.displayName)
    }
}

/** Biblioteca vazia: como colocar jogos no celular e os consoles aceitos. */
@Composable
private fun EmptyLibrary(onAddGames: () -> Unit, onOpenConsole: (GameSystem) -> Unit, hero: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().testTag("home_empty"), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { hero() }
        item {
            EmptyState(
                icon = UiR.drawable.ic_nav_transfer,
                title = stringResource(R.string.home_empty_title),
                body = stringResource(R.string.mobile_empty_body),
                action = stringResource(R.string.mobile_add_games),
                onAction = onAddGames,
                tag = "home_empty_state",
            )
        }
        item { Text(stringResource(R.string.home_supported_systems), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(com.retroplay.di.AppCatalog.catalog.all, key = { it.id.value }) { system ->
                    Column(Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpenConsole(system) }) {
                        ConsoleArt(system, Modifier.fillMaxWidth().aspectRatio(3f / 2f).clip(RoundedCornerShape(12.dp)))
                        Text(system.displayName, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

/** Ilustração do console (ou o degradê com o nome, se não houver). */
@Composable
fun ConsoleArt(system: GameSystem, modifier: Modifier = Modifier) {
    val cover = consoleCover(system)
    Box(modifier.systemGradient(system, MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        if (cover != null) {
            Image(painterResource(cover), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(system.shortName, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Aviso de versão nova no topo da Início do celular. */
@Composable
private fun MobileUpdateBanner(model: com.retroplay.feature.update.UpdateBannerModel) {
    // Cartão discreto: ícone, título, uma frase curta e o botão embaixo, à direita (padrão de celular).
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp).testTag("update_banner"),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(painterResource(R.drawable.ic_ui_update), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(model.title, style = MaterialTheme.typography.titleSmall)
                Text(model.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                model.progress?.let { p ->
                    androidx.compose.material3.LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp))
                }
            }
        }
        if (model.action != null) {
            TextButton(
                onClick = { com.retroplay.ui.feel.UiFeel.select(); model.onAction() },
                modifier = Modifier.align(Alignment.End).testTag("update_action"),
            ) { Text(model.action) }
        } else {
            Spacer(Modifier.height(8.dp))
        }
    }
}
