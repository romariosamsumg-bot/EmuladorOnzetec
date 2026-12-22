package com.retroplay.domain.settings

/**
 * O que o app aprendeu sobre um jogo de PS2 neste celular.
 * @param learned classe que roda liso aqui (null = ainda não aprendeu; vale a do aparelho).
 * @param slowAt a classe mais leve em que o jogo já ficou lento: o app não sobe até ela de novo.
 */
data class Ps2Memory(val learned: Ps2Class? = null, val slowAt: Ps2Class? = null) {
    fun encode(): String = "${learned?.name.orEmpty()},${slowAt?.name.orEmpty()}"

    companion object {
        fun decode(text: String?): Ps2Memory {
            val parts = text.orEmpty().split(',')
            fun cls(i: Int) = parts.getOrNull(i)?.let { p -> Ps2Class.values().firstOrNull { it.name == p } }
            return Ps2Memory(cls(0), cls(1))
        }
    }
}

/** O perfil automático respeita o limite inicial da GPU, RAM e CPU. */
object Ps2Learning {
    fun rank(c: Ps2Class): Int = when (c) {
        Ps2Class.WEAK -> 0
        Ps2Class.OK -> 1
        Ps2Class.STRONG -> 2
    }

    fun start(detected: Ps2Class, memory: Ps2Memory): Ps2Class =
        memory.learned?.takeIf { rank(it) <= rank(detected) } ?: detected

    fun slow(current: Ps2Class, memory: Ps2Memory): Ps2Memory {
        val slowAt = memory.slowAt?.takeIf { rank(it) <= rank(current) } ?: current
        return Ps2Memory(Ps2Tuning.down(current), slowAt)
    }

    // Só o aprendizado usa esta chave. Não muda fichas, saves, controles ou BIOS.
    fun identity(core: String, version: String, serial: String?, uri: String, bytes: Long): String {
        val data = listOf(core, version, serial.orEmpty(), uri, bytes.toString()).joinToString("\u0000")
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        return "v2|" + digest.joinToString("") { "%02x".format(it) }
    }

    fun captureAllowed(strong: Boolean, hot: Boolean, limited: Boolean) = strong && !hot && !limited
}

/** Amostras do ritmo de emulação. A falta de quadros invalida a sequência, mas nunca é, sozinha,
 * motivo para gravar qualidade menor (carregamento, cena parada ou medição inválida).
 */
class Ps2SpeedMeter(
    private val span: Int = 15,
    private val slowNeeded: Int = 12,
    private val smoothNeeded: Int = 150,
) {
    private val recent = ArrayDeque<Double>()
    private val stability = ArrayDeque<Boolean>()
    private var good = 0

    fun add(ratio: Double) {
        if (!ratio.isFinite() || ratio <= 0.0 || ratio > 1.2) {
            reset()
            return
        }
        recent.addLast(ratio)
        if (recent.size > span) recent.removeFirst()
        val onTime = ratio >= 0.97
        stability.addLast(onTime)
        if (onTime) good++
        if (stability.size > smoothNeeded && stability.removeFirst()) good--
    }

    // O filtro curto só existe na configuração padrão. Não dispara com engasgos isolados.
    val tooSlow: Boolean get() =
        (span == 15 && recent.size >= 8 && recent.takeLast(8).count { it < 0.90 } >= 6) ||
            (recent.size >= span && recent.count { it < 0.95 } >= slowNeeded)
    val smooth: Boolean get() = stability.size >= smoothNeeded && good * 100 >= smoothNeeded * 95 && !tooSlow

    fun reset() {
        recent.clear()
        stability.clear()
        good = 0
    }
}

/** Só memoriza uma redução depois que o novo perfil demonstrar estabilidade.
 * A proteção térmica é temporária e nunca alimenta o histórico. */
class Ps2Adaptation(val first: Boolean) {
    companion object { const val SAMPLE_MS = 1_000L }
    private val meter = Ps2SpeedMeter(smoothNeeded = 30)
    private var pending = false
    private var warmup = if (first) 8 else 4
    enum class Action { WAIT, REDUCE, REMEMBER }
    fun interrupt() { meter.reset() }
    fun reduced() {
        pending = true
        warmup = 4
        meter.reset()
    }
    fun sample(ratio: Double, canReduce: Boolean): Action {
        if (warmup > 0) {
            if (ratio.isFinite() && ratio > 0.0 && ratio <= 1.2) warmup--
            return Action.WAIT
        }
        meter.add(ratio)
        if (meter.tooSlow && canReduce) {
            meter.reset()
            return Action.REDUCE
        }
        if (pending && meter.smooth) {
            pending = false
            return Action.REMEMBER
        }
        return Action.WAIT
    }
}
