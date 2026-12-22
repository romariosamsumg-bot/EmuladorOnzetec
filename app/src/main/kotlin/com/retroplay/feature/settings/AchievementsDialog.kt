package com.retroplay.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.retroplay.R
import com.retroplay.ui.components.rememberInitialFocus

private enum class RaField { USER, PASSWORD }

/** Conta do RetroAchievements: entrar (usuário e senha), modo desafio e sair. */
@Composable
fun AchievementsDialog(vm: SettingsViewModel, onDismiss: () -> Unit) {
    val account by vm.achievements.collectAsState()
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<RaField?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var score by remember { mutableStateOf<Int?>(null) }
    val failed = stringResource(R.string.ra_login_failed)
    LaunchedEffect(Unit) { vm.loadAchievements() }

    editing?.let { field ->
        TextInputDialog(
            title = stringResource(if (field == RaField.USER) R.string.ra_user else R.string.ra_password),
            initial = if (field == RaField.USER) user else password,
            raw = true, secret = field == RaField.PASSWORD, maxLength = 64,
            onSave = { v ->
                if (field == RaField.USER) user = v.trim() else password = v
                editing = null
            },
            onDismiss = { editing = null },
        )
        return
    }
    val first = rememberInitialFocus()
    val current = account
    if (current == null) {
        val subtitle = error ?: stringResource(R.string.ra_dialog_note)
        SettingsDialog("ra_dialog", stringResource(R.string.ra_title), onDismiss, subtitle) {
            item(key = "user") {
                SettingRow(stringResource(R.string.ra_user), null, user, "ra_user", modifier = Modifier.focusRequester(first)) { editing = RaField.USER }
            }
            item(key = "password") {
                SettingRow(stringResource(R.string.ra_password), null, "•".repeat(password.length), "ra_password") { editing = RaField.PASSWORD }
            }
            item(key = "login") {
                DialogOption(stringResource(if (busy) R.string.ra_logging_in else R.string.ra_login), "ra_login") {
                    if (busy || user.isBlank() || password.isEmpty()) return@DialogOption
                    busy = true
                    error = null
                    vm.loginAchievements(user, password) { message, points ->
                        busy = false
                        // A senha não fica nem na tela depois de usada.
                        password = ""
                        if (message == null) score = points else error = message.ifBlank { failed }
                    }
                }
            }
        }
    } else {
        val subtitle = score?.let { stringResource(R.string.ra_connected_as, current.user, it) } ?: current.user
        SettingsDialog("ra_dialog", stringResource(R.string.ra_title), onDismiss, subtitle) {
            item(key = "hardcore") {
                SettingRow(
                    stringResource(R.string.ra_hardcore), stringResource(R.string.ra_hardcore_desc),
                    stringResource(if (current.hardcore) R.string.on else R.string.off), "ra_hardcore",
                    modifier = Modifier.focusRequester(first), switch = current.hardcore,
                ) { vm.setAchievementsHardcore(!current.hardcore) }
            }
            item(key = "note") { androidx.tv.material3.Text(stringResource(R.string.ra_hardcore_note), style = androidx.tv.material3.MaterialTheme.typography.bodySmall, color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant) }
            item(key = "logout") { DialogOption(stringResource(R.string.ra_logout), "ra_logout") { vm.logoutAchievements(); score = null } }
        }
    }
}
