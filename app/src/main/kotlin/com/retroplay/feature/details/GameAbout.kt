package com.retroplay.feature.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.GameSummary
import com.retroplay.domain.library.LibraryBrowser
import com.retroplay.domain.system.GameSystem
import com.retroplay.feature.library.genreLabel

/** O texto de "Sobre o jogo" e de onde ele veio (null = frase montada pelo app). */
data class AboutText(val text: String, val source: String?)

/**
 * "Sobre o jogo" sempre tem texto: o artigo; enquanto procura, o aviso; sem artigo, sem internet ou
 * se a busca demora, uma frase com o que o app já sabe do jogo.
 */
@Composable
internal fun aboutText(game: Game, system: GameSystem, summary: GameSummary?, fetching: Boolean): AboutText {
    var waited by remember(game.id) { mutableStateOf(false) }
    LaunchedEffect(game.id) {
        kotlinx.coroutines.delay(FETCH_PATIENCE_MS)
        waited = true
    }
    if (summary != null) return AboutText(summary.text, summary.source)
    if (fetching && !waited) return AboutText(stringResource(R.string.details_fetching), null)
    return AboutText(knownFacts(game, system), null)
}

/** "Jogo de plataforma para Super Nintendo, lançado em 1996 e feito por Rare. Para até 2 jogadores." */
@Composable
private fun knownFacts(game: Game, system: GameSystem): String {
    val genre = (PORTUGUESE[game.genre?.trim()?.lowercase()] ?: LibraryBrowser.genreKey(game.genre)).takeIf { it !in NOT_A_STYLE }
    val year = game.year?.takeIf { it.isNotBlank() }
    val maker = game.developer?.takeIf { it.isNotBlank() }
    if (genre == null && year == null && maker == null) return stringResource(R.string.about_none)
    val what = if (genre == null) stringResource(R.string.about_plain, system.displayName)
    else stringResource(R.string.about_genre, genreLabel(genre).let { if (it == it.uppercase()) it else it.lowercase() }, system.displayName)
    val phrase = when {
        year != null && maker != null -> stringResource(R.string.about_year_maker, what, year, maker)
        year != null -> stringResource(R.string.about_year, what, year)
        maker != null -> stringResource(R.string.about_maker, what, maker)
        else -> what
    }.replaceFirstChar { it.titlecase() }.trimEnd('.') + "."
    val players = game.players?.takeIf { it > 0 } ?: return phrase
    return phrase + " " + pluralStringResource(R.plurals.about_players, players, players)
}

/** Categorias que não formam uma frase ("jogo de outros"). */
private val NOT_A_STYLE = setOf(LibraryBrowser.UNKNOWN, "other", "compilation", "educational")

/** Parte do banco (PlayStation) e do Wikidata já traz o estilo em português. */
private val PORTUGUESE = mapOf(
    "ação" to "action", "aventura" to "adventure", "ação e aventura" to "action", "plataforma" to "platform",
    "tiro" to "shooter", "corrida" to "racing", "esporte" to "sports", "esportes" to "sports", "luta" to "fighting",
    "estratégia" to "strategy", "simulação" to "simulation", "quebra-cabeça" to "puzzle", "música" to "music",
)
private const val FETCH_PATIENCE_MS = 2_500L
