package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId

/** Ordem da grade "Todos os jogos" da Biblioteca. */
enum class LibrarySort { AZ, ZA, NEWEST, OLDEST, MOST_PLAYED, RECENT }

/**
 * Filtros da Biblioteca. Conjunto vazio = sem filtro naquela dimensão. Dentro de uma dimensão os
 * valores se somam (SNES **ou** Mega Drive); entre dimensões, se combinam (luta **e** anos 90).
 * Sem informação: ano/década [LibraryBrowser.UNKNOWN_YEAR], estilo/empresa [LibraryBrowser.UNKNOWN].
 */
data class LibraryQuery(
    val sort: LibrarySort = LibrarySort.AZ,
    val systems: Set<String> = emptySet(),
    val decades: Set<Int> = emptySet(),
    val years: Set<Int> = emptySet(),
    val genres: Set<String> = emptySet(),
    val developers: Set<String> = emptySet(),
    val favorites: Boolean = false,
) {
    val hasFilters: Boolean
        get() = systems.isNotEmpty() || decades.isNotEmpty() || years.isNotEmpty() || genres.isNotEmpty() || developers.isNotEmpty() || favorites
}

/** Uma opção de filtro com quantos jogos ela mostraria (já considerando os outros filtros). */
data class FacetOption<T>(val value: T, val count: Int)

data class LibraryFacets(
    val systems: List<FacetOption<SystemId>> = emptyList(),
    val decades: List<FacetOption<Int>> = emptyList(),
    val years: List<FacetOption<Int>> = emptyList(),
    val genres: List<FacetOption<String>> = emptyList(),
    val developers: List<FacetOption<String>> = emptyList(),
    val favorites: Int = 0,
)

data class LibraryPage(
    val games: List<Game>,
    val total: Int,
    val facets: LibraryFacets,
    /** Letra → posição do primeiro jogo com ela (só nas ordens alfabéticas). */
    val letters: Map<Char, Int>,
)

/** Filtragem, ordenação, contagens e índice de letras da Biblioteca. Puro e testável. */
object LibraryBrowser {
    private val YEAR = Regex("(19|20)\\d\\d")
    private val NOTE = Regex("\\([^)]*\\)")
    private val SPACES = Regex("\\s+")
    private val NO_DEVELOPER = setOf("unknown", "<unknown>", "unlicensed", "homebrew", "various", "n/a", "none")

    const val UNKNOWN = ""
    const val UNKNOWN_YEAR = -1
    const val OTHER_LETTER = '#'

    fun page(all: List<Game>, query: LibraryQuery, systemOrder: List<SystemId>): LibraryPage {
        val games = all.filter { it.systemId != null }
        // Por identidade: Game é data class e o hashCode dela percorre todos os campos a cada
        // consulta (e a lista consulta este mapa milhares de vezes ao filtrar e ordenar).
        val info: Map<Game, Info> = java.util.IdentityHashMap<Game, Info>(games.size).apply { games.forEach { put(it, Info(it)) } }
        fun List<Game>.matching(skip: Dim?) = filter { g ->
            val i = info.getValue(g)
            (skip == Dim.SYSTEM || query.systems.isEmpty() || g.systemId!!.value in query.systems) &&
                (skip == Dim.YEAR || (query.decades.isEmpty() && query.years.isEmpty()) || i.decade in query.decades || i.year in query.years) &&
                (skip == Dim.GENRE || query.genres.isEmpty() || i.genre in query.genres) &&
                (skip == Dim.DEVELOPER || query.developers.isEmpty() || i.developer in query.developers) &&
                (skip == Dim.FAVORITE || !query.favorites || g.isFavorite)
        }
        val result = sort(games.matching(null), query.sort, info)

        val order = systemOrder.withIndex().associate { it.value to it.index }
        val facets = LibraryFacets(
            systems = games.matching(Dim.SYSTEM).groupingBy { it.systemId!! }.eachCount()
                .map { FacetOption(it.key, it.value) }.sortedBy { order[it.value] ?: Int.MAX_VALUE },
            decades = games.matching(Dim.YEAR).groupingBy { info.getValue(it).decade }.eachCount()
                .map { FacetOption(it.key, it.value) }.sortedWith(unknownLast { it.value }),
            years = games.matching(Dim.YEAR).mapNotNull { info.getValue(it).year.takeIf { y -> y != UNKNOWN_YEAR } }
                .groupingBy { it }.eachCount().map { FacetOption(it.key, it.value) }.sortedBy { it.value },
            genres = games.matching(Dim.GENRE).groupingBy { info.getValue(it).genre }.eachCount()
                .map { FacetOption(it.key, it.value) }.sortedWith(compareBy<FacetOption<String>> { it.value == UNKNOWN }.thenByDescending { it.count }.thenBy { it.value }),
            developers = games.matching(Dim.DEVELOPER).groupingBy { info.getValue(it).developer }.eachCount()
                .map { FacetOption(it.key, it.value) }.sortedWith(compareBy<FacetOption<String>> { it.value == UNKNOWN }.thenByDescending { it.count }.thenBy { it.value.lowercase() }),
            favorites = games.matching(Dim.FAVORITE).count { it.isFavorite },
        )
        val letters = if (query.sort == LibrarySort.AZ || query.sort == LibrarySort.ZA) {
            buildMap { result.forEachIndexed { i, g -> putIfAbsent(letterOf(g.title), i) } }
        } else emptyMap()
        return LibraryPage(result, games.size, facets, letters)
    }

