package com.retroplay.feature.game.touch

import com.retroplay.domain.input.AimSensitivity
import com.retroplay.domain.input.AimTarget
import com.retroplay.domain.input.ShooterControls
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Modelo Tiro (analógico onde toca e tiro que mira) e o analógico próprio do PSP. */
class ShooterPadTest {
    private val w = 1200f
    private val h = 540f

    private fun shooter(system: com.retroplay.domain.system.GameSystem, aim: AimTarget = AimTarget.resolve("auto", system.id), invert: Boolean = false) =
        VirtualPadModel(VirtualPadSpecs.forSystem(system), w, h, shooter = ShooterSetup(ShooterControls.defaultFire(system.id), aim, AimSensitivity.MEDIUM, invert))

    @Test
    fun todos_os_consoles_cabem_no_modelo_tiro_sem_sobrepor() {
        SystemRegistry.all.forEach { sys ->
            val m = shooter(sys)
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
            // Todos os botões do console continuam na tela (o de tiro é o botão grande).
            val expected = sys.controllerLayout.buttons.map { it.retroPad }.toSet() - VirtualPadSpecs.DIRECTIONS - setOf(com.retroplay.domain.system.RetroPadButton.L3, com.retroplay.domain.system.RetroPadButton.R3) // L3/R3 só no DualShock
            val onScreen = m.elements.mapNotNull { it.button }.toSet()
            assertTrue("${sys.shortName} sem ${expected - onScreen}", onScreen.containsAll(expected))
            assertTrue(m.fireButton != null && m.elements.none { it.id == "lstick" || it.id == "rstick" })
        }
    }

    @Test
    fun analogico_nasce_onde_o_polegar_toca() {
        val m = shooter(SystemRegistry.NINTENDO_64)
        val x = w * 0.25f
        val y = h * 0.5f
        val s = m.state(listOf(Touch(x + 80f, y, x, y, id = 1)))
        assertEquals(x, s.ox)
        assertEquals(1f, s.lx, 0.01f)
        assertEquals(1 to 0, s.dx to s.dy)
        // Pouco movimento: zona morta.
        assertEquals(0f, m.state(listOf(Touch(x + 3f, y, x, y, id = 1))).lx, 0f)
    }

    @Test
    fun tiro_aperta_e_arrastar_mira_no_analogico_direito() {
        val m = shooter(SystemRegistry.NINTENDO_64)
        val f = m.fireButton!!
        val tap = m.state(listOf(Touch(f.x, f.y, id = 2)))
        assertEquals(setOf(RetroPadButton.L2), tap.buttons) // Z
        assertEquals(0f, tap.rx, 0f)
        val aim = m.state(listOf(Touch(f.x - 200f, f.y - 30f, f.x, f.y, id = 2)))
        assertTrue(aim.rx < -0.9f && aim.ry < 0f && aim.aiming)
        assertEquals(setOf(RetroPadButton.L2), aim.buttons) // continua atirando, mesmo longe do botão
        // Inverter o vertical.
        val inv = shooter(SystemRegistry.NINTENDO_64, invert = true)
        assertTrue(inv.state(listOf(Touch(f.x, f.y - 60f, f.x, f.y, id = 2))).ry > 0f)
    }

    @Test
    fun psp_mira_com_os_botoes_e_mover_e_atirar_juntos() {
        val m = shooter(SystemRegistry.PSP)
        val f = m.fireButton!!
        val x = w * 0.2f
        val y = h * 0.6f
        val s = m.state(listOf(Touch(x, y - 60f, x, y, id = 1), Touch(f.x + 0f, f.y - 60f, f.x, f.y, id = 2)))
        // R atira; a mira vai em rx/ry e a tela pulsa △ (cima) por quadro (mira fina).
        assertEquals(setOf(RetroPadButton.R), s.buttons)
        assertTrue(s.ly < -0.9f && s.ry < -0.5f)
        assertEquals(setOf(RetroPadButton.X), com.retroplay.domain.input.FaceAimPulse().next(s.rx, s.ry))
        val left = m.state(listOf(Touch(f.x - 60f, f.y, f.x, f.y, id = 2)))
        assertEquals(setOf(RetroPadButton.Y), com.retroplay.domain.input.FaceAimPulse().next(left.rx, left.ry)) // □
    }

    @Test
    fun sem_mira_so_atira() {
        val m = shooter(SystemRegistry.SNES)
        val f = m.fireButton!!
        val s = m.state(listOf(Touch(f.x - 80f, f.y, f.x, f.y, id = 2)))
        assertEquals(setOf(RetroPadButton.Y), s.buttons)
        assertEquals(false, s.aiming)
    }

