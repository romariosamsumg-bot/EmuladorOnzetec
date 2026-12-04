package com.retroplay.feature.netplay

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.netplay.LobbyPlayer
import com.retroplay.domain.netplay.Netplay
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.feature.profiles.AvatarBadge
import com.retroplay.feature.settings.DialogOption
import com.retroplay.feature.settings.SettingsDialog
import com.retroplay.feature.settings.TextInputDialog
import com.retroplay.ui.components.rememberInitialFocus
import com.retroplay.ui.tv.Button
import com.retroplay.ui.tv.OutlinedButton
import com.retroplay.ui.tv.Surface

/**
 * "Jogar com amigos" na TV: a mesma sala do celular, feita para o controle remoto.
 * A TV pode criar a sala (os celulares e outras TVs do Wi-Fi entram) ou entrar numa sala;
 * na partida, quem joga na TV usa o controle conectado a ela.
 */
@Composable
fun NetplayScreen(onAddGames: () -> Unit, viewModel: NetplayViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    val context = LocalContext.current
    var askAddress by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // Android 17+ (inclusive Android TV): sem a permissão de rede local a sala não aparece nem conecta.
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) viewModel.onLocalNetworkGranted()
        else {
            val activity = context as? android.app.Activity
            blocked = activity != null && !activity.shouldShowRequestPermissionRationale(LocalNetwork.PERMISSION)
        }
    }
    LifecycleResumeEffect(ui.ready) {
        if (ui.ready && LocalNetwork.granted(context)) viewModel.onLocalNetworkGranted()
        else if (ui.ready && !askedOnce) { askedOnce = true; askPermission.launch(LocalNetwork.PERMISSION) }
        onPauseOrDispose { }
    }
    // Voltar dentro da sala = sair da sala (e não fechar a tela com a sala aberta).
    BackHandler(enabled = ui.mode != NetplayMode.BROWSE) { viewModel.leave() }

    Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 32.dp, bottom = 16.dp).testTag("screen_netplay")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_ui_netplay), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(14.dp))
            Text(stringResource(R.string.np_play_with_friends), style = MaterialTheme.typography.displaySmall)
        }
        Spacer(Modifier.size(16.dp))
        when (ui.mode) {
            NetplayMode.BROWSE -> if (!ui.localNetwork && ui.ready) LocalNetworkPanel(
                blocked = blocked,
                onAllow = {
                    if (blocked) context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    ) else askPermission.launch(LocalNetwork.PERMISSION)
                },
            ) else Browse(ui, viewModel, onAddress = { askAddress = true }, onPick = { picking = true })
            NetplayMode.HOSTING -> Hosting(ui, onStart = viewModel::startGame, onClose = viewModel::leave)
            NetplayMode.JOINING, NetplayMode.JOINED -> Joined(ui, onLeave = viewModel::leave)
        }
    }

    if (askAddress) TextInputDialog(
        title = stringResource(R.string.np_by_address),
        initial = "",
        raw = true,
        maxLength = 21,
        hint = stringResource(R.string.np_tv_address_hint),
        onSave = { address -> askAddress = false; if (address.isNotBlank()) viewModel.joinAddress(address.trim()) },
        onDismiss = { askAddress = false },
    )
    if (picking) GamePicker(ui.games, onDismiss = { picking = false }, onAdd = { picking = false; onAddGames() }) { g ->
        picking = false
        viewModel.pickGame(g)
    }
    ui.missing?.let { m ->
        val first = rememberInitialFocus()
        SettingsDialog(
            "np_missing", stringResource(R.string.np_missing_title), viewModel::dismissProblem,
            stringResource(if (m.otherVersion) R.string.np_missing_other_version else R.string.np_missing_body),
        ) {
            item(key = "game") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp),
                ) {
                    Text(m.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.testTag("np_missing_title"))
                    if (m.systemName.isNotEmpty()) Text(m.systemName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            item(key = "add") {
                DialogOption(stringResource(R.string.np_tv_add_games), "np_missing_add", Modifier.focusRequester(first)) { viewModel.dismissProblem(); onAddGames() }
            }
            item(key = "close") { DialogOption(stringResource(R.string.np_close), "np_missing_close", onClick = viewModel::dismissProblem) }
        }
    }
    ui.problem?.let { p ->
        val first = rememberInitialFocus()
        SettingsDialog("np_problem", stringResource(R.string.np_play_with_friends), viewModel::dismissProblem, stringResource(problemText(p))) {
            item(key = "ok") { DialogOption(stringResource(R.string.np_ok), "np_problem_ok", Modifier.focusRequester(first), onClick = viewModel::dismissProblem) }
        }
    }
}

