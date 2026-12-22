package com.retroplay.feature.game.touch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.text.withStyle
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
    /** Modelo Corrida (volante e pedal), ou null. */
    racing: RacingSetup? = null,
    /** Modelo Tiro (analógico onde toca e tiro que mira), ou null. */
    shooter: ShooterSetup? = null,
    /** Modelo Futebol (Passe, Chute, Lançamento, Trocar), ou null. */
    soccer: SoccerSetup? = null,
    /** Ficha de cada botão (tamanho, formato, transparência, nome). */
    looks: Map<String, ButtonLook> = emptyMap(),
    /** Botões criados no editor e os que estão presos agora ("toca = prende"), desenhados apertados. */
    customs: List<com.retroplay.domain.input.CustomButton> = emptyList(),
    customHeld: Set<String> = emptySet(),
    /** Sensibilidade do giroscópio na mira do modelo Tiro. */
    gyroSens: com.retroplay.domain.input.GyroSensitivity = com.retroplay.domain.input.GyroSensitivity.MEDIUM,
    /** Botões escondidos da tela (ids). */
    hidden: Set<String> = emptySet(),
    /** Botão "a pé / no carro" com este rótulo, ou null. */
    vehicle: String? = null,
    /** Botões presos com um toque (desenhados apertados). */
    held: Set<com.retroplay.domain.system.RetroPadButton> = emptySet(),
    /** Laboratório: desenha os dedos, o dono de cada um e os valores. */
    lab: Boolean = false,
    /** Dicas de 3 segundos do modelo novo (volante, pedal), ou null. */
    hints: Pair<String, String>? = null,
    /** Hora do evento de toque (uptime, ms), para medir o atraso. */
    onTouchTime: ((Long) -> Unit)? = null,
    motionZone: com.retroplay.domain.input.MotionZone = com.retroplay.domain.input.MotionZone.MEDIUM,
    onMotion: (() -> Unit)? = null,
    tiltEnabled: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val model = remember(tiltEnabled, spec, maxWidth, maxHeight, scale, offsets, style, aim, racing, shooter, lab, hidden, vehicle, soccer, looks, customs) {
            VirtualPadModel(spec, maxWidth.value, maxHeight.value, scale, offsets, style, aim, racing, shooter, lab, hidden, vehicle, soccer, looks, customs)
        }
        var current by remember(model) { mutableStateOf(PadState()) }
        val latest by rememberUpdatedState(onState)
        val measurer = rememberTextMeasurer()
        val look = PadLook(skin, opacity, accent)
        var touches by remember(model) { mutableStateOf(emptyList<Touch>()) }
        // Inclinar o aparelho: direção vinda do sensor de movimento.
        val tilt = if ((tiltEnabled || style == DirectionStyle.TILT) && racing == null && shooter == null) rememberTilt(touches, model) else null
        // Corrida inclinando o aparelho: valor contínuo (zona morta, máximo e suavização).
        val tiltSteer = if (racing?.tiltSteer == true) rememberTiltSteer(touches, model, racing.sensitivity, motionZone) else null
        // Tiro: girar o aparelho também mira.
        val gyro = if (shooter != null && shooter.gyro != com.retroplay.domain.input.GyroAimMode.OFF && shooter.aim != com.retroplay.domain.input.AimTarget.OFF) rememberGyroAim(gyroSens, motionZone, shooter.gyro == com.retroplay.domain.input.GyroAimMode.CONTINUOUS) else null
        fun publish() {
            var state = model.state(touches, gyro?.value ?: VirtualPadModel.NO_GYRO, android.os.SystemClock.uptimeMillis())
            tilt?.value?.let { (tx, ty) ->
                if (state.nav == null && state.dx == 0 && state.dy == 0 && state.lx == 0f && state.ly == 0f &&
                    touches.none { model.dpad.hit(it.startX, it.startY, model.dpad.width * .18f) }) {
                    state = if (soccer != null || spec.dualAnalog || spec.leftAnalog)
                        state.copy(lx = tx.toFloat(), ly = ty.toFloat(), dx = if (soccer != null) tx else 0, dy = if (soccer != null) ty else 0)
                    else state.copy(dx = tx, dy = ty)
                }
            }
            tiltSteer?.value?.let { state = state.copy(steer = it) }
            if (state != current) {
                current = state
                latest(state)
            }
        }
        androidx.compose.runtime.LaunchedEffect(tilt?.value) { if (tilt != null) publish() }
        androidx.compose.runtime.LaunchedEffect(tiltSteer?.value) { if (tiltSteer != null) publish() }
        androidx.compose.runtime.LaunchedEffect(gyro?.value) { if (gyro != null) publish() }
        // Mira de touchpad: com o dedo parado não chega evento novo; reavalia a cada quadro para a câmera parar.
        val touchpadAiming = current.aiming && shooter?.area == com.retroplay.domain.input.AimArea.TOUCHPAD
        androidx.compose.runtime.LaunchedEffect(touchpadAiming) {
            if (touchpadAiming) while (true) androidx.compose.runtime.withFrameMillis { publish() }
        }
        Canvas(
            Modifier.fillMaxSize().testTag("virtual_pad").pointerInput(model) {
                val starts = HashMap<androidx.compose.ui.input.pointer.PointerId, Pair<Float, Float>>()
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val list = ArrayList<Touch>()
                        onTouchTime?.invoke(event.changes.maxOf { it.uptimeMillis })
                        event.changes.forEach { c ->
                            val x = c.position.x.toDp().value
                            val y = c.position.y.toDp().value
                            if (c.pressed) {
                                val start = starts.getOrPut(c.id) { x to y }
                                list += Touch(x, y, start.first, start.second, c.id.value)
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
        ) {
            drawPad(model, if (held.isEmpty() && customHeld.isEmpty()) current else current.copy(buttons = current.buttons + held, custom = current.custom + customHeld), look, measurer)
            hints?.let { drawHints(model, it, look, measurer) }
            if (lab) drawLab(current, look, measurer)
        }
        if (onMotion != null) {
            MotionShortcut(model, maxWidth.value, maxHeight.value,
                racing?.tiltSteer ?: (shooter?.let { it.gyro != com.retroplay.domain.input.GyroAimMode.OFF && it.aim != com.retroplay.domain.input.AimTarget.OFF } ?: tiltEnabled),
                racing != null, accent, onMotion)
        }
    }
}

/** Dicas do modelo Corrida/Tiro: um balão em cima do volante (ou área de andar) e outro no pedal (ou tiro). */
private fun DrawScope.drawHints(model: VirtualPadModel, hints: Pair<String, String>, look: PadLook, measurer: TextMeasurer) {
    val k = density
    fun bubble(text: String, cx: Float, bottom: Float) {
        val t = measurer.measure(text, TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold))
        val w = t.size.width + 24f * k
        val h = t.size.height + 14f * k
        val left = (cx * k - w / 2).coerceIn(8f * k, size.width - w - 8f * k)
        val top = bottom * k - h
        drawRoundRect(Color.Black.copy(alpha = 0.72f), Offset(left, top), Size(w, h), CornerRadius(h / 2))
        drawRoundRect(look.accent, Offset(left, top), Size(w, h), CornerRadius(h / 2), style = Stroke(2f * k))
        drawText(t, topLeft = Offset(left + 12f * k, top + 7f * k))
    }
    val wheel = model.dpad
    bubble(hints.first, wheel.x, wheel.y - wheel.height / 2 - 10f)
    (model.pedal ?: model.elements.firstOrNull { it.id == "fire" })?.let { bubble(hints.second, it.x, it.y - it.height / 2 - 10f) }
}

