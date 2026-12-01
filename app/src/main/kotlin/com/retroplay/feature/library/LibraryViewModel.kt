package com.retroplay.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.R
import com.retroplay.domain.library.LibraryBrowser
import com.retroplay.domain.library.LibraryPage
import com.retroplay.domain.library.LibraryQuery
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.library.LibrarySort
import com.retroplay.domain.library.visible
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.domain.system.SystemCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Aba aberta na Biblioteca. */
enum class LibraryTab { GAMES, CONSOLES }

/**
 * Biblioteca: todos os jogos com filtros (console, ano, estilo, empresa, favoritos) e ordem.
 * Os filtros e a aba ficam guardados enquanto o app está aberto (voltar de um jogo encontra tudo
 * como estava) — inclusive se o Android recriar a tela.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    library: LibraryRepository,
    settings: SettingsRepository,
    private val catalog: SystemCatalog,
) : ViewModel() {

    private val _query = MutableStateFlow(restore())
    val query: StateFlow<LibraryQuery> = _query.asStateFlow()

    val tab: StateFlow<LibraryTab> = handle.getStateFlow(KEY_TAB, LibraryTab.GAMES)

    /** null enquanto carrega. */
    val page: StateFlow<LibraryPage?> = combine(library.observeAll(), _query, settings.snapshots) { all, q, snap ->
        LibraryBrowser.page(all.visible(snap.value(AppSettings.HIDE_UNIDENTIFIED)), q, catalog.all.map { it.id })
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setTab(t: LibraryTab) { handle[KEY_TAB] = t }

    fun update(change: (LibraryQuery) -> LibraryQuery) {
        val q = change(_query.value)
        _query.value = q
        save(q)
    }

    fun setSort(s: LibrarySort) = update { it.copy(sort = s) }
    fun toggleSystem(id: String) = update { it.copy(systems = it.systems.toggle(id)) }
    fun toggleDecade(d: Int) = update { q ->
        // Escolher a década inteira tira os anos soltos dela (ficariam repetidos).
        q.copy(decades = q.decades.toggle(d), years = q.years.filterNot { it / 10 * 10 == d }.toSet())
    }
    fun toggleYear(y: Int) = update { q -> q.copy(years = q.years.toggle(y), decades = q.decades - (y / 10 * 10)) }
    fun toggleGenre(g: String) = update { it.copy(genres = it.genres.toggle(g)) }
    fun toggleDeveloper(d: String) = update { it.copy(developers = it.developers.toggle(d)) }
    fun toggleFavorites() = update { it.copy(favorites = !it.favorites) }
    fun clearSystems() = update { it.copy(systems = emptySet()) }
    fun clearYears() = update { it.copy(decades = emptySet(), years = emptySet()) }
    fun clearGenres() = update { it.copy(genres = emptySet()) }
    fun clearDevelopers() = update { it.copy(developers = emptySet()) }
    /** Limpa os filtros (a ordem escolhida fica). */
    fun clearFilters() = update { LibraryQuery(sort = it.sort) }

    private fun <T> Set<T>.toggle(v: T) = if (v in this) this - v else this + v

    private fun save(q: LibraryQuery) {
        handle[KEY_SORT] = q.sort.name
        handle[KEY_SYSTEMS] = ArrayList(q.systems)
        handle[KEY_DECADES] = q.decades.toIntArray()
        handle[KEY_YEARS] = q.years.toIntArray()
        handle[KEY_GENRES] = ArrayList(q.genres)
        handle[KEY_DEVS] = ArrayList(q.developers)
        handle[KEY_FAV] = q.favorites
    }

    private fun restore() = LibraryQuery(
        sort = handle.get<String>(KEY_SORT)?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() } ?: LibrarySort.AZ,
        systems = handle.get<ArrayList<String>>(KEY_SYSTEMS)?.toSet().orEmpty(),
        decades = handle.get<IntArray>(KEY_DECADES)?.toSet().orEmpty(),
        years = handle.get<IntArray>(KEY_YEARS)?.toSet().orEmpty(),
        genres = handle.get<ArrayList<String>>(KEY_GENRES)?.toSet().orEmpty(),
        developers = handle.get<ArrayList<String>>(KEY_DEVS)?.toSet().orEmpty(),
        favorites = handle.get<Boolean>(KEY_FAV) ?: false,
    )

    private companion object {
        const val KEY_TAB = "tab"
        const val KEY_SORT = "sort"
        const val KEY_SYSTEMS = "systems"
        const val KEY_DECADES = "decades"
        const val KEY_YEARS = "years"
        const val KEY_GENRES = "genres"
        const val KEY_DEVS = "devs"
        const val KEY_FAV = "fav"
    }
}

/** Filtros com quantidade de itens escolhidos (para os botões: "Console (2)"). */
val LibraryQuery.yearCount: Int get() = decades.size + years.size

/** Nome de cada ordem. */
@Composable
fun sortLabel(s: LibrarySort): String = stringResource(
    when (s) {
        LibrarySort.AZ -> R.string.lib_sort_az
        LibrarySort.ZA -> R.string.lib_sort_za
        LibrarySort.NEWEST -> R.string.lib_sort_newest
        LibrarySort.OLDEST -> R.string.lib_sort_oldest
        LibrarySort.MOST_PLAYED -> R.string.lib_sort_most_played
        LibrarySort.RECENT -> R.string.lib_sort_recent
    },
)

/** "Anos 90", "1994", "Sem informação". */
@Composable
fun decadeLabel(d: Int): String =
    when {
        d == LibraryBrowser.UNKNOWN_YEAR -> stringResource(R.string.lib_unknown)
        d >= 2000 -> stringResource(R.string.lib_decade_full, d)
        else -> stringResource(R.string.lib_decade, d % 100)
    }

/** Estilo traduzido (as chaves vêm de [LibraryBrowser.genreKey]). */
@Composable
fun genreLabel(key: String): String = stringResource(
    when (key) {
        LibraryBrowser.UNKNOWN -> R.string.lib_unknown
        "platform" -> R.string.genre_platform
        "action" -> R.string.genre_action
        "sports" -> R.string.genre_sports
        "racing" -> R.string.genre_racing
        "puzzle" -> R.string.genre_puzzle
        "rpg" -> R.string.genre_rpg
        "shooter" -> R.string.genre_shooter
        "fighting" -> R.string.genre_fighting
        "beatemup" -> R.string.genre_beatemup
        "adventure" -> R.string.genre_adventure
        "strategy" -> R.string.genre_strategy
        "simulation" -> R.string.genre_simulation
        "board" -> R.string.genre_board
        "pinball" -> R.string.genre_pinball
        "compilation" -> R.string.genre_compilation
        "educational" -> R.string.genre_educational
        "music" -> R.string.genre_music
        else -> R.string.genre_other
    },
)

@Composable
fun developerLabel(d: String): String = if (d == LibraryBrowser.UNKNOWN) stringResource(R.string.lib_unknown) else d