private fun problemText(p: NetplayProblem) = when (p) {
    NetplayProblem.DIFFERENT_GAME -> R.string.np_problem_different
    NetplayProblem.FULL -> R.string.np_problem_full
    NetplayProblem.VERSION -> R.string.np_tv_problem_version
    NetplayProblem.STARTED -> R.string.np_problem_started
    NetplayProblem.UNREACHABLE -> R.string.np_tv_problem_unreachable
    NetplayProblem.CLOSED -> R.string.np_problem_closed
    NetplayProblem.NO_GAME -> R.string.np_tv_problem_no_game
    NetplayProblem.PORT_BUSY -> R.string.np_port_busy
    NetplayProblem.UNSUPPORTED -> R.string.np_problem_unsupported
}

/** Botão grande e focável da TV (cartão com borda laranja no foco). */
@Composable
private fun TvTile(
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().testTag(tag),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), shape = shape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) { Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { content() } }
}

@Composable
private fun Browse(ui: NetplayUi, vm: NetplayViewModel, onAddress: () -> Unit, onPick: () -> Unit) {
    val first = rememberInitialFocus(ready = ui.ready)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        // Esquerda: criar a sala.
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(stringResource(R.string.np_tv_how))
            val game = ui.game
            if (game != null) {
                Text(game.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ui.system?.let { Hint(it.displayName) }
            }
            val supported = game == null || ui.system?.let { Netplay.supports(it.id) } == true
            Button(
                onClick = { if (game != null) vm.createRoom() else onPick() },
                enabled = ui.ready && supported,
                modifier = Modifier.focusRequester(first).testTag("np_create"),
            ) {
                Icon(painterResource(R.drawable.ic_ui_netplay), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (game != null) R.string.np_create else R.string.np_tv_pick_create))
            }
            if (!supported) Hint(stringResource(R.string.np_problem_unsupported))
            OutlinedButton(onClick = onAddress, modifier = Modifier.testTag("np_by_address")) {
                Text(stringResource(R.string.np_by_address))
            }
            ui.localAddress?.let { Hint(stringResource(R.string.np_tv_your_address, it)) }
        }
        // Direita: salas criadas por outros aparelhos do mesmo Wi-Fi.
        Column(Modifier.weight(1.1f).fillMaxHeight()) {
            Text(stringResource(R.string.np_rooms), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(10.dp))
            if (ui.rooms.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Hint(stringResource(R.string.np_searching), Modifier.testTag("np_searching"))
                }
                Hint(stringResource(R.string.np_tv_rooms_hint))
            } else LazyColumn(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ui.rooms, key = { it.room.address + it.room.code }) { r ->
                    TvTile(onClick = { vm.join(r.room) }, tag = "np_room_${r.room.code}", enabled = !r.full) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.room.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Hint(stringResource(R.string.np_room_line, r.room.hostName.ifBlank { "?" }, r.room.players, r.room.maxPlayers))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                stringResource(if (r.full) R.string.np_full else R.string.np_join),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hosting(ui: NetplayUi, onStart: () -> Unit, onClose: () -> Unit) {
    val first = rememberInitialFocus()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Código e endereço em letras grandes: dá para ler do sofá.
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.np_room_code), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(ui.code, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.testTag("np_code"))
                ui.localAddress?.let {
                    Text(stringResource(R.string.np_tv_your_address, it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.testTag("np_address_big"))
                }
            }
            ui.game?.let { Text(it.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Hint(stringResource(R.string.np_tv_host_hint))
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Button(onClick = onStart, enabled = ui.players.size >= 2, modifier = Modifier.testTag("np_start")) {
                    Text(stringResource(R.string.np_start))
                }
                OutlinedButton(onClick = onClose, modifier = Modifier.focusRequester(first).testTag("np_close")) {
                    Text(stringResource(R.string.np_close_room))
                }
            }
        }
        PlayerList(ui.players, Modifier.weight(1f))
    }
}

