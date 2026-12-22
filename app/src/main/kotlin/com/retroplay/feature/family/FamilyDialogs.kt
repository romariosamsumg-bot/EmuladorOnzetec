package com.retroplay.feature.family

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.domain.profile.PinCheck
import com.retroplay.domain.profile.Profile
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.PinDialog
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.feature.settings.TextInputDialog
import com.retroplay.ui.components.requestFocusWhenReady
import kotlinx.coroutines.launch

private enum class PinStep { PIN, RECOVERY, NEW_PIN, SHOW_CODE }

/**
 * Pede o PIN do responsável e chama [onOk] quando acertar. Com [profile], vale o PIN dele ou
 * o do responsável. Sem nenhum PIN definido, libera na hora. "Esqueci o PIN" usa o código de
 * recuperação para criar um PIN novo (e mostra o código novo).
 */
@Composable
fun FamilyPinDialog(onOk: () -> Unit, onDismiss: () -> Unit, profile: Profile? = null, title: String? = null) {
    val gate = LocalFamilyGate.current
    val needsPin = gate != null && (gate.hasPin || profile?.hasPin == true)
    if (!needsPin) {
        LaunchedEffect(Unit) { onOk() }
        return
    }
    gate!!
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(PinStep.PIN) }
    var recoveryError by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var lastLock by remember { mutableStateOf(0L) }

    when (step) {
        PinStep.PIN -> PinDialog(
            title = title ?: stringResource(if (profile?.hasPin == true) R.string.family_profile_pin_title else R.string.family_pin_title),
            hint = profile?.takeIf { it.hasPin }?.let { stringResource(R.string.family_profile_pin_hint, it.name) },
            onSubmit = { pin ->
                when (val r = gate.check(pin, profile)) {
                    PinCheck.Ok -> { onOk(); true }
                    PinCheck.Wrong -> { lastLock = 0; false }
                    is PinCheck.Locked -> { lastLock = r.untilMs; false }
                }
            },
            wrongText = { lastLock.takeIf { it > 0 }?.let { lockMessage(resources, it) } },
            onDismiss = onDismiss,
            extraAction = if (gate.hasRecovery) stringResource(R.string.family_forgot) to { recoveryError = null; step = PinStep.RECOVERY } else null,
        )
        PinStep.RECOVERY -> TextInputDialog(
            title = stringResource(R.string.family_recovery_title),
            initial = "",
            hint = recoveryError ?: stringResource(R.string.family_recovery_hint),
            maxLength = 9,
            onSave = { typed ->
                when (val r = gate.checkRecovery(typed)) {
                    PinCheck.Ok -> step = PinStep.NEW_PIN
                    PinCheck.Wrong -> recoveryError = resources.getString(R.string.family_recovery_wrong)
                    is PinCheck.Locked -> recoveryError = lockMessage(resources, r.untilMs)
                }
            },
            onDismiss = { step = PinStep.PIN },
        )
        PinStep.NEW_PIN -> PinDialog(
            title = stringResource(R.string.pin_new),
            onSubmit = { pin -> scope.launch { code = gate.setPin(pin); step = PinStep.SHOW_CODE }; true },
            onDismiss = onDismiss,
        )
        PinStep.SHOW_CODE -> RecoveryCodeDialog(code, onDone = onOk)
    }
}

/** "Tente de novo em 30 s" / "em 2 min". */
internal fun lockMessage(resources: android.content.res.Resources, untilMs: Long): String {
    val seconds = ((untilMs - System.currentTimeMillis()) / 1000 + 1).coerceAtLeast(1)
    val wait = if (seconds >= 60) resources.getString(R.string.family_wait_min, ((seconds + 59) / 60).toInt())
    else resources.getString(R.string.family_wait_sec, seconds.toInt())
    return resources.getString(R.string.family_locked, wait)
}

/** Código de recuperação recém-criado: aparece uma vez só, para anotar. */
@Composable
fun RecoveryCodeDialog(code: String, onDone: () -> Unit) {
    val ok = remember { androidx.compose.ui.focus.FocusRequester() }
    SettingsDialog("recovery_dialog", stringResource(R.string.family_recovery_show_title), onDone, stringResource(R.string.family_recovery_show_desc)) {
        item {
            Text(
                code,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("recovery_code"),
            )
        }
        item {
            // Pede o foco só quando o botão já existe na janela nova (ela monta depois da do PIN fechar).
            LaunchedEffect(Unit) { ok.requestFocusWhenReady() }
            DialogOption(stringResource(R.string.family_recovery_noted), "recovery_done", modifier = Modifier.focusRequester(ok), onClick = onDone)
        }
    }
}

/**
 * Cria o PIN do responsável (ou troca, depois de conferir o atual): pede o PIN novo e mostra o
 * código de recuperação. [onDone] recebe true se gravou.
 */
@Composable
fun NewFamilyPinDialog(onDone: (saved: Boolean) -> Unit) {
    val gate = LocalFamilyGate.current ?: run { LaunchedEffect(Unit) { onDone(false) }; return }
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<String?>(null) }
    val shown = code
    if (shown != null) {
        RecoveryCodeDialog(shown) { onDone(true) }
        return
    }
    PinDialog(
        title = stringResource(R.string.pin_new),
        hint = stringResource(R.string.family_pin_new_hint),
        onSubmit = { pin -> scope.launch { code = gate.setPin(pin) }; true },
        onDismiss = { onDone(false) },
    )
}

/** Nome do tipo de perfil para mostrar. */
fun kindLabel(kind: com.retroplay.domain.profile.ProfileKind): Int = when (kind) {
    com.retroplay.domain.profile.ProfileKind.ADULT -> R.string.family_kind_adult
    com.retroplay.domain.profile.ProfileKind.CHILD -> R.string.family_kind_child
    com.retroplay.domain.profile.ProfileKind.GUEST -> R.string.family_kind_guest
}
