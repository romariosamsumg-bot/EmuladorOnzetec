package com.retroplay.domain.input

import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Entrada contínua do controle na tela (0 a 100%), sem Android: curvas, pulso por quadro e
 * filtro do sensor de movimento. Testado em `TouchInputTest`.
 */
object TouchCurve {
    /**
     * Valor bruto (-1..1) → valor enviado: zona morta no centro e curva (expoente > 1 deixa o
     * centro suave e as pontas fortes). O sinal é mantido; o resultado fica em -1..1.
     */
    fun apply(raw: Float, deadzone: Float, exponent: Float): Float {
        val a = abs(raw).coerceAtMost(1f)
        if (a <= deadzone) return 0f
        val n = (a - deadzone) / (1f - deadzone)
        return raw.sign * n.pow(exponent)
    }
}

/**
 * Sensibilidade do volante: zona morta, curva e quanto arrastar (dp) para virar tudo.
 * Ajuste simples (baixa / média / alta), como pede o padrão "simples na frente".
 */
enum class SteerSensitivity(val key: String, val deadzone: Float, val exponent: Float, val range: Float) {
    LOW("low", 0.10f, 1.7f, 120f),
    MEDIUM("medium", 0.08f, 1.4f, 90f),
    HIGH("high", 0.06f, 1.15f, 62f),
    FAST("fast",.05f,1.1f,51f), EXTRA("extra",.04f,1f,42f), TURBO("turbo",.03f,1f,33f), MAX("max",.02f,1f,24f);

    /** Arrasto horizontal (dp) a partir de onde o dedo encostou → volante (-1..1). */
    fun steer(dragDp: Float): Float = TouchCurve.apply(dragDp / range, deadzone, exponent)

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: MEDIUM
        val KEYS = entries.map { it.key }
    }
}

/**
 * Pulso por quadro (PWM) para consoles só digitais: valor 0,3 = direção apertada em ~30% dos
 * quadros da emulação. Chame [next] uma vez por quadro. Acima de [solid], fica apertado direto.
 * Ao começar a virar (ou trocar de lado) o primeiro quadro já sai apertado, sem esperar.
 */
class PulseModulator(private val solid: Float = 0.85f) {
    private var acc = 0f
    private var lastSign = 0f

    /** -1, 0 ou 1 para este quadro. */
    fun next(value: Float): Int {
        val a = abs(value).coerceAtMost(1f)
        if (a < MIN) { reset(); return 0 }
        val s = value.sign
        if (s != lastSign) { acc = 1f; lastSign = s } else acc += a
        if (a >= solid) { acc = 0f; return s.toInt() }
        if (acc >= 1f) { acc -= 1f; return s.toInt() }
        return 0
    }

    fun reset() { acc = 0f; lastSign = 0f }

    companion object {
        /** Abaixo disto é "solto". */
        const val MIN = 0.02f

        /** Quantos quadros saem apertados para uma sequência de valores (para testes e o laboratório). */
        fun pressedFrames(values: List<Float>, solid: Float = 0.85f): Int {
            val m = PulseModulator(solid)
            return values.count { m.next(it) != 0 }
        }
    }
}

/**
 * Mira fina nos botões de ação (câmera de jogos de PSP sem analógico): △ cima, ○ direita,
 * ✕ baixo, □ esquerda. Os botões só têm apertado/solto, então cada eixo pulsa por quadro na
 * proporção do arrasto (como o volante): pouco arrasto gira devagar, muito gira rápido.
 * Chame [next] uma vez por quadro.
 */
class FaceAimPulse {
    private val x = PulseModulator()
    private val y = PulseModulator()

    fun next(rx: Float, ry: Float): Set<RetroPadButton> {
        val ox = x.next(rx)
        val oy = y.next(ry)
        if (ox == 0 && oy == 0) return emptySet()
        return buildSet {
            if (ox > 0) add(RetroPadButton.A)
            if (ox < 0) add(RetroPadButton.Y)
            if (oy > 0) add(RetroPadButton.B)
            if (oy < 0) add(RetroPadButton.X)
        }
    }

