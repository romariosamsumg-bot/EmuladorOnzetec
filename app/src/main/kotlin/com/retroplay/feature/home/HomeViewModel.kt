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
import com.retroplay.diagnostics.GameCrashLog
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.system.CoreDescriptor
import com.retroplay.domain.system.IdentificationStrategy
import com.retroplay.domain.system.SystemId
import com.retroplay.feature.play.LaunchRequest

data class HomeState(
    val hero: Game?,
    val rows: List<HomeRow>,
    val loaded: Boolean,
    /** Miniatura do último save de cada jogo da fileira "Continuar jogando". */
    val continueThumbs: Map<Long, String> = emptyMap(),
    /** "Continuar de onde parei": o save mais recente do último jogo (o destaque), se houver. */
    val resume: SaveSlot? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalog: SystemCatalog,
    private val library: LibraryRepository,
    launcherFactory: PlayLauncher.Factory,
    val phone: PhoneTransfer,
    private val saves: SaveStateStore,
    private val settings: SettingsRepository,
    private val info: com.retroplay.domain.library.GameInfoSource,
    @dagger.hilt.android.qualifiers.ApplicationContext private val app: android.content.Context,
) : ViewModel() {

    /** O jogo fechou sozinho: oferece voltar de onde parou (ou abrir com outro núcleo). */
    private val _crash = kotlinx.coroutines.flow.MutableStateFlow<CrashOffer?>(null)
    private val savesSeen = kotlinx.coroutines.flow.MutableStateFlow(0)
    val crash: StateFlow<CrashOffer?> = _crash

    /** Chamado sempre que a Início aparece (o jogo roda em outro processo e pode ter caído). */
    fun checkCrash() {
        savesSeen.value++
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { GameCrashLog.collect(app) }
            val r = GameCrashLog.pendingRecovery(app) ?: return@launch
            val offer = crashOffer(r, catalog) { sys -> saves.read(sys, r.fileName, SaveSlot.AUTO) != null }
            if (offer == null) GameCrashLog.clearRecovery(app)
            _crash.value = offer
        }
    }

    fun resumeCrashed() {
        val offer = _crash.value ?: return
        dismissCrash()
        val r = offer.recovery
        launcher.play(LaunchRequest(offer.system, offer.core, r.rom, r.fileName, r.title, r.gameId.takeIf { it > 0 }, if (offer.hasSave) SaveSlot.AUTO else null))
    }

    /** Abre com o outro núcleo e guarda a escolha para este jogo (o save de um núcleo não abre no outro). */
    fun openWithOtherCore() {
        val offer = _crash.value ?: return
        val other = offer.otherCore ?: return
        dismissCrash()
        val r = offer.recovery
        viewModelScope.launch {
            settings.set(AppSettings.CORE, ScopeRef.game(GameKey.of(offer.system.id, r.fileName)), other.id)
            launcher.play(LaunchRequest(offer.system, other, r.rom, r.fileName, r.title, r.gameId.takeIf { it > 0 }))
        }
    }

    fun dismissCrash() {
        _crash.value = null
        viewModelScope.launch(Dispatchers.IO) { GameCrashLog.clearRecovery(app) }
    }

    /** Resumo do jogo em foco (Wikipédia, com cache). */
    suspend fun summary(game: Game): com.retroplay.domain.library.GameSummary? {
        val system = game.systemId?.let { catalog.byId(it) } ?: return null
        return runCatching { info.summary(game, system.displayName) }.getOrNull()
    }

    val systems: List<GameSystem> = catalog.all
    val launcher = launcherFactory.create(viewModelScope)

    /** Semente do destaque aleatório: estável durante a sessão. */
    private val heroSeed = System.nanoTime()

    /** Só as configurações que mudam a Início (volume, tema etc. não refazem as fileiras). */
    private val homePrefs = settings.snapshots
        .map { Triple(it.value(AppSettings.HIDE_UNIDENTIFIED), it.value(AppSettings.ROW_ORDER), it.value(AppSettings.HIDDEN_ROWS)) }
        .distinctUntilChanged()

    val state: StateFlow<HomeState> = combine(
            // Gravações que não mudam nenhum jogo (ex.: a busca de fichas marcando o que já tentou)
            // não refazem as fileiras nem releem as miniaturas dos saves.
            library.observeAll().distinctUntilChanged(),
            homePrefs,
        ) { all, (hide, order, hidden) ->
            val games = all.visible(hide)
            val rows = HomeRowsBuilder.build(games, catalog, day = java.time.LocalDate.now().toEpochDay(), editorial = true).arranged(parseRowOrder(order), parseHidden(hidden))
            val thumbs = rows.firstOrNull { it.type == RowType.ContinuePlaying }?.games.orEmpty().mapNotNull { g ->
                val sys = g.systemId ?: return@mapNotNull null
                saves.latest(sys, g.fileName)?.thumbnailPath?.let { g.id to it }
            }.toMap()
            HomeState(HomeRowsBuilder.hero(games, heroSeed), rows, loaded = true, continueThumbs = thumbs)
        }
        // O save é gravado pelo jogo (outro processo) ao sair: relê sempre que a Início aparece.
        .combine(savesSeen) { s, _ ->
            val hero = s.hero?.takeIf { it.lastPlayedAt != null }
            s.copy(resume = hero?.systemId?.let { saves.latest(it, hero.fileName) })
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState(null, emptyList(), loaded = false))

    fun system(game: Game): GameSystem? = game.systemId?.let { catalog.byId(it) }

    /** Jogar pelo destaque: se é o último jogo e tem save, volta exatamente para aquele ponto. */
    fun play(game: Game) {
        val s = state.value
        launcher.play(game, s.resume?.takeIf { s.hero?.id == game.id }?.slot)
    }

    fun toggleFavorite(game: Game) {
        viewModelScope.launch { library.setFavorite(game.id, !game.isFavorite) }
    }
}

/** Oferta de "voltar de onde parou" depois que o jogo fechou sozinho. */
data class CrashOffer(
    val recovery: GameCrashLog.Recovery,
    val system: GameSystem,
    val core: CoreDescriptor,
    /** Há save automático para continuar. */
    val hasSave: Boolean,
    /** Outro núcleo do console (não no Arcade, em que o romset depende do núcleo). */
    val otherCore: CoreDescriptor?,
)

fun crashOffer(r: GameCrashLog.Recovery, catalog: SystemCatalog, hasSave: (SystemId) -> Boolean): CrashOffer? {
    val system = catalog.byId(SystemId(r.system)) ?: return null
    val core = system.cores.firstOrNull { it.id == r.core } ?: system.defaultCore
    val other = if (system.identification == IdentificationStrategy.ARCADE_ROMSET) null else system.cores.firstOrNull { it.id != core.id }
    return CrashOffer(r, system, core, hasSave(system.id), other)
}
