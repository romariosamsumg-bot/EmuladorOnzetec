package com.retroplay.feature.game.touch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp

/** Aparência do controle: estilo, cores do console, transparência e destaque. */
data class PadLook(val skin: PadSkin?, val opacity: Float, val accent: Color)

/**
 * Controle na tela, por cima do jogo. Um único detector de toques acompanha todos os dedos
 * (multitoque: direcional + vários botões ao mesmo tempo); a cada mudança, [onState] recebe o
 * estado completo (botões, direcional, menu).
 */
@Composable
fun VirtualPadOverlay(
    spec: VirtualPadSpec,
    opacity: Float,
    accent: Color,
    onState: (PadState) -> Unit,
    modifier: Modifier = Modifier,
    skin: PadSkin? = null,
    scale: Float = 1f,
    offsets: Map<String, Pair<Float, Float>> = emptyMap(),
    style: DirectionStyle = DirectionStyle.CROSS,
    /** Mira arrastando na tela (dois analógicos). */
    aim: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val model = remember(spec, maxWidth, maxHeight, scale, offsets, style, aim) { VirtualPadModel(spec, maxWidth.value, maxHeight.value, scale, offsets, style, aim) }
        var current by remember { mutableStateOf(PadState()) }
        val latest by rememberUpdatedState(onState)
        val measurer = rememberTextMeasurer()
        val look = PadLook(skin, opacity, accent)
        var touches by remember { mutableStateOf(emptyList<Touch>()) }
        // Inclinar o aparelho: direção vinda do sensor de movimento.
        val tilt = if (style == DirectionStyle.TILT) rememberTilt(touches, model) else null
        fun publish() {
            var state = model.state(touches)
            tilt?.value?.let { (tx, ty) -> if (state.dx == 0 && state.dy == 0) state = state.copy(dx = tx, dy = ty) }
            if (state != current) {
                current = state
                latest(state)
            }
        }
        androidx.compose.runtime.LaunchedEffect(tilt?.value) { if (tilt != null) publish() }
        Canvas(
            Modifier.fillMaxSize().testTag("virtual_pad").pointerInput(model) {
                val starts = HashMap<androidx.compose.ui.input.pointer.PointerId, Pair<Float, Float>>()
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val list = ArrayList<Touch>()
                        event.changes.forEach { c ->
                            val x = c.position.x.toDp().value
                            val y = c.position.y.toDp().value
                            if (c.pressed) {
                                val start = starts.getOrPut(c.id) { x to y }
                                list += Touch(x, y, start.first, start.second)
                            } else {
                                starts.remove(c.id)
                            }
                            c.consume()
                        }
                        touches = list
                        publish()
                    }
                }
            },
        ) { drawPad(model, current, look, measurer) }
    }
}

/**
 * Sensor de movimento → direção (-1, 0, 1) nos dois eixos, relativo à posição de quando o jogo
 * abriu (ou de quando o jogador tocou no direcional para recentralizar).
 */
@Composable
private fun rememberTilt(touches: List<Touch>, model: VirtualPadModel): androidx.compose.runtime.State<Pair<Int, Int>> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tilt = remember { mutableStateOf(0 to 0) }
    val neutral = remember { floatArrayOf(Float.NaN, Float.NaN) }
    val recenter = touches.any { model.dpad.hit(it.startX, it.startY, model.dpad.width * 0.18f) }
    if (recenter) { neutral[0] = Float.NaN }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val sm = context.getSystemService(android.hardware.SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        @Suppress("DEPRECATION")
        val display = (context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val ax = e.values[0]
                val ay = e.values[1]
                // Eixos da tela conforme a rotação (o jogo fica deitado).
                val (sx, sy) = when (display.rotation) {
                    android.view.Surface.ROTATION_90 -> ay to ax
                    android.view.Surface.ROTATION_270 -> -ay to -ax
                    android.view.Surface.ROTATION_180 -> ax to -ay
                    else -> -ax to ay
                }
                if (neutral[0].isNaN()) { neutral[0] = sx; neutral[1] = sy }
                val dx = sx - neutral[0]
                val dy = sy - neutral[1]
                val next = (if (dx > TILT_X) 1 else if (dx < -TILT_X) -1 else 0) to (if (dy > TILT_Y) 1 else if (dy < -TILT_Y) -1 else 0)
                if (next != tilt.value) tilt.value = next
            }

            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) sm.registerListener(listener, sensor, android.hardware.SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(listener) }
    }
    return tilt
}

/** Inclinação mínima (m/s², ~12° e ~15°) para virar direção. */
private const val TILT_X = 2.0f
private const val TILT_Y = 2.5f

