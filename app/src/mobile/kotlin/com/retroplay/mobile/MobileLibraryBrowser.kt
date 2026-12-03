package com.retroplay.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.library.LibraryBrowser
import com.retroplay.domain.library.LibraryPage
import com.retroplay.domain.library.LibraryQuery
import com.retroplay.domain.library.LibrarySort
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.library.LibraryTab
import com.retroplay.feature.library.LibraryViewModel
import com.retroplay.feature.library.decadeLabel
import com.retroplay.feature.library.developerLabel
import com.retroplay.feature.library.genreLabel
import com.retroplay.feature.library.sortLabel
import com.retroplay.feature.library.yearCount
import kotlinx.coroutines.launch
import java.text.NumberFormat
import com.retroplay.core.ui.R as UiR

/** Biblioteca do celular: abas "Todos os jogos" (filtros em folhas que sobem) e "Consoles". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileLibraryBrowser(nav: MobileNav, viewModel: LibraryViewModel = hiltViewModel()) {
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val page by viewModel.page.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_library)) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().testTag("screen_biblioteca")) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                Tab(
                    selected = tab == LibraryTab.GAMES, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant, onClick = { viewModel.setTab(LibraryTab.GAMES) },
                    text = { Text(stringResource(R.string.lib_tab_games)) }, modifier = Modifier.testTag("lib_tab_games"),
                )
                Tab(
                    selected = tab == LibraryTab.CONSOLES, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant, onClick = { viewModel.setTab(LibraryTab.CONSOLES) },
                    text = { Text(stringResource(R.string.lib_tab_consoles)) }, modifier = Modifier.testTag("lib_tab_consoles"),
                )
            }
            when (tab) {
                LibraryTab.CONSOLES -> MobileConsolesGrid(nav)
                LibraryTab.GAMES -> page?.let { MobileLibraryGames(nav, it, query, viewModel) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileLibraryGames(nav: MobileNav, page: LibraryPage, query: LibraryQuery, vm: LibraryViewModel) {
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val nf = remember { NumberFormat.getIntegerInstance() }
    // Voltar com filtros: primeiro limpa os filtros.
    BackHandler(enabled = query.hasFilters) { vm.clearFilters() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp).testTag("lib_filters"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fun label(base: String, n: Int) = if (n == 0) base else "$base · $n"
            // "Limpar" primeiro: na tela estreita do celular ele ficaria escondido no fim da fileira.
            if (query.hasFilters) Pill(stringResource(R.string.lib_clear), "lib_f_clear", false, leading = R.drawable.ic_gm_close) { vm.clearFilters() }
            Pill(sortLabel(query.sort), "lib_f_sort", false, leading = R.drawable.ic_ui_sort, trailing = R.drawable.ic_ui_dropdown) { sheet = "sort" }
            Pill(label(stringResource(R.string.lib_f_console), query.systems.size), "lib_f_console", query.systems.isNotEmpty()) { sheet = "console" }
            Pill(label(stringResource(R.string.lib_f_year), query.yearCount), "lib_f_year", query.yearCount > 0) { sheet = "year" }
            Pill(label(stringResource(R.string.lib_f_genre), query.genres.size), "lib_f_genre", query.genres.isNotEmpty()) { sheet = "genre" }
            Pill(label(stringResource(R.string.lib_f_dev), query.developers.size), "lib_f_dev", query.developers.isNotEmpty()) { sheet = "dev" }
            Pill(stringResource(R.string.lib_f_fav), "lib_f_fav", query.favorites, leading = R.drawable.ic_ui_heart) { vm.toggleFavorites() }
        }
        Caption(
            stringResource(R.string.lib_count, nf.format(page.games.size), nf.format(page.total)),
            Modifier.padding(start = 16.dp, bottom = 2.dp).testTag("lib_count"),
        )
        when {
            page.total == 0 -> EmptyState(
                UiR.drawable.ic_nav_library, stringResource(R.string.search_empty_library), null,
                action = stringResource(R.string.mobile_add_games), onAction = nav::library, tag = "lib_empty",
            )
            page.games.isEmpty() -> EmptyState(
                UiR.drawable.ic_nav_library, stringResource(R.string.lib_none), null,
                action = stringResource(R.string.lib_clear_filters), onAction = vm::clearFilters, tag = "lib_empty",
            )
            else -> Box(Modifier.weight(1f)) {
                GameGrid(
                    page.games, onOpen = { nav.game(it.id) }, state = grid,
                    endPadding = if (page.letters.size > 1) 36.dp else 16.dp,
                    modifier = Modifier.testTag("lib_grid"),
                )
                if (page.letters.size > 1) {
                    LetterRail(page.letters.keys.toList(), Modifier.align(Alignment.CenterEnd)) { c ->
                        page.letters[c]?.let { scope.launch { grid.scrollToItem(it) } }
                    }
                }
            }
        }
    }

    if (sheet != null) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        fun close() { scope.launch { state.hide() }.invokeOnCompletion { sheet = null } }
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, modifier = Modifier.testTag("lib_sheet_$sheet")) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                when (sheet) {
                    "sort" -> {
                        SheetTitle(stringResource(R.string.lib_sort, ""))
                        LibrarySort.entries.forEach { s ->
                            ListItem(
                                headlineContent = { Text(sortLabel(s)) },
                                leadingContent = { RadioButton(selected = s == query.sort, onClick = null) },
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                modifier = Modifier.testTag("lib_sort_${s.name}").clickableRow { vm.setSort(s); close() },
                            )
                        }
                    }
                    "console" -> FilterSheet(stringResource(R.string.lib_f_console), page, { vm.clearSystems() }, ::close) {
                        items(page.facets.systems, key = { it.value.value }) { o ->
                            CheckRow(SystemRegistry.byId(o.value)?.displayName ?: o.value.value, o.count, o.value.value in query.systems, "lib_opt_${o.value.value}") { vm.toggleSystem(o.value.value) }
                        }
                    }
                    "year" -> FilterSheet(stringResource(R.string.lib_f_year), page, { vm.clearYears() }, ::close) {
                        page.facets.decades.forEach { d ->
                            item(key = "d${d.value}") {
                                CheckRow(decadeLabel(d.value), d.count, d.value in query.decades, "lib_opt_d${d.value}") { vm.toggleDecade(d.value) }
                            }
                            page.facets.years.filter { it.value / 10 * 10 == d.value }.forEach { y ->
                                item(key = "y${y.value}") {
                                    CheckRow(y.value.toString(), y.count, y.value in query.years || d.value in query.decades, "lib_opt_y${y.value}", indent = true) { vm.toggleYear(y.value) }
                                }
                            }
                        }
                    }
                    "genre" -> FilterSheet(stringResource(R.string.lib_f_genre), page, { vm.clearGenres() }, ::close) {
                        items(page.facets.genres, key = { "g" + it.value }) { o ->
                            CheckRow(genreLabel(o.value), o.count, o.value in query.genres, "lib_opt_g_${o.value.ifEmpty { "unknown" }}") { vm.toggleGenre(o.value) }
                        }
                    }
                    "dev" -> {
                        // Lista longa: busca pelo nome com o teclado do celular.
                        var text by rememberSaveable { mutableStateOf("") }
                        val shown = page.facets.developers.filter { text.isBlank() || it.value.contains(text.trim(), ignoreCase = true) }
                        FilterSheet(stringResource(R.string.lib_f_dev), page, { vm.clearDevelopers() }, ::close, top = {
                            OutlinedTextField(
                                value = text, onValueChange = { text = it.take(30) }, singleLine = true,
                                placeholder = { Text(stringResource(R.string.search_hint)) },
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("lib_dev_search"),
                            )
                        }) {
                            items(shown, key = { "dev_" + it.value }) { o ->
                                CheckRow(developerLabel(o.value), o.count, o.value in query.developers, "lib_opt_dev_${o.value.ifEmpty { "unknown" }}") { vm.toggleDeveloper(o.value) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

/** Folha de filtro: título com "Todos", a lista (com contagens) e o botão "Ver N jogos". */
@Composable
private fun FilterSheet(
    title: String,
    page: LibraryPage,
    onAll: () -> Unit,
    onDone: () -> Unit,
    top: (@Composable () -> Unit)? = null,
    options: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SheetTitle(title) }
        TextButton(onClick = onAll, modifier = Modifier.testTag("lib_opt_all")) { Text(stringResource(R.string.lib_all)) }
    }
    top?.invoke()
    LazyColumn(Modifier.heightIn(max = 420.dp)) { options() }
    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("lib_opt_done")) {
        Text(stringResource(R.string.lib_show_results, NumberFormat.getIntegerInstance().format(page.games.size)))
    }
}

