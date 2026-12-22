package com.retroplay.domain.library

import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemId

/** Tipos de fileira da tela inicial (textos ficam na UI). */
sealed interface RowType {
    val key: String

    data object ContinuePlaying : RowType { override val key = "continue" }
    data object Favorites : RowType { override val key = "favorites" }
    /** "Eu zerei!": a estante com os jogos zerados (o mais recente primeiro). */
    data object Shelf : RowType { override val key = "shelf" }
    data object RecentlyAdded : RowType { override val key = "recent" }
    data class BySystem(val system: SystemId) : RowType { override val key = "system_${system.value}" }
    data object MostPlayed : RowType { override val key = "most_played" }
    data object Popular : RowType { override val key = "popular" }
    data class ByGenre(val genre: String) : RowType { override val key = "genre_$genre" }
    /**
     * Fileira com nome editorial (como nos apps de streaming), montada a partir da ficha dos jogos.
     * [arg]: o nome do jogo em "Porque você jogou…" ou a década ("1990") em "Direto dos anos…".
     * A chave não inclui o nome do jogo: a fileira continua a mesma (foco, rolagem) quando ele muda.
     */
    data class Editorial(val kind: EditorialKind, val arg: String = "") : RowType {
        override val key = if (kind == EditorialKind.DECADE) "ed_decade_$arg" else "ed_${kind.name.lowercase()}"
    }
}

/** Tipos de fileira editorial (os textos ficam na UI). */
enum class EditorialKind { BECAUSE, TOGETHER, NOT_FINISHED, QUICK, DECADE, UNPLAYED }

data class HomeRow(val type: RowType, val games: List<Game>)

/** Monta as fileiras e o destaque da Home a partir da biblioteca. Puro e testável. */
object HomeRowsBuilder {
    const val ROW_LIMIT = 30
    const val MIN_GENRE_GAMES = 4
    const val MAX_GENRE_ROWS = 4
    const val POPULAR_PER_SYSTEM = 3

    /**
     * @param day dia (ex.: LocalDate.toEpochDay): a fileira Populares começa por um console
     * diferente a cada dia, para não abrir sempre com o mesmo.
     * @param editorial inclui as fileiras com nome editorial ([EditorialRows]).
     */
    fun build(games: List<Game>, catalog: SystemCatalog, rowLimit: Int = ROW_LIMIT, day: Long = 0, editorial: Boolean = false): List<HomeRow> {
        val playable = games.filter { it.systemId != null }
        val rows = mutableListOf<HomeRow>()
        fun add(type: RowType, list: List<Game>) {
            if (list.isNotEmpty()) rows += HomeRow(type, list.take(rowLimit))
        }
        add(RowType.ContinuePlaying, playable.filter { it.lastPlayedAt != null }.sortedByDescending { it.lastPlayedAt })
        add(RowType.Favorites, playable.filter { it.isFavorite }.sortedBy { it.title.lowercase() })
        add(RowType.Shelf, playable.filter { it.completedAt != null }.sortedByDescending { it.completedAt })
        // Pelo menos 3 jogos de cada console na fileira, mesmo com muitos consoles.
        val withGames = catalog.all.map { it.id }.filter { id -> playable.any { it.systemId == id } }
        val start = if (withGames.isEmpty()) 0 else Math.floorMod(day, withGames.size.toLong()).toInt()
        val popular = PopularGames.overall(playable, withGames.drop(start) + withGames.take(start))
        if (popular.isNotEmpty()) rows += HomeRow(RowType.Popular, popular.take(maxOf(rowLimit, catalog.all.size * POPULAR_PER_SYSTEM)))
        add(RowType.RecentlyAdded, playable.sortedByDescending { it.addedAt })
        for (system in catalog.all) {
            add(RowType.BySystem(system.id), playable.filter { it.systemId == system.id }.sortedBy { it.title.lowercase() })
        }
        add(RowType.MostPlayed, playable.filter { it.playCount > 0 }.sortedWith(compareByDescending<Game> { it.playCount }.thenByDescending { it.playTimeMs }))
        playable.filter { !it.genre.isNullOrBlank() }
            .groupBy { it.genre!! }
            .filterValues { it.size >= MIN_GENRE_GAMES }
            .entries.sortedByDescending { it.value.size }
            .take(MAX_GENRE_ROWS)
            .forEach { (genre, list) -> add(RowType.ByGenre(genre), list.sortedBy { it.title.lowercase() }) }
        if (editorial) rows += EditorialRows.build(playable, day, rowLimit)
        return rows
    }

