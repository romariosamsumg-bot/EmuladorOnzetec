package com.retroplay.feature.game.touch

import com.retroplay.domain.input.RacingControls
import com.retroplay.domain.input.SteerSensitivity
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Modelo Corrida (volante e pedal) e a regra do "dono do dedo". */
class RacingPadTest {
    private val w = 1200f
    private val h = 540f

    private fun racing(system: com.retroplay.domain.system.GameSystem, autoGas: Boolean = false): VirtualPadModel {
        val (gas, brake) = RacingControls.defaults(system.id)
        return VirtualPadModel(VirtualPadSpecs.forSystem(system), w, h, racing = RacingSetup(gas, brake, autoGas, SteerSensitivity.MEDIUM))
    }

    @Test
    fun todos_os_consoles_cabem_no_modelo_corrida_sem_sobrepor() {
        SystemRegistry.all.forEach { sys ->
            val m = racing(sys)
            m.elements.forEach { e ->
                assertTrue("${sys.shortName} ${e.id} fora da tela", e.x - e.width / 2 >= 0 && e.x + e.width / 2 <= w && e.y - e.height / 2 >= 0 && e.y + e.height / 2 <= h)
            }
            val solid = m.elements.filter { it.id != "menu" }
            for (i in solid.indices) for (j in i + 1 until solid.size) {
                val a = solid[i]; val b = solid[j]
                val apart = kotlin.math.abs(a.x - b.x) >= (a.width + b.width) / 2 || kotlin.math.abs(a.y - b.y) >= (a.height + b.height) / 2
                assertTrue("${sys.shortName}: ${a.id} encosta em ${b.id}", apart)
            }
            // Sem direcional nem analógicos: o volante faz o papel deles.
            assertNull(m.leftStick)
            assertTrue(m.pedal != null && m.elements.none { it.id == "dpad" })
            // Todo botão de ação que não é acelerar/frear continua na tela.
            val (gas, brake) = RacingControls.defaults(sys.id)
            val expected = VirtualPadSpecs.forSystem(sys).face.flatten().map { it.retroPad }.toSet() - setOfNotNull(gas, brake)
            val onScreen = m.elements.filter { it.id != "pedal" }.mapNotNull { it.button }.toSet()
            assertTrue("${sys.shortName} sem ${expected - onScreen}", onScreen.containsAll(expected))
        }
    }

    @Test
    fun volante_vira_com_o_arrasto_horizontal_e_volta_ao_soltar() {
        val m = racing(SystemRegistry.SNES)
        val x = w * 0.2f
        val y = h * 0.7f
        val right = m.state(listOf(Touch(x + 60f, y + 5f, x, y, id = 1)))
        assertTrue(right.steer > 0.3f && right.steer < 1f)
        assertEquals(x, right.wox)
        val full = m.state(listOf(Touch(x - 300f, y, x, y, id = 1)))
        assertEquals(-1f, full.steer, 0f)
        // Pouco arrasto: zona morta. Soltar: tudo zera.
        assertEquals(0f, m.state(listOf(Touch(x + 3f, y, x, y, id = 1))).steer, 0f)
        assertEquals(PadState(), m.state(emptyList()))
    }

    @Test
    fun volante_para_cima_e_para_baixo_navega_nos_menus() {
        val m = racing(SystemRegistry.SNES)
        val x = w * 0.2f
        val y = h * 0.6f
        assertEquals(1, m.state(listOf(Touch(x, y + 80f, x, y, id = 1))).dy)
        assertEquals(-1, m.state(listOf(Touch(x + 5f, y - 80f, x, y, id = 1))).dy)
        assertEquals(0, m.state(listOf(Touch(x + 70f, y + 20f, x, y, id = 1))).dy)
    }

    @Test
    fun pedal_acelera_e_deslizando_para_baixo_freia() {
        val m = racing(SystemRegistry.PLAYSTATION)
        val p = m.pedal!!
        val top = p.y - p.height * 0.3f
        val gas = m.state(listOf(Touch(p.x, top, id = 2)))
        assertEquals(setOf(RetroPadButton.B), gas.buttons) // ✕
        assertEquals(1, gas.pedal)
        val brake = m.state(listOf(Touch(p.x, top + 50f, p.x, top, id = 2)))
        assertEquals(setOf(RetroPadButton.Y), brake.buttons) // □
        assertEquals(2, brake.pedal)
        // Encostar direto na parte de baixo também freia.
        assertEquals(2, m.state(listOf(Touch(p.x, p.y + p.height / 2 - 10f, id = 3))).pedal)
    }

