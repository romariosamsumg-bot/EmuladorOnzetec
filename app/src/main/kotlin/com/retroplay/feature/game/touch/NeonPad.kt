package com.retroplay.feature.game.touch

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp

/**
 * Desenho do visual Onzetec: peças azul-marinho com contorno de brilho azul, botões laranja com
 * volume e, ao apertar, brilho laranja (como na folha de botões do design). [a] = transparência
 * do controle (1 no celular-controle; a escolhida pelo jogador por cima do jogo).
 */
internal object NeonPad {
    private val o = PadSkins.Onzetec

    /** Brilho: algumas passadas largas e transparentes por fora do contorno, e o contorno. */
    private fun DrawScope.glow(path: Path, color: Color, a: Float, width: Float = 2.5f) {
        for (i in 3 downTo 1) drawPath(path, color.copy(alpha = 0.09f * a * (4 - i)), style = Stroke(width * density + i * 5f * density))
        drawPath(path, color.copy(alpha = a), style = Stroke(width * density))
    }

    private fun circlePath(c: Offset, r: Float) = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }

    private fun roundRectPath(c: Offset, w: Float, h: Float, corner: Float) = Path().apply {
        addRoundRect(RoundRect(c.x - w / 2, c.y - h / 2, c.x + w / 2, c.y + h / 2, CornerRadius(corner)))
    }

    /** Direcional em cruz; o braço apertado acende e o contorno vira laranja. */
    fun DrawScope.dpad(c: Offset, r: Float, s: PadState, a: Float, ring: Boolean = false) {
        if (ring) {
            val ringPath = circlePath(c, r)
            drawPath(ringPath, Brush.radialGradient(listOf(o.navy.copy(alpha = 0.55f * a), o.navyDeep.copy(alpha = 0.85f * a)), c, r))
            glow(ringPath, o.blue, a)
        }
        val rr = if (ring) r * 0.8f else r
        val arm = rr * 0.66f
        val corner = arm * 0.3f
        val cross = Path().apply {
            op(roundRectPath(c, rr * 2, arm, corner), roundRectPath(c, arm, rr * 2, corner), PathOperation.Union)
        }
        drawPath(cross, Brush.verticalGradient(listOf(lerp(o.navy, Color.White, 0.06f).copy(alpha = a), o.navyDeep.copy(alpha = a)), c.y - rr, c.y + rr))
        val pressed = s.dx != 0 || s.dy != 0
        // Braço apertado: mais claro.
        val lit = lerp(o.navy, o.blue, 0.45f).copy(alpha = a)
        if (s.dx != 0) drawRoundRect(lit, Offset(if (s.dx > 0) c.x + arm / 2 else c.x - rr, c.y - arm / 2), Size(rr - arm / 2, arm), CornerRadius(corner))
        if (s.dy != 0) drawRoundRect(lit, Offset(c.x - arm / 2, if (s.dy > 0) c.y + arm / 2 else c.y - rr), Size(arm, rr - arm / 2), CornerRadius(corner))
        glow(cross, if (pressed) o.orange else o.blue, a)
        // Miolo afundado.
        drawCircle(o.navyDeep.copy(alpha = 0.9f * a), arm * 0.34f, c)
        drawCircle(Color.Black.copy(alpha = 0.35f * a), arm * 0.34f, c, style = Stroke(2f * density))
        // Setas creme em cada braço.
        val t = arm * 0.24f
        val d = rr * 0.66f
        listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0).forEach { (vx, vy) ->
            val tip = Offset(c.x + vx * (d + t * 0.6f), c.y + vy * (d + t * 0.6f))
            val base = Offset(c.x + vx * (d - t * 0.6f), c.y + vy * (d - t * 0.6f))
            val px = -vy * t
            val py = vx * t
            val tri = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(base.x + px, base.y + py)
                lineTo(base.x - px, base.y - py)
                close()
            }
            drawPath(tri, o.cream.copy(alpha = a))
        }
    }

    /** Botão redondo com volume: aro escuro, degradê e reflexo; apertado afunda e acende laranja. */
    fun DrawScope.button(c: Offset, r: Float, base: Color, on: Boolean, a: Float) {
        drawCircle(o.navyDeep.copy(alpha = 0.9f * a), r * 1.1f, c)
        val fill = if (on) lerp(base, Color.Black, 0.22f) else base
        drawCircle(
            Brush.radialGradient(
                listOf(lerp(fill, Color.White, 0.28f).copy(alpha = a), fill.copy(alpha = a), lerp(fill, Color.Black, 0.25f).copy(alpha = a)),
                center = Offset(c.x - r * 0.25f, c.y - r * 0.35f), radius = r * 1.5f,
            ),
            r, c,
        )
        if (!on) drawArc(
            Color.White.copy(alpha = 0.22f * a), 200f, 140f, useCenter = false,
            topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.78f), size = Size(r * 1.56f, r * 1.56f),
            style = Stroke(r * 0.09f, cap = StrokeCap.Round),
        )
        if (on) glow(circlePath(c, r), o.orange, a, width = 3f)
    }

    /** Botão comprido (Select, Start, L, R): azul-marinho com contorno de brilho. */
    fun DrawScope.pill(c: Offset, w: Float, h: Float, corner: Float, on: Boolean, a: Float, fill: Color = o.navy) {
        val path = roundRectPath(c, w, h, corner)
        val top = if (on) lerp(fill, o.orange, 0.18f) else lerp(fill, Color.White, 0.05f)
        drawPath(path, Brush.verticalGradient(listOf(top.copy(alpha = a), o.navyDeep.copy(alpha = a)), c.y - h / 2, c.y + h / 2))
        glow(path, if (on) o.orange else o.blue, a)
    }

    /** Analógico: base com brilho e pino escuro com aro laranja que segue o dedo. */
    fun DrawScope.analog(c: Offset, r: Float, kx: Float, ky: Float, a: Float) {
        val basePath = circlePath(c, r * 0.95f)
        drawPath(basePath, Brush.radialGradient(listOf(o.navy.copy(alpha = 0.7f * a), o.navyDeep.copy(alpha = 0.95f * a)), c, r))
        val moving = kx != 0f || ky != 0f
        glow(basePath, if (moving) o.orange else o.blue, a)
        val tip = Offset(c.x + kx * r * 0.5f, c.y + ky * r * 0.5f)
        val kr = r * 0.46f
        drawCircle(Color.Black.copy(alpha = 0.35f * a), kr * 1.05f, Offset(tip.x, tip.y + kr * 0.12f))
        drawCircle(Brush.radialGradient(listOf(lerp(o.navy, Color.White, 0.12f).copy(alpha = a), o.navyDeep.copy(alpha = a)), tip, kr), kr, tip)
        // Textura discreta de borracha.
        for (i in 1..3) drawCircle(Color.White.copy(alpha = 0.04f * a), kr * i / 4f, tip, style = Stroke(1f * density))
        drawCircle(o.orange.copy(alpha = a), kr, tip, style = Stroke(2.5f * density))
    }

    /** Alavanca de fliperama: base com brilho, haste de metal e bola laranja. */
    fun DrawScope.stick(c: Offset, r: Float, s: PadState, a: Float) {
        val basePath = circlePath(c, r * 0.95f)
        drawPath(basePath, Brush.radialGradient(listOf(o.navy.copy(alpha = 0.7f * a), o.navyDeep.copy(alpha = 0.95f * a)), c, r))
        glow(basePath, o.blue, a)
        drawCircle(o.navyDeep.copy(alpha = a), r * 0.42f, c)
        drawCircle(Color.Black.copy(alpha = 0.4f * a), r * 0.42f, c, style = Stroke(2f * density))
        val dx = s.dx.toFloat()
        val dy = s.dy.toFloat()
        val tip = Offset(c.x + dx * r * 0.4f, c.y + dy * r * 0.4f - r * 0.18f)
        drawLine(
            Brush.horizontalGradient(listOf(Color(0xFF8A8F99).copy(alpha = a), Color(0xFFE4E7EC).copy(alpha = a), Color(0xFF6E737C).copy(alpha = a)), c.x - r * 0.08f, c.x + r * 0.08f),
            c, tip, strokeWidth = r * 0.16f, cap = StrokeCap.Round,
        )
        val br = r * 0.4f
        drawCircle(Color.Black.copy(alpha = 0.3f * a), br, Offset(tip.x + br * 0.1f, tip.y + br * 0.18f))
        drawCircle(
            Brush.radialGradient(listOf(lerp(o.orange, Color.White, 0.45f).copy(alpha = a), o.orange.copy(alpha = a), lerp(o.orange, Color.Black, 0.3f).copy(alpha = a)), Offset(tip.x - br * 0.35f, tip.y - br * 0.4f), br * 1.6f),
            br, tip,
        )
        drawCircle(Color.White.copy(alpha = 0.55f * a), br * 0.2f, Offset(tip.x - br * 0.38f, tip.y - br * 0.42f))
    }
}
