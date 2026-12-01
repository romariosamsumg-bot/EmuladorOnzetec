package com.retroplay.feature.store

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.library.PopularGames
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Um jogo da loja com a situação dele neste aparelho. */
data class StoreItem(val entry: StoreEntry, val download: DownloadState?, val installedGameId: Long?)

sealed interface StoreUi {
    data object Loading : StoreUi
    data object Error : StoreUi
    /** Catálogo vazio: "Em breve". */
    data object Soon : StoreUi
    data class List(
        val items: kotlin.collections.List<StoreItem>,
        /** Consoles que têm jogos no catálogo (para os filtros). */
        val systems: kotlin.collections.List<SystemId>,
        val total: Int,
    ) : StoreUi
}

@HiltViewModel
class StoreViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val store: GameStore,
    library: LibraryRepository,
    private val catalog: SystemCatalog,
) : ViewModel() {

    val query: StateFlow<String> = handle.getStateFlow(KEY_QUERY, "")
    val system: StateFlow<String?> = handle.getStateFlow<String?>(KEY_SYSTEM, null)

    val ui: StateFlow<StoreUi> = combine(store.catalog, store.downloads, library.observeAll(), query, system) { cat, downloads, games, q, sys ->
        when (cat) {
            StoreCatalogState.Loading -> StoreUi.Loading
            StoreCatalogState.Error -> StoreUi.Error
            is StoreCatalogState.Ready -> {
                if (cat.entries.isEmpty()) return@combine StoreUi.Soon
                // Já baixado: há na biblioteca um jogo do mesmo console com o mesmo arquivo.
                val installed = games.filter { it.systemId != null }.associateBy { it.systemId!!.value + "/" + it.fileName.lowercase() }
                val needle = PopularGames.normalize(q)
                val order = catalog.all.map { it.id }
                val systems = cat.entries.map { it.system }.distinct().sortedBy { order.indexOf(it) }
                val items = cat.entries
                    .filter { sys == null || it.system.value == sys }
                    .filter { needle.isEmpty() || PopularGames.normalize(it.title + " " + it.author).contains(needle) }
                    .sortedBy { it.title.lowercase() }
                    .map { StoreItem(it, downloads[it.id], installed[it.system.value + "/" + it.fileName.lowercase()]?.id) }
                StoreUi.List(items, systems, cat.entries.size)
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StoreUi.Loading)

    init { store.refresh() }

    fun refresh() = store.refresh()
    fun download(e: StoreEntry) = store.download(e)
    fun cancel(e: StoreEntry) = store.cancel(e)
    fun setQuery(q: String) { handle[KEY_QUERY] = q.take(40) }
    fun type(c: String) = setQuery(query.value + c)
    fun backspace() = setQuery(query.value.dropLast(1))
    fun setSystem(id: String?) { handle[KEY_SYSTEM] = id }

    private companion object {
        const val KEY_QUERY = "q"
        const val KEY_SYSTEM = "sys"
    }
}