    fun reset() {
        x.reset()
        y.reset()
    }
}

/**
 * Sensor de movimento → valor contínuo (-1..1): filtro passa-baixa simples (tira o tremido da
 * mão), zona morta e inclinação máxima. Valores em m/s² relativos à posição neutra.
 */
class TiltFilter(
    private val deadzone: Float = 0.9f,
    private val max: Float = 4.6f,
    private val smoothing: Float = 0.35f,
) {
    private var v = 0f
    private var started = false

    fun update(raw: Float): Float {
        if (!started) { v = raw; started = true } else v += (raw - v) * smoothing
        val a = abs(v)
        if (a <= deadzone) return 0f
        return v.sign * ((a - deadzone) / (max - deadzone)).coerceAtMost(1f)
    }

    fun reset() { v = 0f; started = false }
}

/** Modelo do controle na tela por estilo de jogo. */
enum class TouchPreset(val key: String) {
    /** O app escolhe: clássico, a não ser que o jogo tenha outro modelo salvo. */
    AUTO("auto"),
    CLASSIC("classic"),
    /** Volante deslizando à esquerda e pedal à direita. */
    RACING("racing"),
    /** Analógico que nasce onde o dedo toca à esquerda e botão de tiro que mira à direita. */
    SHOOTER("shooter"),
    /** Analógico onde o polegar toca, Passe / Chute / Lançamento grandes e "Trocar jogador". */
    SOCCER("soccer");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: AUTO
        val KEYS = entries.map { it.key }

        /** Gênero do banco de jogos → modelo sugerido (null = nenhuma sugestão). */
        fun suggest(genre: String?): TouchPreset? {
            val g = genre?.lowercase() ?: return null
            if ("horse" in g || "cavalo" in g || "pistola" in g) return null // corrida de cavalos: jogos de aposta/menus
            if ("racing" in g || "driving" in g || "corrida" in g) return RACING
            // Pistola de luz (Lightgun) não: a mira é na tela, não com analógico.
            if ("lightgun" in g || "light gun" in g) return null
            if (g == "fps" || g == "tps" || "shooter" in g || "shoot'em" in g || "shoot em" in g || "tiro" in g) return SHOOTER
            if (SoccerControls.isSoccerGenre(g)) return SOCCER
            return null
        }

        /** Gênero e, se o gênero não diz (a maioria é só "Sports"), o nome do jogo. */
        fun suggest(genre: String?, title: String?): TouchPreset? =
            suggest(genre) ?: SOCCER.takeIf { SoccerControls.isSoccerTitle(title) } ?: MotionTitles.detect(genre, title)
    }
}

/**
 * Controle pronto por jogo: na primeira vez com um estilo (corrida, tiro) o app pergunta; depois
 * usa a mesma escolha em todos os jogos daquele estilo, sem perguntar de novo.
 */
object StyleChoice {
    const val ASK = "ask"

    /** Modelo a usar já, ou null para perguntar ([remembered] é o valor salvo do estilo). */
    fun resolve(suggested: TouchPreset, remembered: String): TouchPreset? = when (remembered) {
        suggested.key -> suggested
        TouchPreset.CLASSIC.key -> TouchPreset.CLASSIC
        else -> null
    }
}

/**
 * Modelo Futebol: quais botões do console fazem Passe, Chute, Lançamento e Trocar jogador.
 * Segue o padrão de Winning Eleven / PES (o mais jogado): ✕ passe, □ chute, ○ lançamento, L1
 * troca. Nos outros consoles, o equivalente de posição; null = o console não tem o botão.
 */
data class SoccerButtons(
    val pass: RetroPadButton,
    val shoot: RetroPadButton,
    val lob: RetroPadButton?,
    val switch: RetroPadButton?,
    /** Correr (R1 no PlayStation/PSP): o analógico na borda já aperta; null = sem correr automático. */
    val sprint: RetroPadButton? = null,
)

