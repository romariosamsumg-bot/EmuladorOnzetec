package com.retroplay.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.settings.ConsoleSettings
import com.retroplay.domain.settings.Ps2Tuning
import com.retroplay.feature.details.GameDetailsViewModel
import com.retroplay.feature.settings.optionDetails
import com.retroplay.feature.settings.optionLabels
import kotlinx.coroutines.launch
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Ps2ModePicker(game: Game, vm: GameDetailsViewModel) {
    val def = game.systemId?.let { ConsoleSettings.quality(it) } ?: return
    val flow = remember(game.id, game.fileName, def, vm) { vm.ps2Choice(game) }
    val current by flow.collectAsStateWithLifecycle(initialValue = null)
    val choice = current ?: return
    val colors = MaterialTheme.colorScheme
    val labels = optionLabels(def)
    var open by rememberSaveable(game.id) { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().testTag("ps2_mode"),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceVariant.copy(alpha = 0.45f),
        contentColor = colors.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_gm_tune), null, tint = colors.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.set_ps2_quality), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(labels.getValue(choice.effective), style = MaterialTheme.typography.titleMedium)
                if (choice.lowPower) Text(stringResource(R.string.ps2_low_hint), style = MaterialTheme.typography.bodySmall)
            }
            Icon(painterResource(R.drawable.ic_gm_chevron), null, tint = colors.onSurfaceVariant)
        }
    }
    if (!open) return
    val scope = rememberCoroutineScope()
    val hints = optionDetails(def)
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun select(mode: String?) {
        if (saving) return
        if (mode == choice.local) { open = false; return }
        saving = true
        scope.launch {
            try {
                vm.setPs2Mode(game, mode)
                open = false
            } catch (_: IOException) {
                failed = true
            } finally { saving = false }
        }
    }
    ModalBottomSheet(
        onDismissRequest = { if (!saving) open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("ps2_modes"),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text(stringResource(R.string.set_ps2_quality), style = MaterialTheme.typography.titleLarge)
            Text(game.title, style = MaterialTheme.typography.bodyMedium, color = colors.primary)
            Text(stringResource(if (choice.lowPower) R.string.ps2_low_hint else R.string.set_ps2_quality_desc),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
            if (failed) Text(stringResource(R.string.ps2_mode_failed), color = colors.error)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (mode in def.options.filter { it in Ps2Tuning.modes }) {
                    val selected = choice.effective == mode
                    Surface(shape = RoundedCornerShape(16.dp), color = if (selected) colors.primary.copy(alpha = 0.14f) else colors.surface) {
                        Row(Modifier.fillMaxWidth().testTag("ps2_mode_$mode").selectable(
                            selected, enabled = !saving, role = Role.RadioButton, onClick = { select(mode) }
                        ).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected, onClick = null)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(labels.getValue(mode), style = MaterialTheme.typography.titleMedium,
                                    color = if (selected) colors.primary else colors.onSurface)
                                Text(hints.getValue(mode), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (choice.local != null) {
                TextButton(enabled = !saving, onClick = { select(null) }, modifier = Modifier.fillMaxWidth().testTag("ps2_inherit")) {
                    Text(stringResource(R.string.ps2_inherit_mode, labels.getValue(choice.inherited)))
                }
            }
            TextButton(enabled = !saving, onClick = { open = false }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}
