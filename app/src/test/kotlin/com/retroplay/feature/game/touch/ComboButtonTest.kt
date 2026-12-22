package com.retroplay.feature.game.touch

import com.retroplay.domain.input.RacingControls
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Botões combinados: um botão na tela que aperta vários juntos (L + R = "LR"). */
class ComboButtonTest {
    private val w = 1200f
    private val h = 540f

    private fun combos(system: com.retroplay.domain.system.GameSystem, vararg sets: List<RetroPadButton>) =
        sets.map { set -> set.map { rp -> system.controllerLayout.buttons.first { it.retroPad == rp } } }

    @Test
    fun lr_aperta_l_e_r_juntos_e_solta_os_dois() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP).copy(combos = combos(SystemRegistry.PSP, listOf(RetroPadButton.L, RetroPadButton.R)))
        val m = VirtualPadModel(spec, w, h)
        val lr = m.elements.first { it.combo != null }
        assertEquals("LR", lr.label)
        assertEquals(setOf(RetroPadButton.L, RetroPadButton.R), m.state(listOf(Touch(lr.x, lr.y, id = 1))).buttons)
        // Junto com outro dedo no ✕.
        val cross = m.elements.first { it.label == "✕" }
        assertEquals(setOf(RetroPadButton.L, RetroPadButton.R, RetroPadButton.B), m.state(listOf(Touch(lr.x, lr.y, id = 1), Touch(cross.x, cross.y, id = 2))).buttons)
        assertEquals(PadState(), m.state(emptyList()))
    }

    @Test
    fun quatro_combinados_cabem_sem_sobrepor_em_todos_os_consoles_e_modelos() {
        SystemRegistry.all.forEach { sys ->
            val actions = sys.controllerLayout.buttons.map { it.retroPad }.filter { it !in VirtualPadSpecs.DIRECTIONS }
            val sets = actions.zipWithNext().take(4).map { listOf(it.first, it.second) }
            val spec = VirtualPadSpecs.forSystem(sys).copy(combos = combos(sys, *sets.toTypedArray()))
            val (gas, brake) = RacingControls.defaults(sys.id)
            listOf(null, RacingSetup(gas, brake)).forEach { racing ->
                val m = VirtualPadModel(spec, w, h, racing = racing)
                val list = m.elements.filter { it.id != "dpad" && it.dir == null }
                assertEquals(sets.size, list.count { it.combo != null })
                for (i in list.indices) for (j in i + 1 until list.size) {
                    val a = list[i]; val b = list[j]
                    if (a.combo == null && b.combo == null) continue
                    val apart = kotlin.math.abs(a.x - b.x) >= (a.width + b.width) / 2 || kotlin.math.abs(a.y - b.y) >= (a.height + b.height) / 2
                    assertTrue("${sys.shortName} ${racing != null}: ${a.id} encosta em ${b.id}", apart)
                }
                list.filter { it.combo != null }.forEach { e ->
                    assertTrue("${sys.shortName} ${e.id} fora da tela", e.x - e.width / 2 >= 0 && e.x + e.width / 2 <= w)
                }
            }
        }
    }

    @Test
    fun combinado_pode_ser_movido_no_editor() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.PSP).copy(combos = combos(SystemRegistry.PSP, listOf(RetroPadButton.L, RetroPadButton.R)))
        val base = VirtualPadModel(spec, w, h).elements.first { it.combo != null }
        val moved = VirtualPadModel(spec, w, h, offsets = mapOf(base.id to (100f to -50f))).elements.first { it.combo != null }
        assertEquals(base.x + 100f, moved.x, 0.01f)
        assertEquals(base.y - 50f, moved.y, 0.01f)
    }
}
