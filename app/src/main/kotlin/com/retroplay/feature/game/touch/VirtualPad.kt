package com.retroplay.feature.game.touch

import com.retroplay.domain.system.ConsoleButton
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Controle virtual na tela (celular). A geometria é pura (em dp, na tela de referência da TV)
 * para ser testada sem Android: o desenho e o toque usam exatamente as mesmas posições.
 */
data class VirtualPadSpec(
    /** Botões de ação em linhas, de cima para baixo. */
    val face: List<List<ConsoleButton>>,
    /** Losango (SNES): cima, direita, baixo, esquerda. */
    val diamond: Boolean = false,
    val shoulders: List<ConsoleButton> = emptyList(),
    /** Botões pequenos no centro de baixo (Select/Start/Ficha/Pause). */
    val center: List<ConsoleButton> = emptyList(),
    /**
     * Dois analógicos (N64): direcional em cima à esquerda, analógico esquerdo e direito embaixo,
     * como no DualShock. [stickButtons] = L3 e R3 (apertar os analógicos), ao lado de cada um.
     */
    val dualAnalog: Boolean = false,
    val stickButtons: List<ConsoleButton> = emptyList(),
)

object VirtualPadSpecs {
    /** @param neoGeo arcade: jogo de Neo Geo usa só A, B, C, D (os demais, até 6 botões). */
    fun forSystem(system: GameSystem, sixButtons: Boolean = true, neoGeo: Boolean = false): VirtualPadSpec {
        val b = system.controllerLayout.buttons
        fun of(rp: RetroPadButton) = b.first { it.retroPad == rp }
        return when (system.id) {
            SystemRegistry.Ids.SNES -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.X), of(RetroPadButton.A), of(RetroPadButton.B), of(RetroPadButton.Y))),
                diamond = true,
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            SystemRegistry.Ids.MEGA_DRIVE -> {
                // Na ordem do controle: A B C embaixo, X Y Z em cima (6 botões).
                val bottom = listOf(of(RetroPadButton.Y), of(RetroPadButton.B), of(RetroPadButton.A))
                val top = listOf(of(RetroPadButton.L), of(RetroPadButton.X), of(RetroPadButton.R))
                VirtualPadSpec(
                    face = if (sixButtons) listOf(top, bottom) else listOf(bottom),
                    center = if (sixButtons) listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)) else listOf(of(RetroPadButton.START)),
                )
            }
            SystemRegistry.Ids.MASTER_SYSTEM -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.B), of(RetroPadButton.A))),
                center = listOf(of(RetroPadButton.START)),
            )
            SystemRegistry.Ids.ARCADE -> VirtualPadSpec(
                face = if (neoGeo) {
                    listOf(listOf(of(RetroPadButton.Y), of(RetroPadButton.X)), listOf(of(RetroPadButton.B), of(RetroPadButton.A)))
                } else {
                    // Botões 1-2-3 em cima e 4-5-6 embaixo (socos e chutes nos jogos de luta).
                    listOf(listOf(of(RetroPadButton.B), of(RetroPadButton.A), of(RetroPadButton.Y)), listOf(of(RetroPadButton.X), of(RetroPadButton.L), of(RetroPadButton.R)))
                },
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            // Nintendo 64: B e A, gatilhos L, R e Z; analógico esquerdo (o direcional do controle fica em cima)
            // e o direito faz os botões C.
            SystemRegistry.Ids.NINTENDO_64 -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.Y), of(RetroPadButton.B))),
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R), of(RetroPadButton.L2)),
                center = listOf(of(RetroPadButton.START)),
                dualAnalog = true,
            )
            // PSP: como o do PlayStation, só com L e R (o direcional da tela também move o analógico).
            SystemRegistry.Ids.PSP -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.X), of(RetroPadButton.A), of(RetroPadButton.B), of(RetroPadButton.Y))),
                diamond = true,
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            SystemRegistry.Ids.PLAYSTATION -> VirtualPadSpec(
                // △ em cima, ○ à direita, ✕ embaixo, □ à esquerda.
                face = listOf(listOf(of(RetroPadButton.X), of(RetroPadButton.A), of(RetroPadButton.B), of(RetroPadButton.Y))),
                diamond = true,
                // L1/R1 em cima; L2/R2 logo abaixo.
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R), of(RetroPadButton.L2), of(RetroPadButton.R2)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            // Nintendinho: B e A lado a lado (A à direita), Select e Start.
            SystemRegistry.Ids.NES -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.B), of(RetroPadButton.A))),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            SystemRegistry.Ids.GBA -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.B), of(RetroPadButton.A))),
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            // Atari 2600: alavanca, um botão de fogo e as chaves Select/Reset do console.
            SystemRegistry.Ids.ATARI_2600 -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.B))),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
            )
            // Console novo: tudo que não é direcional vira botão de ação.
            else -> VirtualPadSpec(face = b.filter { it.retroPad !in DIRECTIONS }.chunked(3))
        }
    }

    val DIRECTIONS = setOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
}