object SoccerControls {
    fun defaults(system: SystemId): SoccerButtons = when (system) {
        SystemRegistry.Ids.PLAYSTATION, SystemRegistry.Ids.PLAYSTATION_2, SystemRegistry.Ids.PSP, SystemRegistry.Ids.SNES ->
            SoccerButtons(
                RetroPadButton.B, RetroPadButton.Y, RetroPadButton.A, RetroPadButton.L,
                sprint = RetroPadButton.R.takeIf { system != SystemRegistry.Ids.SNES },
            )
        // Mega Drive: A lança, B passa, C chuta (FIFA e ISS).
        SystemRegistry.Ids.MEGA_DRIVE -> SoccerButtons(RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, null)
        SystemRegistry.Ids.GBA -> SoccerButtons(RetroPadButton.A, RetroPadButton.B, null, RetroPadButton.L)
        // Nintendo 64: A passa, B chuta, Z troca.
        SystemRegistry.Ids.NINTENDO_64 -> SoccerButtons(RetroPadButton.B, RetroPadButton.Y, null, RetroPadButton.L2)
        SystemRegistry.Ids.ARCADE -> SoccerButtons(RetroPadButton.B, RetroPadButton.A, RetroPadButton.Y, null)
        else -> SoccerButtons(RetroPadButton.B, RetroPadButton.A, null, null)
    }

    /** Gênero de futebol jogado em campo (técnico/manager é de menus: fica no clássico). */
    fun isSoccerGenre(genre: String?): Boolean {
        val g = genre?.lowercase() ?: return false
        if ("manager" in g || "american" in g || "australian" in g) return false
        return "soccer" in g || "futebol" in g || "fútbol" in g || "futbol" in g
    }

    private val SOCCER_TITLE = Regex(
        "\\b(fifa|soccer|winning eleven|world soccer|pro evolution|pes ?20\\d\\d|bomba patch|superstar soccer|" +
            "striker|kick ?off|futebol|f[uú]tbol|fussball|libero ?grande|captain tsubasa|super sidekicks|" +
            "ronaldinho|ronaldo|j\\.? ?league|world cup|copa do mundo|copa del mundo|eurocopa|uefa)\\b",
    )
    private val NOT_SOCCER = Regex("\\b(manager|american|nfl|madden|college football|tecmo bowl|rugby|cricket)\\b")

    /** Nome com cara de jogo de futebol (FIFA, Winning Eleven, ISS, PES, Bomba Patch...). */
    fun isSoccerTitle(title: String?): Boolean {
        val t = title?.lowercase() ?: return false
        return SOCCER_TITLE.containsMatchIn(t) && !NOT_SOCCER.containsMatchIn(t)
    }
}

/** Botões do acelerador e do freio no modelo Corrida ("auto" = o comum do console). */
object RacingControls {
    /** Opções dos ajustes: "auto" e os botões de ação do RetroPad. */
    val GAS_OPTIONS = listOf("auto", "b", "a", "y", "x", "l", "r", "l2", "r2")
    val BRAKE_OPTIONS = listOf("auto", "y", "b", "a", "x", "l", "r", "l2", "r2", "none")

    /**
     * Padrão por console: Nintendinho, Game Boy Advance e Master System aceleram no A e freiam no
     * B; os demais aceleram no botão de baixo (✕ / B / A do N64) e freiam no da esquerda (□ / Y / B
     * do N64). Atari: um botão só, sem freio.
     */
    fun defaults(system: SystemId): Pair<RetroPadButton, RetroPadButton?> = when (system) {
        SystemRegistry.Ids.NES, SystemRegistry.Ids.GBA -> RetroPadButton.A to RetroPadButton.B
        SystemRegistry.Ids.MASTER_SYSTEM -> RetroPadButton.A to RetroPadButton.B
        SystemRegistry.Ids.ATARI_2600 -> RetroPadButton.B to null
        else -> RetroPadButton.B to RetroPadButton.Y
    }