    /**
     * Jogo em destaque: o último jogado; senão um aleatório (de preferência com arte),
     * estável durante a sessão graças à [seed].
     */
    fun hero(games: List<Game>, seed: Long): Game? {
        val playable = games.filter { it.systemId != null }
        playable.filter { it.lastPlayedAt != null }.maxByOrNull { it.lastPlayedAt!! }?.let { return it }
        val pool = playable.filter { it.thumbs != 0 }.ifEmpty { playable }
        if (pool.isEmpty()) return null
        val sorted = pool.sortedBy { it.id }
        return sorted[((seed % sorted.size) + sorted.size).toInt() % sorted.size]
    }
}

/**
 * Fileiras editoriais da Início ("Porque você jogou…", "Para jogar junto", "Direto dos anos 90"...).
 * Cada uma só aparece com pelo menos [MIN_GAMES] jogos. As que embaralham usam o dia como semente:
 * a ordem muda de um dia para o outro, mas não enquanto o jogador navega.
 */
object EditorialRows {
    const val MIN_GAMES = 4
    const val MAX_DECADES = 2
    /** "Você ainda não zerou": jogos com pelo menos este tempo de jogo. */
    const val NOT_FINISHED_MIN_MS = 30 * 60_000L
    private val QUICK_GENRES = setOf("fighting", "beat'em up", "sports", "puzzle", "racing", "racing / driving")
    private val ARCADE = com.retroplay.domain.system.SystemRegistry.Ids.ARCADE

    fun build(playable: List<Game>, day: Long, rowLimit: Int = HomeRowsBuilder.ROW_LIMIT): List<HomeRow> {
        val rows = mutableListOf<HomeRow>()
        fun add(type: RowType, list: List<Game>) {
            if (list.size >= MIN_GAMES) rows += HomeRow(type, list.take(rowLimit))
        }
        fun shuffled(list: List<Game>, salt: Int) = list.sortedBy { it.id }.shuffled(java.util.Random(day * 31 + salt))

        // Porque você jogou X: o mesmo gênero do último jogo, os que ainda não foram jogados primeiro.
        val last = playable.filter { it.lastPlayedAt != null && !it.genre.isNullOrBlank() }.maxByOrNull { it.lastPlayedAt!! }
        if (last != null) {
            val genre = last.genre!!.lowercase()
            add(
                RowType.Editorial(EditorialKind.BECAUSE, last.title),
                playable.filter { it.id != last.id && it.genre?.lowercase() == genre }
                    .sortedWith(compareBy<Game> { if (it.playCount == 0) 0 else 1 }.thenBy { if (it.systemId == last.systemId) 0 else 1 }.thenBy { it.title.lowercase() }),
            )
        }
        add(
            RowType.Editorial(EditorialKind.TOGETHER),
            playable.filter { (it.players ?: 0) >= 2 }.sortedWith(compareByDescending<Game> { it.playCount }.thenBy { it.title.lowercase() }),
        )
        add(
            RowType.Editorial(EditorialKind.NOT_FINISHED),
            playable.filter { it.completedAt == null && it.playTimeMs >= NOT_FINISHED_MIN_MS }.sortedByDescending { it.playTimeMs },
        )
        add(
            RowType.Editorial(EditorialKind.QUICK),
            shuffled(playable.filter { it.systemId == ARCADE || it.genre?.lowercase() in QUICK_GENRES }, 1),
        )
        playable.mapNotNull { g -> decadeOf(g.year)?.let { it to g } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size >= MIN_GAMES }
            .entries.sortedByDescending { it.value.size }
            .take(MAX_DECADES)
            .forEach { (decade, list) -> add(RowType.Editorial(EditorialKind.DECADE, decade.toString()), shuffled(list, decade)) }
        add(
            RowType.Editorial(EditorialKind.UNPLAYED),
            // Com capa primeiro: a fileira é uma vitrine.
            shuffled(playable.filter { it.playCount == 0 && it.lastPlayedAt == null }, 2).sortedBy { if (it.thumbs != 0) 0 else 1 },
        )
        return rows
    }