enum class PadShape { CIRCLE, PILL }

/**
 * Tipo de direcional na tela (Configurações → Controles → Direcional na tela; vale para todos ou
 * por console). [AUTO] usa o do console: alavanca no Arcade e no Atari, cruz nos demais.
 */
enum class DirectionStyle(val key: String) {
    AUTO("auto"),
    /** Cruz clássica, 8 direções. */
    CROSS("cross"),
    /** Cruz só com cima/baixo/esquerda/direita (quebra-cabeças, RPGs, menus). */
    CROSS4("cross4"),
    /** Alavanca de fliperama com bolinha. */
    ARCADE("arcade"),
    /** Analógico: o pino segue o dedo; área de toque maior. */
    ANALOG("analog"),
    /** Analógico flutuante: nasce onde o polegar tocar na metade esquerda. */
    FLOATING("floating"),
    /** Quatro botões de seta separados (dois dedos = diagonal). */
    ARROWS("arrows"),
    /** Oito botões em volta (como o teclado numérico): diagonais com um toque só. */
    NUMPAD("numpad"),
    /** Disco redondo com 8 setores (estilo controle de corrida/Saturn). */
    DISC("disc"),
    /** Deslizar: toque em qualquer lugar da esquerda e arraste para a direção. */
    SWIPE("swipe"),
    /** Inclinar o aparelho (sensor de movimento); toque à esquerda recentraliza. */
    TILT("tilt");

    companion object {
        fun of(value: String) = entries.firstOrNull { it.key == value } ?: AUTO

        /** O tipo de fato usado: [AUTO] vira alavanca se o console usa alavanca ([stick]). */
        fun resolve(value: String, stick: Boolean): DirectionStyle =
            of(value).let { if (it == AUTO) (if (stick) ARCADE else CROSS) else it }

        val KEYS = entries.map { it.key }
    }
}

/** Um dedo na tela: posição atual e onde ele encostou (dp). */
data class Touch(val x: Float, val y: Float, val startX: Float = x, val startY: Float = y)

/** Um elemento desenhado: botão, direcional ou menu. Coordenadas do centro, em dp. */
data class PadElement(
    val id: String,
    val shape: PadShape,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val label: String,
    val button: RetroPadButton? = null,
    val highlighted: Boolean = false,
    /** Botão de direção (setas / teclado numérico): (dx, dy). */
    val dir: Pair<Int, Int>? = null,
) {
    fun hit(px: Float, py: Float, margin: Float): Boolean = when (shape) {
        PadShape.CIRCLE -> hypot(px - x, py - y) <= width / 2 + margin
        PadShape.PILL -> abs(px - x) <= width / 2 + margin && abs(py - y) <= height / 2 + margin
    }
}

/**
 * Saída do controle num instante: botões pressionados, direcional (-1, 0, 1) e menu.
 * [kx]/[ky]: posição do pino (analógico, alavanca), de -1 a 1; [ox]/[oy]: onde o analógico
 * flutuante nasceu (dp), ou null. [lx]/[ly] e [rx]/[ry]: analógicos esquerdo e direito (N64),
 * de -1 a 1; [lox]/[loy] e [rox]/[roy]: onde o dedo encostou em cada um (o pino nasce ali).
 */
data class PadState(
    val buttons: Set<RetroPadButton> = emptySet(),
    val dx: Int = 0,
    val dy: Int = 0,
    val menu: Boolean = false,
    val kx: Float = 0f,
    val ky: Float = 0f,
    val ox: Float? = null,
    val oy: Float? = null,
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    val lox: Float? = null,
    val loy: Float? = null,
    val rox: Float? = null,
    val roy: Float? = null,
    /** O analógico direito está sendo movido pela mira (arrastar na tela), não pelo pino. */
    val aiming: Boolean = false,
)

