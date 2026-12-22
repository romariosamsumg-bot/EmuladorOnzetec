package com.retroplay.feature.magazine

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.magazine.Article
import com.retroplay.domain.magazine.Edition
import com.retroplay.domain.magazine.MagazineLibrary
import com.retroplay.domain.magazine.MagazineParser
import com.retroplay.domain.magazine.MagazineSection
import com.retroplay.domain.magazine.MagazineTimeline
import com.retroplay.domain.magazine.MagazineTrivia
import com.retroplay.domain.magazine.TimelineEvent
import com.retroplay.domain.magazine.TimelineYear
import com.retroplay.domain.magazine.Trivia
import com.retroplay.feature.play.PlayLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** As edições que vêm com o app (assets/revista/edicao-N.txt), lidas uma vez. */
object MagazineDb {
    const val ASSET = "revista/edicao-1.txt"
    private const val MAX_EDITIONS = 99
    const val TIMELINE = "revista/linha-do-tempo.txt"
    const val TRIVIA = "revista/voce-sabia.txt"

    @Volatile private var cached: List<Edition>? = null
    @Volatile private var cachedTimeline: List<TimelineEvent>? = null
    @Volatile private var cachedTrivia: List<Trivia>? = null

    private fun read(context: Context, path: String): String? =
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()

    /** A edição do mês (a mais nova). */
    fun get(context: Context): Edition = all(context).firstOrNull() ?: Edition.EMPTY

    /** Todas as edições, da mais nova para a mais antiga (edicao-1, edicao-2… até faltar uma). */
    fun all(context: Context): List<Edition> = cached ?: synchronized(this) {
        cached ?: generateSequence(1) { it + 1 }.take(MAX_EDITIONS)
            .map { read(context, "revista/edicao-$it.txt") }
            .takeWhile { it != null }
            .map { MagazineParser.parse(it!!) }
            .filter { it.articles.isNotEmpty() }
            .toList()
            .sortedByDescending { it.number }
            .also { cached = it }
    }

    fun timeline(context: Context): List<TimelineEvent> = cachedTimeline ?: synchronized(this) {
        cachedTimeline ?: read(context, TIMELINE)?.let { MagazineTimeline.parse(it) }.orEmpty().also { cachedTimeline = it }
    }

    /** "Você sabia?" da ficha do jogo. */
    fun trivia(context: Context): List<Trivia> = cachedTrivia ?: synchronized(this) {
        cachedTrivia ?: read(context, TRIVIA)?.let { MagazineTrivia.parse(it) }.orEmpty().also { cachedTrivia = it }
    }
}

/** Edição + os jogos de cada matéria que o jogador tem. */
data class MagazineState(
    val edition: Edition,
    private val ownedById: Map<String, List<Game>>,
    /** Os jogos do jogador já chegaram (antes disso, ninguém tem nada). */
    val loaded: Boolean = true,
    /** Linha do tempo "Por ano". */
    val years: List<TimelineYear> = emptyList(),
    /** Edições anteriores, da mais nova para a mais antiga. */
    val archive: List<Edition> = emptyList(),
) {
    /** Matéria de qualquer edição (a do mês primeiro). */
    fun article(id: String): Article? = edition.article(id) ?: archive.firstNotNullOfOrNull { it.article(id) }

    fun year(year: Int): TimelineYear? = years.firstOrNull { it.year == year }

    fun owned(article: Article): List<Game> = ownedById[article.id].orEmpty()

    /** Matérias da seção (ou todas), com as dos jogos do jogador primeiro. */
    fun list(section: MagazineSection?): List<Article> =
        MagazineLibrary.ownedFirst(edition.articles.filter { section == null || it.section == section }, ownedById)

    /** Matérias de uma edição anterior, com as dos jogos do jogador primeiro. */
    fun list(old: Edition): List<Article> = MagazineLibrary.ownedFirst(old.articles, ownedById)
}

@HiltViewModel
class MagazineViewModel @Inject constructor(
    @ApplicationContext context: Context,
    library: LibraryRepository,
    launcherFactory: PlayLauncher.Factory,
) : ViewModel() {
    val launcher = launcherFactory.create(viewModelScope)

    // A edição é pequena (texto) e fica em memória: a tela já abre com ela; os jogos do
    // jogador chegam logo depois.
    private val editions = MagazineDb.all(context)
    private val edition = editions.firstOrNull() ?: Edition.EMPTY
    private val archive = editions.drop(1)
    private val allArticles = editions.flatMap { it.articles }
    private val years = MagazineTimeline.years(MagazineDb.timeline(context), allArticles)

    val state: StateFlow<MagazineState?> = library.observeAll()
        .map { games -> MagazineState(edition, allArticles.associate { it.id to MagazineLibrary.owned(it, games) }, years = years, archive = archive) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MagazineState(edition, emptyMap(), loaded = false, years = years, archive = archive))

    fun play(game: Game) = launcher.play(game)
}
