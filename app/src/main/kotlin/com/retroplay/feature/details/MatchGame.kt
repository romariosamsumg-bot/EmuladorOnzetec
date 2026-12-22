package com.retroplay.feature.details

import android.widget.Toast
import androidx.compose.foundation.lazy.items
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.retroplay.R
import com.retroplay.domain.library.DatGame
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.TitleMatcher
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.feature.settings.TextInputDialog
import com.retroplay.ui.components.rememberInitialFocus
import kotlinx.coroutines.launch

/**
 * "Não é esse jogo?": mostra os jogos do banco parecidos com o nome (do original, do arquivo ou
 * o que a pessoa digitar). Escolher um troca a ficha (capa, ano, resumo) e vale para sempre.
 */
@Composable
fun MatchGameFlow(game: Game, viewModel: GameDetailsViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember(game.id) { mutableStateOf(initialQuery(game)) }
    var typing by remember { mutableStateOf(false) }
    val results by produceState<List<DatGame>?>(null, game.id, query) { value = viewModel.searchMatches(game, query) }

    fun choose(match: DatGame?) {
        scope.launch {
            viewModel.setMatch(game, match)
            val msg = match?.let { context.getString(R.string.match_done, it.title) } ?: context.getString(R.string.match_auto_done)
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            onClose()
        }
    }

    if (typing) {
        TextInputDialog(
            stringResource(R.string.match_search_title), query,
            onSave = { query = it.trim().ifEmpty { query }; typing = false },
            onDismiss = { typing = false },
            maxLength = 60,
        )
        return
    }
    val list = results
    val first = rememberInitialFocus(list != null)
    SettingsDialog("match_dialog", stringResource(R.string.match_title), onClose, stringResource(R.string.match_desc, game.fileName)) {
        item(key = "search") {
            DialogOption(stringResource(R.string.match_search), "match_search", Modifier.focusRequester(first)) { typing = true }
        }
        if (list != null && list.isEmpty()) item(key = "none") {
            Text(
                stringResource(R.string.match_none, query),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("match_none"),
            )
        }
        items(list.orEmpty(), key = { it.id }) { g ->
            val label = listOfNotNull(g.title, g.year).joinToString(" · ")
            DialogOption(label, "match_${g.id}", selected = g.name == game.datName && game.basedOn == null) { choose(g) }
        }
        item(key = "auto") { DialogOption(stringResource(R.string.match_auto), "match_auto") { choose(null) } }
    }
}

/** Começa pela ficha atual (original do hack) ou, sem ficha, pelo nome do arquivo. */
internal fun initialQuery(game: Game): String =
    game.basedOn ?: if (game.datName != null) game.title else TitleMatcher.prettyFileTitle(game.fileName)
