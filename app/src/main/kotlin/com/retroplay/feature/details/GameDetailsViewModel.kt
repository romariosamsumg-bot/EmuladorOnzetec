package com.retroplay.feature.details

import com.retroplay.domain.library.DiscImages
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.DeleteResult
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.library.visible
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.feature.play.PlayLauncher
import com.retroplay.navigation.GameDetailsRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.retroplay.data.saves.SaveStateStore
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ConsoleSettings
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.Ps2Tuning
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.domain.settings.SettingsRepository
import javax.inject.Inject

/** null = carregando; Missing = o jogo não existe mais. */
sealed interface DetailsState {
    data object Loading : DetailsState
    data object Missing : DetailsState
    data class Ready(val game: Game, val system: GameSystem, val latestSave: SaveSlot? = null) : DetailsState
}

@HiltViewModel
class GameDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
    private val catalog: SystemCatalog,
    launcherFactory: PlayLauncher.Factory,
    private val saves: SaveStateStore,
    private val settings: SettingsRepository,
    private val info: com.retroplay.domain.library.GameInfoSource,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val profiles: com.retroplay.domain.profile.ProfileRepository,
    private val dat: com.retroplay.domain.library.DatLookup,
) : ViewModel() {

    private val copier by lazy { com.retroplay.data.saves.SaveCopier(context.filesDir) }

    /** Perfis que podem receber uma cópia do save (os outros, menos o convidado). */
    val copyTargets: StateFlow<List<com.retroplay.domain.profile.Profile>> =
        kotlinx.coroutines.flow.combine(profiles.profiles, profiles.active) { all, active -> all.filter { it.id != active.id && !it.isGuest } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** O perfil ativo tem save deste jogo (para mostrar "Copiar save"). */
    suspend fun hasOwnSave(game: Game): Boolean = hasSave(game, profiles.activeId())

    suspend fun hasSave(game: Game, profile: Long): Boolean = withContext(Dispatchers.IO) {
        val system = game.systemId ?: return@withContext false
        copier.hasSave(profile, system, game.fileName)
    }

    /** Copia o progresso deste jogo para [to] (substitui o dele). @return arquivos copiados. */
    suspend fun copySave(game: Game, to: Long): Int = withContext(Dispatchers.IO) {
        val system = game.systemId ?: return@withContext 0
        runCatching { copier.copy(profiles.activeId(), to, system, game.fileName) }.getOrDefault(0)
    }

    data class Ps2Choice(val local: String?, val inherited: String, val lowPower: Boolean) {
        val effective get() = local ?: inherited
    }

    fun ps2Choice(game: Game) = settings.snapshots.map { snap ->
        val ps2 = requireNotNull(game.systemId)
        val def = requireNotNull(ConsoleSettings.quality(ps2))
        val scope = ScopeRef.game(GameKey.of(ps2, game.fileName))
        Ps2Choice(snap.get(def, scope),
            snap.value(def, ps2), snap.value(AppSettings.LOW_POWER))
    }.distinctUntilChanged()

    suspend fun setPs2Mode(game: Game, mode: String?) {
        val ps2 = requireNotNull(game.systemId)
        val def = requireNotNull(ConsoleSettings.quality(ps2))
        require(mode == null || (mode in def.options && mode in Ps2Tuning.modes))
        settings.set(def, ScopeRef.game(GameKey.of(ps2, game.fileName)), mode)
    }

    /** Selo de compatibilidade: o relato do jogador ou a lista que vem com o app. */
    val compat: StateFlow<com.retroplay.domain.library.CompatBadge?> by lazy {
        kotlinx.coroutines.flow.combine(state, settings.snapshots) { s, snap ->
            (s as? DetailsState.Ready)?.let { com.retroplay.domain.library.Compat.badge(snap, it.game, com.retroplay.feature.play.CompatDb.get(context)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /** Núcleo trocado sozinho depois de "Com problemas" (o nome, para avisar). */
    private val _coreSwitched = Channel<String>(Channel.BUFFERED)
    val coreSwitched = _coreSwitched.receiveAsFlow()

    /**
     * "Como rodou?": guarda o relato (o selo do jogo). "Com problemas" troca o núcleo do jogo
     * pelo próximo do console. Com "Compartilhar contagens" ligado, o relato entra, anônimo, no
     * envio semanal (só o console, um código do jogo e o núcleo; nada que identifique a pessoa).
     */
    fun rate(game: Game, system: GameSystem, level: com.retroplay.domain.library.CompatLevel?) {
        viewModelScope.launch {
            val key = com.retroplay.domain.settings.GameKey.of(system.id, game.fileName)
            val scope = com.retroplay.domain.settings.ScopeRef.game(key)
            val snap = settings.current()
            if (com.retroplay.domain.library.Compat.mine(snap, system.id, game.fileName) == level) {
                settings.set(AppSettings.COMPAT_MINE, scope, null)
                return@launch
            }
            settings.set(AppSettings.COMPAT_MINE, scope, level?.key)
            val current = launcher.coreFor(system, game.fileName, game.coreHint, com.retroplay.feature.play.CompatDb.get(context).entry(game)?.core)
            if (level != null) runCatching {
                com.retroplay.Usage.record(context, snap.value(AppSettings.SHARE_COUNTS), "compat_${level.key}_${current.id}", system.id.value, game.fileName)
            }
            if (level == com.retroplay.domain.library.CompatLevel.ISSUES) {
                val other = com.retroplay.domain.library.Compat.alternative(system, current.id) ?: return@launch
                settings.set(AppSettings.CORE, scope, other.id)
                _coreSwitched.send(other.displayName)
            }
        }
    }

    /** Resumo do jogo (Wikipédia), carregado uma vez por título; null enquanto/sem resultado. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val summary: StateFlow<com.retroplay.domain.library.GameSummary?> by lazy {
        state.map { (it as? DetailsState.Ready)?.let { r -> r.game to r.system.displayName } }
            .distinctUntilChanged()
            .transformLatest { key ->
                // Enquanto o jogo carrega (key null) também conta como buscando: a tela não abre com a frase pronta para trocar.
                _summaryLoading.value = true
                if (key == null) { emit(null); return@transformLatest }
                emit(runCatching { info.summary(key.first, key.second) }.getOrNull())
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _summaryLoading.value = false
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }
    private val _summaryLoading = kotlinx.coroutines.flow.MutableStateFlow(true)

    /** Já tentou completar (jogo + título): cada ficha é buscada uma vez por abertura. */
    private val factsTried = mutableSetOf<Pair<Long, String>>()

    /**
     * Ficha em tempo real: ao abrir um jogo com ano, desenvolvedora ou gênero faltando, busca na
     * internet e grava; a tela se atualiza sozinha. true enquanto busca (ficha ou resumo).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val fetching: StateFlow<Boolean> by lazy {
        val facts = state.map { s ->
            (s as? DetailsState.Ready)?.takeIf { it.game.missingFacts }?.let { Triple(it.game.id, it.game.basedOn ?: it.game.title, it.system.id) }
        }.distinctUntilChanged().transformLatest { key ->
            if (key == null || !factsTried.add(key.first to key.second)) { emit(false); return@transformLatest }
            emit(true)
            runCatching {
                info.facts(key.second, key.third)?.takeIf { !it.isEmpty }?.let { library.fillFacts(key.first, it) }
            }
            emit(false)
        }
        kotlinx.coroutines.flow.combine(facts, _summaryLoading) { a, b -> a || b }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    }

    /** "Não é esse jogo?": jogos do banco parecidos com [query], no console do jogo. */
    suspend fun searchMatches(game: Game, query: String): List<com.retroplay.domain.library.DatGame> = withContext(Dispatchers.IO) {
        val system = game.systemId ?: return@withContext emptyList()
        runCatching { com.retroplay.domain.library.TitleMatcher.search(query, dat.titles(system)) }.getOrDefault(emptyList())
    }

    /** Usa a ficha de [match] (null = volta à identificação automática). */
    suspend fun setMatch(game: Game, match: com.retroplay.domain.library.DatGame?) = library.setMatch(game.id, match)

    /** "Você sabia?" da Revista para este jogo (troca a cada dia quando há mais de um). */
    val didYouKnow: StateFlow<com.retroplay.domain.magazine.Trivia?> by lazy {
        state.map { (it as? DetailsState.Ready)?.game }
            .distinctUntilChanged()
            .map { game ->
                game?.let {
                    com.retroplay.domain.magazine.MagazineTrivia.forGame(
                        com.retroplay.feature.magazine.MagazineDb.trivia(context), it, System.currentTimeMillis() / 86_400_000L,
                    )
                }
            }
            .flowOn(kotlinx.coroutines.Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /** PIN exigido para apagar (Controle parental), ou null. */
    val deletePin: StateFlow<String?> = settings.snapshots
        .map { s -> s.value(AppSettings.PARENTAL_PIN).takeIf { it.isNotEmpty() && s.value(AppSettings.PARENTAL_DELETE) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val gameId = savedStateHandle.toRoute<GameDetailsRoute>().gameId
    val launcher = launcherFactory.create(viewModelScope)

    val state: StateFlow<DetailsState> = library.observeGame(gameId)
        .map { game ->
            val system = game?.systemId?.let { catalog.byId(it) }
            if (game == null || system == null) DetailsState.Missing
            else DetailsState.Ready(game, system, withContext(Dispatchers.IO) { saves.latest(system.id, game.fileName) })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsState.Loading)

    /**
     * "Mais como este": os jogos da biblioteca mais parecidos pela ficha (mesma série, gênero ou
     * empresa). Só refaz quando muda a ficha deste jogo, a biblioteca ou "esconder não identificados".
     * Null enquanto carrega (a tela guarda o lugar da fileira).
     */
    val similar: StateFlow<List<Pair<Game, GameSystem>>?> by lazy {
        val target = state.map { (it as? DetailsState.Ready)?.game }
            .distinctUntilChanged { a, b -> similarKey(a) == similarKey(b) }
        val hide = settings.snapshots.map { it.value(AppSettings.HIDE_UNIDENTIFIED) }.distinctUntilChanged()
        kotlinx.coroutines.flow.combine(target, library.observeAll().distinctUntilChanged(), hide) { game, all, hidden ->
            if (game == null) null
            else com.retroplay.domain.library.SimilarGames.find(game, all.visible(hidden))
                .mapNotNull { g -> g.systemId?.let { catalog.byId(it) }?.let { g to it } }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    private fun similarKey(g: Game?) = g?.let { listOf(it.id, it.title, it.genre, it.developer, it.year, it.players, it.systemId) }

    private val _deleted = Channel<DeleteResult>(Channel.BUFFERED)
    val deleteResults = _deleted.receiveAsFlow()

    fun play(game: Game) = launcher.play(game)
    fun recoverDisc(game: Game) = launcher.play(game, discRecovery = true)

    suspend fun ps1BiosMissing(game: Game): Boolean = game.systemId?.value == "psx" &&
        library.observeBios().first().none { it.system == game.systemId && it.complete }

    // Só lê ao abrir a ajuda. Um SHA-1 do ZIP de PS2 não identifica a ISO extraída.
    suspend fun verifyDisc(game: Game): Int = withContext(Dispatchers.IO) {
        val unknown = com.retroplay.R.string.disc_unknown
        try {
            fun inspectIso(): Int {
                if (!game.fileName.endsWith(".iso", true)) return unknown
                return com.retroplay.data.scan.FileAccess(context.contentResolver).openChannel(game.uri).use { ch ->
                    val reader = DiscImages.Reader { off, length ->
                        val buf = java.nio.ByteBuffer.allocate(length)
                        ch.position(off)
                        while (buf.hasRemaining() && ch.read(buf) > 0) Unit
                        buf.array().copyOf(buf.position())
                    }
                    val size = ch.size()
                    if (DiscImages.volumeShort(reader, size)) return@use com.retroplay.R.string.disc_short
                    val config = DiscImages.isoSystemCnf(reader, size) ?: return@use unknown
                    val boot = if (game.systemId?.value == "ps2") DiscImages.ps2BootSerial(config) else DiscImages.bootSerial(config)
                    if (boot == null) unknown else com.retroplay.R.string.disc_boot
                }
            }
            fun parse(text: String) = com.retroplay.feature.store.StoreCatalog.parse(text, com.retroplay.BuildConfig.STORE_URL, catalog)
            val cached = runCatching { java.io.File(context.cacheDir, "store-catalog.json").bufferedReader().use { parse(it.readText()) } }.getOrNull()
            val bundled = runCatching { context.assets.open("store/jogos.json").bufferedReader().use { parse(it.readText()) } }.getOrNull()
            val entry = listOfNotNull(cached,bundled).maxByOrNull { it.revision }?.entries?.singleOrNull {
                it.system == game.systemId && it.fileName.equals(game.fileName, true) && !it.browserLink && !it.referenceOnly
            } ?: return@withContext inspectIso()
            val hash = entry.archiveSha1 ?: entry.sha256
            if (hash.isBlank() || (entry.archiveSha1 != null && entry.system.value != "psx")) return@withContext inspectIso()
            val stream = when {
                game.uri.startsWith("content://") -> context.contentResolver.openInputStream(android.net.Uri.parse(game.uri))
                game.uri.startsWith("/") -> java.io.File(game.uri).inputStream()
                else -> return@withContext unknown
            } ?: return@withContext com.retroplay.R.string.disc_read_error
            val matches = stream.use {
                com.retroplay.domain.settings.DiscRecovery.matches(it, entry.sizeBytes, hash) { ensureActive() }
            }
            if (matches) com.retroplay.R.string.disc_equal else com.retroplay.R.string.disc_different
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) { com.retroplay.R.string.disc_read_error }
    }

    /** Abre o jogo já no save mais recente. */
    fun continueFrom(game: Game, slot: SaveSlot) = launcher.play(game, loadSlot = slot.slot)

    fun toggleFavorite(game: Game) {
        viewModelScope.launch { library.setFavorite(game.id, !game.isFavorite) }
    }

    /** "Eu zerei!": marca com a data de agora (ou desmarca). */
    fun setCompleted(game: Game, completed: Boolean) {
        viewModelScope.launch { library.setCompleted(game.id, if (completed) System.currentTimeMillis() else null) }
    }

    fun setCover(game: Game, cover: CoverType?) {
        viewModelScope.launch { library.setCover(game.id, cover) }
    }

    fun rename(game: Game, title: String?) {
        viewModelScope.launch { library.rename(game.id, title?.trim()?.takeIf { it.isNotEmpty() }) }
    }

    fun delete(game: Game) {
        viewModelScope.launch { _deleted.send(library.deleteGame(game.id)) }
    }
}
