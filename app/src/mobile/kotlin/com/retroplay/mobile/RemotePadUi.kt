package com.retroplay.mobile

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.Image
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retroplay.R
import com.retroplay.domain.remotepad.RemoteClientState
import com.retroplay.domain.remotepad.RemoteInput
import com.retroplay.domain.remotepad.RemotePad
import com.retroplay.domain.remotepad.RemoteReject
import com.retroplay.domain.remotepad.TvGame
import com.retroplay.domain.remotepad.TvInfo
import com.retroplay.domain.remotepad.MenuKey
import com.retroplay.domain.remotepad.TypingDiff
import com.retroplay.domain.remotepad.RemotePadClient
import com.retroplay.feature.game.input.GameRumble
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ConsoleSettings
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.game.touch.ButtonLookCodec
import com.retroplay.feature.game.touch.DirectionStyle
import com.retroplay.feature.game.touch.PadLayoutCodec
import com.retroplay.feature.game.touch.PadSkins
import com.retroplay.feature.game.touch.VirtualPadModel
import com.retroplay.feature.game.touch.VirtualPadOverlay
import com.retroplay.feature.game.touch.VirtualPadSpecs
import com.retroplay.feature.netplay.LocalNetwork
import com.retroplay.feature.remotepad.RemotePadMapping
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private val O = PadSkins.Onzetec

/** Fundo azul-marinho com o brilho azul no meio (como no design). */
private fun Modifier.onzetecBackground() = background(O.background).background(
    Brush.radialGradient(listOf(O.glowCenter.copy(alpha = 0.55f), Color.Transparent), radius = 1400f),
)

/** Tela inteira: procurar/conectar, esperar um jogo ou ser o controle. */
@Composable
fun RemotePadApp(session: RemotePadSession, snapshots: Flow<SettingsSnapshot>, onClose: () -> Unit) {
    val client = session.client
    Box(Modifier.fillMaxSize().onzetecBackground().testTag("screen_remotepad")) {
        if (client == null) {
            ConnectScreen(session, onClose)
        } else {
            val state by client.state.collectAsState()
            val snap by snapshots.collectAsState(initial = SettingsSnapshot())
            val connected = state as? RemoteClientState.Connected
            val tvName = connected?.tvName ?: session.connectedTv?.name.orEmpty()
            Column(Modifier.fillMaxSize()) {
                TopBar(
                    tvName = tvName,
                    player = connected?.player,
                    rttMs = connected?.rttMs,
                    online = connected != null,
                    onMenuTv = {
                        // "Aperta e solta" o botão de menu: a TV abre o menu do jogo.
                        session.send(RemoteInput(menu = true))
                    },
                    onMenuTvRelease = { session.send(RemoteInput()) },
                    onDisconnect = session::disconnect,
                    canOpenTvMenu = connected?.game?.open == true,
                )
                GameRumbleEffect(client, snap.value(AppSettings.TOUCH_HAPTICS))
                Box(Modifier.fillMaxSize()) {
                    when {
                        state is RemoteClientState.Rejected -> Rejected((state as RemoteClientState.Rejected).reason, session::disconnect)
                        connected != null && connected.game.open -> Controller(connected.game, snap, session::send)
                        connected != null -> TvRemote(tvName, session::sendKey, session::sendText)
                        else -> Waiting(tvName, null)
                    }
                    if (state == RemoteClientState.Connecting || state == RemoteClientState.Reconnecting) {
                        Banner(stringResource(if (state == RemoteClientState.Connecting) R.string.rp_connecting else R.string.rp_reconnecting))
                    }
                }
            }
        }
    }
}