    @Test
    fun psp_classico_tem_analogico_proprio_e_direcional_so_direcional() {
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.PSP), w, h)
        val l = m.leftStick!!
        assertNull(m.rightStick)
        val s = m.state(listOf(Touch(l.x + l.width * 0.4f, l.y, l.x, l.y, id = 1)))
        assertTrue(s.lx > 0.4f)
        assertEquals(0 to 0, s.dx to s.dy)
        val d = m.dpad
        val dir = m.state(listOf(Touch(d.x + d.width * 0.35f, d.y, id = 2)))
        assertEquals(1 to 0, dir.dx to dir.dy)
        assertEquals(0f, dir.lx, 0f)
        // Analógico abaixo do direcional, como no aparelho.
        assertTrue(l.y > d.y)
    }

    @Test fun giroContinuoSemDedo() {
        val setup = ShooterSetup(RetroPadButton.L2, AimTarget.RIGHT_STICK, gyro = com.retroplay.domain.input.GyroAimMode.CONTINUOUS)
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64), w, h, shooter = setup)
        val f = m.elements.first { it.id == "fire" }
        assertEquals(1f,m.state(emptyList(),1f to 0f).rx,0f)
        val s = m.state(listOf(Touch(f.x + 300f, f.y, f.x, f.y, id = 1)), -1f to 0f)
        assertEquals(-1f,s.rx,0f)
        assertTrue(RetroPadButton.L2 in s.buttons)
        assertEquals(0f,m.state(emptyList(),0f to 0f).rx,0f)
    }

    @Test
    fun giroscopio_mira_so_enquanto_atira() {
        val setup = ShooterSetup(RetroPadButton.L2, AimTarget.RIGHT_STICK, gyro = com.retroplay.domain.input.GyroAimMode.FIRE)
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64), w, h, shooter = setup)
        val f = m.elements.first { it.id == "fire" }
        // Sem atirar, girar o aparelho não mexe a mira.
        assertEquals(0f, m.state(emptyList(), 0.5f to 0.2f).rx, 0f)
        // Atirando: o giro soma ao arrasto (e não passa de 100%).
        val s = m.state(listOf(Touch(f.x, f.y, id = 1)), 0.5f to -0.2f)
        assertEquals(0.5f, s.rx, 1e-5f)
        assertEquals(-0.2f, s.ry, 1e-5f)
        val far = m.state(listOf(Touch(f.x + 300f, f.y, f.x, f.y, id = 1)), 0.5f to 0f)
        assertEquals(1f, far.rx, 0f)
        // Sempre: mira mesmo sem atirar. PSP: o giro vira os botões de ação.
        val psp = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.PSP), w, h, shooter = ShooterSetup(RetroPadButton.R, AimTarget.FACE, gyro = com.retroplay.domain.input.GyroAimMode.ALWAYS))
        val g = psp.state(emptyList(), 0.8f to 0f)
        assertEquals(0.8f, g.rx, 1e-5f)
        assertEquals(setOf(RetroPadButton.A), com.retroplay.domain.input.FaceAimPulse().next(g.rx, g.ry))
    }

    private fun gta(fire: com.retroplay.domain.input.AimFireMode, area: com.retroplay.domain.input.AimArea = com.retroplay.domain.input.AimArea.OFF, width: Float = w, height: Float = h) =
        VirtualPadModel(
            VirtualPadSpecs.forSystem(SystemRegistry.PSP), width, height,
            shooter = ShooterSetup(
                RetroPadButton.B, AimTarget.resolve("auto", SystemRegistry.PSP.id), AimSensitivity.MEDIUM,
                area = area, aimFire = fire, aimHold = RetroPadButton.R, aimShot = RetroPadButton.B,
            ),
        )

    @Test
    fun mirar_e_atirar_cabe_na_tela_sem_encostar_em_nada() {
        // Tela grande de teste e um celular pequeno deitado (740 x 360 dp).
        listOf(w to h, 740f to 360f).forEach { (ww, hh) ->
            SystemRegistry.all.forEach { sys ->
                val m = VirtualPadModel(
                    VirtualPadSpecs.forSystem(sys), ww, hh,
                    shooter = ShooterSetup(ShooterControls.defaultFire(sys.id), aimFire = com.retroplay.domain.input.AimFireMode.AUTO),
                )
                val b = m.aimFireButton!!
                assertTrue("${sys.shortName} fora da tela", b.x - b.width / 2 >= 0 && b.x + b.width / 2 <= ww && b.y - b.height / 2 >= 0 && b.y + b.height / 2 <= hh)
                m.elements.filter { it !== b && it.id != "menu" && it.id != "move" }.forEach { e ->
                    val apart = if (e.shape == PadShape.CIRCLE) kotlin.math.hypot(e.x - b.x, e.y - b.y) >= (e.width + b.width) / 2
                    else kotlin.math.abs(e.x - b.x) >= (e.width + b.width) / 2 || kotlin.math.abs(e.y - b.y) >= (e.height + b.height) / 2
                    assertTrue("${sys.shortName} ${ww}x$hh: MIRA encosta em ${e.id}", apart)
                }
            }
        }
    }

    @Test
    fun mirar_e_atirar_automatico_segura_r_e_atira_com_turbo() {
        val m = gta(com.retroplay.domain.input.AimFireMode.AUTO)
        val b = m.aimFireButton!!
        val s = m.state(listOf(Touch(b.x, b.y, id = 1)))
        assertEquals(setOf(RetroPadButton.R, RetroPadButton.B), s.buttons)
        assertTrue(s.autoFire)
        // Soltou: solta tudo.
        val off = m.state(emptyList())
        assertTrue(off.buttons.isEmpty() && !off.autoFire)
    }

    @Test
    fun mirar_e_atirar_por_toque_atira_com_o_segundo_dedo() {
        val m = gta(com.retroplay.domain.input.AimFireMode.TAP)
        val b = m.aimFireButton!!
        assertEquals(setOf(RetroPadButton.R), m.state(listOf(Touch(b.x, b.y, id = 1))).buttons)
        val two = m.state(listOf(Touch(b.x, b.y, id = 1), Touch(b.x + 5f, b.y, id = 2)))
        assertEquals(setOf(RetroPadButton.R, RetroPadButton.B), two.buttons)
        assertTrue(!two.autoFire)
        // Desligado: o botão nem aparece.
        assertNull(gta(com.retroplay.domain.input.AimFireMode.OFF).aimFireButton)
    }

    @Test
    fun area_da_direita_mira_como_touchpad_e_para_quando_o_dedo_para() {
        val m = VirtualPadModel(
            VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64), w, h,
            shooter = ShooterSetup(ShooterControls.defaultFire(SystemRegistry.NINTENDO_64.id), AimTarget.RIGHT_STICK, area = com.retroplay.domain.input.AimArea.TOUCHPAD),
        )
        val x = w * 0.62f
        val y = h * 0.45f
        assertTrue("o ponto de teste precisa estar livre", m.elements.none { it.hit(x, y, VirtualPadModel.HIT_MARGIN) })
        m.state(listOf(Touch(x, y, id = 7)), timeMs = 1000L)
        // Arrastando para a direita a ~650 dp/s por alguns quadros: mira para a direita.
        var t = 1000L
        var px = x
        var moving = PadState()
        repeat(6) { t += 16; px += 10.4f; moving = m.state(listOf(Touch(px, y, x, y, id = 7)), timeMs = t) }
        assertTrue("mira deveria ir para a direita: ${moving.rx}", moving.rx > 0.6f)
        assertTrue(moving.aiming)
        assertEquals(0f, moving.ry, 0.05f)
        // Dedo parado: a câmera para em poucos quadros.
        var still = moving
        repeat(8) { t += 16; still = m.state(listOf(Touch(px, y, x, y, id = 7)), timeMs = t) }
        assertEquals(0f, still.rx, 0.001f)
        // Não rouba os botões: tocar num botão continua sendo o botão.
        val f = m.fireButton!!
        assertTrue(f.button!! in m.state(listOf(Touch(f.x, f.y, id = 8)), timeMs = t).buttons)
    }

    @Test
    fun area_da_direita_como_analogico_e_desligada() {
        val sys = SystemRegistry.NINTENDO_64
        fun model(area: com.retroplay.domain.input.AimArea) = VirtualPadModel(
            VirtualPadSpecs.forSystem(sys), w, h,
            shooter = ShooterSetup(ShooterControls.defaultFire(sys.id), AimTarget.RIGHT_STICK, area = area),
        )
        val x = w * 0.62f
        val y = h * 0.45f
        val stick = model(com.retroplay.domain.input.AimArea.STICK).state(listOf(Touch(x, y - 90f, x, y, id = 3)))
        assertEquals(-1f, stick.ry, 0.01f)
        val off = model(com.retroplay.domain.input.AimArea.OFF).state(listOf(Touch(x, y - 90f, x, y, id = 3)))
        assertEquals(0f, off.ry, 0f)
        assertTrue(!off.aiming)
    }

    @Test
    fun giroscopio_com_o_dedo_na_tela_so_mira_com_o_dedo_mirando() {
        val setup = ShooterSetup(
            RetroPadButton.L2, AimTarget.RIGHT_STICK, gyro = com.retroplay.domain.input.GyroAimMode.TOUCH,
            area = com.retroplay.domain.input.AimArea.STICK,
        )
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64), w, h, shooter = setup)
        // Sem dedo mirando: girar não mexe; andando com o polegar esquerdo também não.
        assertEquals(0f, m.state(emptyList(), 0.5f to 0f).rx, 0f)
        assertEquals(0f, m.state(listOf(Touch(w * 0.2f + 60f, h * 0.6f, w * 0.2f, h * 0.6f, id = 1)), 0.5f to 0f).rx, 0f)
        // Dedo parado na área da direita: o giro mira.
        val x = w * 0.62f
        val y = h * 0.45f
        assertEquals(0.5f, m.state(listOf(Touch(x, y, id = 2)), 0.5f to 0f).rx, 1e-5f)
    }

    @Test
    fun botao_a_pe_no_carro_cabe_abaixo_do_menu_e_nao_some() {
        listOf(w to h, 740f to 360f).forEach { (ww, hh) ->
            SystemRegistry.all.forEach { sys ->
                val models = listOf(
                    VirtualPadModel(VirtualPadSpecs.forSystem(sys), ww, hh, shooter = ShooterSetup(ShooterControls.defaultFire(sys.id), aimFire = com.retroplay.domain.input.AimFireMode.AUTO), vehicle = "CARRO", hidden = setOf("vehicle")),
                    VirtualPadModel(VirtualPadSpecs.forSystem(sys), ww, hh, racing = RacingSetup(RetroPadButton.B, RetroPadButton.Y), vehicle = "A PÉ"),
                )
                models.forEach { m ->
                    val v = m.elements.first { it.id == "vehicle" } // escondido não some
                    assertTrue("${sys.shortName} fora da tela", v.x - v.width / 2 >= 0 && v.x + v.width / 2 <= ww && v.y - v.height / 2 >= 0)
                    m.elements.filter { it !== v && it.id != "move" && it.id != "wheel" }.forEach { e ->
                        val apart = if (e.shape == PadShape.CIRCLE && e.id == "menu") kotlin.math.abs(e.y - v.y) >= (e.height + v.height) / 2 else kotlin.math.abs(e.x - v.x) >= (e.width + v.width) / 2 || kotlin.math.abs(e.y - v.y) >= (e.height + v.height) / 2
                        assertTrue("${sys.shortName} ${ww}x$hh: botão do carro encosta em ${e.id}", apart)
                    }
                    val s = m.state(listOf(Touch(v.x, v.y, id = 4)))
                    assertTrue(s.vehicle && s.buttons.isEmpty())
                }
            }
        }
        // Sem rótulo, sem botão; no clássico também não aparece.
        assertTrue(gta(com.retroplay.domain.input.AimFireMode.OFF).elements.none { it.id == "vehicle" })
        assertTrue(VirtualPadModel(VirtualPadSpecs.forSystem(SystemRegistry.PSP), w, h, vehicle = "CARRO").elements.none { it.id == "vehicle" })
    }

    @Test
    fun ajustes_finos_mudam_cada_eixo_da_mira() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.NINTENDO_64)
        fun aim(t: com.retroplay.domain.input.AimTuning): PadState {
            val m = VirtualPadModel(spec, w, h, shooter = ShooterSetup(RetroPadButton.L2, AimTarget.RIGHT_STICK, AimSensitivity.MEDIUM, tuning = t))
            val f = m.fireButton!!
            return m.state(listOf(Touch(f.x + 25f, f.y + 25f, f.x, f.y, id = 1)))
        }
        val base = aim(com.retroplay.domain.input.AimTuning())
        assertEquals(base.rx, base.ry, 1e-5f)
        // Cima/baixo pela metade: o vertical sai menor que o lado.
        val half = aim(com.retroplay.domain.input.AimTuning(scaleY = 0.5f))
        assertTrue(half.ry < half.rx * 0.6f)
        // Inverter os lados e aceleração (o mesmo arrasto curto fica mais lento).
        assertTrue(aim(com.retroplay.domain.input.AimTuning(invertX = true)).rx < 0f)
        assertTrue(aim(com.retroplay.domain.input.AimTuning(accel = com.retroplay.domain.input.AimAccel.HIGH)).rx < base.rx)
        // Zona morta do jogo: o arrasto curto já passa de 30%.
        val dz = aim(com.retroplay.domain.input.AimTuning(antiDeadzone = 0.3f))
        assertTrue(kotlin.math.hypot(dz.rx, dz.ry) > 0.3f)
    }
}
