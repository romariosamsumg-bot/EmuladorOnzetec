package com.retroplay.domain.library

import java.text.Normalizer

/**
 * Tira os acentos de um texto ("Ácaro" → "Acaro"): decompõe (NFD) e apaga as marcas.
 * Quase todo título de jogo é só ASCII, e aí o resultado é o próprio texto: pula a
 * decomposição, que é a parte cara (roda para cada jogo ao buscar, ordenar e montar fileiras).
 */
internal object Accents {
    /** Marcas que não ocupam espaço (acento agudo, til, cedilha...). */
    val NONSPACING = Regex("\\p{Mn}+")

    /** Todas as marcas (\p{M}). */
    val ALL_MARKS = Regex("\\p{M}+")

    fun strip(s: String, marks: Regex = NONSPACING): String =
        if (isAscii(s)) s else Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "")

    private fun isAscii(s: String): Boolean {
        for (c in s) if (c.code >= 0x80) return false
        return true
    }
}