/** Barra de cima: TV conectada, jogador, sinal, bateria (só se estiver acabando) e menu. */
@Composable
private fun TopBar(
    tvName: String,
    player: Int?,
    rttMs: Int?,
    online: Boolean,
    canOpenTvMenu: Boolean,
    onMenuTv: () -> Unit,
    onMenuTvRelease: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    val battery = rememberBattery()
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_ui_tv_pad), contentDescription = tvName, tint = O.cream, modifier = Modifier.size(30.dp))
            if (player != null) {
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(O.orange).padding(horizontal = 12.dp, vertical = 4.dp).testTag("rp_player"),
                ) {
                    Text(stringResource(R.string.rp_player, player), color = O.ink, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
            Text(tvName, color = O.cream.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (battery in 0..19) {
                Text(stringResource(R.string.rp_battery_low, battery), color = Color(0xFFFF6B6B), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("rp_battery"))
            }
            SignalBars(if (online) RemotePad.signal(rttMs) else -1)
            Box {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).clickable { open = true }.testTag("rp_menu"),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(24.dp, 18.dp)) {
                        for (i in 0..2) {
                            val y = size.height * (0.1f + i * 0.4f)
                            drawLine(O.cream, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    if (canOpenTvMenu) DropdownMenuItem(
                        text = { Text(stringResource(R.string.rp_menu_tv)) },
                        onClick = {
                            open = false
                            onMenuTv()
                            scope.launch { delay(150); onMenuTvRelease() }
                        },
                        modifier = Modifier.testTag("rp_menu_tv"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rp_disconnect)) },
                        onClick = { open = false; onDisconnect() },
                        modifier = Modifier.testTag("rp_disconnect"),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.5.dp).background(O.blue.copy(alpha = 0.7f)))
    }
}

/** Três barrinhas: verde (bom), amarelo (médio), vermelho (ruim); cinza = sem conexão. */
@Composable
private fun SignalBars(level: Int) {
    val color = when (level) {
        2 -> Color(0xFF4ADE80)
        1 -> Color(0xFFFACC15)
        0 -> Color(0xFFFF6B6B)
        else -> O.cream.copy(alpha = 0.3f)
    }
    val desc = stringResource(R.string.rp_signal)
    Canvas(Modifier.size(24.dp, 18.dp).semantics { contentDescription = desc }.testTag("rp_signal_$level")) {
        val w = size.width / 4.2f
        for (i in 0..2) {
            val h = size.height * (0.4f + i * 0.3f)
            val on = level >= 0 && i <= level
            drawRoundRect(
                if (on) color else O.cream.copy(alpha = 0.22f),
                Offset(i * w * 1.6f, size.height - h), Size(w, h), CornerRadius(2.dp.toPx()),
            )
        }
    }
}

/** Bateria do celular (0 a 100), lida de minuto em minuto; -1 se não der para ler. */
@Composable
private fun rememberBattery(): Int {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        while (true) {
            level = runCatching {
                (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrDefault(-1).takeIf { it in 0..100 } ?: -1
            delay(60_000)
        }
    }
    return level
}

/**
 * O controle do console do jogo aberto na TV, com o visual Onzetec e a personalização do
 * jogador para esse console (tamanho, posições, direcional, botões escondidos e a ficha de cada
 * botão), a mesma de quando joga no próprio celular.
 */
@Composable
private fun Controller(game: TvGame, snap: SettingsSnapshot, send: (RemoteInput) -> Unit) {
    val system = SystemId(game.system)
    val gameSystem = SystemRegistry.byId(system)
    if (gameSystem == null) {
        Waiting(stringResource(R.string.rp_unknown_console), null)
        return
    }
    val view = LocalView.current
    val sixButtons = snap.value(ConsoleSettings.MD_PAD, system) == "6"
    // PS1: com o DualShock ligado na TV, o controle ganha os dois analógicos e L3/R3.
    val spec = remember(system, sixButtons, game.dualShock) { VirtualPadSpecs.forSystem(gameSystem, sixButtons, dualShock = game.dualShock) }
    val style = DirectionStyle.resolve(snap.value(AppSettings.TOUCH_DPAD, system), stick = PadSkins.forSystem(system)?.stick == true)
    val haptics = snap.value(AppSettings.TOUCH_HAPTICS, system)
    var last by remember(system) { mutableStateOf(RemoteInput()) }
    VirtualPadOverlay(
        spec = spec,
        opacity = 1f,
        accent = O.orange,
        skin = PadSkins.onzetec(system),
        scale = snap.value(AppSettings.TOUCH_SIZE, system).toInt() / 100f,
        offsets = PadLayoutCodec.decode(snap.value(AppSettings.TOUCH_LAYOUT, system)),
        style = style,
        hidden = VirtualPadModel.decodeHidden(snap.value(AppSettings.TOUCH_HIDDEN, system)),
        looks = ButtonLookCodec.decode(snap.value(AppSettings.TOUCH_LOOKS, system)),
        onState = { state ->
            val input = RemotePadMapping.toInput(state, spec, system)
            val pressedNew = (input.buttons - last.buttons).isNotEmpty() || ((input.dx != 0 || input.dy != 0) && (input.dx != last.dx || input.dy != last.dy))
            if (pressedNew && haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            last = input
            send(input)
        },
        modifier = Modifier.fillMaxSize().testTag("rp_pad_${system.value}"),
    )
}

/** Conectado, mas a TV ainda não abriu um jogo. */
@Composable
private fun Waiting(tvName: String, player: Int?) {
    Column(
        Modifier.fillMaxSize().padding(24.dp).testTag("rp_waiting"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.onzetec_tv_pad), null, Modifier.width(220.dp).height(120.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.rp_waiting_title, tvName), color = O.cream, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.rp_waiting_body), color = O.cream.copy(alpha = 0.75f), fontSize = 15.sp, textAlign = TextAlign.Center)
        if (player != null) Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun Rejected(reason: RemoteReject, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp).testTag("rp_rejected"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(if (reason == RemoteReject.VERSION) R.string.rp_version else R.string.rp_full),
            color = O.cream, fontSize = 18.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        OutlineButton(stringResource(R.string.rp_back), onBack, "rp_back")
    }
}

/** Aviso discreto no alto (conectando, reconectando). */
@Composable
private fun Banner(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(RoundedCornerShape(20.dp)).background(O.navyDeep.copy(alpha = 0.92f)).border(1.dp, O.blue, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp).testTag("rp_banner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), color = O.orange, strokeWidth = 2.dp)
            Text(text, color = O.cream, fontSize = 14.sp)
        }
    }
}

