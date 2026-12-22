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
    /** Um analógico só (PSP): direcional em cima à esquerda e o analógico embaixo dele, como no aparelho. */
    val leftAnalog: Boolean = false,
    /** Botões combinados criados pelo jogador: cada um aperta todos os botões da lista juntos. */
    val combos: List<List<ConsoleButton>> = emptyList(),
)

object VirtualPadSpecs {
    /**
     * @param neoGeo arcade: jogo de Neo Geo usa só A, B, C, D (os demais, até 6 botões).
     * @param dualShock PS1 com o controle DualShock: os dois analógicos e L3/R3.
     */
    fun forSystem(system: GameSystem, sixButtons: Boolean = true, neoGeo: Boolean = false, dualShock: Boolean = false): VirtualPadSpec {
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
            // PSP: como o do PlayStation, só com L e R, e com o analógico próprio embaixo do direcional.
            SystemRegistry.Ids.PSP -> VirtualPadSpec(
                face = listOf(listOf(of(RetroPadButton.X), of(RetroPadButton.A), of(RetroPadButton.B), of(RetroPadButton.Y))),
                diamond = true,
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
                leftAnalog = true,
            )
            // PS2: o controle do PS1 com DualShock (dois analógicos e L3/R3), sempre.
            SystemRegistry.Ids.PLAYSTATION, SystemRegistry.Ids.PLAYSTATION_2 -> VirtualPadSpec(
                // △ em cima, ○ à direita, ✕ embaixo, □ à esquerda.
                face = listOf(listOf(of(RetroPadButton.X), of(RetroPadButton.A), of(RetroPadButton.B), of(RetroPadButton.Y))),
                diamond = true,
                // L1/R1 em cima; L2/R2 logo abaixo (com DualShock, numa fileira só: L1 L2 ... R2 R1).
                shoulders = listOf(of(RetroPadButton.L), of(RetroPadButton.R), of(RetroPadButton.L2), of(RetroPadButton.R2)),
                center = listOf(of(RetroPadButton.SELECT), of(RetroPadButton.START)),
                // DualShock: direcional em cima à esquerda e os dois analógicos embaixo, como no controle.
                dualAnalog = dualShock || system.id == SystemRegistry.Ids.PLAYSTATION_2,
                stickButtons = if (dualShock || system.id == SystemRegistry.Ids.PLAYSTATION_2) listOf(of(RetroPadButton.L3), of(RetroPadButton.R3)) else emptyList(),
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

/**
 * Um dedo na tela: posição atual e onde ele encostou (dp). [id] identifica o dedo enquanto ele
 * está na tela (para deslizar entre botões sem piscar); -1 = sem identificação.
 */
data class Touch(val x: Float, val y: Float, val startX: Float = x, val startY: Float = y, val id: Long = -1)

/**
 * Modelo Corrida: volante deslizando à esquerda e pedal à direita.
 * @param gas botão do acelerador; [brake] do freio (null = sem freio: frear só solta o acelerador)
 * @param autoGas acelera sozinho; o pedal só freia
 * @param tiltSteer vira inclinando o aparelho (o volante só mostra; tocar nele recentraliza)
 */
data class RacingSetup(
    val gas: RetroPadButton,
    val brake: RetroPadButton?,
    val autoGas: Boolean = false,
    val sensitivity: com.retroplay.domain.input.SteerSensitivity = com.retroplay.domain.input.SteerSensitivity.MEDIUM,
    val tiltSteer: Boolean = false,
)

/**
 * Modelo Tiro: analógico que nasce onde o polegar toca (esquerda) e botão de tiro grande que
 * também mira ao arrastar sem soltar (direita).
 * @param fire botão de tiro; [aim] para onde vai a mira; [invertY] inverte o vertical da mira
 */
data class ShooterSetup(
    val fire: RetroPadButton,
    val aim: com.retroplay.domain.input.AimTarget = com.retroplay.domain.input.AimTarget.OFF,
    val sensitivity: com.retroplay.domain.input.AimSensitivity = com.retroplay.domain.input.AimSensitivity.MEDIUM,
    val invertY: Boolean = false,
    /** Giroscópio somando à mira (girar o aparelho). */
    val gyro: com.retroplay.domain.input.GyroAimMode = com.retroplay.domain.input.GyroAimMode.OFF,
    /** Lado direito livre (fora dos botões) também mira: touchpad, analógico ou desligado. */
    val area: com.retroplay.domain.input.AimArea = com.retroplay.domain.input.AimArea.OFF,
    /** Botão "Mirar e atirar": segura [aimHold] e atira com [aimShot] (sozinho ou com toque extra). */
    val aimFire: com.retroplay.domain.input.AimFireMode = com.retroplay.domain.input.AimFireMode.OFF,
    val aimHold: RetroPadButton = RetroPadButton.R,
    val aimShot: RetroPadButton = RetroPadButton.B,
    val aimFireLabel: String = "MIRA",
    /** Ajustes finos (avançado): sensibilidade por eixo, aceleração, inverter horizontal, zona morta do jogo. */
    val tuning: com.retroplay.domain.input.AimTuning = com.retroplay.domain.input.AimTuning(),
)

/**
 * Modelo Futebol: analógico que nasce onde o polegar toca (esquerda), três botões grandes à
 * direita (Passe, Chute, Lançamento) e "Trocar jogador" perto do polegar esquerdo. Cada botão
 * mostra as duas funções (ataque / defesa), porque o mesmo botão ataca e defende.
 * [lob] e [switch] null = o console não tem o botão (não aparece).
 */
data class SoccerSetup(
    val pass: RetroPadButton,
    val shoot: RetroPadButton,
    val lob: RetroPadButton?,
    val switch: RetroPadButton?,
    val passLabel: String = "PASSE\nPRESSIONAR",
    val shootLabel: String = "CHUTE\nCARRINHO",
    val lobLabel: String = "LANÇAR\nAFASTAR",
    val switchLabel: String = "TROCAR",
    /** Correr sem um dedo a mais: analógico na borda aperta [sprint] (null = desligado). */
    val sprint: RetroPadButton? = null,
)

/** Laboratório do controle: um dedo, onde está e de qual controle ele é. */
data class FingerInfo(val x: Float, val y: Float, val owner: String)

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
    /** Botão combinado: aperta todos estes juntos. */
    val combo: Set<RetroPadButton>? = null,
    /** Personalizado no editor: canto arredondado (dp; null = o do formato), transparência e nome mostrado. */
    val corner: Float? = null,
    val alpha: Float = 1f,
    val text: String? = null,
    /** Botão criado no editor (o comando dele), ou null. */
    val custom: com.retroplay.domain.input.CustomButton? = null,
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
    /** Corrida: volante de -1 (esquerda) a 1 (direita), contínuo, já com zona morta e curva. */
    val steer: Float = 0f,
    /** Corrida: onde o dedo do volante encostou (dp), ou null. */
    val wox: Float? = null,
    val woy: Float? = null,
    /** Corrida: 0 = pedal solto, 1 = acelerando, 2 = freando. */
    val pedal: Int = 0,
    /** Laboratório: cada dedo e o controle dono dele (vazio com o laboratório desligado). */
    val fingers: List<FingerInfo> = emptyList(),
    /** Tiro mirando no direcional: direção da mira (-1, 0, 1), separada do movimento. */
    val aimDx: Int = 0,
    val aimDy: Int = 0,
    /** "Mirar e atirar" no modo automático: o tiro vai com turbo enquanto o dedo está no botão. */
    val autoFire: Boolean = false,
    /** Botão "a pé / no carro" apertado. */
    val vehicle: Boolean = false,
    /** Botões criados com o dedo em cima (ids) e a posição do pino de cada analógico extra. */
    val custom: Set<String> = emptySet(),
    val customSticks: Map<String, Pair<Float, Float>> = emptyMap(),
    val nav: Pair<Int, Int>? = null,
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
    /** Modelo Corrida (null = controle clássico do console). */
    val racing: RacingSetup? = null,
    /** Modelo Tiro (ignorado com [racing]). */
    val shooter: ShooterSetup? = null,
    /** Laboratório do controle: o estado traz os dedos e seus donos. */
    val lab: Boolean = false,
    /** Botões escondidos da tela (ids); os que não podem sumir ([canHide]) são ignorados. */
    val hidden: Set<String> = emptySet(),
    /** Botão de trocar "a pé / no carro" com este rótulo (null = sem o botão). */
    val vehicle: String? = null,
    /** Modelo Futebol (ignorado com [racing] ou [shooter]). */
    soccer: SoccerSetup? = null,
    /** Ficha de cada botão (editor): tamanho, formato, transparência e nome, por id. */
    looks: Map<String, ButtonLook> = emptyMap(),
    /** Botões criados no editor (posição em fração da tela). */
    customs: List<com.retroplay.domain.input.CustomButton> = emptyList(),
) {
    /** Modelo Futebol em uso (Corrida e Tiro têm prioridade). */
    val soccer: SoccerSetup? = soccer.takeIf { racing == null && shooter == null }
    /** Botões visíveis (os que funcionam na tela). */
    val elements: List<PadElement>
    /** Todos os botões, inclusive os escondidos (editor). */
    val all: List<PadElement>
    val navPad: PadElement?
    val dpad: PadElement
    /** Analógicos esquerdo e direito (N64), ou null. */
    val leftStick: PadElement?
    val rightStick: PadElement?
    /** Corrida: pedal (acelerar em cima, frear embaixo), ou null. */
    val pedal: PadElement?
    /** Modelo Tiro em uso (o Corrida tem prioridade). */
    private val shoot = shooter.takeIf { racing == null }
    /** Tiro: botão de tiro, ou null. */
    val fireButton: PadElement?
    /** Tiro: botão "Mirar e atirar", ou null. */
    val aimFireButton: PadElement?
    /** Mira de touchpad de cada dedo (velocidade do dedo → analógico). */
    private val touchpads = HashMap<Long, com.retroplay.domain.input.TouchpadAim>()
    private val dual = spec.dualAnalog && racing == null && shoot == null && this.soccer == null
    /** Botões de ação: o dedo pode deslizar de um para o outro sem levantar. */
    val faceIds: Set<String>
    /** Último botão de cada dedo (histerese ao deslizar entre botões vizinhos). */
    private val lastButton = HashMap<Long, String>()
    /** Futebol: correndo (analógico na borda), com folga para não piscar perto do limite. */
    private var sprinting = false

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
        faceIds = spec.face.flatten().map { it.label }.toSet()
        if (racing != null) {
            racingLayout(spec, racing, s, list)
        } else if (shoot != null) {
            shooterLayout(spec, shoot, s, list)
        } else if (this.soccer != null) {
            soccerLayout(spec, this.soccer, s, list)
        } else {
        // Dois analógicos: ombros numa fileira só, direcional e botões em cima, analógicos embaixo.
        val top = if (spec.dualAnalog) EDGE + shH + 12f else 0f
        // DualShock (losango de 4 botões): o analógico direito fica à esquerda dos botões, como no
        // controle, e Select/Start sobem para baixo do menu (sobra lugar entre os analógicos).
        val dualShockLayout = spec.dualAnalog && spec.diamond
        if (spec.dualAnalog) {
            val dR = dpadR * DUAL_DPAD
            val stickR = STICK_RADIUS * s
            list += PadElement("dpad", PadShape.CIRCLE, EDGE + dR, top + dR, dR * 2, dR * 2, "")
            val lx = EDGE + dR + stickR + 40f * s
            val rx = if (dualShockLayout) width - EDGE - clusterR - spacing - buttonR - stickR - 14f * s
            else width - (EDGE + clusterR * 2 + stickR * 0.2f)
            val sy = height - EDGE / 2 - stickR
            list += PadElement("lstick", PadShape.CIRCLE, lx, sy, stickR * 2, stickR * 2, "")
            list += PadElement("rstick", PadShape.CIRCLE, rx, sy, stickR * 2, stickR * 2, "")
            val small = STICK_BUTTON_RADIUS * s
            spec.stickButtons.getOrNull(0)?.let { b ->
                list += PadElement(b.label, PadShape.CIRCLE, lx + stickR * 0.95f, sy - stickR, small * 2, small * 2, b.label, b.retroPad)
            }
            spec.stickButtons.getOrNull(1)?.let { b ->
                list += PadElement(b.label, PadShape.CIRCLE, rx - stickR * 0.95f, sy - stickR, small * 2, small * 2, b.label, b.retroPad)
            }
        } else if (spec.leftAnalog) {
            // PSP: direcional menor em cima à esquerda (abaixo do L) e o analógico embaixo dele.
            val dR = dpadR * DUAL_DPAD
            val stickR = STICK_RADIUS * s
            val dTop = EDGE + shH + 12f
            list += PadElement("dpad", PadShape.CIRCLE, EDGE + dR, dTop + dR, dR * 2, dR * 2, "")
            list += PadElement("lstick", PadShape.CIRCLE, EDGE + dR + 24f * s, height - EDGE / 2 - stickR, stickR * 2, stickR * 2, "")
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
        val centerY = if (dualShockLayout) EDGE / 2 + MENU_RADIUS * 2 + 10f + pillH / 2 else height - EDGE / 2 - pillH / 2
        spec.center.forEachIndexed { i, b ->
            val x = width / 2 + (i - (spec.center.size - 1) / 2f) * (centerW + 24f)
            list += PadElement(b.label, PadShape.PILL, x, centerY, centerW, pillH, b.label, b.retroPad, b.highlighted)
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
        }
        comboRow(spec, s, list)
        // Botões criados no editor: redondos (o analógico extra maior), onde a pessoa deixou.
        customs.filter { it.isValid }.forEach { c ->
            val r = (if (c.kind == com.retroplay.domain.input.CustomKind.STICK) STICK_RADIUS else BUTTON_RADIUS) * s
            list += PadElement(
                c.id, PadShape.CIRCLE, (c.x * width).coerceIn(r, width - r), (c.y * height).coerceIn(r, height - r), r * 2, r * 2,
                c.label, highlighted = true, custom = c,
            )
        }
        list += PadElement("menu", PadShape.CIRCLE, width / 2, EDGE / 2 + MENU_RADIUS, MENU_RADIUS * 2, MENU_RADIUS * 2, "☰")
        if (vehicle != null && (racing != null || shoot != null)) {
            // Logo abaixo do menu, no centro: longe dos ombros dos dois lados.
            val vw = PILL_W * s
            val vh = PILL_H * s * 0.9f
            list += PadElement(VEHICLE_ID, PadShape.PILL, width / 2, EDGE / 2 + MENU_RADIUS * 2 + 10f + vh / 2, vw, vh, vehicle, highlighted = true)
        }
        // Ficha de cada botão (tamanho, formato, transparência, nome) e depois as posições, sempre dentro da tela.
        val placed = list.map { e ->
            // Botão aumentado no canto: empurrado para dentro da tela.
            looks[e.id]?.let { applyLook(e, it) }?.let { it.copy(x = it.x.coerceIn(it.width / 2, width - it.width / 2), y = it.y.coerceIn(it.height / 2, height - it.height / 2)) } ?: e
        }.map { e ->
            val o = offsets[e.id] ?: return@map e
            e.copy(
                x = (e.x + o.first).coerceIn(e.width / 2, width - e.width / 2),
                y = (e.y + o.second).coerceIn(e.height / 2, height - e.height / 2),
            )
        }
        // Corrida: o volante ocupa o lugar do direcional (recentralizar a inclinação, editor).
        dpad = placed.first { it.id == "dpad" || it.id == "wheel" || it.id == "move" }
        // Setas e teclado numérico: botões de direção em volta do centro do direcional (movem juntos).
        // A cruz tem área de toque própria, independente do volante e do analógico flutuante.
        navPad = if (dpad.id == "dpad") null else run {
            val top = EDGE + shH + 6f
            val maxRadius = minOf(62f * s, height * .16f, width * .085f)
            fun candidate(r: Float, x: Float, y: Float) =
                PadElement("nav", PadShape.CIRCLE, x, y, 2*r, 2*r, "")
            var found: PadElement? = null
            search@ for (factor in listOf(1f, .88f, .76f, .64f)) {
                val r = maxRadius * factor
                var x = 12f + r
                while (x + r <= width * .49f) {
                    var y = top + r
                    while (y + r <= height - 8f) {
                        if (placed.none { abs(it.x-x) < it.width/2+r+6 && abs(it.y-y) < it.height/2+r+6 }) {
                            found = candidate(r,x,y)
                            break@search
                        }
                        y += 6f
                    }
                    x += 6f
                }
            }
            val r = maxRadius * .65f
            val base = found ?: candidate(r,width*.34f,height*.5f)
            val e = looks["nav"]?.let { applyLook(base,it) } ?: base
            val shift = offsets["nav"] ?: (0f to 0f)
            e.copy(x = (e.x+shift.first).coerceIn(e.width/2,width-e.width/2),
                y = (e.y+shift.second).coerceIn(e.height/2,height-e.height/2))
        }
        all = placed + directionButtons(dpad, style) + listOfNotNull(navPad)
        elements = all.filter { it.id !in hidden || !canHide(it) }
        leftStick = elements.firstOrNull { it.id == "lstick" }
        rightStick = elements.firstOrNull { it.id == "rstick" }
        pedal = elements.firstOrNull { it.id == "pedal" }
        fireButton = elements.firstOrNull { it.id == "fire" }
        aimFireButton = elements.firstOrNull { it.id == AIM_FIRE_ID }
    }

    /**
     * Corrida: volante embaixo à esquerda (o dedo pode encostar em qualquer ponto da metade
     * esquerda), pedal alto embaixo à direita e os outros botões de ação ao lado do pedal.
     * Ombros e Select/Start ficam onde sempre ficam.
     */
    private fun movementRadius(desired: Float, s: Float): Float =
        minOf(desired, ((height - EDGE*2 - SHOULDER_H*s - 104f)/2).coerceAtLeast(36f))

    private fun racingLayout(spec: VirtualPadSpec, racing: RacingSetup, s: Float, list: MutableList<PadElement>) {
        val wheelR = movementRadius(DPAD_RADIUS * s, s)
        list += PadElement("wheel", PadShape.CIRCLE, EDGE + wheelR, height - EDGE - wheelR, wheelR * 2, wheelR * 2, "")
        val shH = SHOULDER_H * s
        val pedalW = PEDAL_W * s
        val pedalH = minOf(PEDAL_H * s, height - (EDGE + shH + 24f) - EDGE / 2)
        val px = width - EDGE - pedalW / 2
        val py = height - EDGE / 2 - pedalH / 2
        val all = spec.face.flatten() + spec.stickButtons
        val gasLabel = all.firstOrNull { it.retroPad == racing.gas }?.label.orEmpty()
        list += PadElement("pedal", PadShape.PILL, px, py, pedalW, pedalH, gasLabel, racing.gas)
        // Os demais botões de ação (itens, turbo, câmera...) em duas colunas à esquerda do pedal.
        val rest = spec.face.flatten().filter { it.retroPad != racing.gas && it.retroPad != racing.brake }
        val buttonR = BUTTON_RADIUS * s * 0.9f
        val gap = SPACING * s * 0.9f
        val x0 = px - pedalW / 2 - 16f * s - buttonR
        rest.forEachIndexed { i, b ->
            val col = i / 2
            val row = i % 2
            val x = x0 - col * gap
            val y = height - EDGE - buttonR - row * gap
            list += PadElement(b.label, PadShape.CIRCLE, x, y, buttonR * 2, buttonR * 2, b.label, b.retroPad, b.highlighted)
        }
        val pillW = PILL_W * s
        val pillH = PILL_H * s
        spec.center.forEachIndexed { i, b ->
            val x = width / 2 + (i - (spec.center.size - 1) / 2f) * (pillW + 24f) - 40f * s
            list += PadElement(b.label, PadShape.PILL, x, height - EDGE / 2 - pillH / 2, pillW, pillH, b.label, b.retroPad, b.highlighted)
        }
        // Ombros numa fileira só em cima (L... na esquerda, R... na direita): o indicador alcança.
        val shW = SHOULDER_W * s
        spec.shoulders.forEachIndexed { i, b ->
            val inner = (i / 2) * (shW + SHOULDER_GAP)
            val x = if (i % 2 == 0) EDGE + shW / 2 + inner else width - EDGE - shW / 2 - inner
            list += PadElement(b.label, PadShape.PILL, x, EDGE + shH / 2, shW, shH, b.label, b.retroPad)
        }
    }

    /**
     * Botões combinados: numa fileira no meio de baixo, logo acima de Select/Start (lugar livre
     * em todos os consoles e modelos). O nome junta os nomes dos botões ("LR", "□△").
     */
    private fun comboRow(spec: VirtualPadSpec, s: Float, list: MutableList<PadElement>) {
        if (spec.combos.isEmpty()) return
        val r = COMBO_RADIUS * s
        val gap = 14f * s
        val y = height - EDGE / 2 - PILL_H * s - 18f * s - r
        val cx = width / 2 - if (racing != null) 40f * s else if (shoot != null || this.soccer != null) 30f * s else 0f
        spec.combos.forEachIndexed { i, c ->
            val x = cx + (i - (spec.combos.size - 1) / 2f) * (r * 2 + gap)
            val label = c.joinToString("") { it.label }
            list += PadElement(
                "combo_" + c.joinToString("+") { it.retroPad.name }, PadShape.CIRCLE, x, y, r * 2, r * 2, label,
                highlighted = true, combo = c.map { it.retroPad }.toSet(),
            )
        }
    }

    /**
     * Tiro: o analógico nasce onde o polegar toca na metade esquerda (a marca mostra onde costuma
     * ficar); botão de tiro grande embaixo à direita, os outros botões em arco em volta dele (o
     * polegar alcança sem esticar) e os ombros numa fileira em cima.
     */
    private fun shooterLayout(spec: VirtualPadSpec, shooter: ShooterSetup, s: Float, list: MutableList<PadElement>) {
        val moveR = movementRadius(STICK_RADIUS * 1.15f * s, s)
        list += PadElement("move", PadShape.CIRCLE, EDGE + moveR + 10f * s, height - EDGE - moveR, moveR * 2, moveR * 2, "")
        val all = spec.face.flatten() + spec.shoulders
        val fireR = FIRE_RADIUS * s
        val fx = width - EDGE - fireR - 10f * s
        val fy = height - EDGE - fireR - 6f * s
        val fireLabel = all.firstOrNull { it.retroPad == shooter.fire }?.label ?: shooter.fire.name
        list += PadElement("fire", PadShape.CIRCLE, fx, fy, fireR * 2, fireR * 2, fireLabel, shooter.fire, highlighted = true)
        if (shooter.aimFire != com.retroplay.domain.input.AimFireMode.OFF) {
            // "Mirar e atirar": à esquerda e acima dos botões de ação, fora do arco.
            val r = BUTTON_RADIUS * s * 1.05f
            val d = fireR + (BUTTON_RADIUS * s * 0.85f) * 6 + 56f * s
            val rad = Math.toRadians(200.0)
            list += PadElement(AIM_FIRE_ID, PadShape.CIRCLE, fx + (d * kotlin.math.cos(rad)).toFloat(), fy + (d * kotlin.math.sin(rad)).toFloat(), r * 2, r * 2, shooter.aimFireLabel, highlighted = true)
        }
        // Os outros botões de ação em dois arcos em volta do tiro (esquerda → cima).
        val rest = spec.face.flatten().filter { it.retroPad != shooter.fire }
        val buttonR = BUTTON_RADIUS * s * 0.85f
        val ring1 = fireR + buttonR + 14f * s
        val ring2 = ring1 + buttonR * 2 + 10f * s
        val slots = listOf(ring1 to 180.0, ring1 to 226.0, ring1 to 272.0, ring2 to 172.0, ring2 to 204.0, ring2 to 236.0, ring2 to 268.0)
        rest.forEachIndexed { i, b ->
            val (d, a) = slots[i.coerceAtMost(slots.size - 1)]
            val rad = Math.toRadians(a)
            list += PadElement(b.label, PadShape.CIRCLE, fx + (d * kotlin.math.cos(rad)).toFloat(), fy + (d * kotlin.math.sin(rad)).toFloat(), buttonR * 2, buttonR * 2, b.label, b.retroPad, b.highlighted)
        }
        val pillW = PILL_W * s
        val pillH = PILL_H * s
        spec.center.forEachIndexed { i, b ->
            val x = width / 2 + (i - (spec.center.size - 1) / 2f) * (pillW + 24f) - 30f * s
            list += PadElement(b.label, PadShape.PILL, x, height - EDGE / 2 - pillH / 2, pillW, pillH, b.label, b.retroPad, b.highlighted)
        }
        val shW = SHOULDER_W * s
        val shH = SHOULDER_H * s
        val shoulders = spec.shoulders.filter { it.retroPad != shooter.fire }
        var left = 0
        var right = 0
        shoulders.forEach { b ->
            // L, L2... na esquerda; R, R2... na direita.
            val isLeft = b.retroPad in setOf(RetroPadButton.L, RetroPadButton.L2, RetroPadButton.L3)
            val k = if (isLeft) left++ else right++
            val x = if (isLeft) EDGE + shW / 2 + k * (shW + SHOULDER_GAP) else width - EDGE - shW / 2 - k * (shW + SHOULDER_GAP)
            list += PadElement(b.label, PadShape.PILL, x, EDGE + shH / 2, shW, shH, b.label, b.retroPad)
        }
    }

    /**
     * Futebol: analógico onde o polegar toca (esquerda) com "Trocar" logo à direita dele; à
     * direita, Chute grande no canto, Passe ao lado (o mais usado, onde o polegar descansa) e
     * Lançamento em cima. Os outros botões de ação ficam menores acima do Passe.
     */
    private fun soccerLayout(spec: VirtualPadSpec, soccer: SoccerSetup, s: Float, list: MutableList<PadElement>) {
        val moveR = movementRadius(STICK_RADIUS * 1.15f * s, s)
        val mx = EDGE + moveR + 10f * s
        val my = height - EDGE - moveR
        list += PadElement("move", PadShape.CIRCLE, mx, my, moveR * 2, moveR * 2, "")
        val big = SOCCER_RADIUS * s
        val sx = width - EDGE - big - 6f * s
        val sy = height - EDGE - big - 4f * s
        list += PadElement(SOCCER_SHOOT, PadShape.CIRCLE, sx, sy, big * 2, big * 2, soccer.shootLabel, soccer.shoot, highlighted = true)
        val passR = big * 0.94f
        val px = sx - big - passR - 18f * s
        val py = sy + big - passR
        list += PadElement(SOCCER_PASS, PadShape.CIRCLE, px, py, passR * 2, passR * 2, soccer.passLabel, soccer.pass, highlighted = true)
        val lobR = big * 0.84f
        val lx = sx - 8f * s
        val ly = sy - big - lobR - 16f * s
        soccer.lob?.let { list += PadElement(SOCCER_LOB, PadShape.CIRCLE, lx, ly, lobR * 2, lobR * 2, soccer.lobLabel, it, highlighted = true) }
        soccer.switch?.let {
            val r = BUTTON_RADIUS * s * 1.05f
            list += PadElement(SOCCER_SWITCH, PadShape.CIRCLE, mx + moveR + r + 26f * s, height - EDGE - r, r * 2, r * 2, soccer.switchLabel, it, highlighted = true)
        }
        // Os demais botões de ação (ex.: △ enfiada) menores, numa fileira acima do Passe.
        val used = setOfNotNull(soccer.pass, soccer.shoot, soccer.lob, soccer.switch)
        val rest = spec.face.flatten().filter { it.retroPad !in used }
        val restR = BUTTON_RADIUS * s * 0.85f
        rest.forEachIndexed { i, b ->
            val x = px - i * (restR * 2 + 12f * s)
            val y = py - passR - restR - 18f * s
            list += PadElement(b.label, PadShape.CIRCLE, x, y, restR * 2, restR * 2, b.label, b.retroPad, b.highlighted)
        }
        val pillW = PILL_W * s
        val pillH = PILL_H * s
        spec.center.forEachIndexed { i, b ->
            val x = width / 2 + (i - (spec.center.size - 1) / 2f) * (pillW + 24f) - 30f * s
            list += PadElement(b.label, PadShape.PILL, x, height - EDGE / 2 - pillH / 2, pillW, pillH, b.label, b.retroPad, b.highlighted)
        }
        // Ombros (ex.: R1 correr) numa fileira em cima, menos o que virou "Trocar".
        val shW = SHOULDER_W * s
        val shH = SHOULDER_H * s
        var left = 0
        var right = 0
        spec.shoulders.filter { it.retroPad !in used }.forEach { b ->
            val isLeft = b.retroPad in setOf(RetroPadButton.L, RetroPadButton.L2, RetroPadButton.L3)
            val k = if (isLeft) left++ else right++
            val x = if (isLeft) EDGE + shW / 2 + k * (shW + SHOULDER_GAP) else width - EDGE - shW / 2 - k * (shW + SHOULDER_GAP)
            list += PadElement(b.label, PadShape.PILL, x, EDGE + shH / 2, shW, shH, b.label, b.retroPad)
        }
    }

    private fun directionButtons(d: PadElement, style: DirectionStyle): List<PadElement> {
        if (racing != null || shoot != null || this.soccer != null) return emptyList()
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

    /**
     * Como [stateFor], com o ponto onde cada dedo encostou.
     *
     * Regra do "dono do dedo": cada dedo pertence ao controle onde encostou até sair da tela
     * (direcional, analógico, mira, volante, pedal ou botão). Um dedo que acelera e escorrega não
     * vira outro comando. Exceção: nos botões de ação o dedo desliza de um para o vizinho sem
     * levantar (com folga para não piscar entre dois botões).
     */
    fun state(touches: List<Touch>, gyro: Pair<Float, Float> = NO_GYRO, timeMs: Long = 0L): PadState {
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
        var steer = 0f
        var wox: Float? = null; var woy: Float? = null
        var gasOn = false
        var brakeOn = false
        var aimDx = 0
        var aimDy = 0
        var firing = false
        var autoFire = false
        var vehicleOn = false
        var aimFinger = false
        var aimFireFingers = 0
        var moving = false
        val fingers = if (lab) ArrayList<FingerInfo>() else null
        val alive = HashSet<Long>()
        val r = dpad.width / 2
        var nav: Pair<Int,Int>? = null
        val others = elements.filter { it !== navPad && it !== dpad && it.dir == null && it !== leftStick && it !== rightStick && it !== pedal && it !== fireButton && it !== aimFireButton }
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
        /** Botão em que o dedo encostou (o mais perto), ou null. */
        fun startButton(t: Touch): PadElement? =
            others.filter { it.hit(t.startX, t.startY, HIT_MARGIN) }.minByOrNull { hypot(t.startX - it.x, t.startY - it.y) }
        val customStick = HashMap<String, Pair<Float, Float>>()
        val customDown = HashSet<String>()
        val customEls = elements.filter { it.custom != null }
        /** Dedo que encostou num botão: aperta o botão atual (deslizando entre botões de ação). */
        fun press(t: Touch, start: PadElement): String {
            val c = start.custom
            if (c != null && c.kind == com.retroplay.domain.input.CustomKind.STICK) {
                // Analógico extra: o pino segue o dedo a partir de onde encostou.
                val (x, y, _) = stick(start, t)
                customStick[start.id] = x to y
                val d = direction(t.x - t.startX, t.y - t.startY, start.width / 2)
                when (c.target) {
                    com.retroplay.domain.input.StickTarget.LEFT -> { lx = x; ly = y; kx = x; ky = y; merge(d) }
                    com.retroplay.domain.input.StickTarget.RIGHT -> { rx = x; ry = y }
                    com.retroplay.domain.input.StickTarget.DPAD -> merge(d)
                }
                return "extra: " + c.target.key
            }
            val el = if (start.id in faceIds) {
                val prev = if (t.id >= 0) lastButton[t.id]?.let { id -> others.firstOrNull { it.id == id } } else null
                if (prev != null && prev.hit(t.x, t.y, HIT_MARGIN + SLIDE_HYSTERESIS)) prev
                else others.filter { it.id in faceIds && it.hit(t.x, t.y, HIT_MARGIN) }.minByOrNull { hypot(t.x - it.x, t.y - it.y) }
            } else {
                start.takeIf { it.hit(t.x, t.y, HIT_MARGIN + HOLD_SLACK) }
            }
            if (t.id >= 0) { if (el != null) lastButton[t.id] = el.id else lastButton.remove(t.id) }
            if (el == null) return "-"
            when {
                el.id == "menu" -> menu = true
                el.id == VEHICLE_ID -> vehicleOn = true
                el.custom != null -> customDown += el.id
                el.combo != null -> buttons.addAll(el.combo)
                else -> el.button?.let(buttons::add)
            }
            return el.label.ifEmpty { el.id }
        }

        for (t in touches) {
            if (t.id >= 0) alive += t.id
            val owner: String = run owner@{
                val cross = navPad
                if (cross != null && cross.hit(t.startX, t.startY, 2f)) {
                    nav = direction(t.x-cross.x, t.y-cross.y, cross.width/2)
                    return@owner "direcional"
                }
                // Botões criados no editor.
                customEls.filter { it.hit(t.startX, t.startY, HIT_MARGIN) }.minByOrNull { hypot(t.startX - it.x, t.startY - it.y) }
                    ?.let { return@owner press(t, it) }
                val rc = racing
                if (rc != null) {
                    startButton(t)?.let { return@owner press(t, it) }
                    val p = pedal
                    if (p != null && p.hit(t.startX, t.startY, HIT_MARGIN * 2)) {
                        // Segurar = acelerar; deslizar para baixo (ou encostar na parte de baixo) = frear.
                        val brakeTop = p.y + p.height / 2 - p.height * PEDAL_BRAKE_ZONE
                        val braking = rc.autoGas || t.y >= minOf(t.startY + BRAKE_SLIDE, brakeTop)
                        if (braking) brakeOn = true else gasOn = true
                        return@owner if (braking) "pedal: freio" else "pedal: acelera"
                    }
                    if (inWheelZone(t.startX, t.startY, others)) {
                        if (!rc.tiltSteer) {
                            val vx = t.x - t.startX
                            val vy = t.y - t.startY
                            steer = rc.sensitivity.steer(vx)
                            wox = t.startX; woy = t.startY
                            // Menus do jogo: arrastar bem para cima/baixo vira cima/baixo.
                            if (abs(vy) > WHEEL_MENU_DRAG && abs(vy) > abs(vx) * 1.2f) dy = if (vy > 0) 1 else -1
                        }
                        return@owner "volante"
                    }
                    return@owner "-"
                }
                if (this.soccer != null) {
                    // Futebol: botões primeiro; o resto da esquerda é o analógico que nasce onde tocou.
                    startButton(t)?.let { return@owner press(t, it) }
                    if (inWheelZone(t.startX, t.startY, others)) {
                        val mr = dpad.width / 2
                        val (x, y, o) = stick(dpad, t)
                        lx = x; ly = y; kx = x; ky = y; ox = o.first; oy = o.second
                        merge(direction(t.x - t.startX, t.y - t.startY, mr))
                        moving = true
                        val sprint = this.soccer.sprint
                        if (sprint != null) {
                            val mag = hypot(x, y)
                            sprinting = mag >= if (sprinting) SPRINT_OFF else SPRINT_ON
                            if (sprinting) {
                                buttons += sprint
                                return@owner "mover: correr"
                            }
                        }
                        return@owner "mover"
                    }
                    return@owner "-"
                }
                val sh = shoot
                if (sh != null) {
                    val f = fireButton
                    if (f != null && f.hit(t.startX, t.startY, HIT_MARGIN)) {
                        // Tiro: aperta; arrastar sem soltar mira (relativo a onde encostou).
                        buttons += sh.fire
                        firing = true
                        if (sh.aim != com.retroplay.domain.input.AimTarget.OFF) {
                            val range = sh.sensitivity.range
                            val vx = (t.x - t.startX) / range * sh.tuning.scaleX
                            val vy = (t.y - t.startY) / range * sh.tuning.scaleY * (if (sh.invertY) -1f else 1f)
                            val len = hypot(vx, vy)
                            if (len > AIM_DEADZONE) {
                                val k = com.retroplay.domain.input.TouchCurve.apply(minOf(1f, len), AIM_DEADZONE, sh.tuning.exponent(sh.sensitivity.exponent)) / len
                                rx = vx * k; ry = vy * k
                            }
                            aiming = true
                        }
                        return@owner "tiro"
                    }
                    val af = aimFireButton
                    if (af != null && af.hit(t.startX, t.startY, HIT_MARGIN)) {
                        // Mirar e atirar: o 1º dedo segura a mira; o tiro vai sozinho (turbo) ou com outro dedo.
                        aimFireFingers++
                        buttons += sh.aimHold
                        firing = true
                        when (sh.aimFire) {
                            com.retroplay.domain.input.AimFireMode.AUTO -> { buttons += sh.aimShot; autoFire = true }
                            com.retroplay.domain.input.AimFireMode.TAP -> if (aimFireFingers >= 2) buttons += sh.aimShot
                            else -> Unit
                        }
                        aimFinger = true
                        return@owner if (aimFireFingers >= 2) "mirar: tiro" else "mirar"
                    }
                    startButton(t)?.let { return@owner press(t, it) }
                    if (sh.area != com.retroplay.domain.input.AimArea.OFF && sh.aim != com.retroplay.domain.input.AimTarget.OFF && inAimZone(t.startX, t.startY)) {
                        val (ax, ay) = if (sh.area == com.retroplay.domain.input.AimArea.TOUCHPAD) {
                            val pad = touchpads.getOrPut(t.id) { com.retroplay.domain.input.TouchpadAim(com.retroplay.domain.input.TouchpadAim.fullSpeed(sh.sensitivity)) }
                            val (px, py) = pad.update(t.x, t.y, timeMs)
                            sh.tuning.accelerate((px * sh.tuning.scaleX).coerceIn(-1f, 1f)) to sh.tuning.accelerate((py * sh.tuning.scaleY).coerceIn(-1f, 1f))
                        } else {
                            val range = sh.sensitivity.range
                            val vx = (t.x - t.startX) / range * sh.tuning.scaleX
                            val vy = (t.y - t.startY) / range * sh.tuning.scaleY
                            val len = hypot(vx, vy)
                            if (len > AIM_DEADZONE) {
                                val k = com.retroplay.domain.input.TouchCurve.apply(minOf(1f, len), AIM_DEADZONE, sh.tuning.exponent(sh.sensitivity.exponent)) / len
                                vx * k to vy * k
                            } else 0f to 0f
                        }
                        rx = (rx + ax).coerceIn(-1f, 1f)
                        ry = (ry + ay * (if (sh.invertY) -1f else 1f)).coerceIn(-1f, 1f)
                        aiming = true
                        aimFinger = true
                        return@owner "mira"
                    }
                    if (inWheelZone(t.startX, t.startY, others)) {
                        // Analógico que nasce onde o polegar tocou: contínuo e também em 8 direções.
                        val mr = dpad.width / 2
                        val (x, y, o) = stick(dpad, t)
                        lx = x; ly = y; kx = x; ky = y; ox = o.first; oy = o.second
                        merge(direction(t.x - t.startX, t.y - t.startY, mr))
                        return@owner "mover"
                    }
                    return@owner "-"
                }
                if (leftStick != null || rightStick != null) {
                    val ls = leftStick
                    val rs = rightStick
                    if (ls != null && hypot(t.startX - ls.x, t.startY - ls.y) <= ls.width / 2 * STICK_ZONE &&
                        others.none { it.hit(t.startX, t.startY, 0f) }
                    ) {
                        val (x, y, o) = stick(ls, t); lx = x; ly = y; lox = o.first; loy = o.second
                        return@owner "analógico L"
                    }
                    if (rs != null && hypot(t.startX - rs.x, t.startY - rs.y) <= rs.width / 2 * STICK_ZONE &&
                        others.none { it.hit(t.startX, t.startY, 0f) }
                    ) {
                        val (x, y, o) = stick(rs, t); rx = x; ry = y; rox = o.first; roy = o.second
                        return@owner "analógico R"
                    }
                    // Mira: arrastar na área livre da direita é o analógico direito (relativo a onde encostou).
                    if (dual && aim && t.startX > width * 0.5f && t.startY > EDGE + SHOULDER_H &&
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
                        return@owner "mira"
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
                        return@owner "direcional"
                    }
                    DirectionStyle.TILT -> if (dpad.hit(t.startX, t.startY, r * 0.35f)) return@owner "recentralizar" // (na camada)
                    DirectionStyle.ARROWS, DirectionStyle.NUMPAD -> {
                        val dirs = elements.filter { it.dir != null }
                        if (dirs.any { it.hit(t.startX, t.startY, HIT_MARGIN) }) {
                            // Desliza entre as setas como num direcional.
                            dirs.filter { it.hit(t.x, t.y, HIT_MARGIN) }.minByOrNull { hypot(t.x - it.x, t.y - it.y) }?.let { merge(it.dir!!) }
                            return@owner "direcional"
                        }
                    }
                    else -> {
                        val margin = if (style == DirectionStyle.CROSS || style == DirectionStyle.CROSS4) r * 0.35f else r * 0.7f
                        if (dpad.hit(t.startX, t.startY, margin)) {
                            // Encostou no direcional: segue valendo mesmo se o dedo escapar para fora dele.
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
                            return@owner "direcional"
                        }
                    }
                }
                startButton(t)?.let { press(t, it) } ?: "-"
            }
            fingers?.add(FingerInfo(t.x, t.y, owner))
        }
        lastButton.keys.retainAll(alive)
        touchpads.keys.retainAll(alive)
        shoot?.takeIf { it.aim != com.retroplay.domain.input.AimTarget.OFF }?.let { sh ->
            // Giroscópio: soma ao arrasto (só atirando, ou sempre).
            val continuous = sh.gyro == com.retroplay.domain.input.GyroAimMode.CONTINUOUS
            if (continuous) { rx = 0f; ry = 0f }
            val g = continuous || sh.gyro == com.retroplay.domain.input.GyroAimMode.ALWAYS || (sh.gyro == com.retroplay.domain.input.GyroAimMode.FIRE && firing) ||
                (sh.gyro == com.retroplay.domain.input.GyroAimMode.TOUCH && (firing || aimFinger))
            if (g && (gyro.first != 0f || gyro.second != 0f)) {
                rx = (rx + gyro.first).coerceIn(-1f, 1f)
                ry = (ry + gyro.second * (if (sh.invertY) -1f else 1f)).coerceIn(-1f, 1f)
            }
            // Ajustes finos: inverter o horizontal e compensar a zona morta do jogo.
            if (rx != 0f || ry != 0f) sh.tuning.finish(rx, ry).let { (fx, fy) -> rx = fx; ry = fy }
            when (sh.aim) {
                // Botões de ação (△ ○ ✕ □): a tela pulsa por quadro a partir de rx/ry (mira fina, FaceAimPulse).
                com.retroplay.domain.input.AimTarget.DPAD -> {
                    aimDx = if (rx > AIM_DIGITAL) 1 else if (rx < -AIM_DIGITAL) -1 else 0
                    aimDy = if (ry > AIM_DIGITAL) 1 else if (ry < -AIM_DIGITAL) -1 else 0
                }
                else -> Unit
            }
        }
        if (!moving) sprinting = false
        var pedalState = 0
        racing?.let { rc ->
            // Acelerar sozinho: acelera sempre, menos enquanto o pedal (freio) está apertado.
            if (rc.autoGas && !brakeOn) gasOn = true
            if (gasOn && !brakeOn) buttons += rc.gas
            if (brakeOn) rc.brake?.let(buttons::add)
            pedalState = if (brakeOn) 2 else if (gasOn) 1 else 0
        }
        return PadState(
            buttons, nav?.first ?: dx, nav?.second ?: dy, menu, kx, ky, ox, oy, lx, ly, rx, ry, lox, loy, rox, roy, aiming,
            steer, wox, woy, pedalState, fingers.orEmpty(), aimDx, aimDy, autoFire, vehicleOn, customDown, customStick, nav,
        )
    }

    /** Tiro: área de mira = metade direita abaixo dos ombros, fora de qualquer botão. */
    private fun inAimZone(x: Float, y: Float): Boolean =
        x >= width * 0.45f && y > 8f && elements.none { it.hit(x, y, HIT_MARGIN) }

    /** Corrida: o volante aceita o dedo em qualquer ponto da esquerda, abaixo dos ombros. */
    private fun inWheelZone(x: Float, y: Float, others: List<PadElement>): Boolean =
        x < width * 0.45f && y > EDGE + SHOULDER_H * scale + 8f && others.none { it.hit(x, y, HIT_MARGIN) }

    /** Analógico flutuante / deslizar: metade esquerda, abaixo do topo, fora dos outros botões. */
    private fun inDirectionZone(x: Float, y: Float, others: List<PadElement>): Boolean =
        x < width * 0.45f && y > height * 0.22f && others.none { it.hit(x, y, HIT_MARGIN) } &&
            leftStick?.let { hypot(x - it.x, y - it.y) > it.width / 2 * STICK_ZONE } != false

    /** Elemento mais perto de um toque (editor de posições). */
    /** Aplica a ficha do botão: mesmo centro, novo tamanho/formato. */
    private fun applyLook(e: PadElement, look: ButtonLook): PadElement {
        var w = e.width
        var h = e.height
        var shape = e.shape
        var corner = e.corner
        val wanted = look.shape?.takeIf { canReshape(e) }
        if (wanted != null && wanted != ButtonShape.of(e.shape)) {
            // Medida base: o diâmetro do botão redondo ou um pouco mais que a altura da pílula.
            val d = if (e.shape == PadShape.CIRCLE) e.width else e.height * 1.3f
            when (wanted) {
                ButtonShape.CIRCLE -> { shape = PadShape.CIRCLE; w = d; h = d; corner = null }
                ButtonShape.SQUARE -> { shape = PadShape.PILL; w = d * 0.92f; h = d * 0.92f; corner = d * 0.18f }
                ButtonShape.PILL -> { shape = PadShape.PILL; w = d * 1.7f; h = d * 0.75f; corner = null }
                ButtonShape.RECT -> { shape = PadShape.PILL; w = d * 1.5f; h = d; corner = d * 0.14f }
            }
        }
        val k = if (canResize(e)) look.scale.coerceIn(ButtonLook.MIN_SCALE, ButtonLook.MAX_SCALE) else 1f
        return e.copy(
            shape = shape, width = w * k, height = h * k, corner = corner?.let { it * k },
            alpha = if (e.id == "menu") 1f else look.alpha.coerceIn(ButtonLook.MIN_ALPHA, 1f),
            text = look.text?.takeIf { canReshape(e) && it.isNotBlank() }?.let(ButtonLook::displayText),
        )
    }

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
        /** Botão combinado (um pouco menor que os de ação). */
        const val COMBO_RADIUS = 28f
        /** Tiro: botão de tiro (grande), zona morta da mira e quanto vira botão/direção. */
        const val FIRE_RADIUS = 56f
        /** Id do botão "Mirar e atirar" (posição salva e pode ser escondido). */
        const val AIM_FIRE_ID = "aimfire"
        /** Id do botão "a pé / no carro" (não some: é o único jeito de voltar ao outro controle). */
        const val VEHICLE_ID = "vehicle"
        /** Futebol: botão de chute (os outros dois são um pouco menores) e ids dos botões. */
        const val SOCCER_RADIUS = 52f
        const val SOCCER_PASS = "pass"
        const val SOCCER_SHOOT = "shoot"
        const val SOCCER_LOB = "lob"
        const val SOCCER_SWITCH = "switch"
        const val AIM_DEADZONE = 0.08f
        const val AIM_DIGITAL = 0.45f
        /** Futebol: corre com o analógico a partir de 95% e para abaixo de 80%. */
        const val SPRINT_ON = 0.95f
        const val SPRINT_OFF = 0.8f

        /** Nunca somem: o menu (senão não dá para sair do jogo) e o que move/acelera/atira. */
        private val PROTECTED = setOf("menu", "dpad", "nav", "wheel", "move", "pedal", "fire", "vehicle", SOCCER_PASS, SOCCER_SHOOT)

        /** Este botão pode ser escondido da tela? */
        fun canHide(e: PadElement) = e.id !in PROTECTED && e.dir == null

        /** Ficha do botão: tamanho e transparência valem para quase tudo; formato e nome só para botões simples. */
        fun canResize(e: PadElement) = e.id != "menu" && e.dir == null
        fun canReshape(e: PadElement) = (e.button != null || e.combo != null || (e.custom != null && e.custom.kind != com.retroplay.domain.input.CustomKind.STICK)) &&
            e.id != "pedal" && e.dir == null

        /** Ids escondidos ↔ texto salvo ("Select,L,combo_L+R"). */
        fun decodeHidden(raw: String): Set<String> = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() && it !in PROTECTED }.toSet()
        fun encodeHidden(ids: Set<String>): String = ids.filter { it.isNotEmpty() && it !in PROTECTED && ',' !in it }.sorted().joinToString(",")
        val NO_GYRO = 0f to 0f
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
        /** Folga (dp) para continuar no mesmo botão ao deslizar para o vizinho (não pisca). */
        const val SLIDE_HYSTERESIS = 14f
        /** Folga (dp) de Start, Select, ombros e menu: o dedo pode escorregar um pouco. */
        const val HOLD_SLACK = 24f
        /** Corrida: pedal (dp). */
        const val PEDAL_W = 104f
        const val PEDAL_H = 230f
        /** Parte de baixo do pedal que já é freio. */
        const val PEDAL_BRAKE_ZONE = 0.3f
        /** Deslizar este tanto (dp) para baixo no pedal = frear. */
        const val BRAKE_SLIDE = 40f
        /** Volante: arrastar este tanto (dp) para cima/baixo vira cima/baixo (menus). */
        const val WHEEL_MENU_DRAG = 48f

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

/** Formatos de botão do editor (o "padrão" é não escolher nenhum). */
enum class ButtonShape(val key: String) {
    CIRCLE("circle"), SQUARE("square"), PILL("pill"), RECT("rect");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }
        fun of(shape: PadShape) = if (shape == PadShape.CIRCLE) CIRCLE else PILL
    }
}

/**
 * Ficha de um botão no editor: [scale] tamanho (0,5 a 2), [shape] formato (null = o do console),
 * [alpha] transparência (0,15 a 1) e [text] nome mostrado (null = o do console; " / " quebra a linha).
 */
data class ButtonLook(
    val scale: Float = 1f,
    val shape: ButtonShape? = null,
    val alpha: Float = 1f,
    val text: String? = null,
) {
    val isDefault get() = this == ButtonLook()

    companion object {
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 2f
        const val MIN_ALPHA = 0.15f
        const val MAX_TEXT = 16

        /** "PASSE / PRESSIONAR" vira duas linhas (ataque em cima, defesa embaixo). */
        fun displayText(text: String): String = text.trim().take(MAX_TEXT * 2 + 3).let {
            val parts = it.split(" / ", limit = 2)
            if (parts.size == 2 && parts.all { p -> p.isNotBlank() }) parts[0].trim() + "\n" + parts[1].trim() else it
        }

        /** Como o nome aparece no campo de texto (a quebra de linha volta a ser " / "). */
        fun editableText(label: String) = label.replace("\n", " / ")
    }
}

/** Fichas salvas: "A:s=1.2,f=square,o=0.6,t=CHUTE;..." (nome com URL-encode). */
object ButtonLookCodec {
    fun decode(raw: String): Map<String, ButtonLook> = raw.split(';').mapNotNull { part ->
        val id = part.substringBefore(':', "")
        if (id.isEmpty()) return@mapNotNull null
        var look = ButtonLook()
        part.substringAfter(':').split(',').forEach { kv ->
            val key = kv.substringBefore('=')
            val value = kv.substringAfter('=', "")
            look = when (key) {
                "s" -> value.toFloatOrNull()?.let { look.copy(scale = it.coerceIn(ButtonLook.MIN_SCALE, ButtonLook.MAX_SCALE)) } ?: look
                "f" -> look.copy(shape = ButtonShape.of(value))
                "o" -> value.toFloatOrNull()?.let { look.copy(alpha = it.coerceIn(ButtonLook.MIN_ALPHA, 1f)) } ?: look
                "t" -> runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { look.copy(text = it.take(ButtonLook.MAX_TEXT * 2 + 3)) } ?: look
                else -> look
            }
        }
        if (look.isDefault) null else id to look
    }.toMap()

    fun encode(looks: Map<String, ButtonLook>): String = looks.filterValues { !it.isDefault }.entries.sortedBy { it.key }.joinToString(";") { (id, l) ->
        val parts = buildList {
            if (l.scale != 1f) add("s=${"%.2f".format(java.util.Locale.ROOT, l.scale)}")
            l.shape?.let { add("f=${it.key}") }
            if (l.alpha != 1f) add("o=${"%.2f".format(java.util.Locale.ROOT, l.alpha)}")
            l.text?.let { add("t=${java.net.URLEncoder.encode(it, "UTF-8")}") }
        }
        "$id:${parts.joinToString(",")}"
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
