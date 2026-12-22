package com.retroplay.feature.completed

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.retroplay.domain.library.Game
import com.retroplay.domain.system.GameSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Gera o cartão "Eu zerei!" do jogo (capa baixada pela Coil; fora da thread da tela). */
@Composable
fun rememberCompletedCard(game: Game, system: GameSystem): Bitmap? {
    val context = LocalContext.current
    val card by produceState<Bitmap?>(null, game.id, game.completedAt, game.title) {
        val texts = CompletedCard.texts(context, game, system)
        val cover = CompletedCard.loadCover(context, system, game)
        value = withContext(Dispatchers.Default) { CompletedCard.render(texts, cover) }
    }
    return card
}

/**
 * Janela do "Eu zerei!": o cartão pronto e os botões (cada tela usa os seus: TV ou celular).
 * [card] null = ainda gerando.
 */
@Composable
fun CompletedDialog(card: Bitmap?, onDismiss: () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF12152A)).padding(16.dp).testTag("completed_dialog"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.heightIn(max = 460.dp).aspectRatio(CompletedCard.WIDTH.toFloat() / CompletedCard.HEIGHT)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF00103A)),
            ) {
                if (card != null) Image(card.asImageBitmap(), contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds, modifier = Modifier.fillMaxSize().testTag("completed_card"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
        }
    }
}