/** Procurar a TV e conectar (em pé, como no design). */
@Composable
private fun ConnectScreen(session: RemotePadSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvs by session.finder.tvs.collectAsState()
    var blocked by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        session.localNetwork = ok || LocalNetwork.granted(context)
        if (session.localNetwork) session.resumePending()
        if (!ok) {
            val activity = context as? android.app.Activity
            blocked = activity != null && !activity.shouldShowRequestPermissionRationale(LocalNetwork.PERMISSION)
        }
    }
    LaunchedEffect(Unit) { if (!session.localNetwork) askPermission.launch(LocalNetwork.PERMISSION) }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0C0C10)).windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClose).testTag("rp_close"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_gm_back), stringResource(R.string.rp_back), tint = Color.White)
            }
            Text(stringResource(R.string.rp_connect_title), color = Color.White, fontSize = 23.sp,
                modifier = Modifier.padding(start = 8.dp))
        }
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.onzetec_tv_pad), contentDescription = null,
                modifier = Modifier.fillMaxWidth().heightIn(max = if (tvs.isEmpty()) 232.dp else 128.dp))
            Spacer(Modifier.height(12.dp))
            when {
                !session.localNetwork -> NoticeCard(stringResource(R.string.rp_local_network)) {
                    OrangeButton(stringResource(R.string.rp_allow), "rp_allow") {
                        if (blocked) context.startActivity(
                            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.fromParts("package", context.packageName, null)),
                        ) else askPermission.launch(LocalNetwork.PERMISSION)
                    }
                }
                tvs.isEmpty() -> {
                    Text(stringResource(if (session.searchedOnce) R.string.rp_none_hint else R.string.rp_searching),
                        color = Color.White, fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, modifier = Modifier.testTag("rp_searching"))
                    Spacer(Modifier.height(16.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PadCard).padding(horizontal = 16.dp)) {
                        ConnectStep(R.drawable.ic_ui_tv, R.string.rp_step_open)
                        ConnectStep(R.drawable.ic_ui_wifi, R.string.rp_step_wifi, true)
                        ConnectStep(R.drawable.ic_gm_tune, R.string.rp_step_settings, true)
                    }
                }
                else -> tvs.forEach { tv -> TvCard(tv) { session.connect(tv) } }
            }
            Spacer(Modifier.height(14.dp))
            if (session.localNetwork) {
                OrangeButton(stringResource(R.string.rp_search_again), "rp_search_again", busy = session.searching) { scope.launch { session.searchNow() } }
                Spacer(Modifier.height(10.dp))
                AddressEntry(session)
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private val PadAccent = Color(0xFFFF7A1A)
private val PadCard = Color(0xFF18181D)

@Composable
private fun ConnectStep(icon: Int, label: Int, divider: Boolean = false) {
    if (divider) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF303037)))
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = PadAccent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Text(stringResource(label), color = Color(0xFFF4F4F7), fontSize = 16.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun TvCard(tv: TvInfo, onConnect: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(PadCard).padding(20.dp).testTag("rp_tv_${tv.address}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(painterResource(R.drawable.ic_ui_tv), contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
            Box(Modifier.align(Alignment.TopEnd).size(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF22C55E)))
        }
        Text(tv.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (tv.system.isNotEmpty()) stringResource(R.string.rp_tv_playing, tv.title) else stringResource(R.string.rp_tv_idle),
            color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))
        OrangeButton(stringResource(R.string.rp_connect), "rp_connect", onClick = onConnect)
    }
}