    /** Escolha salva → botão; null no freio = sem freio. */
    fun gas(system: SystemId, key: String): RetroPadButton =
        button(key) ?: defaults(system).first

    fun brake(system: SystemId, key: String): RetroPadButton? = when (key) {
        "none" -> null
        else -> button(key) ?: defaults(system).second
    }

    private fun button(key: String): RetroPadButton? =
        if (key == "auto") null else RetroPadButton.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
}

/**
 * Botões combinados do controle na tela: um botão que aperta vários de uma vez (ex.: L + R para
 * rolar no God of War do PSP). Salvo como "L+R;Y+X" (botões do RetroPad, por console ou jogo).
 */
object ComboCodec {
    /** No máximo este tanto de botões combinados na tela. */
    const val MAX = 4

    fun decode(raw: String): List<List<RetroPadButton>> = raw.split(';').mapNotNull { part ->
        val buttons = part.split('+').mapNotNull { name -> RetroPadButton.entries.firstOrNull { it.name == name.trim() } }.distinct()
        buttons.takeIf { it.size >= 2 && it.none { b -> b in DIRECTIONS } }
    }.distinct().take(MAX)

    fun encode(combos: List<List<RetroPadButton>>): String =
        combos.filter { it.size >= 2 }.distinct().take(MAX).joinToString(";") { c -> c.joinToString("+") { it.name } }

    private val DIRECTIONS = setOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
}

/** Para onde vai a mira do botão de tiro (arrastar sem soltar). */
enum class AimTarget(val key: String) {
    AUTO("auto"),
    /** Analógico direito (N64: botões C). */
    RIGHT_STICK("rstick"),
    /** Botões de ação como direções: △ cima, ○ direita, ✕ baixo, □ esquerda (câmera de muitos jogos de PSP). */
    FACE("face"),
    /** Direcional (quando o movimento está no analógico). */
    DPAD("dpad"),
    /** Só atira, sem mirar. */
    OFF("off");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: AUTO
        val KEYS = entries.map { it.key }

        /** Automático: N64 e PS2 miram no analógico direito; PSP nos botões; os demais só atiram. */
        fun resolve(key: String, system: SystemId): AimTarget = of(key).let {
            if (it != AUTO) it else when (system) {
                SystemRegistry.Ids.NINTENDO_64, SystemRegistry.Ids.PLAYSTATION_2 -> RIGHT_STICK
                SystemRegistry.Ids.PSP -> FACE
                else -> OFF
            }
        }
    }
}

/** Sensibilidade da mira: quanto arrastar (dp) para o máximo e a curva (centro fino, ponta rápida). */
enum class AimSensitivity(val key: String, val range: Float, val exponent: Float) {
    LOW("low", 95f, 1.6f),
    MEDIUM("medium", 70f, 1.35f),
    HIGH("high", 48f, 1.15f);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: MEDIUM
        val KEYS = entries.map { it.key }
    }
}

/** Aceleração da mira: expoente extra da curva (devagar fica preciso; no fim do arrasto vira de uma vez). */
enum class AimAccel(val key: String, val extra: Float) {
    OFF("off", 0f),
    LOW("low", 0.4f),
    HIGH("high", 0.8f);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: OFF
        val KEYS = entries.map { it.key }
    }
}

/**
 * Ajustes finos da mira (avançado), por cima de baixa/média/alta:
 * [scaleX]/[scaleY] = sensibilidade dos lados e de cima/baixo (1 = 100%); [accel] = aceleração;
 * [invertX] = inverte o horizontal; [antiDeadzone] = compensação da zona morta do jogo (0..1):
 * o menor movimento já sai acima da zona morta que o jogo ignora.
 */
