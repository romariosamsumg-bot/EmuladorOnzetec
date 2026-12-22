package com.retroplay.feature.game.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalogTriggersTest {
    @Test
    fun aperta_e_solta_com_folga() {
        val t = AnalogTriggers()
        assertNull(t.update(1, left = true, value = 0.2f))
        assertEquals(true, t.update(1, left = true, value = 0.6f))
        // No meio do curso não fica piscando.
        assertNull(t.update(1, left = true, value = 0.35f))
        assertEquals(false, t.update(1, left = true, value = 0.1f))
    }

    @Test
    fun cada_gatilho_e_cada_controle_separados() {
        val t = AnalogTriggers()
        assertEquals(true, t.update(1, left = true, value = 1f))
        assertEquals(true, t.update(1, left = false, value = 1f))
        assertEquals(true, t.update(2, left = true, value = 1f))
        assertNull(t.update(1, left = true, value = 0.9f))
    }

    @Test
    fun controle_com_botao_de_verdade_nao_usa_os_eixos() {
        val t = AnalogTriggers()
        assertTrue(t.usesAxes(5))
        t.sawRealButton(5)
        assertFalse(t.usesAxes(5))
        assertTrue(t.usesAxes(6))
    }
}