@Composable
private fun NoticeCard(text: String, tag: String = "rp_notice", extra: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(PadCard).padding(20.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
        extra()
    }
}

@Composable
private fun OrangeButton(text: String, tag: String, busy: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(28.dp))
        .background(PadAccent).clickable(enabled = !busy, role = Role.Button, onClick = onClick)
        .testTag(tag).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (tag == "rp_search_again") {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
            else Icon(painterResource(R.drawable.ic_gm_restart), null, tint = Color.Black, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OutlineButton(text: String, onClick: () -> Unit, tag: String) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).border(2.dp, O.blue, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = O.cream, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** Vibração pedida pelo jogo na TV: o celular vibra junto (se a vibração do controle estiver ligada). */
@Composable
private fun GameRumbleEffect(client: RemotePadClient, enabled: Boolean) {
    val context = LocalContext.current
    val strength by client.rumble.collectAsState()
    LaunchedEffect(strength, enabled) { GameRumble.phone(context, if (enabled) strength else 0f) }
    androidx.compose.runtime.DisposableEffect(client) { onDispose { GameRumble.stopAll() } }
}

/**
 * Controle remoto do Início da TV (nenhum jogo aberto): direcional com OK no meio, Voltar,
 * Apagar e o teclado do celular para digitar na busca da TV.
 */
@Composable
private fun TvRemote(tvName: String, onKey: (MenuKey) -> Unit, onText: (String) -> Unit) {
    val view = LocalView.current
    val press: (MenuKey) -> Unit = { k ->
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onKey(k)
    }
    var typing by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 24.dp, vertical = 12.dp).testTag("rp_remote"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        RemoteDpad(Modifier.size(250.dp), press)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.rp_remote_title, tvName), color = O.cream, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.rp_remote_body), color = O.cream.copy(alpha = 0.72f), fontSize = 14.sp, textAlign = TextAlign.Center)
            if (typing) RemoteKeyboard(onKey, onText, onDone = { typing = false })
            else OutlineButton(stringResource(R.string.rp_keyboard), { typing = true }, "rp_keyboard")
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            RoundKey(stringResource(R.string.rp_key_back), "rp_key_back") { press(MenuKey.BACK) }
            RoundKey(stringResource(R.string.rp_key_delete), "rp_key_delete", repeat = true) { press(MenuKey.DELETE) }
        }
    }
}

/** Repete enquanto o dedo fica em cima (setas e Apagar), como segurar a tecla do controle remoto. */
@Composable
private fun Modifier.holdRepeat(onPress: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val latest by androidx.compose.runtime.rememberUpdatedState(onPress)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            latest()
            val job = scope.launch {
                delay(450)
                while (true) { latest(); delay(110) }
            }
            waitForUpOrCancellation()
            job.cancel()
        }
    }
}

