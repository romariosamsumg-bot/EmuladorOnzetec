package com.retroplay.feature.game.touch

import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Esconder botões da tela. */
class HiddenButtonsTest {
    private val w = 1200f
    private val h = 540f

    @Test
    fun botao_escondido_some_e_nao_aperta() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val full = VirtualPadModel(spec, w, h)
        val select = full.elements.first { it.button == RetroPadButton.SELECT }
        val m = VirtualPadModel(spec, w, h, hidden = setOf(select.id, "L"))
        assertTrue(m.elements.none { it.id == select.id || it.id == "L" })
        assertEquals(full.all.size, m.all.size) // o editor continua vendo todos
        assertTrue(m.state(listOf(Touch(select.x, select.y, id = 1))).buttons.isEmpty())
        // Os outros continuam no mesmo lugar e funcionando.
        val a = m.elements.first { it.button == RetroPadButton.A }
        assertEquals(setOf(RetroPadButton.A), m.state(listOf(Touch(a.x, a.y, id = 2))).buttons)
    }

    @Test
    fun menu_direcional_e_controles_principais_nunca_somem() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64)
        val m = VirtualPadModel(spec, w, h, hidden = setOf("menu", "dpad", "rstick"))
        assertNotNull(m.elements.firstOrNull { it.id == "menu" })
        assertNotNull(m.elements.firstOrNull { it.id == "dpad" })
        assertNull(m.rightStick) // analógico pode sumir
        val shooter = VirtualPadModel(spec, w, h, shooter = ShooterSetup(RetroPadButton.L2), hidden = setOf("fire", "move"))
        assertNotNull(shooter.fireButton)
        assertEquals("", VirtualPadModel.encodeHidden(setOf("menu", "fire")))
        assertEquals(setOf("L", "Select"), VirtualPadModel.decodeHidden("Select, L,,menu"))
        assertEquals("L,Select", VirtualPadModel.encodeHidden(setOf("Select", "L")))
    }
}