data class AimTuning(
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val accel: AimAccel = AimAccel.OFF,
    val invertX: Boolean = false,
    val antiDeadzone: Float = 0f,
) {
    /** Expoente da curva do arrasto com a aceleração. */
    fun exponent(base: Float) = base + accel.extra

    /** Mira por velocidade (touchpad): mesma aceleração sobre a velocidade (-1..1). */
    fun accelerate(v: Float): Float = if (accel == AimAccel.OFF) v else v.sign * abs(v).coerceAtMost(1f).pow(1f + accel.extra)

    /** Valor final (-1..1): inverte o horizontal e compensa a zona morta do jogo, mantendo a direção. */
    fun finish(x: Float, y: Float): Pair<Float, Float> {
        val sx = if (invertX) -x else x
        val len = kotlin.math.hypot(sx, y)
        if (antiDeadzone <= 0f || len < 1e-4f) return sx to y
        val k = (antiDeadzone + (1f - antiDeadzone) * len.coerceAtMost(1f)) / len
        return (sx * k).coerceIn(-1f, 1f) to (y * k).coerceIn(-1f, 1f)
    }

    companion object {
        val SCALE_KEYS = listOf("50", "75", "100", "125", "150", "200")
        val ANTI_DZ_KEYS = listOf("0", "10", "20", "30", "40")

        fun of(scaleX: String, scaleY: String, accel: String, invertX: Boolean, antiDeadzone: String) = AimTuning(
            (scaleX.toIntOrNull() ?: 100) / 100f, (scaleY.toIntOrNull() ?: 100) / 100f, AimAccel.of(accel), invertX,
            ((antiDeadzone.toIntOrNull() ?: 0) / 100f).coerceIn(0f, 0.9f),
        )
    }
}

/** Botão de tiro do modelo Tiro ("auto" = o comum do console). */
object ShooterControls {
    val FIRE_OPTIONS = listOf("auto", "b", "a", "y", "x", "l", "r", "l2", "r2")

    /**
     * Padrão: N64 no Z (L2 no RetroPad), PlayStation e PSP no R/R1, Super Nintendo no Y,
     * os demais no botão principal de ataque (B do RetroPad).
     */
    fun defaultFire(system: SystemId): RetroPadButton = when (system) {
        SystemRegistry.Ids.NINTENDO_64 -> RetroPadButton.L2
        SystemRegistry.Ids.PLAYSTATION, SystemRegistry.Ids.PLAYSTATION_2, SystemRegistry.Ids.PSP -> RetroPadButton.R
        SystemRegistry.Ids.SNES -> RetroPadButton.Y
        else -> RetroPadButton.B
    }

    fun fire(system: SystemId, key: String): RetroPadButton =
        if (key == "auto") defaultFire(system) else RetroPadButton.entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: defaultFire(system)
}

/**
 * Botões que ficam "presos" com um toque (toca = segura, toca de novo = solta): para correr
 * segurando um botão, por exemplo. Salvo como "L,R2" e aplicado ao estado de cada instante.
 */
class HoldToggles(val buttons: Set<RetroPadButton>) {
    private var held = emptySet<RetroPadButton>()
    private var lastPressed = emptySet<RetroPadButton>()

    /** Botões apertados agora → botões enviados ao jogo (os presos continuam apertados). */
    fun apply(pressed: Set<RetroPadButton>): Set<RetroPadButton> {
        val tapped = (pressed - lastPressed).intersect(buttons)
        lastPressed = pressed
        held = (held - tapped) + (tapped - held)
        return (pressed - buttons) + held
    }

    val current: Set<RetroPadButton> get() = held

    fun clear() { held = emptySet(); lastPressed = emptySet() }

    companion object {
        fun decode(raw: String): Set<RetroPadButton> = raw.split(',').mapNotNull { n -> RetroPadButton.entries.firstOrNull { it.name == n.trim() } }.toSet() -
            setOf(RetroPadButton.UP, RetroPadButton.DOWN, RetroPadButton.LEFT, RetroPadButton.RIGHT)
        fun encode(buttons: Set<RetroPadButton>): String = buttons.sortedBy { it.ordinal }.joinToString(",") { it.name }
    }
}