@Composable
private fun RemoteDpad(modifier: Modifier, press: (MenuKey) -> Unit) {
    Box(modifier.testTag("rp_dpad"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            for (i in 3 downTo 1) drawCircle(O.blue.copy(alpha = 0.08f * (4 - i)), r - 4.dp.toPx(), style = Stroke(2.dp.toPx() + i * 6.dp.toPx()))
            drawCircle(Brush.radialGradient(listOf(O.navy, O.navyDeep), center, r), r - 4.dp.toPx())
            drawCircle(O.blue, r - 4.dp.toPx(), style = Stroke(2.5.dp.toPx()))
        }
        val arrows = listOf(
            Triple(MenuKey.UP, Alignment.TopCenter, 0f),
            Triple(MenuKey.RIGHT, Alignment.CenterEnd, 90f),
            Triple(MenuKey.DOWN, Alignment.BottomCenter, 180f),
            Triple(MenuKey.LEFT, Alignment.CenterStart, 270f),
        )
        arrows.forEach { (key, align, angle) ->
            Box(
                Modifier.align(align).size(84.dp).clip(RoundedCornerShape(42.dp)).holdRepeat { press(key) }.testTag("rp_key_${key.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(26.dp)) {
                    rotate(angle) {
                        val p = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width / 2, size.height * 0.12f)
                            lineTo(size.width * 0.92f, size.height * 0.82f)
                            lineTo(size.width * 0.08f, size.height * 0.82f)
                            close()
                        }
                        drawPath(p, O.cream)
                    }
                }
            }
        }
        Box(
            Modifier.size(92.dp).clip(RoundedCornerShape(46.dp))
                .background(Brush.radialGradient(listOf(O.orangeLight, O.orange, O.rust)))
                .clickable { press(MenuKey.OK) }.testTag("rp_key_ok"),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.rp_key_ok), color = O.ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun RoundKey(label: String, tag: String, repeat: Boolean = false, onClick: () -> Unit) {
    val base = Modifier.size(88.dp).clip(RoundedCornerShape(44.dp)).background(O.navyDeep).border(2.dp, O.blue, RoundedCornerShape(44.dp))
    Box(
        (if (repeat) base.holdRepeat(onClick) else base.clickable(onClick = onClick)).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = O.cream, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/**
 * Teclado do celular escrevendo na TV letra por letra (aparece na busca da TV enquanto digita):
 * o que entrou vai como texto e o que saiu vai como Apagar.
 */
@Composable
private fun RemoteKeyboard(onKey: (MenuKey) -> Unit, onText: (String) -> Unit, onDone: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { next ->
                val (deletes, added) = TypingDiff.of(text, next)
                repeat(deletes) { onKey(MenuKey.DELETE) }
                if (added.isNotEmpty()) onText(added)
                text = next
            },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = O.cream, fontSize = 18.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(O.orange),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(O.navyDeep)
                .border(2.dp, O.blue, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 14.dp)
                .focusRequester(focus).testTag("rp_keyboard_field"),
        )
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(O.orange).clickable(onClick = onDone).testTag("rp_keyboard_done"),
            contentAlignment = Alignment.Center,
        ) {
            Text("✓", color = O.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

/** Digitar o endereço da TV (quando ela não aparece sozinha na lista). */
@Composable
private fun AddressEntry(session: RemotePadSession) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    if (!open) {
        Row(Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { open = true }
            .padding(horizontal = 10.dp, vertical = 14.dp).testTag("rp_type_address"),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_remote_keyboard), null, tint = PadAccent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.rp_type_address), color = PadAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        return
    }
    val addressFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(addressFocus) { addressFocus.requestFocus() }
    NoticeCard(stringResource(R.string.rp_address_hint), tag = "rp_address_card") {
        androidx.compose.foundation.text.BasicTextField(
            value = address,
            onValueChange = { v -> address = v.filter { it.isDigit() || it == '.' }.take(15); failed = false },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(O.orange),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0C0C10))
                .border(1.dp, PadAccent, RoundedCornerShape(14.dp)).padding(14.dp).focusRequester(addressFocus).testTag("rp_address_field"),
        )
        if (failed) Text(stringResource(R.string.rp_address_failed), color = Color(0xFFFF8A8A), fontSize = 14.sp, textAlign = TextAlign.Center)
        if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = O.orange, strokeWidth = 3.dp)
        else OrangeButton(stringResource(R.string.rp_connect), "rp_address_connect") {
            if (!RemotePad.validAddress(address)) { failed = true; return@OrangeButton }
            busy = true
            scope.launch {
                failed = session.connectAddress(address) == null
                busy = false
            }
        }
    }
}
