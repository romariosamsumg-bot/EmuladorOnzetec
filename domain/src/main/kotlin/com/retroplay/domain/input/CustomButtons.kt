package com.retroplay.domain.input

import com.retroplay.domain.system.RetroPadButton

/** O que um botão criado no editor faz. */
enum class CustomKind(val key: String) {
    /** Aperta um ou vários botões juntos enquanto o dedo está em cima. */
    NORMAL("normal"),
    /** Toca = prende; toca de novo = solta. */
    HOLD("hold"),
    /** Enquanto segura, aperta e solta sozinho [CustomButton.turboHz] vezes por segundo. */
    TURBO("turbo"),
    /** Um toque toca a sequência inteira (ex.: ↓ ↘ → + soco). */
    MACRO("macro"),
    /** Analógico ou direcional extra. */
    STICK("stick");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/** Para onde vai o analógico extra. */
enum class StickTarget(val key: String) {
    LEFT("left"), RIGHT("right"), DPAD("dpad");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: LEFT
    }
}

/** Um passo da sequência: [buttons] apertados por [holdMs] e depois [gapMs] soltos. */
data class MacroStep(val buttons: Set<RetroPadButton>, val holdMs: Int = MacroRecorder.HOLD_MS, val gapMs: Int = MacroRecorder.GAP_MS)

/**
 * Botão criado no editor. [x]/[y] = centro em fração da tela (0..1), para servir em qualquer
 * tamanho de celular; o tamanho, formato e nome mostrado ficam na ficha do botão.
 */
data class CustomButton(
    val id: String,
    val kind: CustomKind,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val buttons: Set<RetroPadButton> = emptySet(),
    val turboHz: Int = 10,
    val steps: List<MacroStep> = emptyList(),
    val target: StickTarget = StickTarget.LEFT,
    val label: String = "",
) {
    /** Tem o que fazer (botão sem comando não aparece). */
    val isValid: Boolean
        get() = when (kind) {
            CustomKind.STICK -> true
            CustomKind.MACRO -> steps.any { it.buttons.isNotEmpty() }
            else -> buttons.isNotEmpty()
        }

    /** Duração total da sequência (ms). */
    val macroMs: Int get() = steps.sumOf { it.holdMs + it.gapMs }

    companion object {
        const val MAX = 12
        const val MAX_STEPS = 40
        val TURBO_HZ = listOf(5, 8, 10, 15, 20)
        const val PREFIX = "cb"

        /** Próximo id livre ("cb1", "cb2"...). */
        fun nextId(existing: Collection<CustomButton>): String {
            val used = existing.map { it.id }.toSet()
            return (1..99).map { "$PREFIX$it" }.first { it !in used }
        }
    }
}

/**
 * Botões criados, salvos como texto: um por ";" e campos por "|":
 * `id|tipo|x|y|botões|hz|alvo|passos|nome`; botões = "B+A"; passos = "DOWN+B.80.60,RIGHT.80.60";
 * o nome vai com %XX para ";", "|" e "%".
 */
object CustomButtonCodec {
    fun encode(list: List<CustomButton>): String = list.filter { it.isValid }.joinToString(";") { b ->
        listOf(
            b.id, b.kind.key, fmt(b.x), fmt(b.y), names(b.buttons), b.turboHz.toString(), b.target.key,
            b.steps.joinToString(",") { "${names(it.buttons)}.${it.holdMs}.${it.gapMs}" },
            escape(b.label),
        ).joinToString("|")
    }

    fun decode(raw: String): List<CustomButton> = raw.split(';').mapNotNull { part ->
        val f = part.split('|')
        if (f.size < 9) return@mapNotNull null
        val id = f[0].takeIf { it.startsWith(CustomButton.PREFIX) && it.length in 3..5 } ?: return@mapNotNull null
        CustomButton(
            id = id,
            kind = CustomKind.of(f[1]),
            x = (f[2].toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f),
            y = (f[3].toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f),
            buttons = buttons(f[4]),
            turboHz = (f[5].toIntOrNull() ?: 10).coerceIn(2, 30),
            target = StickTarget.of(f[6]),
            steps = f[7].split(',').filter { it.isNotEmpty() }.mapNotNull { s ->
                val p = s.split('.')
                if (p.size != 3) return@mapNotNull null
                MacroStep(buttons(p[0]), (p[1].toIntOrNull() ?: return@mapNotNull null).coerceIn(16, 2000), (p[2].toIntOrNull() ?: return@mapNotNull null).coerceIn(0, 2000))
            }.take(CustomButton.MAX_STEPS),
            label = unescape(f[8]).take(40),
        ).takeIf { it.isValid }
    }.distinctBy { it.id }.take(CustomButton.MAX)