@Composable
private fun Joined(ui: NetplayUi, onLeave: () -> Unit) {
    val first = rememberInitialFocus()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.game?.let { Text(it.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (ui.mode == NetplayMode.JOINING) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Hint(stringResource(R.string.np_joining))
                }
            } else {
                Text(stringResource(R.string.np_you_are, ui.myIndex + 1), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("np_you_are"))
                Hint(stringResource(R.string.np_wait_host, ui.hostName.ifBlank { stringResource(R.string.np_host) }))
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onLeave, modifier = Modifier.focusRequester(first).testTag("np_leave")) {
                Text(stringResource(R.string.np_leave_room))
            }
        }
        PlayerList(ui.players, Modifier.weight(1f))
    }
}

@Composable
private fun PlayerList(players: List<LobbyPlayer>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxHeight()) {
        Text(stringResource(R.string.np_tv_players, players.size, Netplay.MAX_PLAYERS), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(10.dp))
        LazyColumn(Modifier.fillMaxWidth().testTag("np_players"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(players, key = { it.index }) { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val name = p.name.ifBlank { stringResource(R.string.np_player_n, p.index + 1) }
                    AvatarBadge(p.avatar.ifBlank { null }, p.color, name.take(1).uppercase(), 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(stringResource(R.string.np_player_n, p.index + 1))
                    }
                    p.rttMs?.let { Hint(stringResource(R.string.np_ms, it)) }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.widthIn(max = 560.dp))

/** Escolher o jogo da sala (só os que dá para jogar em grupo). */
@Composable
private fun GamePicker(games: List<Game>, onDismiss: () -> Unit, onAdd: () -> Unit, onPick: (Game) -> Unit) {
    val first = rememberInitialFocus()
    SettingsDialog(
        "np_pick_list", stringResource(R.string.np_pick_title), onDismiss,
        if (games.isEmpty()) stringResource(R.string.np_pick_empty) else null,
    ) {
        if (games.isEmpty()) item(key = "add") {
            DialogOption(stringResource(R.string.np_tv_add_games), "np_pick_add", Modifier.focusRequester(first), onClick = onAdd)
        }
        else items(games.size, key = { games[it].id }) { i ->
            val g = games[i]
            DialogOption(g.title, "np_pick_${g.id}", if (i == 0) Modifier.focusRequester(first) else Modifier) { onPick(g) }
        }
    }
}

/** Android 17+: explica e pede a permissão para achar e conectar nos aparelhos do mesmo Wi-Fi. */
@Composable
private fun LocalNetworkPanel(blocked: Boolean, onAllow: () -> Unit) {
    val first = rememberInitialFocus()
    Column(Modifier.widthIn(max = 620.dp).testTag("np_local_network"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        Text(stringResource(R.string.np_tv_lan_title), style = MaterialTheme.typography.headlineSmall)
        Hint(stringResource(if (blocked) R.string.np_tv_lan_blocked else R.string.np_tv_lan_body))
        Button(onClick = onAllow, modifier = Modifier.focusRequester(first).testTag("np_lan_allow")) {
            Text(stringResource(if (blocked) R.string.np_lan_settings else R.string.np_lan_allow))
        }
    }
}