    private enum class Dim { SYSTEM, YEAR, GENRE, DEVELOPER, FAVORITE }

    private class Info(g: Game) {
        val year = yearOf(g.year)
        val decade = if (year == UNKNOWN_YEAR) UNKNOWN_YEAR else year / 10 * 10
        val genre = genreKey(g.genre)
        val developer = developerName(g.developer) ?: UNKNOWN
        val sortKey = sortKey(g.title)
    }

    private fun sort(list: List<Game>, sort: LibrarySort, info: Map<Game, Info>): List<Game> {
        // Chave calculada uma vez por jogo (o comparador roda ~n·log n vezes).
        val az = compareBy<Game> { info.getValue(it).sortKey }.thenBy { it.id }
        return when (sort) {
            LibrarySort.AZ -> list.sortedWith(az)
            LibrarySort.ZA -> list.sortedWith(az.reversed())
            // Sem ano vai para o fim nas duas ordens por ano.
            LibrarySort.NEWEST -> list.sortedWith(compareBy<Game> { info.getValue(it).year == UNKNOWN_YEAR }.thenByDescending { info.getValue(it).year }.then(az))
            LibrarySort.OLDEST -> list.sortedWith(compareBy<Game> { info.getValue(it).year == UNKNOWN_YEAR }.thenBy { info.getValue(it).year }.then(az))
            LibrarySort.MOST_PLAYED -> list.sortedWith(compareByDescending<Game> { it.playCount }.thenByDescending { it.playTimeMs }.then(az))
            LibrarySort.RECENT -> list.sortedWith(compareByDescending<Game> { it.addedAt }.then(az))
        }
    }

    private fun <T> unknownLast(value: (T) -> Int) = compareBy<T> { value(it) == UNKNOWN_YEAR }.thenBy { value(it) }

    /** Chave de ordem alfabética: sem acentos e sem "The " no começo (The Legend of Zelda → L). */
    fun sortKey(title: String): String {
        val t = Accents.strip(title).lowercase().trim()
        return t.removePrefix("the ").trimStart()
    }

    /** Letra do índice lateral: A–Z, ou # para números e símbolos. */
    fun letterOf(title: String): Char {
        val c = sortKey(title).firstOrNull()?.uppercaseChar() ?: return OTHER_LETTER
        return if (c in 'A'..'Z') c else OTHER_LETTER
    }

    /** "1991", "1991?", "1979-2023" → 1991/1979; o resto → [UNKNOWN_YEAR]. */
    fun yearOf(raw: String?): Int =
        raw?.let { YEAR.find(it)?.value?.toInt() } ?: UNKNOWN_YEAR

