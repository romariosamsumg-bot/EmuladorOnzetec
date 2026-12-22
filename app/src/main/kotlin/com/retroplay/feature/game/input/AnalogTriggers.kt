package com.retroplay.feature.game.input

/**
 * Gatilhos analógicos (L2/R2) que o controle só manda como eixo (Xbox e muitos genéricos):
 * viram aperto e soltura de botão, com folga para não ficarem piscando no meio do curso.
 * Controle que já manda L2/R2 como botão não passa por aqui (para não dobrar o aperto).
 */
class AnalogTriggers {
    private val pressed = HashMap<Long, Boolean>()
    private val realButtons = HashSet<Int>()

    /** O controle mandou L2/R2 como botão de verdade: dali em diante os eixos dele são ignorados. */
    fun sawRealButton(deviceId: Int) { realButtons += deviceId }

    fun usesAxes(deviceId: Int) = deviceId !in realButtons

    /**
     * Novo valor do eixo (0..1) do gatilho [left] do controle. Devolve true/false quando o
     * botão muda (apertou/soltou) e null quando nada muda.
     */
    fun update(deviceId: Int, left: Boolean, value: Float): Boolean? {
        val key = (deviceId.toLong() shl 1) or (if (left) 1L else 0L)
        val was = pressed[key] ?: false
        val now = if (was) value > RELEASE else value >= PRESS
        if (now == was) return null
        pressed[key] = now
        return now
    }

    fun reset() = pressed.clear()

    companion object {
        const val PRESS = 0.45f
        const val RELEASE = 0.25f
    }
}
