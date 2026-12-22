package com.retroplay.feature.game.touch

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.retroplay.domain.input.TouchPreset
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Miniatura do modelo do controle na tela: um celular deitado com o controle desenhado
 * (Clássico: direcional e botões; Corrida: volante e pedal; Tiro: analógico solto e botão de mira;
 * Futebol: analógico grande, Trocar perto do polegar e Passe, Chute e Lançamento grandes).
 */
@Composable
fun PresetPreview(preset: TouchPreset, accent: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = min(size.width / 16f, size.height / 9f)
        val w = u * 16f
        val h = u * 9f
        val left = (size.width - w) / 2f
        val top = (size.height - h) / 2f
        // Celular deitado: tela escura com borda.
        drawRoundRect(Color(0xFF0E1016), Offset(left, top), Size(w, h), CornerRadius(u * 1.4f))
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(left, top), Size(w, h), CornerRadius(u * 1.4f), style = Stroke(u * 0.25f))
        // A "imagem do jogo" no meio.
        drawRoundRect(Color.White.copy(alpha = 0.08f), Offset(left + w * 0.3f, top + h * 0.12f), Size(w * 0.4f, h * 0.76f), CornerRadius(u * 0.4f))
        val l = Offset(left + w * 0.165f, top + h * 0.6f)
        val r = Offset(left + w * 0.835f, top + h * 0.6f)
        val c = Color.White.copy(alpha = 0.85f)
        if (preset in listOf(TouchPreset.RACING, TouchPreset.SHOOTER, TouchPreset.SOCCER)) {
            val center = Offset(l.x, top + 1.8f*u)
            drawLine(c, center - Offset(u,0f), center + Offset(u,0f), .65f*u)
            drawLine(c, center - Offset(0f,u), center + Offset(0f,u), .65f*u)
        }
        when (preset) {
            TouchPreset.RACING -> {
                wheel(l, u * 1.7f, c, accent, u)
                pedal(r, u, c, accent)
            }
            TouchPreset.SHOOTER -> {
                floatingStick(l, u * 1.8f, c, accent, u)
                aimButton(r, u * 1.6f, c, accent, u)
            }
            TouchPreset.SOCCER -> {
                bigStick(l, u * 1.9f, c, accent)
                drawCircle(c, u * 0.6f, Offset(l.x + u * 2.7f, l.y + u * 1.3f), style = Stroke(u * 0.25f))
                soccerButtons(r, u, c, accent)
            }
            else -> {
                cross(l, u * 1.8f, c)
                buttons(r, u * 1.0f, c, accent)
            }
        }
    }
}

private fun DrawScope.cross(center: Offset, size: Float, color: Color) {
    val t = size * 0.36f
    drawRoundRect(color, Offset(center.x - size, center.y - t / 2), Size(size * 2, t), CornerRadius(t * 0.25f))
    drawRoundRect(color, Offset(center.x - t / 2, center.y - size), Size(t, size * 2), CornerRadius(t * 0.25f))
}

private fun DrawScope.buttons(center: Offset, gap: Float, color: Color, accent: Color) {
    val radius = gap * 0.62f
    drawCircle(accent, radius, Offset(center.x + gap, center.y))
    drawCircle(color, radius, Offset(center.x, center.y + gap))
    drawCircle(color, radius, Offset(center.x - gap, center.y))
    drawCircle(color, radius, Offset(center.x, center.y - gap))
}

private fun DrawScope.wheel(center: Offset, radius: Float, color: Color, accent: Color, u: Float) {
    drawCircle(color, radius, center, style = Stroke(u * 0.55f))
    // Três raios do volante, inclinado como numa curva.
    for (deg in listOf(-20.0, 100.0, 220.0)) {
        val a = Math.toRadians(deg)
        drawLine(color, center, Offset(center.x + (radius * cos(a)).toFloat(), center.y + (radius * sin(a)).toFloat()), u * 0.45f, StrokeCap.Round)
    }
    drawCircle(accent, u * 0.55f, center)
    // Setas: deslize para os lados.
    val y = center.y - radius - u * 1.0f
    arrow(Offset(center.x - u * 0.6f, y), -1f, u, accent)
    arrow(Offset(center.x + u * 0.6f, y), 1f, u, accent)
}

private fun DrawScope.pedal(center: Offset, u: Float, color: Color, accent: Color) {
    val pw = u * 2.2f
    val ph = u * 3.6f
    drawRoundRect(accent, Offset(center.x - pw / 2, center.y - ph / 2), Size(pw, ph), CornerRadius(u * 0.6f))
    for (i in 0..2) {
        val y = center.y - ph / 2 + ph * (0.28f + i * 0.22f)
        drawLine(color.copy(alpha = 0.7f), Offset(center.x - pw * 0.3f, y), Offset(center.x + pw * 0.3f, y), u * 0.25f, StrokeCap.Round)
    }
}

private fun DrawScope.floatingStick(center: Offset, radius: Float, color: Color, accent: Color, u: Float) {
    // Área onde o analógico nasce (tracejada) e o analógico onde o dedo encostou.
    drawCircle(color.copy(alpha = 0.6f), radius, center, style = Stroke(u * 0.3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(u * 0.6f, u * 0.5f))))
    drawCircle(color.copy(alpha = 0.25f), radius * 0.55f, Offset(center.x + u * 0.5f, center.y - u * 0.3f))
    drawCircle(accent, radius * 0.32f, Offset(center.x + u * 0.9f, center.y - u * 0.6f))
}

private fun DrawScope.aimButton(center: Offset, radius: Float, color: Color, accent: Color, u: Float) {
    drawCircle(accent, radius, center)
    // Mira.
    drawCircle(color, radius * 0.5f, center, style = Stroke(u * 0.25f))
    val s = radius * 0.8f
    drawLine(color, Offset(center.x - s, center.y), Offset(center.x - s * 0.35f, center.y), u * 0.25f)
    drawLine(color, Offset(center.x + s * 0.35f, center.y), Offset(center.x + s, center.y), u * 0.25f)
    drawLine(color, Offset(center.x, center.y - s), Offset(center.x, center.y - s * 0.35f), u * 0.25f)
    drawLine(color, Offset(center.x, center.y + s * 0.35f), Offset(center.x, center.y + s), u * 0.25f)
}

private fun DrawScope.arrow(tip: Offset, dir: Float, u: Float, color: Color) {
    val p = Path().apply {
        moveTo(tip.x + dir * u * 0.7f, tip.y)
        lineTo(tip.x, tip.y - u * 0.45f)
        lineTo(tip.x, tip.y + u * 0.45f)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.bigStick(center: Offset, radius: Float, color: Color, accent: Color) {
    drawCircle(color.copy(alpha = 0.3f), radius, center)
    drawCircle(accent, radius * 0.45f, center)
}

/** Chute (destaque) no canto, Passe à esquerda dele e Lançamento em cima. */
private fun DrawScope.soccerButtons(center: Offset, u: Float, color: Color, accent: Color) {
    val shoot = Offset(center.x + u * 0.5f, center.y + u * 0.6f)
    drawCircle(accent, u * 1.15f, shoot)
    drawCircle(color, u * 1.0f, Offset(shoot.x - u * 2.3f, shoot.y + u * 0.3f))
    drawCircle(color, u * 0.85f, Offset(shoot.x - u * 0.2f, shoot.y - u * 2.2f))
}
