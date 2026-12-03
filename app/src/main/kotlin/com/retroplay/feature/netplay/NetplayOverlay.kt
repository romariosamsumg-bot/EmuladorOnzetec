package com.retroplay.feature.netplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import kotlinx.coroutines.delay

/**
 * Por cima do jogo em grupo: um selo discreto (jogadores e atraso da rede), o aviso de espera
 * quando alguém está atrasado ou no menu, avisos rápidos e o fim da partida se o anfitrião sair.
 */
@Composable
fun BoxScope.NetplayOverlay(status: NetplayStatus, menuOpen: Boolean, onExit: () -> Unit) {
    if (!menuOpen) {
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 5.dp).testTag("netplay_badge"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val good = (status.rttMs ?: 0) < 60
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (good) Color(0xFF4CD964) else Color(0xFFFFCC00)))
            Spacer(Modifier.width(8.dp))
            Text(
                status.rttMs?.let { stringResource(R.string.np_badge, status.players, it) } ?: stringResource(R.string.np_badge_short, status.players),
                color = Color.White, style = MaterialTheme.typography.labelMedium,
            )
        }
    }
    // Só mostra a espera se ela durar (oscilações curtas do Wi-Fi não piscam na tela).
    val message = when {
        status.hostLeft -> null
        status.connecting -> stringResource(R.string.np_connecting)
        status.pausedBy.isNotEmpty() -> stringResource(R.string.np_paused, status.pausedBy.joinToString(", "))
        status.waitingFor.isNotEmpty() -> stringResource(R.string.np_waiting, status.waitingFor.joinToString(", "))
        else -> null
    }
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message == null) { shown = null; return@LaunchedEffect }
        delay(if (status.connecting || status.pausedBy.isNotEmpty()) 0 else 600)
        shown = message
    }
    if (!menuOpen) shown?.let { text ->
        Row(
            Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.7f))
                .padding(horizontal = 20.dp, vertical = 14.dp).testTag("netplay_wait"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_ui_wifi), null, tint = Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, color = Color.White, style = MaterialTheme.typography.titleSmall)
        }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(status.notice) {
        val n = status.notice ?: return@LaunchedEffect
        notice = n.second
        delay(3_000)
        if (notice == n.second) notice = null
    }
    notice?.let {
        Text(
            it, color = Color.White, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
    if (status.hostLeft) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)).testTag("netplay_host_left"), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.np_host_left_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.np_host_left_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onExit, modifier = Modifier.align(Alignment.End).testTag("netplay_exit")) { Text(stringResource(R.string.np_exit)) }
            }
        }
    }
}
