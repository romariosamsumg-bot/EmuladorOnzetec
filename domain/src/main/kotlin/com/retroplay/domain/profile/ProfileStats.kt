package com.retroplay.domain.profile

import com.retroplay.domain.library.Game

/** Resumo do perfil para a página "Meu perfil" (os jogos já vêm com o histórico do perfil ativo). */
data class ProfileStats(
    val playTimeMs: Long,
    val gamesPlayed: Int,
    val completedCount: Int,
    val favorites: Int,
    /** Os mais jogados, por tempo de jogo (e partidas, no empate). */
    val mostPlayed: List<Game>,
    /** Zerados, do mais recente ao mais antigo. */
    val completed: List<Game>,
    /** Primeira partida registrada (null = sem registro). */
    val playingSince: Long?,
) {
    val isEmpty: Boolean get() = gamesPlayed == 0 && favorites == 0 && completedCount == 0

    companion object {
        val EMPTY = ProfileStats(0, 0, 0, 0, emptyList(), emptyList(), null)

        fun of(games: List<Game>, top: Int = 6): ProfileStats {
            val played = games.filter { it.playCount > 0 || it.playTimeMs > 0 || it.lastPlayedAt != null }
            val completed = games.filter { it.completedAt != null }.sortedByDescending { it.completedAt }
            return ProfileStats(
                playTimeMs = played.sumOf { it.playTimeMs },
                gamesPlayed = played.size,
                completedCount = completed.size,
                favorites = games.count { it.isFavorite },
                mostPlayed = played.sortedWith(compareByDescending<Game> { it.playTimeMs }.thenByDescending { it.playCount }.thenBy { it.title }).take(top),
                completed = completed.take(top),
                playingSince = played.mapNotNull { it.firstPlayedAt ?: it.lastPlayedAt }.minOrNull(),
            )
        }
    }
}
