package com.retroplay.domain.settings

/**
 * Limita só a superfície do jogo. O Android amplia a imagem, mantendo textos,
 * controles, menu e regiões de toque no tamanho e resolução da tela.
 */
object Ps2Output {
    fun automatic(quality: String, graphics: String, filter: String, lowPower: Boolean,
                  recovery: Boolean, multiplayer: Boolean, advanced: Boolean): Boolean =
        quality == "auto" && graphics == "auto" && filter == "auto" && !lowPower &&
            !recovery && !multiplayer && !advanced

    /** Reduz o custo da passagem final somente com pressão comprovada ou em hardware de entrada.
     * O limite de 720 linhas preserva os detalhes da imagem nativa de PS2 (1x).
     */
    fun size(w: Int, h: Int, limited: Boolean): Pair<Int, Int>? {
        val shorter = minOf(w, h)
        if (!limited || shorter <= 720) return null
        fun scale(side: Int) = ((side * 720L + shorter / 2) / shorter).toInt()
        return scale(w) to scale(h)
    }

    fun speed(frames: Long, millis: Long, hz: Double, previousHz: Double): Double {
        if (millis !in 800L..1500L || frames <= 0 || hz !in 24.0..65.0 ||
            !previousHz.isFinite() || kotlin.math.abs(hz - previousHz) >= 0.1) return 0.0
        val ratio = frames * 1000.0 / millis / hz
        // Um carregamento com pouquíssimos quadros não indica jogabilidade contínua.
        return if (ratio in 0.15..1.20) ratio else 0.0
    }
}