/**
 * Editor de posições: arraste cada botão (ou o direcional) com o dedo. [offsets] é o estado
 * atual; [onChange] recebe o novo mapa a cada movimento.
 */
@Composable
fun VirtualPadEditor(
    spec: VirtualPadSpec,
    look: PadLook,
    scale: Float,
    offsets: Map<String, Pair<Float, Float>>,
    onChange: (Map<String, Pair<Float, Float>>) -> Unit,
    modifier: Modifier = Modifier,
    style: DirectionStyle = DirectionStyle.CROSS,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth.value
        val h = maxHeight.value
        val model = remember(spec, w, h, scale, offsets, style) { VirtualPadModel(spec, w, h, scale, offsets, style) }
        val latestOffsets by rememberUpdatedState(offsets)
        val latestChange by rememberUpdatedState(onChange)
        var dragging by remember { mutableStateOf<String?>(null) }
        val measurer = rememberTextMeasurer()
        Canvas(
            Modifier.fillMaxSize().testTag("pad_editor").pointerInput(spec, w, h, scale) {
                detectDragGestures(
                    onDragStart = { p ->
                        val m = VirtualPadModel(spec, w, h, scale, latestOffsets, style)
                        dragging = m.elementAt(p.x.toDp().value, p.y.toDp().value)?.id
                    },
                    onDragEnd = { dragging = null },
                    onDragCancel = { dragging = null },
                ) { change, amount ->
                    val id = dragging ?: return@detectDragGestures
                    change.consume()
                    val old = latestOffsets[id] ?: (0f to 0f)
                    latestChange(latestOffsets + (id to (old.first + amount.x.toDp().value to old.second + amount.y.toDp().value)))
                }
            },
        ) {
            drawPad(model, PadState(), look, measurer, highlightId = dragging)
        }
    }
}

