package com.retroplay.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Prateleira de madeira no pé da fileira ("Minha estante"): as caixas dos jogos zerados ficam de
 * pé em cima dela, como a coleção física. Ocupa os últimos [thickness] da área (o espaço de baixo
 * da fileira), então as capas encostam no tampo.
 */
fun Modifier.shelfPlank(thickness: Dp = 12.dp): Modifier = drawBehind {
    val t = thickness.toPx()
    val top = size.height - t
    // Sombra das caixas no fundo.
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), startY = top - t * 2, endY = top),
        topLeft = Offset(0f, top - t * 2), size = Size(size.width, t * 2),
    )
    // Tampo (mais claro) e frente (mais escura) da tábua.
    drawRect(Color(0xFFA0683A), topLeft = Offset(0f, top), size = Size(size.width, t * 0.35f))
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF7A4A26), Color(0xFF4E2E16)), startY = top + t * 0.35f, endY = size.height),
        topLeft = Offset(0f, top + t * 0.35f), size = Size(size.width, t * 0.65f),
    )
}