    @Test
    fun acelerar_sozinho_e_o_pedal_so_freia() {
        val m = racing(SystemRegistry.SNES, autoGas = true)
        assertEquals(setOf(RetroPadButton.B), m.state(emptyList()).buttons)
        val p = m.pedal!!
        assertEquals(setOf(RetroPadButton.Y), m.state(listOf(Touch(p.x, p.y - p.height * 0.3f, id = 1))).buttons)
    }

    @Test
    fun acelerar_virar_e_apertar_item_ao_mesmo_tempo() {
        val m = racing(SystemRegistry.SNES)
        val p = m.pedal!!
        val item = m.elements.first { it.button == RetroPadButton.A }
        val x = w * 0.2f
        val y = h * 0.7f
        val s = m.state(listOf(Touch(x + 90f, y, x, y, id = 1), Touch(p.x, p.y - p.height * 0.3f, id = 2), Touch(item.x, item.y, id = 3)))
        assertEquals(setOf(RetroPadButton.B, RetroPadButton.A), s.buttons)
        assertTrue(s.steer > 0.5f)
    }

    @Test
    fun dedo_que_acelera_e_escorrega_nao_vira_outro_comando() {
        val m = racing(SystemRegistry.SNES)
        val p = m.pedal!!
        val item = m.elements.first { it.button == RetroPadButton.A }
        // Encostou no pedal e escorregou até em cima do botão A: continua sendo o pedal.
        val s = m.state(listOf(Touch(item.x, p.y - p.height * 0.3f, p.x, p.y - p.height * 0.3f, id = 1)))
        assertEquals(setOf(RetroPadButton.B), s.buttons)
        // Volante que escapa para o meio da tela continua virando, sem apertar nada.
        val x = w * 0.2f
        val y = h * 0.7f
        val far = m.state(listOf(Touch(w * 0.6f, y, x, y, id = 2)))
        assertEquals(1f, far.steer, 0f)
        assertTrue(far.buttons.isEmpty())
    }

    @Test
    fun deslizar_entre_botoes_de_acao_troca_o_botao_com_folga() {
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION), w, h)
        val square = m.elements.first { it.label == "□" }
        val cross = m.elements.first { it.label == "✕" }
        assertEquals(setOf(RetroPadButton.Y), m.state(listOf(Touch(square.x, square.y, id = 7))).buttons)
        // No meio do caminho, ainda perto do □: não pisca para o ✕.
        val mid = Touch((square.x + cross.x) / 2, (square.y + cross.y) / 2, square.x, square.y, id = 7)
        assertEquals(setOf(RetroPadButton.Y), m.state(listOf(mid)).buttons)
        // Chegou no ✕: troca sem levantar o dedo.
        assertEquals(setOf(RetroPadButton.B), m.state(listOf(Touch(cross.x, cross.y, square.x, square.y, id = 7))).buttons)
    }

    @Test
    fun dedo_do_direcional_nao_aperta_botao_e_nao_some_ao_escapar() {
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.SNES), w, h)
        val d = m.dpad
        // Encostou no direcional e escorregou para a direita, bem para fora dele.
        val s = m.state(listOf(Touch(d.x + d.width * 1.4f, d.y, d.x + 40f, d.y, id = 1)))
        assertEquals(1 to 0, s.dx to s.dy)
        // Encostou no vazio e passou por cima de um botão: não aperta.
        val a = m.elements.first { it.button == RetroPadButton.A }
        assertTrue(m.state(listOf(Touch(a.x, a.y, w / 2, h / 2, id = 2))).buttons.isEmpty())
    }

    @Test
    fun laboratorio_mostra_o_dono_de_cada_dedo() {
        val (gas, brake) = RacingControls.defaults(SystemRegistry.Ids.SNES)
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.SNES), w, h, racing = RacingSetup(gas, brake), lab = true)
        val p = m.pedal!!
        val s = m.state(listOf(Touch(w * 0.2f, h * 0.7f, id = 1), Touch(p.x, p.y - p.height * 0.3f, id = 2)))
        assertEquals(listOf("volante", "pedal: acelera"), s.fingers.map { it.owner })
        assertTrue(hypot(s.fingers[0].x - w * 0.2f, s.fingers[0].y - h * 0.7f) < 0.01f)
    }
}
