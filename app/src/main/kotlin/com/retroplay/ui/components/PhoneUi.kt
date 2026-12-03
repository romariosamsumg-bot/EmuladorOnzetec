package com.retroplay.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/**
 * Interface de celular: as telas compartilhadas com a TV (Configurações, diálogos) trocam o visual
 * de "cartão com foco" por linhas de lista de celular. O app de celular liga isto no tema.
 */
val LocalPhoneUi = staticCompositionLocalOf { false }

/**
 * Linha de lista do celular: ícone opcional, título, uma linha de apoio (o valor atual ou a
 * explicação) e, à direita, uma chave liga/desliga quando a opção é de ligar e desligar.
 */
@Composable
fun PhoneRow(
    title: String,
    subtitle: String?,
    tag: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    switch: Boolean? = null,
    enabled: Boolean = true,
    subtitleAccent: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.4f
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(enabled = enabled, role = if (switch != null) Role.Switch else Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon), contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = (if (subtitleAccent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = alpha),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            extra?.invoke()
        }
        if (switch != null) {
            Spacer(Modifier.width(16.dp))
            PhoneSwitch(switch)
        }
    }
}

/** Título de grupo de uma lista do celular. */
@Composable
fun PhoneSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 6.dp),
    )
}

/** Chave liga/desliga desenhada (o tema da TV não tem Switch). */
@Composable
fun PhoneSwitch(on: Boolean, modifier: Modifier = Modifier) {
    val track = if (on) MaterialTheme.colorScheme.primary else Color.Transparent
    val outline = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier.size(width = 52.dp, height = 32.dp).clip(CircleShape).background(track).border(2.dp, outline, CircleShape),
    ) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = if (on) 4.dp else 6.dp)
                .size(if (on) 24.dp else 16.dp)
                .clip(CircleShape)
                .background(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant),
        )
    }
}

/** Marcador de escolha única (rádio). */
@Composable
fun PhoneRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.size(22.dp).clip(CircleShape).border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(11.dp).clip(CircleShape).background(color))
    }
}
