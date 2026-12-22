package com.retroplay.ui.shell

import com.retroplay.R
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import com.retroplay.ui.tv.NavigationDrawerItem
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.retroplay.feature.console.ConsoleEntry
import com.retroplay.feature.favorites.FavoritesScreen
import com.retroplay.feature.home.HomeEntry
import com.retroplay.feature.search.SearchScreen
import com.retroplay.feature.settings.SettingsEntry
import com.retroplay.navigation.GameSettingsRoute
import com.retroplay.feature.transfer.TransferScreen
import com.retroplay.navigation.ConsoleDetailRoute
import com.retroplay.navigation.LibraryRoute
import com.retroplay.navigation.GameDetailsRoute
import com.retroplay.feature.details.GameDetailsEntry
import com.retroplay.navigation.FavoritesRoute
import com.retroplay.navigation.HomeRoute
import com.retroplay.navigation.SearchRoute
import com.retroplay.navigation.SettingsRoute
import com.retroplay.navigation.TopLevelDestination
import com.retroplay.navigation.TransferRoute

/** Altura de cada item do menu lateral (mais compacto que o padrão do Compose for TV). */
private val ItemHeight = 44.dp

/** Espaço entre os blocos do menu (o olho separa os grupos sem precisar de linhas). */
private val GroupGap = 14.dp
/** Quanto a tela anterior espera, no máximo, a do jogo carregar. */
private const val OpenGameHoldMs = 250

/**
 * Menu lateral da TV em blocos: achar e jogar; jogar com amigos e trazer jogos; ajustes.
 * Favoritos (aba da Biblioteca) e Mídia ("Meu perfil") continuam existindo, fora do menu.
 */
private val DrawerGroups = listOf(
    listOf(TopLevelDestination.SEARCH, TopLevelDestination.HOME, TopLevelDestination.LIBRARY, TopLevelDestination.MAGAZINE),
    listOf(TopLevelDestination.NETPLAY, TopLevelDestination.TRANSFER),
    listOf(TopLevelDestination.SETTINGS),
)
private val DrawerDestinations = DrawerGroups.flatten()

/** Largura do menu recolhido; o conteúdo começa depois dela. */
private val CollapsedDrawerWidth = 88.dp

/**
 * Estrutura principal: menu lateral recolhível + conteúdo.
 *
 * Regras de foco/Voltar:
 * - Cada tela define seu foco inicial ao abrir.
 * - Voltar com foco no conteúdo → leva o foco ao item selecionado do menu.
 * - Voltar com foco no menu fora do Início → vai para o Início.
 * - Voltar com foco no menu no Início → sai do app.
 */