    /**
     * Estilo do jogo em grupos (o banco tem ~30 nomes, alguns quase iguais). Devolve uma chave
     * estável (o app traduz) ou [UNKNOWN].
     */
    fun genreKey(raw: String?): String {
        val g = raw?.trim()?.lowercase()?.replace(" ", "")?.replace("'", "") ?: return UNKNOWN
        return when {
            g.isEmpty() -> UNKNOWN
            g == "platform" -> "platform"
            g == "action" -> "action"
            g.startsWith("sports") || g == "huntingandfishing" -> "sports"
            g.startsWith("racing") -> "racing"
            g == "puzzle" || g == "thinking" -> "puzzle"
            g.startsWith("role-playing") || g == "rpg" -> "rpg"
            g == "shooter" || g == "shootemup" || g == "lightgunshooter" -> "shooter"
            g == "fighting" -> "fighting"
            g == "beatemup" -> "beatemup"
            g == "adventure" -> "adventure"
            g == "strategy" -> "strategy"
            g == "simulation" -> "simulation"
            g in setOf("board", "card", "gambling", "casualgame", "quiz") -> "board"
            g == "pinball" -> "pinball"
            g == "compilation" -> "compilation"
            g == "educational" -> "educational"
            g.startsWith("music") -> "music"
            else -> "other"
        }
    }

    /** Empresas grandes: qualquer variação do nome (estúdio, filial, país) vira o nome da marca. */
    private val BRANDS = listOf(
        "Nintendo", "Sega", "Capcom", "Konami", "Namco", "Bandai", "Taito", "SNK", "Data East", "Atari", "Hudson",
        "Square", "Enix", "Irem", "Tecmo", "Koei", "Midway", "Sunsoft", "Jaleco", "Technos", "Toaplan", "Rare",
        "Treasure", "Activision", "Electronic Arts", "Ubisoft", "Acclaim", "Ocean", "Interplay", "Virgin", "Psygnosis",
        "Sony", "Hal Laboratory", "Game Freak", "Intelligent Systems", "Natsume", "Kemco", "Banpresto", "Atlus",
        "Takara", "Tomy", "Video System", "Seibu", "Kaneko", "Nichibutsu", "Williams", "Bally", "Exidy", "Cave",
        "Compile", "Westone", "Tengen", "Imagic", "Parker Brothers", "Coleco", "Mattel", "Tectoy", "Disney",
        "Squaresoft", "THQ", "Eidos", "Codemasters", "Infogrames", "Spectrum HoloByte", "Accolade", "Epyx",
    ).sortedByDescending { it.length }

    /** As marcas com o nome já em minúsculas (comparadas para cada jogo da biblioteca). */
    private val BRANDS_LOWER = BRANDS.map { it to it.lowercase() }

    private val ALIASES = mapOf("Squaresoft" to "Square", "Bally" to "Midway", "Hal Laboratory" to "HAL Laboratory")

    /** Sufixos de razão social e de filial que não mudam a empresa. */
    private val SUFFIXES = Regex(
        "(?i)[,.]?\\s+(co\\.?,?\\s*ltd\\.?|co\\.|corporation|corp\\.?|inc\\.?|ltd\\.?|limited|gmbh|s\\.a\\.|" +
            "of america|america|usa|u\\.s\\.a\\.|japan|europe|uk|games|software|entertainment|interactive|studios?)$",
    )

    /**
     * Nome da empresa desenvolvedora "limpo": junta variações (Nintendo EAD, Nintendo R&D1 →
     * Nintendo; Taito Corporation Japan → Taito; SEGA → Sega). Piratas, hacks e desconhecidos →
     * null (vão para "Sem informação").
     */
    fun developerName(raw: String?): String? {
        // "(AMI license)", "(Paul Goes)": observação, não faz parte do nome.
        var s = raw?.replace("?", "")?.replace(NOTE, " ")?.replace(SPACES, " ")?.trim() ?: return null
        // Vários estúdios ("Capcom / Arika"): fica o primeiro.
        s = s.split(" / ", "/", ";", " & ").first().trim()
        if (s.isEmpty()) return null
        val lower = s.lowercase()
        if (lower in NO_DEVELOPER || lower.startsWith("bootleg") || lower.startsWith("hack")) return null
        BRANDS_LOWER.firstOrNull { (_, b) -> lower == b || lower.startsWith("$b ") || lower.startsWith("$b,") }?.first?.let {
            return ALIASES[it] ?: it
        }
        var prev: String
        do {
            prev = s
            s = s.replace(SUFFIXES, "").trim()
        } while (s != prev && s.isNotEmpty())
        if (s.isEmpty()) s = prev
        // Tudo em maiúsculas (KONAMI) → só a primeira maiúscula; siglas curtas (SNK, THQ) ficam.
        if (s.length > 4 && s == s.uppercase() && s.any { it.isLetter() }) {
            s = s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        }
        return s
    }
}
