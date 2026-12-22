package com.retroplay.domain.settings

/**
 * "Ligar a TV de tubo": ao abrir o jogo, a tela acende como uma TV antiga — ponto de luz,
 * linha que se abre de lado a lado, imagem abrindo de cima a baixo com chiado — em [POWER_ON_MS].
 */
object TubeTv {
    const val POWER_ON_MS = 800L

    /** Liga a animação? "retro" = só com a imagem de TV de tubo (Retrô ou TV da sala). */
    fun powerOn(setting: String, shader: String): Boolean = when (setting) {
        "always" -> true
        "off" -> false
        else -> shader == "crt" || shader == "tv"
    }

    /**
     * Um quadro da animação em [t] (0..1): [dot] brilho do ponto de luz, [lineW] largura da linha
     * (fração da tela), [openH] altura aberta da imagem, [noise] chiado na tela, [flash] brilho
     * branco por cima que some no fim. Todos de 0 a 1.
     */
    data class Frame(val dot: Float, val lineW: Float, val openH: Float, val noise: Float, val flash: Float) {
        val done get() = openH >= 1f && flash <= 0f
    }

    fun frame(t: Float): Frame {
        val x = t.coerceIn(0f, 1f)
        fun part(from: Float, to: Float) = ease(((x - from) / (to - from)).coerceIn(0f, 1f))
        val dot = part(0f, 0.15f)
        val lineW = part(0.15f, 0.4f)
        val openH = part(0.4f, 0.75f)
        val noise = if (x < 0.35f || x > 0.9f) 0f else 0.35f * (1f - part(0.6f, 0.9f))
        val flash = when {
            x < 0.4f -> 1f
            x < 0.75f -> 1f - openH * 0.7f
            else -> 0.3f * (1f - part(0.75f, 1f))
        }
        return Frame(dot, lineW, openH, noise, if (x >= 1f) 0f else flash)
    }

    /** Começa e termina devagar (como o tubo aquecendo). */
    private fun ease(v: Float) = v * v * (3f - 2f * v)
}
