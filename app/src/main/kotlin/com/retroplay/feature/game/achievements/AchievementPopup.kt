package com.retroplay.feature.game.achievements

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.retroplay.R

/** Aviso de conquista no topo da tela: entra de cima, fica alguns segundos e some. */
@Composable
fun AchievementPopupHost(popup: GameAchievements.Popup?, modifier: Modifier = Modifier) {
    // Guarda o último aviso para a animação de saída ainda ter o que mostrar.
    val last = remember { arrayOfNulls<GameAchievements.Popup>(1) }
    if (popup != null) last[0] = popup
    AnimatedVisibility(
        visible = popup != null,
        modifier = modifier,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        last[0]?.let { PopupCard(it) }
    }
}

@Composable
private fun PopupCard(p: GameAchievements.Popup) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.padding(top = 18.dp).widthIn(max = 520.dp).clip(RoundedCornerShape(18.dp))
            .background(Color(0xF015151C)).padding(horizontal = 14.dp, vertical = 10.dp).testTag("ra_popup"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF26262F)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_gm_trophy), contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            if (p.imageUrl.isNotEmpty()) AsyncImage(p.imageUrl, contentDescription = null, modifier = Modifier.size(52.dp))
        }
        Column(Modifier.widthIn(max = 420.dp)) {
            val label = if (p.kind == GameAchievements.Kind.UNLOCK) {
                androidx.compose.ui.res.pluralStringResource(R.plurals.ra_unlocked, p.points, p.points)
            } else {
                null
            }
            if (label != null) Text(label, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(p.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.text.isNotEmpty()) {
                Text(p.text, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
