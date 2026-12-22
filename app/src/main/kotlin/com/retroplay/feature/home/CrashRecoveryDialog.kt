package com.retroplay.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.ui.components.rememberInitialFocus

/**
 * "O jogo fechou sozinho": ao voltar para a Início, oferece continuar do save automático
 * (gravado de tempos em tempos durante o jogo) ou abrir com outro núcleo do console.
 */
@Composable
fun CrashRecoveryEffect(viewModel: HomeViewModel) {
    LifecycleResumeEffect(viewModel) {
        viewModel.checkCrash()
        onPauseOrDispose { }
    }
    val offer by viewModel.crash.collectAsStateWithLifecycle()
    offer?.let { CrashRecoveryDialog(it, viewModel::resumeCrashed, viewModel::openWithOtherCore, viewModel::dismissCrash) }
}

@Composable
fun CrashRecoveryDialog(offer: CrashOffer, onResume: () -> Unit, onOtherCore: () -> Unit, onDismiss: () -> Unit) {
    val first = rememberInitialFocus()
    SettingsDialog(
        "crash_dialog",
        stringResource(R.string.crash_title),
        onDismiss,
        stringResource(if (offer.hasSave) R.string.crash_body_save else R.string.crash_body, offer.recovery.title),
    ) {
        item {
            DialogOption(
                stringResource(if (offer.hasSave) R.string.crash_resume else R.string.crash_reopen),
                "crash_resume", modifier = Modifier.focusRequester(first), onClick = onResume,
            )
        }
        offer.otherCore?.let { other ->
            item { DialogOption(stringResource(R.string.crash_other_core, other.displayName), "crash_other_core", onClick = onOtherCore) }
        }
        item { DialogOption(stringResource(R.string.crash_not_now), "crash_dismiss", onClick = onDismiss) }
    }
}