@Composable
fun RetroPlayShell(
    navController: NavHostController = rememberNavController(),
    openDownload: kotlinx.coroutines.flow.Flow<Long> = kotlinx.coroutines.flow.emptyFlow(),
    goHomeRequests: kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow(),
    /** Perfil ativo (avatar e nome no menu lateral). */
    profile: com.retroplay.domain.profile.Profile? = null,
    /** "Trocar perfil" no menu lateral: volta para "Quem vai jogar?". */
    onSwitchProfile: (() -> Unit)? = null,
) {
    androidx.compose.runtime.LaunchedEffect(navController, openDownload) {
        openDownload.collect { id ->
            when {
                id >= 0 -> navController.navigate(GameDetailsRoute(id)) { launchSingleTop = true }
                id == -2L -> navController.navigate(com.retroplay.navigation.LibraryRoute) { launchSingleTop = true }
                else -> navController.navigate(com.retroplay.navigation.StoreRoute) { launchSingleTop = true }
            }
        }
    }
    // Volta à Início limpando as telas abertas por cima (ex.: detalhes do jogo).
    androidx.compose.runtime.LaunchedEffect(navController, goHomeRequests) {
        goHomeRequests.collect { navController.navigateHomeFresh() }
    }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    // Só as seções do menu contam como "topo". Favoritos e Mídia, fora do menu, são telas internas:
    // o Voltar delas volta para a tela de onde vieram.
    val topLevelMatch = DrawerDestinations.firstOrNull { dest ->
        backStackEntry?.destination?.hierarchy?.any { it.hasRoute(dest.route::class) } == true
    }
    // Em telas internas (ex.: página do console) o menu mantém selecionada a seção de origem.
    var lastTopLevel by rememberSaveable { mutableStateOf(TopLevelDestination.HOME) }
    if (topLevelMatch != null && topLevelMatch != lastTopLevel) lastTopLevel = topLevelMatch
    val current = topLevelMatch ?: lastTopLevel
    val isTopLevelScreen = topLevelMatch != null

    val itemRequesters = remember { TopLevelDestination.entries.associateWith { FocusRequester() } }
    val contentRequester = remember { FocusRequester() }
    var drawerHasFocus by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerIntent = remember { DrawerIntent() }
    val focusFallbacks = remember { com.retroplay.ui.components.FocusFallbacks() }
    val inputModes = androidx.compose.ui.platform.LocalInputModeManager.current

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Última tecla foi ← (ou Menu): só então o foco pode entrar no menu pelo direcional.
        modifier = Modifier.onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown) drawerIntent.wanted = e.key == Key.DirectionLeft || e.key == Key.Menu
            false
        },
        scrimBrush = Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)),
        drawerContent = { drawerValue ->
            val open = drawerValue == DrawerValue.Open
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .background(if (open) MaterialTheme.colorScheme.surface.copy(alpha = 0.6f) else Color.Transparent)
                    // Rola se não couber (TVs com tela menor); o item focado sempre aparece.
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .selectableGroup()
                    .onFocusChanged { drawerHasFocus = it.hasFocus }
                    // Ao entrar no menu (D-pad ← ou Voltar), o foco vai sempre para o item da tela atual.
                    // Foco que "cai" no menu sem o jogador pedir (o item focado sumiu da tela: o
                    // Baixar virou progresso, o Jogar virou Continuar, voltou de um jogo...) volta
                    // para o conteúdo, em vez de abrir o menu sozinho.
                    .focusProperties {
                        onEnter = {
                            val asked = drawerIntent.wanted || inputModes.inputMode == InputMode.Touch
                            drawerIntent.wanted = false
                            val redirected = !asked &&
                                (focusFallbacks.restore() || runCatching { contentRequester.requestFocus() }.getOrDefault(false))
                            // Pedido pelo jogador (ou o conteúdo não tem onde focar): item da tela atual.
                            // Redirecionado: o pedido de foco acima já levou o foco de volta ao
                            // conteúdo (sem cancelar, senão a busca original continuaria e pularia
                            // para outro item).
                            if (!redirected) itemRequesters.getValue(current).requestFocus()
                        }
                    }
                    .focusGroup()
                    .testTag("drawer"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Marca: o mesmo símbolo nos dois estados (não "pula" ao abrir).
                Row(
                    Modifier.height(56.dp).padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(64.dp), contentAlignment = Alignment.Center) {
                        Image(
                            painterResource(R.drawable.logo_mark),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.width(48.dp).testTag("drawer_mark"),
                        )
                    }
                    // Só o símbolo: o nome e o crédito ficam em Ajustes → Sobre (menu mais limpo).
                    if (open) Spacer(Modifier.width(0.dp).testTag("drawer_open"))
                }
                // Perfil ativo: avatar (menu recolhido) ou avatar + nome; abre "Quem vai jogar?".
                if (profile != null && onSwitchProfile != null) {
                    NavigationDrawerItem(
                        selected = false,
                        // Abre "Meu perfil" (de lá, "Trocar de perfil" volta ao "Quem vai jogar?").
                        onClick = { navController.navigate(com.retroplay.navigation.MyProfileRoute) { launchSingleTop = true } },
                        leadingContent = { com.retroplay.feature.profiles.ProfileAvatar(profile, 24.dp) },
                        modifier = Modifier.height(ItemHeight).testTag("nav_profile"),
                    ) {
                        Text(profile.name, fontSize = androidx.tv.material3.LocalTextStyle.current.fontSize * 0.8f, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(6.dp))
                // Três blocos: achar e jogar; jogar com amigos e trazer jogos; ajustes e sair.
                DrawerGroups.forEachIndexed { g, group ->
                    if (g > 0) Spacer(Modifier.height(GroupGap))
                    group.forEach { dest ->
                        NavigationDrawerItem(
                            selected = dest == current,
                            onClick = {
                                when {
                                    // Início sempre abre do começo: topo da tela, foco no "Jogar" do destaque.
                                    dest == TopLevelDestination.HOME -> navController.navigateHomeFresh()
                                    dest == current && isTopLevelScreen -> contentRequester.requestFocus()
                                    else -> navController.navigateTopLevel(dest)
                                }
                            },
                            leadingContent = { Icon(painterResource(dest.iconRes), contentDescription = null) },
                            modifier = Modifier
                                .height(ItemHeight)
                                .focusRequester(itemRequesters.getValue(dest))
                                .testTag(dest.testTag),
                        ) {
                            Text(stringResource(dest.labelRes), fontSize = androidx.tv.material3.LocalTextStyle.current.fontSize * 0.8f)
                        }
                    }
                }
                // Sair: pede confirmação antes de fechar o app.
                NavigationDrawerItem(
                    selected = false,
                    onClick = { confirmExit = true },
                    leadingContent = { Icon(painterResource(com.retroplay.core.ui.R.drawable.ic_nav_exit), contentDescription = null) },
                    modifier = Modifier.height(ItemHeight).testTag("nav_exit"),
                ) {
                    Text(stringResource(R.string.nav_exit), fontSize = androidx.tv.material3.LocalTextStyle.current.fontSize * 0.8f)
                }
            }
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = CollapsedDrawerWidth)
                .focusRequester(contentRequester)
                // Grupo simples: NÃO usar focusRestorer aqui — ele devolveria o foco a um item
                // da tela anterior (que está saindo da composição) e o foco se perderia.
                .focusGroup()
                .testTag("content"),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(com.retroplay.ui.components.LocalFocusFallbacks provides focusFallbacks) {
            NavHost(
                navController = navController,
                startDestination = HomeRoute,
                // Só a tela nova aparece suavemente; a anterior sai na hora. Antes as duas telas
                // inteiras (cada uma com fundo, capas e degradês) eram desenhadas juntas e
                // semitransparentes durante a troca: o dobro de trabalho justo ao mudar de aba.
                enterTransition = { fadeIn(tween(150)) },
                // Abrindo um jogo pelo cartão, a tela anterior fica parada atrás até a do jogo carregar
                // (a do jogo tem fundo próprio e cobre tudo): sem isso a tela piscava preta.
                exitTransition = {
                    val opening = targetState.destination.hasRoute<GameDetailsRoute>() && !initialState.destination.hasRoute<GameDetailsRoute>()
                    if (opening && com.retroplay.ui.components.FlyingCover.pending()) fadeOut(snap(delayMillis = OpenGameHoldMs)) else fadeOut(snap())
                },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { fadeOut(snap()) },
            ) {
                composable<HomeRoute> {
                    HomeEntry(
                        onOpenTransfer = { navController.navigateTopLevel(TopLevelDestination.TRANSFER) },
                        onOpenConsole = { navController.navigate(ConsoleDetailRoute(it.id.value)) },
                        onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } },
                    )
                }
                composable<com.retroplay.navigation.MagazineRoute> {
                    com.retroplay.feature.magazine.MagazineScreen(
                        onOpenArticle = { navController.navigate(com.retroplay.navigation.ArticleRoute(it)) },
                        onOpenYear = { navController.navigate(com.retroplay.navigation.YearRoute(it)) },
                    )
                }
                composable<com.retroplay.navigation.YearRoute> { entry ->
                    com.retroplay.feature.magazine.YearScreen(
                        entry.toRoute<com.retroplay.navigation.YearRoute>().year,
                        onOpenArticle = { navController.navigate(com.retroplay.navigation.ArticleRoute(it)) },
                    )
                }
                composable<com.retroplay.navigation.ArticleRoute> { entry ->
                    com.retroplay.feature.magazine.ArticleScreen(entry.toRoute<com.retroplay.navigation.ArticleRoute>().id)
                }
                composable<SearchRoute> { SearchScreen(onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } }) }
                composable<LibraryRoute> {
                    com.retroplay.feature.library.LibraryEntry(
                        onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } },
                        onOpenConsole = { navController.navigate(ConsoleDetailRoute(it.id.value)) },
                    )
                }
                composable<ConsoleDetailRoute> { ConsoleEntry(onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } }) }
                composable<GameDetailsRoute>(
                    // Com a capa "voando" do cartão, a tela entra na hora: a transição é a capa
                    // (e o resto da página aparece suave enquanto ela voa).
                    enterTransition = {
                        if (com.retroplay.ui.components.FlyingCover.pending()) androidx.compose.animation.EnterTransition.None
                        else fadeIn(tween(150))
                    },
                ) {
                    GameDetailsEntry(
                        onBack = { navController.popBackStack() },
                        onOpenArticle = { navController.navigate(com.retroplay.navigation.ArticleRoute(it)) },
                        onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) },
                        onOpenSettings = { navController.navigate(GameSettingsRoute(it)) },
                        onFriends = { navController.navigate(com.retroplay.navigation.NetplayRoute(it)) { launchSingleTop = true } },
                    )
                }
                composable<FavoritesRoute> {
                    FavoritesScreen(
                        onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } },
                        onBrowse = { navController.navigateTopLevel(TopLevelDestination.LIBRARY) },
                    )
                }
                composable<TransferRoute> { TransferScreen(onOpenStore = { navController.navigate(com.retroplay.navigation.StoreRoute) }) }
                composable<com.retroplay.navigation.StoreRoute> {
                    com.retroplay.feature.store.StoreScreen(onOpenGame = { navController.navigate(GameDetailsRoute(it)) { launchSingleTop = true } })
                }
                composable<com.retroplay.navigation.NetplayRoute> {
                    com.retroplay.feature.netplay.NetplayScreen(onAddGames = { navController.navigateTopLevel(TopLevelDestination.TRANSFER) })
                }
                composable<com.retroplay.navigation.MediaRoute> { com.retroplay.feature.media.MediaScreen() }
                composable<com.retroplay.navigation.MyProfileRoute> {
                    com.retroplay.feature.profiles.MyProfileEntry(
                        onSwitchProfile = { onSwitchProfile?.invoke() },
                        onOpenGame = { navController.navigate(GameDetailsRoute(it.id)) { launchSingleTop = true } },
                        // Mídia agora mora em "Meu perfil": Voltar volta para o perfil.
                        onOpenMedia = { navController.navigate(com.retroplay.navigation.MediaRoute) { launchSingleTop = true } },
                    )
                }
                composable<SettingsRoute> { SettingsEntry(onOpenTransfer = { navController.navigateTopLevel(TopLevelDestination.TRANSFER) }) }
                composable<GameSettingsRoute> { SettingsEntry(onOpenTransfer = { navController.navigateTopLevel(TopLevelDestination.TRANSFER) }) }
            }
            }
            // Declarado DEPOIS do NavHost para ter prioridade sobre o "voltar" padrão dele.
            // Em telas internas o NavHost cuida do Voltar (volta para a tela anterior).
            BackHandler(enabled = isTopLevelScreen) {
                when {
                    !drawerHasFocus -> { drawerIntent.wanted = true; itemRequesters.getValue(current).requestFocus() }
                    current != TopLevelDestination.HOME -> navController.navigateHomeFresh()
                    // No menu, já na Início: pergunta antes de fechar o app.
                    else -> confirmExit = true
                }
            }
        }
    }
    if (confirmExit) {
        val activity = androidx.activity.compose.LocalActivity.current
        com.retroplay.ui.components.ExitDialog(onConfirm = { confirmExit = false; activity?.finish() }, onDismiss = { confirmExit = false })
    }
}

/** O jogador pediu o menu lateral (← no direcional, Menu ou Voltar); vale só para a próxima entrada. */
private class DrawerIntent {
    var wanted = false
}

/** Início do começo: tira as telas abertas e recria a Início (topo, foco no destaque). */
private fun NavHostController.navigateHomeFresh() {
    navigate(HomeRoute) {
        popUpTo(graph.findStartDestination().id) { inclusive = true }
        launchSingleTop = false
    }
}

private fun NavHostController.navigateTopLevel(dest: TopLevelDestination) {
    navigate(dest.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