/** Quando a mira usa o giroscópio (girar o aparelho), junto com o arrasto do dedo. */
enum class GyroAimMode(val key: String) {
    OFF("off"),
    /** Só enquanto o botão de tiro está apertado: parado, o aparelho não mexe a mira. */
    FIRE("fire"),
    /** Enquanto um dedo está mirando (área da direita, tiro ou "Mirar e atirar"): levantou, o aparelho não mexe a mira. */
    TOUCH("touch"),
    ALWAYS("always"), CONTINUOUS("continuous");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: OFF
        val KEYS = entries.map { it.key }
    }
}

/** Sensibilidade do giroscópio: quantos rad/s de giro levam o analógico ao máximo. */
enum class GyroSensitivity(val key: String, val range: Float) {
    LOW("low", 4.0f),
    MEDIUM("medium", 2.6f),
    HIGH("high", 1.6f),
    FAST("fast", .95f), EXTRA("extra", .60f), TURBO("turbo", .35f), MAX("max", .19f);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: MEDIUM
        val KEYS = entries.map { it.key }
    }
}

/**
 * Giroscópio → mira. A velocidade do giro vira a inclinação do analógico (girar devagar = mira
 * devagar; parar = a mira para), então não há "centro" que escorrega com o tempo.
 */
object GyroAim {
    /** Abaixo disto (rad/s) é tremido da mão ou ruído do sensor. */
    const val NOISE = 0.03f
    /** Saída mínima quando gira: vence a zona morta que muitos jogos têm no analógico. */
    const val ANTI_DEADZONE = 0.15f

    /**
     * Giro do aparelho (eixos do sensor, rad/s) → giro na tela: (horizontal, vertical), com
     * positivo = mira para a direita / para baixo. [rotation] é a rotação da tela (0 a 3,
     * como Surface.ROTATION_*). Virar o aparelho para a esquerda mira à esquerda; inclinar o
     * topo para você mira para cima.
     */
    fun screenRates(wx: Float, wy: Float, rotation: Int): Pair<Float, Float> {
        // Giro em volta do eixo "direita da tela" (sx) e do eixo "cima da tela" (sy).
        val (sx, sy) = when (rotation and 3) {
            1 -> -wy to wx
            2 -> -wx to -wy
            3 -> wy to -wx
            else -> wx to wy
        }
        return -sy to -sx
    }

    /** Giro na tela (rad/s) → analógico (-1..1). */
    fun toStick(rate: Float, sensitivity: GyroSensitivity): Float {
        val a = abs(rate)
        if (a < NOISE) return 0f
        val n = ((a - NOISE) / (sensitivity.range - NOISE)).coerceAtMost(1f)
        return rate.sign * (ANTI_DEADZONE + (1f - ANTI_DEADZONE) * n)
    }
}

/** Suaviza as leituras do giroscópio (tira o tremido, quase sem atraso). */
class GyroSmoother(private val smoothing: Float = 0.5f) {
    private var x = 0f
    private var y = 0f

    fun update(nx: Float, ny: Float): Pair<Float, Float> {
        x += (nx - x) * smoothing
        y += (ny - y) * smoothing
        return x to y
    }

    fun reset() { x = 0f; y = 0f }
}

/**
 * Modelo Tiro: o que um dedo faz ao encostar na área livre da direita (fora dos botões).
 * TOUCHPAD = a câmera segue a velocidade do dedo (parou o dedo, parou a câmera);
 * STICK = onde encostou vira o centro de um analógico (quanto mais longe, mais rápido).
 */
enum class AimArea(val key: String) {
    OFF("off"),
    TOUCHPAD("touchpad"),
    STICK("stick");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: TOUCHPAD
        val KEYS = entries.map { it.key }
    }
}

/**
 * Botão "Mirar e atirar": encostar segura o botão de mirar (R no GTA) e, com o dedo em cima,
 * o tiro sai sozinho (AUTO, com turbo) ou com um toque extra de outro dedo no mesmo botão (TAP).
 */
enum class AimFireMode(val key: String) {
    OFF("off"),
    AUTO("auto"),
    TAP("tap");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: OFF
        val KEYS = entries.map { it.key }
    }
}