    /** "1994" ou "1994-05-21" → 1990. Anos fora de 1970..2029 são ignorados. */
    fun decadeOf(year: String?): Int? {
        val y = year?.trim()?.take(4)?.toIntOrNull() ?: return null
        return if (y in 1970..2029) y / 10 * 10 else null
    }
}

/** Busca por título, sem diferenciar acentos/maiúsculas; todas as palavras precisam aparecer. */
object SearchMatcher {
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    fun normalize(s: String): String =
        Accents.strip(s).lowercase()
            .replace(NON_ALNUM, " ").trim()

    fun search(games: List<Game>, query: String, limit: Int = 60): List<Game> {
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        return games.asSequence()
            .filter { it.systemId != null }
            .map { it to normalize(it.title + " " + (it.datName ?: "")) }
            .filter { (_, text) -> tokens.all { it in text } }
            // Títulos que começam com a busca vêm primeiro.
            .sortedWith(compareBy<Pair<Game, String>> { (g, _) -> if (normalize(g.title).startsWith(tokens.first())) 0 else 1 }.thenBy { it.first.title.lowercase() })
            .map { it.first }
            .take(limit)
            .toList()
    }
}

/** Ordenações/filtros da página do console. */
enum class GameFilter { AZ, POPULAR, RECENT, MOST_PLAYED, FAVORITES }

fun List<Game>.applyFilter(filter: GameFilter): List<Game> = when (filter) {
    GameFilter.AZ -> sortedBy { it.title.lowercase() }
    GameFilter.POPULAR -> firstOrNull()?.systemId?.let { PopularGames.forSystem(this, it) }.orEmpty()
    GameFilter.RECENT -> sortedWith(compareByDescending<Game> { it.lastPlayedAt ?: 0L }.thenByDescending { it.addedAt })
    GameFilter.MOST_PLAYED -> sortedWith(compareByDescending<Game> { it.playCount }.thenBy { it.title.lowercase() })
    GameFilter.FAVORITES -> filter { it.isFavorite }.sortedBy { it.title.lowercase() }
}

/** Grupo de configuração da fileira (ver HomeRowGroups nas configurações). */
val RowType.group: String
    get() = when (this) {
        RowType.ContinuePlaying -> "continue"
        RowType.Favorites -> "favorites"
        RowType.Shelf -> "shelf"
        RowType.RecentlyAdded -> "recent"
        is RowType.BySystem -> "systems"
        RowType.MostPlayed -> "most_played"
        RowType.Popular -> "popular"
        is RowType.ByGenre -> "genres"
        is RowType.Editorial -> "editorial"
    }

/** Aplica as preferências da Início: remove grupos ocultos e ordena pelos grupos (ordem estável dentro do grupo). */
fun List<HomeRow>.arranged(order: List<String>, hidden: Set<String>): List<HomeRow> {
    val rank = order.withIndex().associate { it.value to it.index }
    return filter { it.type.group !in hidden }.sortedBy { rank[it.type.group] ?: Int.MAX_VALUE }
}

/** "Ocultar não identificados": esconde jogos sem correspondência no banco de dados. */
fun List<Game>.visible(hideUnidentified: Boolean): List<Game> =
    if (hideUnidentified) filter { it.status != IdentStatus.UNIDENTIFIED } else this
