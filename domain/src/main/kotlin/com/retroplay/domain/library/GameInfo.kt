package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId

/** Resumo de um jogo (ex.: o primeiro parágrafo da Wikipédia) e de onde veio. */
data class GameSummary(val text: String, val source: String, val url: String?)

/** Dados da ficha achados na internet (só completam o que o banco do app não tem). */
data class GameFacts(val year: String?, val developer: String?, val genre: String?, val source: String) {
    val isEmpty: Boolean get() = year == null && developer == null && genre == null
}

/** Busca o resumo de um jogo. Devolve null quando não há (ou sem internet). */
interface GameInfoSource {
    /** Hack/tradução: o resumo é o do jogo original. */
    suspend fun summary(game: Game, systemName: String): GameSummary? = summary(game.basedOn ?: game.title, systemName)
    suspend fun summary(title: String, systemName: String): GameSummary?

    /** Ano, desenvolvedora e gênero (null = não achou ou sem internet). */
    suspend fun facts(title: String, system: SystemId): GameFacts? = null
}
