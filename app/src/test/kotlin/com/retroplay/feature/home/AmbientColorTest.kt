package com.retroplay.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientColorTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun channels(c: Int) = Triple((c shr 16) and 255, (c shr 8) and 255, c and 255)

    @Test
    fun capa_cinza_ou_preta_nao_tem_cor_ambiente() {
        assertNull(ambientColor(IntArray(100) { rgb(128, 128, 128) }))
        assertNull(ambientColor(IntArray(100) { rgb(5, 5, 5) }))
        assertNull(ambientColor(IntArray(0)))
        assertNull(ambientColor(IntArray(100) { 0 })) // transparente
    }

    @Test
    fun pega_a_cor_que_domina_sem_misturar_matizes() {
        // 60% azul, 30% vermelho, 10% cinza: dá azul (não um roxo misturado).
        val px = IntArray(100) { i -> when { i < 60 -> rgb(20, 60, 220); i < 90 -> rgb(220, 30, 30); else -> rgb(120, 120, 120) } }
        val (r, g, b) = channels(ambientColor(px)!!)
        assertTrue("azul: $r,$g,$b", b > r && b > g)
        assertTrue(r < 60)
    }

    @Test
    fun brilho_fixo_para_o_texto_continuar_legivel() {
        val bright = ambientColor(IntArray(50) { rgb(255, 240, 0) })!!
        val dark = ambientColor(IntArray(50) { rgb(90, 80, 0) })!!
        // O canal mais forte fica sempre em ~62% (158), venha a capa clara ou escura.
        assertEquals(158, maxOf(channels(bright).first, channels(bright).second, channels(bright).third), 1)
        assertEquals(158, maxOf(channels(dark).first, channels(dark).second, channels(dark).third), 1)
        assertEquals(0xFF, bright ushr 24)
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) = org.junit.Assert.assertEquals(expected.toDouble(), actual.toDouble(), delta.toDouble())
}