/** Desenha o controle (cores do console no estilo clássico; translúcido no simples). */
fun DrawScope.drawPad(
    model: VirtualPadModel,
    current: PadState,
    look: PadLook,
    measurer: TextMeasurer,
    highlightId: String? = null,
    /** Só o direcional (prévia nas Configurações). */
    onlyDirection: Boolean = false,
) {
    val k = density
    val opacity = look.opacity
    val skin = look.skin
    val idle = Color.White.copy(alpha = 0.22f * opacity)
    val line = Color.White.copy(alpha = 0.75f * opacity)
    val pressedMinimal = look.accent.copy(alpha = 0.85f * opacity)
    fun pressedOf(c: Color) = lerp(c, Color.White, 0.45f).copy(alpha = (0.95f * opacity).coerceAtLeast(0.5f))
    fun fill(c: Color) = c.copy(alpha = (0.92f * opacity).coerceAtLeast(0.25f))

    model.elements.filter { !onlyDirection || it.id == "dpad" || it.dir != null }.forEach { e ->
        val center = Offset(e.x * k, e.y * k)
        val selected = highlightId == e.id
        val base = skin?.dpad?.let(::fill) ?: idle
        val dline = skin?.dpadLine?.copy(alpha = opacity) ?: line
        val dpressed = skin?.dpad?.let(::pressedOf) ?: pressedMinimal
        val rr = e.width / 2 * k
        when {
            e.id == "lstick" || e.id == "rstick" -> {
                val left = e.id == "lstick"
                val kx = if (left) current.lx else current.rx
                val ky = if (left) current.ly else current.ry
                val knob = fill(skin?.stickBall ?: look.accent)
                drawAnalog(center, rr, kx, ky, base, dline, knob)
                // Rótulo discreto embaixo do pino: L / R.
                val t = measurer.measure(if (left) "L" else "R", TextStyle(color = Color.White.copy(alpha = 0.55f * opacity.coerceAtLeast(0.6f)), fontSize = 12.sp, fontWeight = FontWeight.Bold))
                drawText(t, topLeft = Offset(center.x - t.size.width / 2f, center.y + rr * 0.62f))
            }
            e.id == "dpad" -> when (model.style) {
                DirectionStyle.ARCADE -> drawStick(center, rr, current, base, line, fill(skin?.stickBall ?: look.accent))
                DirectionStyle.ANALOG -> drawAnalog(center, rr, current.kx, current.ky, base, dline, fill(skin?.stickBall ?: look.accent))
                DirectionStyle.DISC -> drawDisc(center, rr, current, base, dline, dpressed)
                DirectionStyle.FLOATING -> {
                    val ox = current.ox
                    val oy = current.oy
                    if (ox != null && oy != null) {
                        drawAnalog(Offset(ox * k, oy * k), rr, current.kx, current.ky, base, dline, fill(skin?.stickBall ?: look.accent))
                    } else {
                        // Sem dedo: só uma marca de onde costuma ficar.
                        drawCircle(dline.copy(alpha = 0.55f * opacity), rr, center, style = Stroke(2.5f * k, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                        drawCircle(base, rr * 0.34f, center)
                        drawCircle(dline.copy(alpha = 0.7f * opacity), rr * 0.34f, center, style = Stroke(2f * k))
                    }
                }
                DirectionStyle.SWIPE -> drawSwipeHint(center, rr, current, dline, look.accent.copy(alpha = opacity))
                DirectionStyle.TILT -> drawTiltHint(center, rr, current, dline, dpressed)
                DirectionStyle.ARROWS, DirectionStyle.NUMPAD -> Unit // desenhados como botões de direção
                else -> drawDpad(center, rr, current, base, dline, dpressed)
            }
            e.dir != null -> {
                val (vx, vy) = e.dir
                val on = if (model.style == DirectionStyle.NUMPAD) current.dx == vx && current.dy == vy
                else (vx != 0 && current.dx == vx) || (vy != 0 && current.dy == vy)
                val color = if (on) dpressed else base
                if (e.shape == PadShape.CIRCLE) {
                    drawCircle(color, e.width / 2 * k, center)
                    drawCircle(dline, e.width / 2 * k, center, style = Stroke(2f * k))
                } else {
                    val tl = Offset(center.x - e.width / 2 * k, center.y - e.height / 2 * k)
                    val size = Size(e.width * k, e.height * k)
                    drawRoundRect(color, tl, size, CornerRadius(10f * k))
                    drawRoundRect(dline, tl, size, CornerRadius(10f * k), style = Stroke(2f * k))
                }
            }
            e.shape == PadShape.CIRCLE -> {
                val on = (e.button != null && e.button in current.buttons) || (e.id == "menu" && current.menu)
                val base = if (skin != null && e.id != "menu") skin.face[e.label] ?: skin.faceDefault else null
                val color = when {
                    base == null -> if (on) pressedMinimal else idle
                    on -> pressedOf(base)
                    else -> fill(base)
                }
                drawCircle(color, e.width / 2 * k, center)
                // Leve brilho em cima, como um botão de plástico.
                if (base != null) drawCircle(Color.White.copy(alpha = 0.12f * opacity), e.width / 2 * k * 0.72f, center.copy(y = center.y - e.width * k * 0.08f))
                drawCircle(if (e.highlighted) look.accent.copy(alpha = opacity) else line, e.width / 2 * k, center, style = Stroke(2f * k))
            }
            else -> {
                val on = e.button != null && e.button in current.buttons
                val isShoulder = e.y < model.height / 2
                val base = skin?.let { if (isShoulder) it.shoulder else it.pill }
                val color = when {
                    base == null -> if (on) pressedMinimal else idle
                    on -> pressedOf(base)
                    else -> fill(base)
                }
                val tl = Offset(center.x - e.width / 2 * k, center.y - e.height / 2 * k)
                val size = Size(e.width * k, e.height * k)
                val r = CornerRadius(e.height / 2 * k)
                drawRoundRect(color, tl, size, r)
                drawRoundRect(if (e.highlighted) look.accent.copy(alpha = opacity) else line, tl, size, r, style = Stroke(2f * k))
            }
        }
        if (selected) drawCircle(look.accent, (maxOf(e.width, e.height) / 2 + 6f) * k, center, style = Stroke(3f * k))
        if (e.label.isNotEmpty()) {
            val isShoulder = e.shape == PadShape.PILL && e.y < model.height / 2
            val textColor = when {
                skin == null || e.dir != null -> Color.White
                e.shape == PadShape.PILL -> if (isShoulder) skin.shoulderText else skin.pillText
                else -> skin.faceText[e.label] ?: skin.faceTextDefault
            }.copy(alpha = opacity.coerceAtLeast(0.6f))
            val fontSize = if (e.dir != null) 16f * (e.height / 40f).coerceIn(0.7f, 1.4f)
            else (if (e.shape == PadShape.PILL) 14 else 20) * (e.height / (if (e.shape == PadShape.PILL) VirtualPadModel.PILL_H else VirtualPadModel.BUTTON_RADIUS * 2)).coerceIn(0.7f, 1.4f)
            // Os símbolos do PlayStation desenham menores que letras: compensa.
            val symbol = if (e.label in setOf("△", "○", "✕", "□")) 1.7f else 1f
            val text = measurer.measure(e.label, TextStyle(color = textColor, fontSize = (fontSize * symbol).sp, fontWeight = FontWeight.Bold))
            drawText(text, topLeft = Offset(center.x - text.size.width / 2f, center.y - text.size.height / 2f))
        }
    }
}

/** Direcional em cruz; o braço apertado fica destacado. */
private fun DrawScope.drawDpad(c: Offset, r: Float, s: PadState, idle: Color, line: Color, pressed: Color) {
    val arm = r * 0.62f
    val corner = CornerRadius(arm * 0.25f)
    drawRoundRect(idle, Offset(c.x - r, c.y - arm / 2), Size(r * 2, arm), corner)
    drawRoundRect(idle, Offset(c.x - arm / 2, c.y - r), Size(arm, r * 2), corner)
    drawRoundRect(line, Offset(c.x - r, c.y - arm / 2), Size(r * 2, arm), corner, style = Stroke(2f * density))
    drawRoundRect(line, Offset(c.x - arm / 2, c.y - r), Size(arm, r * 2), corner, style = Stroke(2f * density))
    if (s.dx != 0) drawRoundRect(pressed, Offset(if (s.dx > 0) c.x + arm / 2 else c.x - r, c.y - arm / 2), Size(r - arm / 2, arm), corner)
    if (s.dy != 0) drawRoundRect(pressed, Offset(c.x - arm / 2, if (s.dy > 0) c.y + arm / 2 else c.y - r), Size(arm, r - arm / 2), corner)
}

/** Alavanca de fliperama: base redonda e bolinha que se inclina na direção apertada. */
private fun DrawScope.drawStick(c: Offset, r: Float, s: PadState, base: Color, line: Color, ball: Color) {
    drawCircle(base, r * 0.92f, c)
    drawCircle(line, r * 0.92f, c, style = Stroke(2f * density))
    val tip = Offset(c.x + s.dx * r * 0.42f, c.y + s.dy * r * 0.42f)
    drawLine(Color(0xFFB0B0B8), c, tip, strokeWidth = r * 0.16f, cap = StrokeCap.Round)
    drawCircle(ball, r * 0.36f, tip)
    drawCircle(Color.White.copy(alpha = 0.35f), r * 0.12f, Offset(tip.x - r * 0.1f, tip.y - r * 0.12f))
}

/** Analógico: base redonda e pino que segue o dedo. */
private fun DrawScope.drawAnalog(c: Offset, r: Float, kx: Float, ky: Float, base: Color, line: Color, knob: Color) {
    drawCircle(base, r * 0.95f, c)
    drawCircle(line, r * 0.95f, c, style = Stroke(2f * density))
    drawCircle(line.copy(alpha = line.alpha * 0.4f), r * 0.55f, c, style = Stroke(1.5f * density))
    val tip = Offset(c.x + kx * r * 0.55f, c.y + ky * r * 0.55f)
    drawCircle(knob, r * 0.38f, tip)
    drawCircle(Color.White.copy(alpha = 0.3f), r * 0.14f, Offset(tip.x - r * 0.1f, tip.y - r * 0.12f))
}

/** Disco de 8 setores; o setor apertado acende. */
private fun DrawScope.drawDisc(c: Offset, r: Float, s: PadState, base: Color, line: Color, pressed: Color) {
    drawCircle(base, r, c)
    if (s.dx != 0 || s.dy != 0) {
        val angle = Math.toDegrees(kotlin.math.atan2(s.dy.toDouble(), s.dx.toDouble())).toFloat()
        drawArc(pressed, angle - 22.5f, 45f, useCenter = true, topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2))
    }
    for (i in 0 until 8) {
        val a = Math.toRadians(22.5 + i * 45.0)
        drawLine(line.copy(alpha = line.alpha * 0.5f), Offset(c.x + (r * 0.3f * kotlin.math.cos(a)).toFloat(), c.y + (r * 0.3f * kotlin.math.sin(a)).toFloat()),
            Offset(c.x + (r * kotlin.math.cos(a)).toFloat(), c.y + (r * kotlin.math.sin(a)).toFloat()), strokeWidth = 1.5f * density)
    }
    drawCircle(line, r, c, style = Stroke(2f * density))
    drawCircle(line, r * 0.3f, c, style = Stroke(2f * density))
}

/** Deslizar: só uma dica discreta (setas em volta) e a direção atual. */
private fun DrawScope.drawSwipeHint(c: Offset, r: Float, s: PadState, line: Color, accent: Color) {
    drawCircle(line.copy(alpha = line.alpha * 0.6f), r, c, style = Stroke(2.5f * density, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 12f))))
    // Quatro setinhas: "arraste para qualquer lado".
    val chev = line.copy(alpha = line.alpha * 0.8f)
    listOf(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f).forEach { (vx, vy) ->
        val tip = Offset(c.x + vx * r * 0.62f, c.y + vy * r * 0.62f)
        val back = Offset(c.x + vx * r * 0.42f, c.y + vy * r * 0.42f)
        val side = r * 0.14f
        drawLine(chev, tip, Offset(back.x + vy * side, back.y + vx * side), strokeWidth = 4f * density, cap = StrokeCap.Round)
        drawLine(chev, tip, Offset(back.x - vy * side, back.y - vx * side), strokeWidth = 4f * density, cap = StrokeCap.Round)
    }
    drawCircle(chev, r * 0.09f, c)
    if (s.dx != 0 || s.dy != 0) {
        val tip = Offset(c.x + s.dx * r * 0.7f, c.y + s.dy * r * 0.7f)
        drawLine(accent, c, tip, strokeWidth = 6f * density, cap = StrokeCap.Round)
        drawCircle(accent, r * 0.16f, tip)
    }
}