/**
 * Geometria do controle. [scale] = tamanho dos botões (0,8 a 1,3); [offsets] = deslocamento (dp)
 * de cada elemento em relação à posição padrão, salvo pelo editor de posições (por console).
 */
class VirtualPadModel(
    spec: VirtualPadSpec,
    val width: Float,
    val height: Float,
    val scale: Float = 1f,
    offsets: Map<String, Pair<Float, Float>> = emptyMap(),
    val style: DirectionStyle = DirectionStyle.CROSS,
    /** Mira: arrastar na área livre da direita move o analógico direito (só com [VirtualPadSpec.dualAnalog]). */
    val aim: Boolean = false,
) {
    val elements: List<PadElement>
    val dpad: PadElement
    /** Analógicos esquerdo e direito (N64), ou null. */
    val leftStick: PadElement?
    val rightStick: PadElement?
    private val dual = spec.dualAnalog

    init {
        val s = scale.coerceIn(0.6f, 1.5f)
        val dpadR = DPAD_RADIUS * s
        val clusterR = CLUSTER_RADIUS * s
        val spacing = SPACING * s
        val stagger = STAGGER * s
        val buttonR = BUTTON_RADIUS * s
        val pillW = PILL_W * s
        val pillH = PILL_H * s
        val shW = SHOULDER_W * s
        val shH = SHOULDER_H * s
        fun face(b: ConsoleButton, x: Float, y: Float) =
            PadElement(b.label, PadShape.CIRCLE, x, y, buttonR * 2, buttonR * 2, b.label, b.retroPad, b.highlighted)

        val list = ArrayList<PadElement>()
        // Dois analógicos: ombros numa fileira só, direcional e botões em cima, analógicos embaixo.
        val top = if (spec.dualAnalog) EDGE + shH + 12f else 0f
        if (spec.dualAnalog) {
            val dR = dpadR * DUAL_DPAD
            val stickR = STICK_RADIUS * s
            list += PadElement("dpad", PadShape.CIRCLE, EDGE + dR, top + dR, dR * 2, dR * 2, "")
            val lx = EDGE + dR + stickR + 40f * s
            val rx = width - (EDGE + clusterR * 2 + stickR * 0.2f)
            val sy = height - EDGE / 2 - stickR
            list += PadElement("lstick", PadShape.CIRCLE, lx, sy, stickR * 2, stickR * 2, "")
            list += PadElement("rstick", PadShape.CIRCLE, rx, sy, stickR * 2, stickR * 2, "")
            val small = STICK_BUTTON_RADIUS * s
            spec.stickButtons.getOrNull(0)?.let { b ->
                list += PadElement(b.label, PadShape.CIRCLE, lx + stickR * 0.9f, sy - stickR * 0.95f, small * 2, small * 2, b.label, b.retroPad)
            }
            spec.stickButtons.getOrNull(1)?.let { b ->
                list += PadElement(b.label, PadShape.CIRCLE, rx - stickR * 0.9f, sy - stickR * 0.95f, small * 2, small * 2, b.label, b.retroPad)
            }
        } else {
            list += PadElement("dpad", PadShape.CIRCLE, EDGE + dpadR, height - EDGE - dpadR, dpadR * 2, dpadR * 2, "")
        }
        val cx = width - EDGE - clusterR
        val cy = if (spec.dualAnalog) top + clusterR else height - EDGE - clusterR
        if (spec.diamond && spec.face.firstOrNull()?.size == 4) {
            val (top, right, bottom, left) = spec.face.first()
            listOf(top to (0f to -spacing), right to (spacing to 0f), bottom to (0f to spacing), left to (-spacing to 0f)).forEach { (b, o) ->
                list += face(b, cx + o.first, cy + o.second)
            }
        } else {
            val rows = spec.face
            val y0 = cy + (rows.size - 1) * spacing / 2
            rows.reversed().forEachIndexed { k, row ->
                val y = y0 - k * spacing
                row.forEachIndexed { j, b ->
                    val x = cx + (j - (row.size - 1) / 2f) * spacing + k * stagger - (rows.size - 1) * stagger / 2
                    list += face(b, x, y)
                }
            }
        }
        val centerW = if (spec.dualAnalog) pillW * 0.84f else pillW
        spec.center.forEachIndexed { i, b ->
            val x = width / 2 + (i - (spec.center.size - 1) / 2f) * (centerW + 24f)
            list += PadElement(b.label, PadShape.PILL, x, height - EDGE / 2 - pillH / 2, centerW, pillH, b.label, b.retroPad, b.highlighted)
        }
        // Ombros: pares (esquerdo, direito) em fileiras de cima para baixo (L1 R1, depois L2 R2).
        // Com dois analógicos, numa fileira só: L1 L2 na esquerda, R2 R1 na direita.
        spec.shoulders.forEachIndexed { i, b ->
            val inner = (i / 2) * (shW + SHOULDER_GAP)
            val x = if (i % 2 == 0) EDGE + shW / 2 else width - EDGE - shW / 2
            val y = EDGE + shH / 2 + (i / 2) * (shH + SHOULDER_GAP)
            if (spec.dualAnalog) {
                list += PadElement(b.label, PadShape.PILL, if (i % 2 == 0) x + inner else x - inner, EDGE + shH / 2, shW, shH, b.label, b.retroPad)
            } else {
                list += PadElement(b.label, PadShape.PILL, x, y, shW, shH, b.label, b.retroPad)
            }
        }
        list += PadElement("menu", PadShape.CIRCLE, width / 2, EDGE / 2 + MENU_RADIUS, MENU_RADIUS * 2, MENU_RADIUS * 2, "☰")
        // Posições personalizadas, sempre dentro da tela.
        val placed = list.map { e ->
            val o = offsets[e.id] ?: return@map e
            e.copy(
                x = (e.x + o.first).coerceIn(e.width / 2, width - e.width / 2),
                y = (e.y + o.second).coerceIn(e.height / 2, height - e.height / 2),
            )
        }
        dpad = placed.first { it.id == "dpad" }
        leftStick = placed.firstOrNull { it.id == "lstick" }
        rightStick = placed.firstOrNull { it.id == "rstick" }
        // Setas e teclado numérico: botões de direção em volta do centro do direcional (movem juntos).
        elements = placed + directionButtons(dpad, style)
    }

    private fun directionButtons(d: PadElement, style: DirectionStyle): List<PadElement> {
        val r = d.width / 2
        return when (style) {
            DirectionStyle.ARROWS -> {
                val br = r * 0.36f
                val dist = r * 0.64f
                listOf(Triple("dir_up", 0 to -1, "▲"), Triple("dir_right", 1 to 0, "▶"), Triple("dir_down", 0 to 1, "▼"), Triple("dir_left", -1 to 0, "◀"))
                    .map { (id, v, label) -> PadElement(id, PadShape.CIRCLE, d.x + v.first * dist, d.y + v.second * dist, br * 2, br * 2, label, dir = v) }
            }
            DirectionStyle.NUMPAD -> {
                val cell = r * 0.62f
                val labels = mapOf((-1 to -1) to "◤", (0 to -1) to "▲", (1 to -1) to "◥", (-1 to 0) to "◀", (1 to 0) to "▶", (-1 to 1) to "◣", (0 to 1) to "▼", (1 to 1) to "◢")
                labels.map { (v, label) ->
                    PadElement("dir_${v.first}_${v.second}", PadShape.PILL, d.x + v.first * cell, d.y + v.second * cell, cell * 0.92f, cell * 0.92f, label, dir = v)
                }
            }
            else -> emptyList()
        }
    }

    /** Junta todos os dedos na tela num estado; cada dedo aperta no máximo um botão (o mais próximo). */
    fun stateFor(points: List<Pair<Float, Float>>): PadState = state(points.map { (x, y) -> Touch(x, y) })

    /** Como [stateFor], com o ponto onde cada dedo encostou (analógico flutuante e deslizar). */
    fun state(touches: List<Touch>): PadState {
        val buttons = HashSet<RetroPadButton>()
        var dx = 0
        var dy = 0
        var kx = 0f
        var ky = 0f
        var ox: Float? = null
        var oy: Float? = null
        var menu = false
        var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f
        var lox: Float? = null; var loy: Float? = null; var rox: Float? = null; var roy: Float? = null
        var aiming = false
        val r = dpad.width / 2
        val others = elements.filter { it !== dpad && it.dir == null && it !== leftStick && it !== rightStick }
        /** Analógico: o pino nasce onde o dedo encostou (dentro da área do analógico) e segue o dedo. */
        fun stick(s: PadElement, t: Touch): Triple<Float, Float, Pair<Float, Float>> {
            val sr = s.width / 2
            val vx = t.x - t.startX
            val vy = t.y - t.startY
            val len = hypot(vx, vy)
            if (len < sr * STICK_DEADZONE) return Triple(0f, 0f, t.startX to t.startY)
            val k = minOf(1f, len / (sr * 0.8f))
            return Triple(vx / len * k, vy / len * k, t.startX to t.startY)
        }
        fun merge(d: Pair<Int, Int>) {
            if (d.first != 0) dx = d.first
            if (d.second != 0) dy = d.second
        }
        for (t in touches) {
            if (dual) {
                val ls = leftStick
                val rs = rightStick
                if (ls != null && hypot(t.startX - ls.x, t.startY - ls.y) <= ls.width / 2 * STICK_ZONE &&
                    others.none { it.hit(t.startX, t.startY, 0f) }
                ) {
                    val (x, y, o) = stick(ls, t); lx = x; ly = y; lox = o.first; loy = o.second
                    continue
                }
                if (rs != null && hypot(t.startX - rs.x, t.startY - rs.y) <= rs.width / 2 * STICK_ZONE &&
                    others.none { it.hit(t.startX, t.startY, 0f) }
                ) {
                    val (x, y, o) = stick(rs, t); rx = x; ry = y; rox = o.first; roy = o.second
                    continue
                }
                // Mira: arrastar na área livre da direita é o analógico direito (relativo a onde encostou).
                if (aim && t.startX > width * 0.5f && t.startY > EDGE + SHOULDER_H &&
                    elements.none { it.hit(t.startX, t.startY, HIT_MARGIN) }
                ) {
                    val vx = (t.x - t.startX) / AIM_RANGE
                    val vy = (t.y - t.startY) / AIM_RANGE
                    val len = hypot(vx, vy)
                    if (len > 0.08f) {
                        val k = minOf(1f, len) / len
                        rx = vx * k; ry = vy * k
                    }
                    aiming = true
                    continue
                }
            }
            when (style) {
                DirectionStyle.FLOATING, DirectionStyle.SWIPE -> if (inDirectionZone(t.startX, t.startY, others)) {
                    val vx = t.x - t.startX
                    val vy = t.y - t.startY
                    if (style == DirectionStyle.FLOATING) {
                        merge(direction(vx, vy, r))
                        val len = hypot(vx, vy).coerceAtLeast(1f)
                        val k = minOf(1f, len / r)
                        kx = vx / len * k; ky = vy / len * k
                        ox = t.startX; oy = t.startY
                    } else {
                        // Deslizar: basta arrastar ~16 dp.
                        merge(direction(vx, vy, SWIPE_DEADZONE / 0.22f))
                    }
                    continue
                }
                DirectionStyle.TILT -> if (dpad.hit(t.startX, t.startY, r * 0.35f)) continue // recentralizar (na camada)
                DirectionStyle.ARROWS, DirectionStyle.NUMPAD -> {
                    val hit = elements.filter { it.dir != null && it.hit(t.x, t.y, HIT_MARGIN) }.minByOrNull { hypot(t.x - it.x, t.y - it.y) }
                    if (hit != null) { merge(hit.dir!!); continue }
                }
                else -> {
                    val margin = if (style == DirectionStyle.CROSS || style == DirectionStyle.CROSS4) r * 0.35f else r * 0.7f
                    if (dpad.hit(t.x, t.y, margin)) {
                        val vx = t.x - dpad.x
                        val vy = t.y - dpad.y
                        merge(
                            when (style) {
                                DirectionStyle.CROSS4 -> direction4(vx, vy, r)
                                DirectionStyle.ANALOG -> direction(vx, vy, r * 0.75f)
                                else -> direction(vx, vy, r)
                            },
                        )
                        val len = hypot(vx, vy).coerceAtLeast(1f)
                        val k = minOf(1f, len / r)
                        kx = vx / len * k; ky = vy / len * k
                        continue
                    }
                }
            }
            val hit = others.filter { it.hit(t.x, t.y, HIT_MARGIN) }.minByOrNull { hypot(t.x - it.x, t.y - it.y) } ?: continue
            if (hit.id == "menu") menu = true else hit.button?.let(buttons::add)
        }
        return PadState(buttons, dx, dy, menu, kx, ky, ox, oy, lx, ly, rx, ry, lox, loy, rox, roy, aiming)
    }

    /** Analógico flutuante / deslizar: metade esquerda, abaixo do topo, fora dos outros botões. */
    private fun inDirectionZone(x: Float, y: Float, others: List<PadElement>): Boolean =
        x < width * 0.45f && y > height * 0.22f && others.none { it.hit(x, y, HIT_MARGIN) } &&
            leftStick?.let { hypot(x - it.x, y - it.y) > it.width / 2 * STICK_ZONE } != false

    /** Elemento mais perto de um toque (editor de posições). */
    fun elementAt(px: Float, py: Float): PadElement? =
        elements.filter { it.hit(px, py, HIT_MARGIN * 2) }.minByOrNull { hypot(px - it.x, py - it.y) }
            ?.let { if (it.dir != null) dpad else it } // setas e teclado movem junto com o direcional

    companion object {
        const val EDGE = 36f
        const val DPAD_RADIUS = 92f
        const val CLUSTER_RADIUS = 100f
        const val BUTTON_RADIUS = 34f
        const val SPACING = 74f
        const val STAGGER = 22f
        const val PILL_W = 96f
        const val PILL_H = 40f
        const val SHOULDER_W = 120f
        const val SHOULDER_H = 48f
        const val SHOULDER_GAP = 14f
        const val MENU_RADIUS = 24f
        const val HIT_MARGIN = 10f
        const val SWIPE_DEADZONE = 16f
        /** Dois analógicos: direcional menor (70%), analógicos e botões L3/R3. */
        const val DUAL_DPAD = 0.7f
        const val STICK_RADIUS = 64f
        const val STICK_BUTTON_RADIUS = 21f
        /** Área de toque do analógico (o dedo pode encostar um pouco fora do círculo). */
        const val STICK_ZONE = 1.35f
        const val STICK_DEADZONE = 0.12f
        /** Mira: arrastar este tanto (dp) a partir de onde encostou = analógico no máximo. */
        const val AIM_RANGE = 70f

        /** Só 4 direções: vale o eixo mais forte. */
        fun direction4(dx: Float, dy: Float, radius: Float = DPAD_RADIUS): Pair<Int, Int> {
            if (hypot(dx, dy) < radius * 0.22f) return 0 to 0
            return if (abs(dx) >= abs(dy)) (if (dx > 0) 1 else -1) to 0 else 0 to (if (dy > 0) 1 else -1)
        }

        /** 8 direções; zona morta no centro. */
        fun direction(dx: Float, dy: Float, radius: Float = DPAD_RADIUS): Pair<Int, Int> {
            val len = hypot(dx, dy)
            if (len < radius * 0.22f) return 0 to 0
            val sin22 = 0.3827f
            val x = if (abs(dx) / len > sin22) (if (dx > 0) 1 else -1) else 0
            val y = if (abs(dy) / len > sin22) (if (dy > 0) 1 else -1) else 0
            return x to y
        }
    }
}

/** Posições personalizadas: "A:12.0,-30.5;dpad:0.0,10.0" (deslocamento em dp por elemento). */
object PadLayoutCodec {
    fun decode(raw: String): Map<String, Pair<Float, Float>> = raw.split(';').mapNotNull { part ->
        val id = part.substringBeforeLast(':', "")
        val xy = part.substringAfterLast(':', "").split(',')
        if (id.isEmpty() || xy.size != 2) return@mapNotNull null
        val x = xy[0].toFloatOrNull() ?: return@mapNotNull null
        val y = xy[1].toFloatOrNull() ?: return@mapNotNull null
        id to (x to y)
    }.toMap()

    fun encode(offsets: Map<String, Pair<Float, Float>>): String =
        offsets.filterValues { it.first != 0f || it.second != 0f }.entries.sortedBy { it.key }
            .joinToString(";") { (id, o) -> "$id:${"%.1f".format(java.util.Locale.ROOT, o.first)},${"%.1f".format(java.util.Locale.ROOT, o.second)}" }
}
