package com.retroplay.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.HomeRow
import com.retroplay.domain.library.HomeRowsBuilder
import com.retroplay.domain.library.RowType
import com.retroplay.data.saves.SaveStateStore
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.feature.play.PlayLauncher
import com.retroplay.domain.transfer.PhoneTransfer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import com.retroplay.domain.library.arranged
import com.retroplay.domain.library.visible
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.feature.settings.parseHidden
import com.retroplay.feature.settings.parseRowOrder
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeState(
    val hero: Game?,
    val rows: List<HomeRow>,
    val loaded: Boolean,
    /** Miniatura do último save de cada jogo da fileira "Continuar jogando". */
    val continueThumbs: Map<Long, String> = emptyMap(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalog: SystemCatalog,
    private val library: LibraryRepository,
    launcherFactory: PlayLauncher.Factory,
    val phone: PhoneTransfer,
    private val saves: SaveStateStore,
    settings: SettingsRepository,
    private val info: com.retroplay.domain.library.GameInfoSource,
) : ViewModel() {

    /** Resumo do jogo em foco (Wikipédia, com cache). */
    suspend fun summary(game: Game): com.retroplay.domain.library.GameSummary? {
        val system = game.systemId?.let { catalog.byId(it) } ?: return null
        return runCatching { info.summary(game.title, system.displayName) }.getOrNull()
    }

    val systems: List<GameSystem> = catalog.all
    val launcher = launcherFactory.create(viewModelScope)

    /** Semente do destaque aleatório: estável durante a sessão. */
    private val heroSeed = System.nanoTime()

    /** Só as configurações que mudam a Início (volume, tema etc. não refazem as fileiras). */
    private val homePrefs = settings.snapshots
        .map { Triple(it.value(AppSettings.HIDE_UNIDENTIFIED), it.value(AppSettings.ROW_ORDER), it.value(AppSettings.HIDDEN_ROWS)) }
        .distinctUntilChanged()

    val state: StateFlow<HomeState> = combine(library.observeAll(), homePrefs) { all, (hide, order, hidden) ->
            val games = all.visible(hide)
            val rows = HomeRowsBuilder.build(games, catalog, day = java.time.LocalDate.now().toEpochDay()).arranged(parseRowOrder(order), parseHidden(hidden))
            val thumbs = rows.firstOrNull { it.type == RowType.ContinuePlaying }?.games.orEmpty().mapNotNull { g ->
                val sys = g.systemId ?: return@mapNotNull null
                saves.latest(sys, g.fileName)?.thumbnailPath?.let { g.id to it }
            }.toMap()
            HomeState(HomeRowsBuilder.hero(games, heroSeed), rows, loaded = true, continueThumbs = thumbs)
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState(null, emptyList(), loaded = false))

    fun system(game: Game): GameSystem? = game.systemId?.let { catalog.byId(it) }

    fun play(game: Game) = launcher.play(game)

    fun toggleFavorite(game: Game) {
        viewModelScope.launch { library.setFavorite(game.id, !game.isFavorite) }
    }
}
