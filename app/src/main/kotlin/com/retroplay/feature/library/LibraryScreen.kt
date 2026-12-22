package com.retroplay.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.core.ui.theme.AnimationLevel
import com.retroplay.core.ui.theme.LocalRetroUiPrefs
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.LibraryBrowser
import com.retroplay.domain.library.LibraryPage
import com.retroplay.domain.library.LibraryQuery
import com.retroplay.domain.library.LibrarySort
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.consoles.ConsolesEntry
import com.retroplay.feature.home.Backdrop
import com.retroplay.feature.home.rememberPivot
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.ui.components.GameCard
import com.retroplay.ui.components.RestoreOrInitialFocus
import com.retroplay.ui.components.rememberFocus
import com.retroplay.ui.components.rememberFocusMemory
import com.retroplay.ui.components.requestFocusSoon
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * Biblioteca da TV: aba "Todos os jogos" (com filtros), aba "Consoles" (a tela de consoles) e aba
 * "Favoritos" (que saiu do menu lateral e mora aqui).
 */
@Composable
fun LibraryEntry(
    onOpenGame: (Game) -> Unit,
    onOpenConsole: (GameSystem) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val page by viewModel.page.collectAsStateWithLifecycle()
    // Aba Favoritos: só da TV (o celular tem a sua própria Biblioteca), por isso fica aqui.
    var favorites by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag("screen_library")) {
        Row(
            Modifier.padding(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.nav_library), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 20.dp))
            Chip(stringResource(R.string.lib_tab_games), "lib_tab_games", active = !favorites && tab == LibraryTab.GAMES) {
                favorites = false
                viewModel.setTab(LibraryTab.GAMES)
            }
            Chip(stringResource(R.string.lib_tab_consoles), "lib_tab_consoles", active = !favorites && tab == LibraryTab.CONSOLES) {
                favorites = false
                viewModel.setTab(LibraryTab.CONSOLES)
            }
            Chip(stringResource(R.string.nav_favorites), "lib_tab_favorites", active = favorites) { favorites = true }
        }
        when {
            favorites -> com.retroplay.feature.favorites.FavoritesScreen(
                onOpenGame = onOpenGame,
                onBrowse = { favorites = false; viewModel.setTab(LibraryTab.GAMES) },
                header = false,
            )
            tab == LibraryTab.CONSOLES -> ConsolesEntry(onOpenConsole = onOpenConsole, header = false)
            else -> page?.let { LibraryGames(it, query, viewModel, onOpenGame) }
        }
    }
}

