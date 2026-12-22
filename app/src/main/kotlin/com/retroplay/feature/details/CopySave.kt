package com.retroplay.feature.details

import android.widget.Toast
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.profile.Profile
import com.retroplay.feature.settings.ConfirmDialog
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.ui.components.rememberInitialFocus
import kotlinx.coroutines.launch

/** "Copiar save" aparece quando o perfil ativo tem save do jogo e existe outro perfil. */
@Composable
fun rememberCanCopySave(game: Game, viewModel: GameDetailsViewModel): Boolean {
    val targets by viewModel.copyTargets.collectAsStateWithLifecycle()
    val can by produceState(false, game.id, game.lastPlayedAt, targets) {
        value = targets.isNotEmpty() && viewModel.hasOwnSave(game)
    }
    return can
}

/**
 * Copiar o progresso do jogo para outro perfil: escolhe o perfil, pede o PIN dele (se tiver) e
 * confirma antes de substituir um save que ele já tenha.
 */
@Composable
fun CopySaveFlow(game: Game, viewModel: GameDetailsViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val targets by viewModel.copyTargets.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf<Profile?>(null) }
    var pinOk by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }

    fun copy(p: Profile) {
        scope.launch {
            val n = viewModel.copySave(game, p.id)
            val msg = if (n > 0) context.getString(R.string.copy_save_done, p.name) else context.getString(R.string.copy_save_none)
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            onClose()
        }
    }

    val t = target
    when {
        t == null -> {
            val first = rememberInitialFocus(targets.isNotEmpty())
            SettingsDialog("copy_save_dialog", stringResource(R.string.copy_save_title), onClose, stringResource(R.string.copy_save_desc, game.title)) {
                items(targets, key = { it.id }) { p ->
                    DialogOption(
                        p.name, "copy_to_${p.id}",
                        modifier = if (p.id == targets.first().id) Modifier.focusRequester(first) else Modifier,
                    ) { target = p; pinOk = false; replace = false }
                }
            }
        }
        // Salvar no perfil de alguém que tem PIN: só com o PIN dele (ou o do responsável).
        t.hasPin && !pinOk -> com.retroplay.feature.family.FamilyPinDialog(
            onOk = { pinOk = true },
            onDismiss = { target = null },
            profile = t,
        )
        replace -> ConfirmDialog(
            stringResource(R.string.copy_save_title),
            stringResource(R.string.copy_save_replace, t.name),
            onConfirm = { replace = false; copy(t) },
            onDismiss = onClose,
        )
        else -> LaunchedEffect(t) {
            if (viewModel.hasSave(game, t.id)) replace = true else copy(t)
        }
    }
}