    private fun fmt(v: Float) = "%.4f".format(java.util.Locale.ROOT, v)
    private fun names(b: Set<RetroPadButton>) = b.sortedBy { it.ordinal }.joinToString("+") { it.name }
    private fun buttons(raw: String) = raw.split('+').mapNotNull { n -> RetroPadButton.entries.firstOrNull { it.name == n } }.toSet()
    private fun escape(s: String) = s.replace("%", "%25").replace(";", "%3B").replace("|", "%7C")
    private fun unescape(s: String) = s.replace("%3B", ";").replace("%7C", "|").replace("%25", "%")
}

/**
 * Faz os botões criados funcionarem: recebe a cada toque e a cada quadro quais estão com o dedo
 * em cima ([pressed], por id) e devolve os botões do console a apertar agora.
 */
class CustomButtonRunner {
    private val latched = HashSet<String>()
    private val pressedAt = HashMap<String, Long>()
    private val macroStart = HashMap<String, Long>()
    private var lastPressed: Set<String> = emptySet()

    /** Alguma coisa muda com o tempo (turbo segurado ou sequência tocando): precisa de [update] a cada quadro. */
    fun animating(list: List<CustomButton>, nowMs: Long): Boolean =
        macroStart.isNotEmpty() || list.any { it.kind == CustomKind.TURBO && it.id in lastPressed }

    /** Botões presos ("toca = prende") agora. */
    val held: Set<String> get() = latched

    fun update(list: List<CustomButton>, pressed: Set<String>, nowMs: Long): Set<RetroPadButton> {
        val out = HashSet<RetroPadButton>()
        for (b in list) {
            val down = b.id in pressed
            val edge = down && b.id !in lastPressed
            when (b.kind) {
                CustomKind.NORMAL -> if (down) out += b.buttons
                CustomKind.HOLD -> {
                    if (edge) { if (!latched.remove(b.id)) latched += b.id }
                    if (b.id in latched) out += b.buttons
                }
                CustomKind.TURBO -> {
                    if (edge) pressedAt[b.id] = nowMs
                    if (down) {
                        val period = 1000L / b.turboHz.coerceIn(2, 30)
                        val t = nowMs - (pressedAt[b.id] ?: nowMs)
                        if (t % period < period / 2 + 1) out += b.buttons // começa apertado
                    } else pressedAt.remove(b.id)
                }
                CustomKind.MACRO -> {
                    if (edge && b.id !in macroStart) macroStart[b.id] = nowMs
                    val start = macroStart[b.id] ?: continue
                    var t = (nowMs - start).toInt()
                    var done = true
                    for (s in b.steps) {
                        if (t < s.holdMs) { out += s.buttons; done = false; break }
                        t -= s.holdMs
                        if (t < s.gapMs) { done = false; break }
                        t -= s.gapMs
                    }
                    if (done) macroStart.remove(b.id)
                }
                CustomKind.STICK -> Unit
            }
        }
        lastPressed = pressed
        return out
    }

    fun reset() {
        latched.clear()
        pressedAt.clear()
        macroStart.clear()
        lastPressed = emptySet()
    }
}

/**
 * Gravador da sequência: cada toque vira um passo, com o tempo real entre os toques (limitado);
 * "junto" soma o próximo toque ao passo anterior (ex.: ↓ + → = ↘, ou → + soco).
 */
class MacroRecorder {
    private val steps = ArrayList<MacroStep>()
    private var lastAt = -1L
    var together = false

    val result: List<MacroStep> get() = steps.toList()

    fun tap(button: RetroPadButton, nowMs: Long) {
        if (together && steps.isNotEmpty()) {
            val last = steps.removeAt(steps.lastIndex)
            steps += last.copy(buttons = last.buttons + button)
            together = false
        } else if (steps.size < CustomButton.MAX_STEPS) {
            // O tempo desde o toque anterior vira a pausa do passo anterior (o ritmo de quem tocou).
            if (steps.isNotEmpty() && lastAt >= 0) {
                val gap = (nowMs - lastAt - HOLD_MS).toInt().coerceIn(MIN_GAP_MS, MAX_GAP_MS)
                val last = steps.removeAt(steps.lastIndex)
                steps += last.copy(gapMs = gap)
            }
            steps += MacroStep(setOf(button))
        }
        lastAt = nowMs
    }

    fun undo() {
        if (steps.isNotEmpty()) steps.removeAt(steps.lastIndex)
        if (steps.isEmpty()) lastAt = -1L
    }

    fun clear() {
        steps.clear()
        lastAt = -1L
        together = false
    }

    fun load(list: List<MacroStep>) {
        clear()
        steps += list
    }

    companion object {
        const val HOLD_MS = 70
        const val GAP_MS = 50
        const val MIN_GAP_MS = 16
        const val MAX_GAP_MS = 600
    }
}