/** Inclinar: um "celular" que inclina para a direção atual (toque nele recentraliza). */
private fun DrawScope.drawTiltHint(c: Offset, r: Float, s: PadState, line: Color, pressed: Color) {
    drawCircle(line.copy(alpha = line.alpha * 0.5f), r, c, style = Stroke(2f * density))
    val w = r * 0.9f
    val h = r * 0.5f
    // Setas curvas dos lados: "incline para cá ou para lá".
    drawArc(line.copy(alpha = line.alpha * 0.7f), 150f, 60f, useCenter = false, topLeft = Offset(c.x - r * 0.8f, c.y - r * 0.8f), size = Size(r * 1.6f, r * 1.6f), style = Stroke(3f * density, cap = StrokeCap.Round))
    drawArc(line.copy(alpha = line.alpha * 0.7f), -30f, 60f, useCenter = false, topLeft = Offset(c.x - r * 0.8f, c.y - r * 0.8f), size = Size(r * 1.6f, r * 1.6f), style = Stroke(3f * density, cap = StrokeCap.Round))
    rotate(s.dx * 18f, c) {
        drawRoundRect(if (s.dx != 0 || s.dy != 0) pressed else line.copy(alpha = line.alpha * 0.95f),
            Offset(c.x - w / 2, c.y - h / 2 + s.dy * r * 0.2f), Size(w, h), CornerRadius(h * 0.25f), style = Stroke(3f * density))
    }
}

