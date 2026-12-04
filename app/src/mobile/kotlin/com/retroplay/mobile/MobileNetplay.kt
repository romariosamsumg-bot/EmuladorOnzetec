package com.retroplay.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.netplay.LobbyPlayer
import com.retroplay.domain.netplay.Netplay
import com.retroplay.feature.netplay.LocalNetwork
import com.retroplay.feature.netplay.NetplayMode
import com.retroplay.feature.netplay.NetplayProblem
import com.retroplay.feature.netplay.NetplayUi
import com.retroplay.feature.netplay.NetplayViewModel
import com.retroplay.feature.netplay.RoomUi
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.feature.profiles.AvatarBadge

/** "Jogar com amigos": cada um no seu celular, no mesmo Wi-Fi, com o mesmo arquivo do jogo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileNetplay(nav: MobileNav, viewModel: NetplayViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    var askAddress by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Android 17+: pede a permissão de rede local ao abrir a tela (sem ela, a sala não aparece nem conecta).
    var askedOnce by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val askPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok ->
        if (ok) viewModel.onLocalNetworkGranted()
        else {
            val activity = context as? android.app.Activity
            blocked = activity != null && !activity.shouldShowRequestPermissionRationale(LocalNetwork.PERMISSION)
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(ui.ready) {
        if (ui.ready && LocalNetwork.granted(context)) viewModel.onLocalNetworkGranted()
        else if (ui.ready && !askedOnce) { askedOnce = true; askPermission.launch(LocalNetwork.PERMISSION) }
        onPauseOrDispose { }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.np_play_with_friends)) }, navigationIcon = { BackButton(nav) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().testTag("screen_netplay")) {
            when (ui.mode) {
                NetplayMode.BROWSE -> if (!ui.localNetwork && ui.ready) LocalNetworkCard(
                    blocked = blocked,
                    onAllow = {
                        if (blocked) context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", context.packageName, null)),
                        ) else askPermission.launch(LocalNetwork.PERMISSION)
                    },
                ) else Browse(ui, viewModel, onAddress = { askAddress = true }, onPick = { picking = true })
                NetplayMode.HOSTING -> Hosting(ui, onStart = viewModel::startGame, onClose = viewModel::leave)
                NetplayMode.JOINING, NetplayMode.JOINED -> Joined(ui, onLeave = viewModel::leave)
            }
        }
    }
    if (askAddress) AddressDialog(onDismiss = { askAddress = false }) { address ->
        askAddress = false
        viewModel.joinAddress(address)
    }
    if (picking) GamePicker(ui.games, onDismiss = { picking = false }, onAdd = { picking = false; nav.library() }) { g ->
        picking = false
        viewModel.pickGame(g)
    }
    ui.missing?.let { m ->
        AlertDialog(
            onDismissRequest = viewModel::dismissProblem,
            icon = { Icon(painterResource(R.drawable.ic_ui_netplay), null) },
            title = { Text(stringResource(R.string.np_missing_title)) },
            text = {
                Column(Modifier.testTag("np_missing"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(m.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("np_missing_title"))
                            if (m.systemName.isNotEmpty()) Text(m.systemName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Hint(stringResource(if (m.otherVersion) R.string.np_missing_other_version else R.string.np_missing_body))
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissProblem(); nav.library() }, modifier = Modifier.testTag("np_missing_add")) {
                    Text(stringResource(R.string.mobile_add_games))
                }
            },
            dismissButton = { TextButton(onClick = viewModel::dismissProblem) { Text(stringResource(R.string.np_close)) } },
        )
    }
    ui.problem?.let { p ->
        AlertDialog(
            onDismissRequest = viewModel::dismissProblem,
            confirmButton = { TextButton(onClick = viewModel::dismissProblem, modifier = Modifier.testTag("np_problem_ok")) { Text(stringResource(R.string.np_ok)) } },
            text = { Text(stringResource(problemText(p)), modifier = Modifier.testTag("np_problem")) },
        )
    }
}

private fun problemText(p: NetplayProblem) = when (p) {
    NetplayProblem.DIFFERENT_GAME -> R.string.np_problem_different
    NetplayProblem.FULL -> R.string.np_problem_full
    NetplayProblem.VERSION -> R.string.np_problem_version
    NetplayProblem.STARTED -> R.string.np_problem_started
    NetplayProblem.UNREACHABLE -> R.string.np_problem_unreachable
    NetplayProblem.CLOSED -> R.string.np_problem_closed
    NetplayProblem.NO_GAME -> R.string.np_problem_no_game
    NetplayProblem.PORT_BUSY -> R.string.np_port_busy
    NetplayProblem.UNSUPPORTED -> R.string.np_problem_unsupported
}

@Composable
private fun Browse(ui: NetplayUi, vm: NetplayViewModel, onAddress: () -> Unit, onPick: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val game = ui.game
        if (game != null) item(key = "game") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(game.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ui.system?.let { Caption(it.displayName) }
                    Hint(stringResource(R.string.np_how))
                    val supported = ui.system?.let { Netplay.supports(it.id) } == true
                    Button(
                        onClick = vm::createRoom, enabled = ui.ready && supported,
                        modifier = Modifier.fillMaxWidth().testTag("np_create"),
                    ) { Text(stringResource(R.string.np_create)) }
                    if (!supported) Caption(stringResource(R.string.np_problem_unsupported))
                }
            }
        } else item(key = "pick") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint(stringResource(R.string.np_how))
                    Button(onClick = onPick, enabled = ui.ready, modifier = Modifier.fillMaxWidth().testTag("np_create")) {
                        Text(stringResource(R.string.np_create))
                    }
                }
            }
        }
        item(key = "h_rooms") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.np_rooms), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onAddress, modifier = Modifier.testTag("np_by_address")) { Text(stringResource(R.string.np_by_address)) }
            }
        }
        if (ui.rooms.isEmpty()) item(key = "empty") {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Caption(stringResource(R.string.np_searching), Modifier.testTag("np_searching"))
            }
        }
        items(ui.rooms, key = { it.room.address + it.room.code }) { r -> RoomCard(r, onJoin = { vm.join(r.room) }) }
    }
}

@Composable
private fun RoomCard(r: RoomUi, onJoin: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("np_room_${r.room.code}")) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(r.room.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Caption(stringResource(R.string.np_room_line, r.room.hostName.ifBlank { "?" }, r.room.players, r.room.maxPlayers))
            }
            Spacer(Modifier.width(12.dp))
            FilledTonalButton(onClick = onJoin, enabled = !r.full, modifier = Modifier.testTag("np_join_${r.room.code}")) {
                Text(stringResource(if (r.full) R.string.np_full else R.string.np_join))
            }
        }
    }
}

@Composable
private fun Hosting(ui: NetplayUi, onStart: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption(stringResource(R.string.np_room_code), color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(ui.code, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("np_code"))
                ui.localAddress?.let { Caption(stringResource(R.string.np_your_address, it), color = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        }
        ui.game?.let { Text(it.title, style = MaterialTheme.typography.titleMedium) }
        Hint(stringResource(R.string.np_host_hint))
        PlayerList(ui.players, Modifier.weight(1f))
        Button(onClick = onStart, enabled = ui.players.size >= 2, modifier = Modifier.fillMaxWidth().testTag("np_start")) {
            Text(stringResource(R.string.np_start))
        }
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth().testTag("np_close")) { Text(stringResource(R.string.np_close_room)) }
    }
}

@Composable
private fun Joined(ui: NetplayUi, onLeave: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ui.game?.let { Text(it.title, style = MaterialTheme.typography.titleMedium) }
        if (ui.mode == NetplayMode.JOINING) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Caption(stringResource(R.string.np_joining))
            }
        } else {
            Text(stringResource(R.string.np_you_are, ui.myIndex + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag("np_you_are"))
            Caption(stringResource(R.string.np_wait_host, ui.hostName.ifBlank { stringResource(R.string.np_host) }))
        }
        PlayerList(ui.players, Modifier.weight(1f))
        OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth().testTag("np_leave")) { Text(stringResource(R.string.np_leave_room)) }
    }
}

@Composable
private fun PlayerList(players: List<LobbyPlayer>, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxWidth().testTag("np_players"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(players, key = { it.index }) { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val name = p.name.ifBlank { stringResource(R.string.np_player_n, p.index + 1) }
                AvatarBadge(p.avatar.ifBlank { null }, p.color, name.take(1).uppercase(), 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Caption(stringResource(R.string.np_player_n, p.index + 1))
                }
                p.rttMs?.let { Caption(stringResource(R.string.np_ms, it)) }
            }
        }
    }
}

@Composable
private fun AddressDialog(onDismiss: () -> Unit, onJoin: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.np_by_address)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(stringResource(R.string.np_address_hint))
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text("192.168.0.10") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().testTag("np_address"),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onJoin(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.np_join)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.np_cancel)) } },
    )
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Escolher o jogo da sala (só os que dá para jogar em grupo). */
@Composable
private fun GamePicker(games: List<com.retroplay.domain.library.Game>, onDismiss: () -> Unit, onAdd: () -> Unit, onPick: (com.retroplay.domain.library.Game) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.np_pick_title)) },
        text = {
            if (games.isEmpty()) Hint(stringResource(R.string.np_pick_empty))
            else LazyColumn(Modifier.fillMaxWidth().testTag("np_pick_list")) {
                items(games, key = { it.id }) { g ->
                    TextButton(onClick = { onPick(g) }, modifier = Modifier.fillMaxWidth().testTag("np_pick_${g.id}")) {
                        Text(g.title, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { if (games.isEmpty()) TextButton(onClick = onAdd) { Text(stringResource(R.string.mobile_add_games)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.np_cancel)) } },
    )
}

/** Android 17+: explica e pede a permissão para achar e conectar nos celulares do mesmo Wi-Fi. */
@Composable
private fun LocalNetworkCard(blocked: Boolean, onAllow: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth().testTag("np_local_network")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Text(stringResource(R.string.np_lan_title), style = MaterialTheme.typography.titleMedium)
                Hint(stringResource(if (blocked) R.string.np_lan_blocked else R.string.np_lan_body))
                Button(onClick = onAllow, modifier = Modifier.fillMaxWidth().testTag("np_lan_allow")) {
                    Text(stringResource(if (blocked) R.string.np_lan_settings else R.string.np_lan_allow))
                }
            }
        }
    }
}
