package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId

/**
 * Jogos mais populares, por console e no geral, a partir de listas curadas embutidas no app
 * (tools/popular/popular.txt). Não há ranking ao vivo: o app cruza a lista com a biblioteca.
 *
 * O cruzamento usa o título (sem "The", acentos, pontuação e região), o nome completo do DAT
 * e, no Arcade, o nome do romset (arquivo sem a extensão).
 */
object PopularGames {
    private val TAGS = Regex("\\([^)]*\\)|\\[[^\\]]*]")
    private val NON_ALNUM = Regex("[^a-z0-9]+")


    fun normalize(s: String): String =
        Accents.strip(s).lowercase()
            .replace(TAGS, " ")
            .replace("'", "")
            .replace(NON_ALNUM, " ")
            .split(' ').filter { it.isNotEmpty() && it != "the" }
            .joinToString(" ")

    /** Por console: nome normalizado (ou "rs:" + romset) → posição no ranking. */
    private val index: Map<String, Map<String, Int>> by lazy {
        POPULAR_LISTS.mapValues { (_, entries) ->
            buildMap {
                entries.forEachIndexed { rank, names ->
                    names.forEach { n ->
                        putIfAbsent(normalize(n), rank)
                        putIfAbsent("rs:" + n.lowercase(), rank)
                    }
                }
            }
        }
    }

    /** Posição de um título no ranking do console (null = fora da lista). */
    fun rankOf(system: SystemId, title: String): Int? = index[system.value]?.get(normalize(title))

    /** Tamanho da lista do console (0 = sem lista). */
    fun listSize(system: SystemId): Int = POPULAR_LISTS[system.value]?.size ?: 0

    /** Posição do jogo no ranking do console dele (0 = mais popular) ou null se não está na lista. */
    fun rank(game: Game): Int? {
        val idx = index[game.systemId?.value ?: return null] ?: return null
        idx[normalize(game.title)]?.let { return it }
        game.datName?.let { idx[normalize(it)] }?.let { return it }
        val stem = game.fileName.substringBeforeLast('.').lowercase()
        idx["rs:$stem"]?.let { return it }
        return idx[normalize(stem)]
    }

    /**
     * Populares de um console, do mais para o menos popular. Se o mesmo jogo existe em várias
     * versões (EUA, Europa, Brasil...), aparece uma só: a preferida pela região.
     */
    fun forSystem(games: List<Game>, system: SystemId): List<Game> =
        games.asSequence()
            .filter { it.systemId == system }
            .mapNotNull { g -> rank(g)?.let { it to g } }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .values
            .map { versions -> versions.minWith(compareBy<Game>({ regionPriority(it.region) }, { it.title.length }, { it.id })) }

    /**
     * Populares de um console para a fileira geral: os da lista curada primeiro e, depois, os
     * demais jogos do console (para nenhum console ficar de fora só porque os jogos dele não
     * estão na lista): mais jogados, favoritos, com capa, identificados e, por fim, por nome.
     * Também aqui aparece uma versão só de cada jogo.
     */
    fun forSystemFilled(games: List<Game>, system: SystemId): List<Game> {
        val curated = forSystem(games, system)
        val taken = curated.mapTo(HashSet()) { normalize(it.title) }
        val rest = games.asSequence()
            .filter { it.systemId == system && rank(it) == null }
            .groupBy { normalize(it.title) }
            .filterKeys { it !in taken }
            .values
            .map { versions -> versions.minWith(compareBy<Game>({ regionPriority(it.region) }, { it.title.length }, { it.id })) }
            .sortedWith(
                compareByDescending<Game> { it.playCount }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.thumbs != 0 || it.coverOverride != null }
                    .thenBy { it.status == IdentStatus.UNIDENTIFIED }
                    .thenBy { it.title.lowercase() },
            )
        return curated + rest
    }

    /**
     * Populares no geral: intercala os consoles (o 1º de cada console, depois o 2º...), na
     * ordem dos consoles dada. Todo console com jogos na biblioteca entra, mesmo sem nenhum
     * jogo da lista curada (ver [forSystemFilled]).
     */
    fun overall(games: List<Game>, systems: List<SystemId>): List<Game> {
        val perSystem = systems.map { forSystemFilled(games, it) }.filter { it.isNotEmpty() }
        val out = mutableListOf<Game>()
        var i = 0
        while (perSystem.any { i < it.size }) {
            perSystem.forEach { list -> list.getOrNull(i)?.let(out::add) }
            i++
        }
        return out
    }

    private fun regionPriority(region: String?): Int {
        val r = region?.lowercase().orEmpty()
        return when {
            "brazil" in r -> 0
            "usa" in r || "world" in r -> 1
            "europe" in r -> 2
            r.isEmpty() -> 3
            "japan" in r -> 5
            else -> 4
        }
    }
}