/**
 * Prévia animada de um tipo de direcional (Configurações): o desenho do jogo, "apertando" as
 * direções em sequência para mostrar como ele funciona.
 */
@Composable
fun DirectionPreview(style: DirectionStyle, look: PadLook, modifier: Modifier = Modifier) {
    val size = 2 * (VirtualPadModel.EDGE + VirtualPadModel.DPAD_RADIUS)
    val model = remember(style) { VirtualPadModel(VirtualPadSpec(face = emptyList()), size, size, style = style) }
    val measurer = rememberTextMeasurer()
    val steps = remember(style) {
        when (style) {
            DirectionStyle.CROSS4 -> listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0, 0 to 0)
            DirectionStyle.TILT -> listOf(0 to 0, 1 to 0, 0 to 0, -1 to 0)
            else -> listOf(0 to -1, 1 to -1, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to 0)
        }
    }
    var i by remember(style) { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(style) {
        while (true) {
            kotlinx.coroutines.delay(520)
            i = (i + 1) % steps.size
        }
    }
    val (dx, dy) = steps[i]
    val len = kotlin.math.hypot(dx.toFloat(), dy.toFloat()).coerceAtLeast(1f)
    val state = PadState(
        dx = dx, dy = dy, kx = dx / len * 0.8f, ky = dy / len * 0.8f,
        ox = if (style == DirectionStyle.FLOATING) model.dpad.x else null,
        oy = if (style == DirectionStyle.FLOATING) model.dpad.y else null,
    )
    Canvas(modifier) {
        // Mini "tela de jogo" atrás do desenho: o direcional aparece igual ao da partida.
        drawRoundRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()),
        )
        val f = this.size.width / (size * density)
        scale(f, f, Offset.Zero) {
            drawPad(model, state, look, measurer, onlyDirection = true)
        }
    }
}
