package com.retroplay.domain.library


/**
 * "Mais como este" (detalhes do jogo): os jogos da biblioteca que mais se parecem com [Game],
 * pela ficha. Precisa ter pelo menos uma coisa forte em comum (a mesma série, o mesmo gênero ou a
 * mesma empresa); o console, a década e o modo para 2 jogadores só ajudam a ordenar.
 */
object SimilarGames {
    private val TAGS = Regex("[(\\[].*?[)\\]]")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val SPACES = Regex(" +")

    const val LIMIT = 12

    private const val SERIES = 6
    private const val GENRE = 4
    private const val DEVELOPER = 3
    private const val SYSTEM = 2
    private const val DECADE = 1
    private const val TOGETHER = 1

    private val STOP = setOf("the", "a", "an", "of", "and", "de", "do", "da", "dos", "das", "o", "os", "as", "e", "el", "la", "los")
    private val NUMBERS = Regex("^([0-9]+|i{1,3}|iv|v|vi{1,3}|ix|x)$")
    private val COMPANY_SUFFIX = Regex("\\b(inc|ltd|co|corp|corporation|limited|llc|gmbh|sa)\\b")

    fun find(target: Game, games: List<Game>, limit: Int = LIMIT): List<Game> {
        val series = seriesKey(target.title)
        val full = normalized(target.title)
        val genre = target.genre?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val developer = company(target.developer)
        val decade = EditorialRows.decadeOf(target.year)
        val together = (target.players ?: 0) >= 2
        return games.asSequence()
            .filter { it.id != target.id && it.systemId != null }
            // Outra cópia do mesmo jogo (outra região, outro arquivo) não é sugestão.
            .filter { normalized(it.title) != full }
            .mapNotNull { g ->
                val sameSeries = series != null && seriesKey(g.title) == series
                val sameGenre = genre != null && g.genre?.trim()?.lowercase() == genre
                val sameDeveloper = developer != null && company(g.developer) == developer
                if (!sameSeries && !sameGenre && !sameDeveloper) return@mapNotNull null
                var score = 0
                if (sameSeries) score += SERIES
                if (sameGenre) score += GENRE
                if (sameDeveloper) score += DEVELOPER
                if (g.systemId == target.systemId) score += SYSTEM
                if (decade != null && EditorialRows.decadeOf(g.year) == decade) score += DECADE
                if (together && (g.players ?: 0) >= 2) score += TOGETHER
                g to score
            }
            .sortedWith(
                compareByDescending<Pair<Game, Int>> { it.second }
                    // Empate: os que ainda não foram jogados e os com capa primeiro (é uma vitrine).
                    .thenBy { if (it.first.playCount == 0) 0 else 1 }
                    .thenBy { if (it.first.thumbs != 0) 0 else 1 }
                    .thenBy { it.first.title.lowercase() },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** "Street Fighter II Turbo" e "Street Fighter Alpha" → "street fighter"; null se o nome é curto demais. */
    fun seriesKey(title: String): String? {
        val words = normalized(title).split(' ').filter { it.isNotEmpty() && it !in STOP && !NUMBERS.matches(it) }
        return when {
            words.size >= 2 -> words[0] + " " + words[1]
            words.size == 1 && words[0].length >= 5 -> words[0]
            else -> null
        }
    }

    private fun normalized(title: String): String =
        Accents.strip(title.lowercase(), Accents.ALL_MARKS)
            .replace(TAGS, " ")
            .replace(NON_ALNUM, " ")
            .trim()

    private fun company(name: String?): String? =
        name?.let { normalized(it).replace(COMPANY_SUFFIX, " ").replace(SPACES, " ").trim() }?.takeIf { it.isNotEmpty() }
}