/** Laboratório: círculo em cada dedo com o dono e um painel com os valores enviados. */
private fun DrawScope.drawLab(s: PadState, look: PadLook, measurer: TextMeasurer) {
    val k = density
    val style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    s.fingers.forEach { f ->
        val c = Offset(f.x * k, f.y * k)
        drawCircle(look.accent.copy(alpha = 0.35f), 34f * k, c)
        drawCircle(look.accent, 34f * k, c, style = Stroke(2f * k))
        val t = measurer.measure(f.owner, style)
        drawRoundRect(Color.Black.copy(alpha = 0.7f), Offset(c.x - t.size.width / 2f - 6f * k, c.y - 58f * k), Size(t.size.width + 12f * k, t.size.height + 4f * k), CornerRadius(6f * k))
        drawText(t, topLeft = Offset(c.x - t.size.width / 2f, c.y - 56f * k))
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
    racing: RacingSetup? = null,
    shooter: ShooterSetup? = null,
    soccer: SoccerSetup? = null,
    /** Botões escondidos: aparecem apagados aqui; o olho de cada botão esconde/mostra. */
    hidden: Set<String> = emptySet(),
    onHiddenChange: (Set<String>) -> Unit = {},
    /** Ficha de cada botão; tocar num botão o escolhe ([selected]) para editar a ficha. */
    looks: Map<String, ButtonLook> = emptyMap(),
    selected: String? = null,
    onSelect: (String?) -> Unit = {},
    /** Chamado ao começar a arrastar (para o Desfazer guardar o estado anterior). */
    onDragStart: () -> Unit = {},
    /** Botões criados no editor. */
    customs: List<com.retroplay.domain.input.CustomButton> = emptyList(),
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth.value
        val h = maxHeight.value
        val latestHidden by rememberUpdatedState(hidden)
        val latestHiddenChange by rememberUpdatedState(onHiddenChange)
        val model = remember(spec, w, h, scale, offsets, style, racing, shooter, soccer, looks, customs) { VirtualPadModel(spec, w, h, scale, offsets, style, racing = racing, shooter = shooter, soccer = soccer, looks = looks, customs = customs) }
        val latestLooks by rememberUpdatedState(looks)
        val latestCustoms by rememberUpdatedState(customs)
        val latestSelect by rememberUpdatedState(onSelect)
        val latestDragStart by rememberUpdatedState(onDragStart)
        val latestOffsets by rememberUpdatedState(offsets)
        val latestChange by rememberUpdatedState(onChange)
        var dragging by remember { mutableStateOf<String?>(null) }
        val measurer = rememberTextMeasurer()
        Canvas(
            Modifier.fillMaxSize().testTag("pad_editor").pointerInput(spec, w, h, scale, "eye") {
                // Toque no olho do botão: esconde ou mostra. Toque no botão: abre a ficha dele.
                detectTapGestures { p ->
                    val m = VirtualPadModel(spec, w, h, scale, latestOffsets, style, racing = racing, shooter = shooter, soccer = soccer, looks = latestLooks, customs = latestCustoms)
                    val x = p.x.toDp().value
                    val y = p.y.toDp().value
                    val e = m.all.filter { VirtualPadModel.canHide(it) }.firstOrNull { eyeHit(it, x, y) }
                    if (e != null) {
                        latestHiddenChange(if (e.id in latestHidden) latestHidden - e.id else latestHidden + e.id)
                        return@detectTapGestures
                    }
                    val hit = m.all.filter { it.hit(x, y, VirtualPadModel.HIT_MARGIN) }.minByOrNull { kotlin.math.hypot(x - it.x, y - it.y) }
                        ?.let { if (it.dir != null) m.dpad else it }
                    latestSelect(hit?.id)
                }
            }.pointerInput(spec, w, h, scale) {
                detectDragGestures(
                    onDragStart = { p ->
                        val m = VirtualPadModel(spec, w, h, scale, latestOffsets, style, racing = racing, shooter = shooter, soccer = soccer, looks = latestLooks, customs = latestCustoms)
                        dragging = m.elementAt(p.x.toDp().value, p.y.toDp().value)?.id
                        if (dragging != null) latestDragStart()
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
            drawPad(model, PadState(), look, measurer, highlightId = dragging ?: selected, include = { it.id !in hidden })
            // Escondidos: apagados e riscados, para dar para trazer de volta.
            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { alpha = 0.3f })
            drawPad(model, PadState(), look, measurer, highlightId = dragging ?: selected, include = { it.id in hidden })
            drawContext.canvas.restore()
            val k = density
            model.all.filter { VirtualPadModel.canHide(it) }.forEach { e ->
                if (e.id in hidden) {
                    drawLine(Color.White.copy(alpha = 0.8f), Offset((e.x - e.width / 2) * k, (e.y + e.height / 2) * k), Offset((e.x + e.width / 2) * k, (e.y - e.height / 2) * k), 3f * k)
                }
                drawEye(eyeCenter(e), e.id !in hidden, look.accent)
            }
        }
    }
}

/** Olho do editor: no canto de cima à direita de cada botão que pode sumir. */
private fun eyeCenter(e: PadElement) = Offset(e.x + e.width / 2 - EYE_R * 0.6f, e.y - e.height / 2 + EYE_R * 0.6f)

private fun eyeHit(e: PadElement, x: Float, y: Float): Boolean {
    val c = eyeCenter(e)
    return kotlin.math.hypot(x - c.x, y - c.y) <= EYE_R + 6f
}

private const val EYE_R = 12f

private fun DrawScope.drawEye(c: Offset, visible: Boolean, accent: Color) {
    val k = density
    val at = Offset(c.x * k, c.y * k)
    val r = EYE_R * k
    drawCircle(if (visible) accent else Color(0xFF555555), r, at)
    drawCircle(Color.White, r, at, style = Stroke(1.5f * k))
    // Olho: contorno e pupila; escondido = riscado.
    drawOval(Color.White, Offset(at.x - r * 0.62f, at.y - r * 0.34f), Size(r * 1.24f, r * 0.68f), style = Stroke(1.6f * k))
    drawCircle(Color.White, r * 0.2f, at)
    if (!visible) drawLine(Color.White, Offset(at.x - r * 0.6f, at.y + r * 0.6f), Offset(at.x + r * 0.6f, at.y - r * 0.6f), 2f * k)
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
    /** Quais botões desenhar (editor: visíveis e escondidos em camadas separadas). */
    include: ((PadElement) -> Boolean)? = null,
) {
    val k = density
    val opacity = look.opacity
    val skin = look.skin
    val idle = Color.White.copy(alpha = 0.22f * opacity)
    val line = Color.White.copy(alpha = 0.75f * opacity)
    val pressedMinimal = look.accent.copy(alpha = 0.85f * opacity)
    fun pressedOf(c: Color) = lerp(c, Color.White, 0.45f).copy(alpha = (0.95f * opacity).coerceAtLeast(0.5f))
    fun fill(c: Color) = c.copy(alpha = (0.92f * opacity).coerceAtLeast(0.25f))

    (if (include != null) model.all.filter(include) else model.elements).filter { !onlyDirection || it.id == "dpad" || it.dir != null }.forEach { e ->
        val center = Offset(e.x * k, e.y * k)
        val selected = highlightId == e.id
        // Transparência própria do botão (ficha do editor): desenha numa camada com alfa.
        val layered = e.alpha < 1f
        if (layered) {
            val m = (maxOf(e.width, e.height) / 2 + 12f) * k
            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(center.x - m, center.y - m, center.x + m, center.y + m), androidx.compose.ui.graphics.Paint().apply { alpha = e.alpha })
        }
        val base = skin?.dpad?.let(::fill) ?: idle
        val dline = skin?.dpadLine?.copy(alpha = opacity) ?: line
        val dpressed = skin?.dpad?.let(::pressedOf) ?: pressedMinimal
        val rr = e.width / 2 * k
        when {
            e.id == "nav" -> drawDpad(center, rr, current.copy(dx = current.nav?.first ?: 0, dy = current.nav?.second ?: 0), base, dline, dpressed)
            e.id == "wheel" -> {
                val ox = current.wox
                val oy = current.woy
                val at = if (ox != null && oy != null) Offset(ox * k, oy * k) else center
                drawWheel(at, rr, current.steer, base, dline, fill(skin?.stickBall ?: look.accent), active = ox != null || current.steer != 0f)
            }
            e.id == "move" -> {
                val ox = current.ox
                val oy = current.oy
                if (ox != null && oy != null) {
                    drawAnalog(Offset(ox * k, oy * k), rr, current.kx, current.ky, base, dline, fill(skin?.stickBall ?: look.accent))
                } else {
                    // Sem dedo: marca tracejada de onde costuma ficar (nasce onde o polegar tocar).
                    drawCircle(dline.copy(alpha = 0.55f * opacity), rr, center, style = Stroke(2.5f * k, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                    drawCircle(base, rr * 0.34f, center)
                    drawCircle(dline.copy(alpha = 0.7f * opacity), rr * 0.34f, center, style = Stroke(2f * k))
                }
            }
            e.custom?.kind == com.retroplay.domain.input.CustomKind.STICK -> {
                // Analógico/direcional extra criado no editor: o pino segue o dedo.
                val (sx, sy) = current.customSticks[e.id] ?: (0f to 0f)
                drawAnalog(center, rr, sx, sy, base, dline, fill(skin?.stickBall ?: look.accent))
                val name = e.text ?: e.label
                if (name.isNotEmpty()) {
                    val t = measurer.measure(name, TextStyle(color = Color.White.copy(alpha = 0.6f * opacity.coerceAtLeast(0.6f)), fontSize = 11.sp, fontWeight = FontWeight.Bold))
                    drawText(t, topLeft = Offset(center.x - t.size.width / 2f, center.y + rr * 0.62f))
                }
            }
            e.id == "pedal" -> drawPedal(e, current.pedal, base, dline, dpressed, look, measurer, k)
            // Visual Onzetec: peças com brilho (a cruz, a alavanca, os analógicos e os botões).
            skin?.neon == true && (e.id == "lstick" || e.id == "rstick") -> {
                val left = e.id == "lstick"
                with(NeonPad) { analog(center, rr, if (left) current.lx else current.rx, if (left) current.ly else current.ry, opacity) }
                val t = measurer.measure(if (left) "L" else "R", TextStyle(color = PadSkins.Onzetec.cream.copy(alpha = 0.6f * opacity.coerceAtLeast(0.6f)), fontSize = 12.sp, fontWeight = FontWeight.Bold))
                drawText(t, topLeft = Offset(center.x - t.size.width / 2f, center.y + rr * 0.62f))
            }
            skin?.neon == true && e.id == "dpad" && model.style in NEON_CROSS -> with(NeonPad) { dpad(center, rr, current, opacity, ring = model.style == DirectionStyle.DISC) }
            skin?.neon == true && e.id == "dpad" && model.style == DirectionStyle.ARCADE -> with(NeonPad) { stick(center, rr, current, opacity) }
            skin?.neon == true && e.id == "dpad" && model.style == DirectionStyle.ANALOG -> with(NeonPad) { analog(center, rr, current.kx, current.ky, opacity) }
            skin?.neon == true && e.dir == null && e.custom?.kind != com.retroplay.domain.input.CustomKind.STICK && e.id != "dpad" -> {
                val on = (e.button != null && e.button in current.buttons) || (e.id == "menu" && current.menu) ||
                    (e.combo != null && current.buttons.containsAll(e.combo)) || e.id in current.custom
                val face = e.id in model.faceIds || (e.shape == PadShape.CIRCLE && e.id != "menu")
                val color = if (face) skin.face[e.label] ?: skin.faceDefault else PadSkins.Onzetec.navy
                if (e.shape == PadShape.CIRCLE) {
                    with(NeonPad) { button(center, rr, color, on, opacity) }
                } else {
                    with(NeonPad) { pill(center, e.width * k, e.height * k, (e.corner ?: e.height / 2) * k, on, opacity, fill = if (face) color else PadSkins.Onzetec.navy) }
                }
            }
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
                val on = (e.button != null && e.button in current.buttons) || (e.id == "menu" && current.menu) ||
                    (e.combo != null && current.buttons.containsAll(e.combo)) || e.id in current.custom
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
                val on = (e.button != null && e.button in current.buttons) || e.id in current.custom
                val isShoulder = e.y < model.height / 2
                // Botão de ação que virou quadrado/retângulo continua com a cor dele.
                val base = skin?.let { if (e.id in model.faceIds) it.face[e.label] ?: it.faceDefault else if (isShoulder) it.shoulder else it.pill }
                val color = when {
                    base == null -> if (on) pressedMinimal else idle
                    on -> pressedOf(base)
                    else -> fill(base)
                }
                val tl = Offset(center.x - e.width / 2 * k, center.y - e.height / 2 * k)
                val size = Size(e.width * k, e.height * k)
                val r = CornerRadius((e.corner ?: e.height / 2) * k)
                drawRoundRect(color, tl, size, r)
                drawRoundRect(if (e.highlighted) look.accent.copy(alpha = opacity) else line, tl, size, r, style = Stroke(2f * k))
            }
        }
        if (selected) drawCircle(look.accent, (maxOf(e.width, e.height) / 2 + 6f) * k, center, style = Stroke(3f * k))
        if (e.id == "fire" && model.shooter?.aim?.let { it != com.retroplay.domain.input.AimTarget.OFF } == true) drawAimMarks(center, e.width / 2 * k, current, look.accent.copy(alpha = opacity.coerceAtLeast(0.6f)))
        val shown = e.text ?: e.label
        if (shown.isNotEmpty() && e.id != "pedal" && e.custom?.kind != com.retroplay.domain.input.CustomKind.STICK) {
            val isShoulder = e.shape == PadShape.PILL && e.y < model.height / 2
            val textColor = when {
                skin == null || e.dir != null -> Color.White
                e.shape == PadShape.PILL -> if (isShoulder) skin.shoulderText else skin.pillText
                else -> skin.faceText[e.label] ?: skin.faceTextDefault
            }.copy(alpha = opacity.coerceAtLeast(0.6f))
            val fontSize = if (e.dir != null) 16f * (e.height / 40f).coerceIn(0.7f, 1.4f)
            else (if (e.shape == PadShape.PILL) 14 else 20) * (e.height / (if (e.shape == PadShape.PILL) VirtualPadModel.PILL_H else VirtualPadModel.BUTTON_RADIUS * 2)).coerceIn(0.7f, 1.4f)
            // Os símbolos do PlayStation desenham menores que letras: compensa.
            val symbol = when {
                shown in setOf("△", "○", "✕", "□") -> 1.7f
                // Nome escolhido no editor: cabe no botão.
                e.text != null || e.custom != null -> (if (shown.any { it in "△○✕□" }) 1.3f else 1f) * (2.6f / shown.length.coerceAtLeast(2)).coerceAtMost(1f)
                // Combinado: cabe o nome inteiro ("LR", "□△", "L2R2").
                e.combo != null -> (if (e.label.any { it in "△○✕□" }) 1.3f else 1f) * (2.5f / e.label.length.coerceAtLeast(2)).coerceAtMost(1f)
                // Futebol: a palavra inteira ("TROCAR") cabe no botão.
                e.id == VirtualPadModel.SOCCER_SWITCH -> (2.6f / e.label.length.coerceAtLeast(2)).coerceAtMost(1f)
                else -> 1f
            }
            val text = if ('\n' in shown) {
                // Futebol: duas funções no mesmo botão (ataque em cima, defesa embaixo, menor).
                val (attack, defense) = shown.split('\n', limit = 2)
                val unit = (e.width / (VirtualPadModel.SOCCER_RADIUS * 2)).coerceIn(0.6f, 1.4f)
                measurer.measure(
                    androidx.compose.ui.text.buildAnnotatedString {
                        withStyle(androidx.compose.ui.text.SpanStyle(fontSize = (15f * unit).sp, fontWeight = FontWeight.Bold)) { append(attack) }
                        append("\n")
                        withStyle(androidx.compose.ui.text.SpanStyle(fontSize = (10f * unit).sp, fontWeight = FontWeight.Medium, color = textColor.copy(alpha = textColor.alpha * 0.8f))) { append(defense) }
                    },
                    TextStyle(color = textColor, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                )
            } else {
                measurer.measure(shown, TextStyle(color = textColor, fontSize = (fontSize * symbol).sp, fontWeight = FontWeight.Bold))
            }
            drawText(text, topLeft = Offset(center.x - text.size.width / 2f, center.y - text.size.height / 2f))
        }
        if (layered) drawContext.canvas.restore()
    }
}

/** Direcionais que o visual Onzetec desenha como cruz (o disco ganha um aro em volta). */
private val NEON_CROSS = setOf(DirectionStyle.AUTO, DirectionStyle.CROSS, DirectionStyle.CROSS4, DirectionStyle.DISC)

/**
 * Volante: aro, três raios e o miolo, girando conforme [steer] (até 110° para cada lado).
 * Sem dedo, fica translúcido onde costuma ficar.
 */
private fun DrawScope.drawWheel(c: Offset, r: Float, steer: Float, base: Color, line: Color, hub: Color, active: Boolean) {
    val alpha = if (active) 1f else 0.7f
    drawCircle(base.copy(alpha = base.alpha * alpha), r * 0.95f, c)
    drawCircle(line.copy(alpha = line.alpha * alpha), r * 0.95f, c, style = Stroke(r * 0.12f))
    rotate(steer * 110f, c) {
        // Raios: esquerdo, direito e de baixo; marca no topo mostra o "reto".
        drawLine(line, Offset(c.x - r * 0.88f, c.y), Offset(c.x - r * 0.2f, c.y), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
        drawLine(line, Offset(c.x + r * 0.2f, c.y), Offset(c.x + r * 0.88f, c.y), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
        drawLine(line, Offset(c.x, c.y + r * 0.2f), Offset(c.x, c.y + r * 0.88f), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
        drawLine(hub, Offset(c.x, c.y - r * 0.99f), Offset(c.x, c.y - r * 0.78f), strokeWidth = r * 0.14f, cap = StrokeCap.Round)
    }
    drawCircle(hub, r * 0.24f, c)
    // Quanto está virado: arco por fora, do topo para o lado.
    if (steer != 0f) {
        drawArc(hub, -90f, steer * 110f, useCenter = false, topLeft = Offset(c.x - r * 1.08f, c.y - r * 1.08f), size = Size(r * 2.16f, r * 2.16f), style = Stroke(r * 0.08f, cap = StrokeCap.Round))
    }
}

/** Tiro que mira: quatro marcas de mira em volta e, mirando, um ponto para onde a mira vai. */
private fun DrawScope.drawAimMarks(c: Offset, r: Float, s: PadState, color: Color) {
    val gap = r * 1.12f
    val len = r * 0.22f
    listOf(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f).forEach { (vx, vy) ->
        drawLine(color, Offset(c.x + vx * gap, c.y + vy * gap), Offset(c.x + vx * (gap + len), c.y + vy * (gap + len)), strokeWidth = 3f * density, cap = StrokeCap.Round)
    }
    if (s.aiming && (s.rx != 0f || s.ry != 0f)) {
        val tip = Offset(c.x + s.rx * r * 1.25f, c.y + s.ry * r * 1.25f)
        drawLine(color, c, tip, strokeWidth = 4f * density, cap = StrokeCap.Round)
        drawCircle(color, r * 0.16f, tip)
    }
}

/** Pedal: parte de cima acelera (rótulo do botão), parte de baixo freia; a parte em uso acende. */
private fun DrawScope.drawPedal(e: PadElement, pedal: Int, base: Color, line: Color, pressed: Color, look: PadLook, measurer: TextMeasurer, k: Float) {
    val tl = Offset((e.x - e.width / 2) * k, (e.y - e.height / 2) * k)
    val size = Size(e.width * k, e.height * k)
    val corner = CornerRadius(e.width * 0.22f * k)
    val brakeH = e.height * VirtualPadModel.PEDAL_BRAKE_ZONE * k
    drawRoundRect(base, tl, size, corner)
    if (pedal == 1) drawRoundRect(pressed, tl, Size(size.width, size.height - brakeH), corner)
    if (pedal == 2) drawRoundRect(Color(0xFFE53935).copy(alpha = 0.85f * look.opacity.coerceAtLeast(0.5f)), Offset(tl.x, tl.y + size.height - brakeH), Size(size.width, brakeH), corner)
    // Ranhuras de borracha, como num pedal de verdade.
    for (i in 1..5) {
        val y = tl.y + (size.height - brakeH) * i / 6f
        drawLine(line.copy(alpha = line.alpha * 0.45f), Offset(tl.x + size.width * 0.22f, y), Offset(tl.x + size.width * 0.78f, y), strokeWidth = 3f * k, cap = StrokeCap.Round)
    }
    drawLine(line, Offset(tl.x + 6f * k, tl.y + size.height - brakeH), Offset(tl.x + size.width - 6f * k, tl.y + size.height - brakeH), strokeWidth = 2f * k)
    drawRoundRect(line, tl, size, corner, style = Stroke(2f * k))
    val textAlpha = look.opacity.coerceAtLeast(0.6f)
    if (e.label.isNotEmpty()) {
        val symbol = if (e.label in setOf("△", "○", "✕", "□")) 1.7f else 1f
        val t = measurer.measure(e.label, TextStyle(color = Color.White.copy(alpha = textAlpha), fontSize = (22f * symbol).sp, fontWeight = FontWeight.Bold))
        drawText(t, topLeft = Offset(e.x * k - t.size.width / 2f, tl.y + (size.height - brakeH) * 0.18f))
    }
    // Freio: seta para baixo.
    val cx = e.x * k
    val cy = tl.y + size.height - brakeH / 2
    val a = brakeH * 0.18f
    drawLine(Color.White.copy(alpha = textAlpha), Offset(cx - a, cy - a / 2), Offset(cx, cy + a / 2), strokeWidth = 4f * k, cap = StrokeCap.Round)
    drawLine(Color.White.copy(alpha = textAlpha), Offset(cx + a, cy - a / 2), Offset(cx, cy + a / 2), strokeWidth = 4f * k, cap = StrokeCap.Round)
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
