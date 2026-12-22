package com.retroplay.feature.game.touch

import com.retroplay.domain.input.SoccerControls
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Modelo Futebol: analógico grande, Passe / Chute / Lançamento grandes e Trocar perto do polegar. */
class SoccerPadTest {
    private val w = 1200f
    private val h = 540f

    private fun soccer(system: com.retroplay.domain.system.GameSystem): VirtualPadModel {
        val b = SoccerControls.defaults(system.id)
        return VirtualPadModel(VirtualPadSpecs.forSystem(system), w, h, soccer = SoccerSetup(b.pass, b.shoot, b.lob, b.switch))
    }

    @Test
    fun todos_os_consoles_cabem_no_modelo_futebol_sem_sobrepor() {
        SystemRegistry.all.forEach { sys ->
            val m = soccer(sys)
            m.elements.forEach { e ->
                assertTrue("${sys.shortName} ${e.id} fora da tela", e.x - e.width / 2 >= 0 && e.x + e.width / 2 <= w && e.y - e.height / 2 >= 0 && e.y + e.height / 2 <= h)
            }
            val solid = m.elements.filter { it.id != "menu" }
            for (i in solid.indices) for (j in i + 1 until solid.size) {
                val a = solid[i]; val b = solid[j]
                val apart = if (a.shape == PadShape.CIRCLE && b.shape == PadShape.CIRCLE) kotlin.math.hypot(a.x - b.x, a.y - b.y) >= (a.width + b.width) / 2
                else kotlin.math.abs(a.x - b.x) >= (a.width + b.width) / 2 || kotlin.math.abs(a.y - b.y) >= (a.height + b.height) / 2
                assertTrue("${sys.shortName}: ${a.id} encosta em ${b.id}", apart)
            }
            val expected = sys.controllerLayout.buttons.map { it.retroPad }.toSet() - VirtualPadSpecs.DIRECTIONS - setOf(com.retroplay.domain.system.RetroPadButton.L3, com.retroplay.domain.system.RetroPadButton.R3) // L3/R3 só no DualShock
            val onScreen = m.elements.mapNotNull { it.button }.toSet()
            assertTrue("${sys.shortName} sem ${expected - onScreen}", onScreen.containsAll(expected))
            assertTrue(m.elements.any { it.id == VirtualPadModel.SOCCER_PASS } && m.elements.any { it.id == VirtualPadModel.SOCCER_SHOOT })
        }
    }

    @Test
    fun cada_botao_mostra_ataque_e_defesa() {
        val m = soccer(SystemRegistry.PLAYSTATION)
        val shoot = m.elements.first { it.id == VirtualPadModel.SOCCER_SHOOT }
        val pass = m.elements.first { it.id == VirtualPadModel.SOCCER_PASS }
        assertEquals("CHUTE\nCARRINHO", shoot.label)
        assertEquals("PASSE\nPRESSIONAR", pass.label)
        // O Chute é o maior, no canto; Trocar fica perto do analógico (lado esquerdo).
        assertTrue(shoot.width >= pass.width && shoot.x > pass.x)
        val switch = m.elements.first { it.id == VirtualPadModel.SOCCER_SWITCH }
        assertTrue(switch.x < w / 2)
        assertEquals(RetroPadButton.L, switch.button)
    }

    @Test
    fun botoes_apertam_e_analogico_move() {
        val m = soccer(SystemRegistry.PLAYSTATION)
        val shoot = m.elements.first { it.id == VirtualPadModel.SOCCER_SHOOT }
        val pass = m.elements.first { it.id == VirtualPadModel.SOCCER_PASS }
        assertEquals(setOf(RetroPadButton.Y), m.state(listOf(Touch(shoot.x, shoot.y, id = 1))).buttons)
        assertEquals(setOf(RetroPadButton.B), m.state(listOf(Touch(pass.x, pass.y, id = 1))).buttons)
        val x = w * 0.15f
        val y = h * 0.6f
        val s = m.state(listOf(Touch(x + 80f, y, x, y, id = 2), Touch(shoot.x, shoot.y, id = 3)))
        assertEquals(1f, s.lx, 0.01f)
        assertEquals(1 to 0, s.dx to s.dy)
        assertTrue(RetroPadButton.Y in s.buttons)
    }

    @Test
    fun analogico_na_borda_corre_sem_outro_dedo() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION)
        val b = SoccerControls.defaults(SystemRegistry.Ids.PLAYSTATION)
        assertEquals(RetroPadButton.R, b.sprint)
        val m = VirtualPadModel(spec, w, h, soccer = SoccerSetup(b.pass, b.shoot, b.lob, b.switch, sprint = b.sprint))
        val move = m.elements.first { it.id == "move" }
        val r = move.width / 2
        fun at(frac: Float) = m.state(listOf(Touch(move.x + r * 0.8f * frac, move.y, move.x, move.y, id = 1))).buttons
        assertTrue(RetroPadButton.R !in at(0.6f))
        assertTrue(RetroPadButton.R in at(1f)) // na borda: corre
        assertTrue(RetroPadButton.R in at(0.85f)) // folga: continua correndo
        assertTrue(RetroPadButton.R !in at(0.6f)) // voltou: para de correr
        // Soltou o analógico: solta o correr.
        at(1f)
        assertTrue(m.state(emptyList()).buttons.isEmpty())
        assertTrue(RetroPadButton.R !in at(0.85f))
        // Desligado (sem botão de correr): a borda não aperta nada.
        val off = VirtualPadModel(spec, w, h, soccer = SoccerSetup(b.pass, b.shoot, b.lob, b.switch))
        assertTrue(off.state(listOf(Touch(move.x + r, move.y, move.x, move.y, id = 1))).buttons.isEmpty())
        // Só PlayStation e PSP têm o correr automático.
        assertEquals(null, SoccerControls.defaults(SystemRegistry.Ids.SNES).sprint)
        assertEquals(RetroPadButton.R, SoccerControls.defaults(SystemRegistry.Ids.PSP).sprint)
    }
}