@Composable
private fun LibraryGames(page: LibraryPage, query: LibraryQuery, vm: LibraryViewModel, onOpenGame: (Game) -> Unit) {
    val memory = rememberFocusMemory()
    val firstChip = remember { FocusRequester() }
    RestoreOrInitialFocus(memory, firstChip)
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val animations = LocalRetroUiPrefs.current.animations

    // Fundo com a arte do jogo em foco (troca depois de o foco parar).
    var focused by remember { mutableStateOf<Game?>(null) }
    var shown by remember { mutableStateOf<Game?>(null) }
    LaunchedEffect(focused?.id) {
        if (shown != null && animations != AnimationLevel.DESLIGADAS) kotlinx.coroutines.delay(280)
        shown = focused
    }

    fun focusTop() = scope.launch {
        grid.scrollToItem(0)
        firstChip.requestFocusSoon()
    }

    // Voltar em degraus: 1º limpa os filtros; 2º volta ao topo; depois, o app (menu).
    BackHandler(enabled = query.hasFilters || grid.firstVisibleItemIndex > 0) {
        if (query.hasFilters) vm.clearFilters() else focusTop()
    }

    val nf = remember { NumberFormat.getIntegerInstance() }
    Box(Modifier.fillMaxSize()) {
        Backdrop(shown, shown?.systemId?.let { SystemRegistry.byId(it) })
        Column(Modifier.fillMaxSize()) {
            FilterBar(query, page, vm, firstChip, memory) { dialog = it }
            Text(
                stringResource(R.string.lib_count, nf.format(page.games.size), nf.format(page.total)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 48.dp, top = 2.dp).testTag("lib_count"),
            )
            if (page.games.isEmpty()) {
                Column(Modifier.padding(start = 48.dp, top = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        stringResource(if (page.total == 0) R.string.search_empty_library else R.string.lib_none),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag("lib_empty"),
                    )
                    if (query.hasFilters) Chip(stringResource(R.string.lib_clear_filters), "lib_empty_clear") { vm.clearFilters() }
                }
                return@Column
            }
            Row(Modifier.weight(1f)) {
                // Foco fixo: a linha em foco fica no alto da grade, a de baixo aparece em seguida.
                CompositionLocalProvider(LocalBringIntoViewSpec provides rememberPivot(14.dp)) {
                    LazyVerticalGrid(
                        state = grid,
                        columns = GridCells.Adaptive(128.dp * LocalRetroUiPrefs.current.cardScale),
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag("lib_grid"),
                        contentPadding = PaddingValues(start = 48.dp, end = 12.dp, top = 10.dp, bottom = 160.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(page.games, key = { it.id }, contentType = { "game" }) { game ->
                            val system = game.systemId?.let { SystemRegistry.byId(it) } ?: return@items
                            GameCard(
                                system = system, game = game, title = game.title, width = 128.dp, uniform = true,
                                onClick = { onOpenGame(game) },
                                cardModifier = Modifier.onFocusChanged { if (it.isFocused) focused = game }.rememberFocus(memory, "lib_${game.id}"),
                                testTag = "lib_${game.id}",
                            )
                        }
                    }
                }
                if (page.letters.size > 1) {
                    // Índice de letras: escolher uma letra pula a grade para o primeiro jogo dela.
                    LazyColumn(
                        Modifier.width(56.dp).fillMaxHeight().testTag("lib_letters"),
                        contentPadding = PaddingValues(top = 10.dp, bottom = 40.dp, end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        items(page.letters.entries.toList(), key = { it.key }) { (letter, index) ->
                            Chip(letter.toString(), "lib_letter_$letter", compact = true) {
                                scope.launch {
                                    grid.scrollToItem(index)
                                    memory.requester("lib_${page.games[index].id}").requestFocusSoon()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (dialog) {
        "sort" -> SettingsDialog("lib_dialog_sort", stringResource(R.string.lib_sort, ""), { dialog = null }) {
            items(LibrarySort.entries) { s ->
                DialogOption(sortLabel(s), "lib_sort_${s.name}", selected = s == query.sort) { vm.setSort(s); dialog = null }
            }
        }
        "console" -> FilterDialog("console", stringResource(R.string.lib_f_console), { dialog = null }, { vm.clearSystems() }, query.systems.isEmpty()) {
            items(page.facets.systems, key = { it.value.value }) { o ->
                val name = SystemRegistry.byId(o.value)?.displayName ?: o.value.value
                DialogOption("$name (${o.count})", "lib_opt_${o.value.value}", selected = o.value.value in query.systems) { vm.toggleSystem(o.value.value) }
            }
        }
        "year" -> FilterDialog("year", stringResource(R.string.lib_f_year), { dialog = null }, { vm.clearYears() }, query.yearCount == 0) {
            page.facets.decades.forEach { d ->
                item(key = "d${d.value}") {
                    DialogOption("${decadeLabel(d.value)} (${d.count})", "lib_opt_d${d.value}", selected = d.value in query.decades) { vm.toggleDecade(d.value) }
                }
                page.facets.years.filter { it.value / 10 * 10 == d.value }.forEach { y ->
                    item(key = "y${y.value}") {
                        DialogOption(
                            "      ${y.value} (${y.count})", "lib_opt_y${y.value}",
                            selected = y.value in query.years || d.value in query.decades,
                        ) { vm.toggleYear(y.value) }
                    }
                }
            }
        }
        "genre" -> FilterDialog("genre", stringResource(R.string.lib_f_genre), { dialog = null }, { vm.clearGenres() }, query.genres.isEmpty()) {
            items(page.facets.genres, key = { "g" + it.value }) { o ->
                DialogOption("${genreLabel(o.value)} (${o.count})", "lib_opt_g_${o.value.ifEmpty { "unknown" }}", selected = o.value in query.genres) { vm.toggleGenre(o.value) }
            }
        }
        "dev" -> DeveloperDialog(page, query, vm) { dialog = null }
    }
}

/** Barra de filtros: Ordenar · Console · Ano · Estilo · Empresa · Favoritos · Limpar, e os filtros ativos com ✕. */
@Composable
private fun FilterBar(
    query: LibraryQuery,
    page: LibraryPage,
    vm: LibraryViewModel,
    firstChip: FocusRequester,
    memory: com.retroplay.ui.components.FocusMemory,
    open: (String) -> Unit,
) {
    fun label(base: String, n: Int) = if (n == 0) "$base ▾" else "$base · $n ▾"
    LazyRow(
        Modifier.testTag("lib_filters"),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "sort") {
            Chip(stringResource(R.string.lib_sort, sortLabel(query.sort)) + " ▾", "lib_f_sort", modifier = Modifier.focusRequester(firstChip).rememberFocus(memory, "f_sort")) { open("sort") }
        }
        item(key = "console") { Chip(label(stringResource(R.string.lib_f_console), query.systems.size), "lib_f_console", query.systems.isNotEmpty(), Modifier.rememberFocus(memory, "f_console")) { open("console") } }
        item(key = "year") { Chip(label(stringResource(R.string.lib_f_year), query.yearCount), "lib_f_year", query.yearCount > 0, Modifier.rememberFocus(memory, "f_year")) { open("year") } }
        item(key = "genre") { Chip(label(stringResource(R.string.lib_f_genre), query.genres.size), "lib_f_genre", query.genres.isNotEmpty(), Modifier.rememberFocus(memory, "f_genre")) { open("genre") } }
        item(key = "dev") { Chip(label(stringResource(R.string.lib_f_dev), query.developers.size), "lib_f_dev", query.developers.isNotEmpty(), Modifier.rememberFocus(memory, "f_dev")) { open("dev") } }
        item(key = "fav") {
            Chip("♥ " + stringResource(R.string.lib_f_fav) + " (${page.facets.favorites})", "lib_f_fav", query.favorites, Modifier.rememberFocus(memory, "f_fav")) { vm.toggleFavorites() }
        }
        if (query.hasFilters) {
            item(key = "clear") { Chip("✕ " + stringResource(R.string.lib_clear), "lib_f_clear", modifier = Modifier.rememberFocus(memory, "f_clear")) { vm.clearFilters() } }
        }
    }
    // Filtros ativos: cada um é uma etiqueta acesa; tocar nela tira o filtro.
    if (query.hasFilters) {
        data class Tag(val key: String, val text: String, val remove: () -> Unit)
        val active = buildList {
            query.systems.forEach { id -> add(Tag(id, SystemRegistry.byId(com.retroplay.domain.system.SystemId(id))?.displayName ?: id) { vm.toggleSystem(id) }) }
            query.decades.sorted().forEach { d -> add(Tag("d$d", decadeLabel(d)) { vm.toggleDecade(d) }) }
            query.years.sorted().forEach { y -> add(Tag("y$y", y.toString()) { vm.toggleYear(y) }) }
            query.genres.forEach { g -> add(Tag("g_${g.ifEmpty { "unknown" }}", genreLabel(g)) { vm.toggleGenre(g) }) }
            query.developers.forEach { d -> add(Tag("dev_${d.ifEmpty { "unknown" }}", developerLabel(d)) { vm.toggleDeveloper(d) }) }
        }
        LazyRow(
            Modifier.testTag("lib_active"),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(active, key = { it.key }) { t ->
                Chip("${t.text}  ✕", "lib_active_${t.key}", active = true, compact = true, onClick = t.remove)
            }
        }
    }
}

/** Diálogo de filtro com várias escolhas: "Todos" no topo e "Pronto" no fim. */
@Composable
private fun FilterDialog(
    kind: String,
    title: String,
    onDismiss: () -> Unit,
    onAll: () -> Unit,
    allSelected: Boolean,
    options: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val first = com.retroplay.ui.components.rememberInitialFocus()
    SettingsDialog("lib_dialog_$kind", title, onDismiss) {
        item(key = "all") { DialogOption(stringResource(R.string.lib_all), "lib_opt_all", Modifier.focusRequester(first), selected = allSelected, onClick = onAll) }
        options()
        item(key = "done") { DialogOption(stringResource(R.string.lib_done), "lib_opt_done", onClick = onDismiss) }
    }
}

/** Empresas: lista longa, com uma fileira de letras no topo para achar rápido pelo controle. */
@Composable
private fun DeveloperDialog(page: LibraryPage, query: LibraryQuery, vm: LibraryViewModel, onDismiss: () -> Unit) {
    var letter by rememberSaveable { mutableStateOf<Char?>(null) }
    val letters = remember(page.facets.developers) {
        page.facets.developers.filter { it.value != LibraryBrowser.UNKNOWN }.map { LibraryBrowser.letterOf(it.value) }.distinct().sorted()
    }
    val shown = page.facets.developers.filter { letter == null || (it.value != LibraryBrowser.UNKNOWN && LibraryBrowser.letterOf(it.value) == letter) }
    FilterDialog("dev", stringResource(R.string.lib_f_dev), onDismiss, { vm.clearDevelopers() }, query.developers.isEmpty()) {
        item(key = "letters") {
            LazyRow(Modifier.testTag("lib_dev_letters"), horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                item { Chip(stringResource(R.string.lib_letter_all), "lib_dev_letter_all", active = letter == null, compact = true) { letter = null } }
                items(letters) { c -> Chip(c.toString(), "lib_dev_letter_$c", active = letter == c, compact = true) { letter = c } }
            }
        }
        items(shown, key = { "dev_" + it.value }) { o ->
            DialogOption("${developerLabel(o.value)} (${o.count})", "lib_opt_dev_${o.value.ifEmpty { "unknown" }}", selected = o.value in query.developers) { vm.toggleDeveloper(o.value) }
        }
    }
}

/** Botão em pílula da Biblioteca (filtros, abas, letras). */
@Composable
internal fun Chip(
    text: String,
    tag: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val c = MaterialTheme.colorScheme
    com.retroplay.ui.tv.Surface(
        onClick = onClick,
        modifier = modifier.testTag(tag),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) c.primary.copy(alpha = 0.28f) else c.surfaceVariant.copy(alpha = 0.75f),
            contentColor = c.onSurface,
            focusedContainerColor = if (active) c.primary else c.onSurface,
            focusedContentColor = if (active) c.onPrimary else c.surface,
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (active) Border(BorderStroke(1.5.dp, c.primary), shape = shape) else Border.None,
        ),
    ) {
        Box(
            Modifier.padding(horizontal = if (compact) 10.dp else 16.dp, vertical = if (compact) 5.dp else 8.dp).widthIn(min = if (compact) 16.dp else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