@Composable
private fun CheckRow(text: String, count: Int, checked: Boolean, tag: String, indent: Boolean = false, onToggle: () -> Unit) {
    ListItem(
        headlineContent = { Text(text, maxLines = 1) },
        trailingContent = { Text(count.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.padding(start = if (indent) 24.dp else 0.dp).testTag(tag).clickableRow(onToggle),
    )
}

@Composable
private fun Pill(text: String, tag: String, active: Boolean, leading: Int? = null, trailing: Int? = null, onClick: () -> Unit) {
    FilterChip(
        selected = active, onClick = onClick, label = { Text(text, maxLines = 1) },
        leadingIcon = leading?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } },
        trailingIcon = trailing?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } },
        shape = RoundedCornerShape(20.dp),
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.testTag(tag),
    )
}

/** Coluna de letras na borda: tocar ou arrastar o dedo pula a grade para a letra. */
@Composable
private fun LetterRail(letters: List<Char>, modifier: Modifier = Modifier, onLetter: (Char) -> Unit) {
    var current by remember { mutableStateOf<Char?>(null) }
    var height by remember { mutableStateOf(1) }
    fun pick(y: Float) {
        val i = (y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val c = letters[i]
        if (c != current) { current = c; onLetter(c) }
    }
    Row(modifier.fillMaxHeight().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Letra grande ao lado enquanto o dedo está na coluna.
        Box(Modifier.size(56.dp)) {
            current?.let { c ->
                Box(
                    Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Text(c.toString(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Column(
            Modifier
                .width(28.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (current != null) 0.9f else 0.5f))
                .onSizeChanged { height = it.height }
                .pointerInput(letters) {
                    detectVerticalDragGestures(
                        onDragStart = { pick(it.y) },
                        onDragEnd = { current = null },
                        onDragCancel = { current = null },
                    ) { change, _ -> pick(change.position.y) }
                }
                .pointerInput(letters) { detectTapGestures(onPress = { pick(it.y); tryAwaitRelease(); current = null }) }
                .testTag("lib_letters"),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            letters.forEach { c ->
                Text(
                    c.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (c == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lib_letter_$c"),
                )
            }
        }
    }
}