object AimFireControls {
    /** Botão segurado para mirar. */
    val HOLD_OPTIONS = listOf("r", "l", "r2", "l2")

    fun hold(key: String): RetroPadButton = when (key) {
        "l" -> RetroPadButton.L
        "r2" -> RetroPadButton.R2
        "l2" -> RetroPadButton.L2
        else -> RetroPadButton.R
    }

    /** Tiro do "Mirar e atirar": o tiro do modelo, ou o principal (✕ no PlayStation) se for o mesmo botão da mira. */
    fun shot(fire: RetroPadButton, hold: RetroPadButton): RetroPadButton = if (fire != hold) fire else RetroPadButton.B
}

/**
 * Mira de touchpad: transforma a velocidade do dedo (dp/s) em analógico (-1..1). Com o dedo
 * parado a saída cai para zero em poucos quadros; o chamador reavalia a cada quadro enquanto
 * o dedo está na tela ([update] com o mesmo ponto e a hora nova).
 *
 * @param fullSpeed velocidade (dp/s) que leva o analógico ao máximo.
 */
class TouchpadAim(private val fullSpeed: Float) {
    private var lastX = Float.NaN
    private var lastY = 0f
    private var lastT = 0L
    private var vx = 0f
    private var vy = 0f

    fun update(x: Float, y: Float, timeMs: Long): Pair<Float, Float> {
        if (lastX.isNaN()) {
            lastX = x; lastY = y; lastT = timeMs
            return 0f to 0f
        }
        val dt = (timeMs - lastT).coerceAtLeast(0L)
        if (dt == 0L) return out()
        val ix = (x - lastX) * 1000f / dt
        val iy = (y - lastY) * 1000f / dt
        // Média exponencial de ~25 ms: tira o tremido do toque sem atrasar a câmera.
        val a = 1f - kotlin.math.exp(-dt / SMOOTH_MS)
        vx += (ix - vx) * a
        vy += (iy - vy) * a
        lastX = x; lastY = y; lastT = timeMs
        return out()
    }

    private fun out(): Pair<Float, Float> {
        val sx = (vx / fullSpeed).coerceIn(-1f, 1f)
        val sy = (vy / fullSpeed).coerceIn(-1f, 1f)
        return (if (kotlin.math.abs(sx) < NOISE) 0f else sx) to (if (kotlin.math.abs(sy) < NOISE) 0f else sy)
    }

    companion object {
        private const val SMOOTH_MS = 25f
        private const val NOISE = 0.02f

        /** Velocidade do dedo para o máximo: baixa = precisa mover mais rápido. */
        fun fullSpeed(sensitivity: AimSensitivity): Float = when (sensitivity) {
            AimSensitivity.LOW -> 900f
            AimSensitivity.MEDIUM -> 650f
            AimSensitivity.HIGH -> 420f
        }
    }
}

/**
 * Perfis prontos de controle por jogo: aplicados na primeira vez que o jogo abre, só para ele e
 * só se o jogador ainda não escolheu um controle para esse jogo. Cada valor é a chave do ajuste
 * (SettingsCatalog) → valor salvo.
 */
object GameProfiles {
    /**
     * GTA no PSP (Liberty City Stories, Vice City Stories): a pé no modelo Tiro com "Mirar e
     * atirar" (R trava a mira, ✕ atira), no carro no modelo Corrida, e troca com um toque. Sem
     * mira na tela (o jogo não tem câmera livre) e L e R mais para dentro e mais baixos, longe
     * do dinheiro, da vida e do minimapa.
     */
    fun gta(system: SystemId, title: String?): Boolean {
        if (system != SystemRegistry.Ids.PSP || title == null) return false
        val t = title.lowercase()
        return "grand theft auto" in t || Regex("\\bgta\\b").containsMatchIn(t)
    }

    const val GTA_SHOULDERS = "L:70.0,60.0;R:-70.0,60.0"
}
