package com.retroplay.feature.game.touch

import com.retroplay.domain.input.CustomButton
import com.retroplay.domain.input.CustomButtonRunner
import com.retroplay.domain.input.CustomKind
import com.retroplay.domain.input.MacroStep
import com.retroplay.domain.input.StickTarget
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Botões criados no editor: aparecem onde a pessoa deixou e fazem o comando escolhido. */
class CustomPadTest {
    private val w = 1200f
    private val h = 540f

    @Test
    fun botao_criado_aparece_e_vale_antes_do_botao_de_baixo() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val a = VirtualPadModel(spec, w, h).all.first { it.id == "A" }
        // Criado bem em cima do A: o toque é dele, não do A.
        val c = CustomButton("cb1", CustomKind.NORMAL, a.x / w, a.y / h, setOf(RetroPadButton.A, RetroPadButton.B), label = "AB")
        val m = VirtualPadModel(spec, w, h, customs = listOf(c))
        val e = m.all.first { it.id == "cb1" }
        assertEquals(a.x, e.x, 0.5f)
        assertEquals("AB", e.label)
        val s = m.state(listOf(Touch(e.x, e.y, id = 1)))
        assertEquals(setOf("cb1"), s.custom)
        assertTrue(s.buttons.isEmpty()) // o comando vem do CustomButtonRunner
        // Fora da tela é puxado para dentro; botão sem comando não aparece.
        val edge = VirtualPadModel(spec, w, h, customs = listOf(c.copy(x = 1f, y = 0f), CustomButton("cb2", CustomKind.NORMAL))).all
        assertTrue(edge.first { it.id == "cb1" }.let { it.x + it.width / 2 <= w + 0.1f && it.y - it.height / 2 >= -0.1f })
        assertTrue(edge.none { it.id == "cb2" })
        // Arrastar no editor (posição) e a ficha (nome, formato) valem para o criado também.
        val moved = VirtualPadModel(spec, w, h, offsets = mapOf("cb1" to (-100f to 0f)), customs = listOf(c), looks = mapOf("cb1" to ButtonLook(shape = ButtonShape.SQUARE, text = "PODER"))).all.first { it.id == "cb1" }
        assertEquals(e.x - 100f, moved.x, 0.5f)
        assertEquals("PODER", moved.text)
        assertEquals(PadShape.PILL, moved.shape)
    }

    @Test
    fun analogico_extra_move_o_analogico_ou_o_direcional() {
        val psp = VirtualPadSpecs.forSystem(SystemRegistry.PSP)
        val left = CustomButton("cb1", CustomKind.STICK, 0.5f, 0.5f, target = StickTarget.LEFT)
        val m = VirtualPadModel(psp, w, h, customs = listOf(left))
        val e = m.all.first { it.id == "cb1" }
        val s = m.state(listOf(Touch(e.x + 60f, e.y, e.x, e.y, id = 1)))
        assertTrue(s.lx > 0.5f)
        assertEquals(s.lx, s.customSticks.getValue("cb1").first, 0.001f)
        val snes = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val dpad = VirtualPadModel(snes, w, h, customs = listOf(left.copy(target = StickTarget.DPAD)))
        val d = dpad.all.first { it.id == "cb1" }
        val ds = dpad.state(listOf(Touch(d.x, d.y + 60f, d.x, d.y, id = 1)))
        assertEquals(0 to 1, ds.dx to ds.dy)
    }

    @Test
    fun do_toque_ao_jogo_turbo_e_sequencia() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val turbo = CustomButton("cb1", CustomKind.TURBO, 0.5f, 0.3f, setOf(RetroPadButton.Y), turboHz = 10)
        val macro = CustomButton("cb2", CustomKind.MACRO, 0.5f, 0.6f, steps = listOf(MacroStep(setOf(RetroPadButton.DOWN)), MacroStep(setOf(RetroPadButton.RIGHT, RetroPadButton.Y))))
        val m = VirtualPadModel(spec, w, h, customs = listOf(turbo, macro))
        val t = m.all.first { it.id == "cb1" }
        val runner = CustomButtonRunner()
        val down = m.state(listOf(Touch(t.x, t.y, id = 1))).custom
        assertEquals(setOf(RetroPadButton.Y), runner.update(m.customsOf(), down, 0))
        assertTrue(runner.update(m.customsOf(), down, 60).isEmpty()) // metade solta
        assertEquals(setOf(RetroPadButton.Y), runner.update(m.customsOf(), down, 100))
        assertTrue(runner.update(m.customsOf(), emptySet(), 110).isEmpty())
        // Sequência: um toque rápido toca tudo, mesmo depois de soltar.
        val c = m.all.first { it.id == "cb2" }
        runner.update(m.customsOf(), m.state(listOf(Touch(c.x, c.y, id = 2))).custom, 1000)
        assertEquals(setOf(RetroPadButton.RIGHT, RetroPadButton.Y), runner.update(m.customsOf(), emptySet(), 1000 + 70 + 50 + 10))
        assertTrue(runner.animating(m.customsOf(), 1130))
        runner.update(m.customsOf(), emptySet(), 2000)
        assertTrue(!runner.animating(m.customsOf(), 2000))
    }

    @Test
    fun nomes_automaticos() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        assertEquals("↘+Y", CustomButtonNames.of(spec, setOf(RetroPadButton.DOWN, RetroPadButton.RIGHT, RetroPadButton.Y)))
        assertEquals("TY", CustomButtonNames.auto(spec, CustomButton("cb1", CustomKind.TURBO, buttons = setOf(RetroPadButton.Y))))
        assertEquals("B+A", CustomButtonNames.auto(spec, CustomButton("cb1", CustomKind.NORMAL, buttons = setOf(RetroPadButton.A, RetroPadButton.B))))
        val hadouken = CustomButton("cb1", CustomKind.MACRO, steps = listOf(MacroStep(setOf(RetroPadButton.DOWN)), MacroStep(setOf(RetroPadButton.DOWN, RetroPadButton.RIGHT)), MacroStep(setOf(RetroPadButton.RIGHT, RetroPadButton.Y))))
        assertEquals("↓↘→+Y", CustomButtonNames.auto(spec, hadouken))
    }

    private fun VirtualPadModel.customsOf() = all.mapNotNull { it.custom }
}
