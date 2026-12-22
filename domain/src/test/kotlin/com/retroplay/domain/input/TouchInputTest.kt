package com.retroplay.domain.input

import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchInputTest {
    @Test
    fun curva_tem_zona_morta_centro_suave_e_ponta_cheia() {
        assertEquals(0f, TouchCurve.apply(0.05f, 0.08f, 1.4f), 0f)
        assertEquals(1f, TouchCurve.apply(1f, 0.08f, 1.4f), 1e-5f)
        assertEquals(-1f, TouchCurve.apply(-3f, 0.08f, 1.4f), 1e-5f)
        // Meio do curso sai abaixo da metade (centro suave) e mantém o sinal.
        val half = TouchCurve.apply(-0.5f, 0.08f, 1.4f)
        assertTrue(half < 0f && half > -0.5f)
    }

    @Test
    fun sensibilidade_alta_vira_mais_com_o_mesmo_arrasto() {
        val drag = 40f
        val low = SteerSensitivity.LOW.steer(drag)
        val high = SteerSensitivity.HIGH.steer(drag)
        assertTrue(high > low)
        assertEquals(1f, SteerSensitivity.MEDIUM.steer(500f), 0f)
        assertEquals(0f, SteerSensitivity.MEDIUM.steer(3f), 0f)
        assertEquals(SteerSensitivity.MEDIUM, SteerSensitivity.of("??"))
    }

    @Test
    fun pulso_aperta_na_proporcao_do_valor() {
        val frames = 100
        assertNear(30, PulseModulator.pressedFrames(List(frames) { 0.3f }), 1)
        assertNear(50, PulseModulator.pressedFrames(List(frames) { -0.5f }), 1)
        assertEquals(0, PulseModulator.pressedFrames(List(frames) { 0f }))
        // Acima de 85%: apertado direto.
        assertEquals(frames, PulseModulator.pressedFrames(List(frames) { 0.9f }))
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("esperado ~$expected, saiu $actual", kotlin.math.abs(expected - actual) <= tolerance)

    @Test
    fun pulso_aperta_logo_no_primeiro_quadro_e_ao_trocar_de_lado() {
        val m = PulseModulator()
        assertEquals(1, m.next(0.2f))
        assertEquals(0, m.next(0.2f))
        assertEquals(-1, m.next(-0.2f))
        assertEquals(0, m.next(0f))
        assertEquals(1, m.next(0.1f))
    }

    @Test
    fun inclinacao_continua_com_zona_morta_e_maximo() {
        val f = TiltFilter(deadzone = 1f, max = 5f, smoothing = 1f)
        assertEquals(0f, f.update(0.8f), 0f)
        assertEquals(0.5f, f.update(3f), 1e-5f)
        assertEquals(-1f, f.update(-9f), 0f)
    }

    @Test
    fun inclinacao_suaviza_o_tremido() {
        val f = TiltFilter(deadzone = 0f, max = 10f, smoothing = 0.2f)
        f.update(0f)
        val after = f.update(10f) // pulo de uma vez: só uma parte passa
        assertTrue(after in 0.1f..0.3f)
    }

    @Test
    fun genero_sugere_corrida() {
        assertEquals(TouchPreset.RACING, TouchPreset.suggest("Racing"))
        assertEquals(TouchPreset.RACING, TouchPreset.suggest("Sports - racing"))
        assertNull(TouchPreset.suggest("Horse racing"))
        assertNull(TouchPreset.suggest("Platform"))
        assertNull(TouchPreset.suggest(null))
    }

    @Test
    fun botoes_da_corrida_por_console() {
        assertEquals(RetroPadButton.B to RetroPadButton.Y, RacingControls.defaults(SystemRegistry.Ids.SNES))
        assertEquals(RetroPadButton.A to RetroPadButton.B, RacingControls.defaults(SystemRegistry.Ids.NES))
        assertEquals(RetroPadButton.R2, RacingControls.gas(SystemRegistry.Ids.PLAYSTATION, "r2"))
        assertNull(RacingControls.brake(SystemRegistry.Ids.SNES, "none"))
        assertNull(RacingControls.brake(SystemRegistry.Ids.ATARI_2600, "auto"))
        assertEquals(RetroPadButton.Y, RacingControls.brake(SystemRegistry.Ids.PLAYSTATION, "auto"))
    }

    @Test
    fun botoes_combinados_vao_e_voltam_do_texto() {
        val lr = listOf(RetroPadButton.L, RetroPadButton.R)
        val sq = listOf(RetroPadButton.Y, RetroPadButton.X)
        assertEquals("L+R;Y+X", ComboCodec.encode(listOf(lr, sq)))
        assertEquals(listOf(lr, sq), ComboCodec.decode("L+R;Y+X"))
        // Lixo, botão sozinho, direção e repetidos ficam de fora; no máximo 4.
        assertEquals(listOf(lr), ComboCodec.decode("L+R;;A;UP+B;L+R;??+X"))
        assertEquals(ComboCodec.MAX, ComboCodec.decode("L+R;A+B;X+Y;L2+R2;L+A").size)
        assertEquals(emptyList<List<RetroPadButton>>(), ComboCodec.decode(""))
    }

    @Test
    fun genero_sugere_tiro_mas_nao_pistola_de_luz() {
        assertEquals(TouchPreset.SHOOTER, TouchPreset.suggest("Shooter"))
        assertEquals(TouchPreset.SHOOTER, TouchPreset.suggest("First person shooter"))
        assertEquals(TouchPreset.SHOOTER, TouchPreset.suggest("Shoot'em Up"))
        assertNull(TouchPreset.suggest("Lightgun Shooter"))
    }

    @Test
    fun tiro_e_mira_por_console() {
        assertEquals(RetroPadButton.L2, ShooterControls.fire(SystemRegistry.Ids.NINTENDO_64, "auto"))
        assertEquals(RetroPadButton.R, ShooterControls.fire(SystemRegistry.Ids.PSP, "auto"))
        assertEquals(RetroPadButton.A, ShooterControls.fire(SystemRegistry.Ids.PSP, "a"))
        assertEquals(AimTarget.RIGHT_STICK, AimTarget.resolve("auto", SystemRegistry.Ids.NINTENDO_64))
        assertEquals(AimTarget.FACE, AimTarget.resolve("auto", SystemRegistry.Ids.PSP))
        assertEquals(AimTarget.OFF, AimTarget.resolve("auto", SystemRegistry.Ids.SNES))
        assertEquals(AimTarget.DPAD, AimTarget.resolve("dpad", SystemRegistry.Ids.SNES))
    }

    @Test
    fun segurar_com_um_toque_prende_e_solta() {
        val h = HoldToggles(setOf(RetroPadButton.R))
        val r = setOf(RetroPadButton.R)
        assertEquals(r, h.apply(r)) // tocou: preso
        assertEquals(r, h.apply(emptySet())) // soltou o dedo: continua
        assertEquals(setOf(RetroPadButton.R, RetroPadButton.B), h.apply(setOf(RetroPadButton.B))) // outros botões normais
        assertEquals(emptySet<RetroPadButton>(), h.apply(r) - setOf(RetroPadButton.B)) // tocou de novo: solta
        assertEquals(emptySet<RetroPadButton>(), h.apply(emptySet()))
        assertEquals("R,L2", HoldToggles.encode(setOf(RetroPadButton.L2, RetroPadButton.R)))
        assertEquals(setOf(RetroPadButton.L2, RetroPadButton.R), HoldToggles.decode("R,L2,UP,??"))
    }

    @Test
    fun giroscopio_vira_mira_conforme_a_tela() {
        // Paisagem (rotação 1): virar para a esquerda (giro +x do sensor) mira à esquerda.
        val (h, v) = GyroAim.screenRates(1f, 0f, 1)
        assertTrue(h < 0f && v == 0f)
        // Inclinar o topo para você (giro -y do sensor na rotação 1) mira para cima.
        assertTrue(GyroAim.screenRates(0f, -1f, 1).second < 0f)
        // Paisagem invertida (rotação 3): o mesmo gesto dá o mesmo resultado na tela.
        assertEquals(-1f, GyroAim.screenRates(-1f, 0f, 3).first, 0f)
    }

    @Test
    fun giroscopio_ignora_tremido_e_vence_a_zona_morta_do_jogo() {
        assertEquals(0f, GyroAim.toStick(0.02f, GyroSensitivity.MEDIUM), 0f)
        val slow = GyroAim.toStick(0.1f, GyroSensitivity.MEDIUM)
        assertTrue(slow >= GyroAim.ANTI_DEADZONE && slow < 0.3f)
        assertEquals(-1f, GyroAim.toStick(-9f, GyroSensitivity.MEDIUM), 0f)
        assertTrue(GyroAim.toStick(1f, GyroSensitivity.HIGH) > GyroAim.toStick(1f, GyroSensitivity.LOW))
        assertEquals(GyroAimMode.OFF, GyroAimMode.of("??"))
    }

    @Test
    fun touchpad_segue_a_velocidade_do_dedo_e_para_quando_ele_para() {
        val pad = TouchpadAim(TouchpadAim.fullSpeed(AimSensitivity.MEDIUM))
        assertEquals(0f to 0f, pad.update(100f, 100f, 0L))
        // 325 dp/s = metade do máximo da sensibilidade média.
        var out = 0f to 0f
        for (i in 1..10) out = pad.update(100f + i * 5.2f, 100f, i * 16L)
        assertEquals(0.5f, out.first, 0.05f)
        assertEquals(0f, out.second, 0f)
        // Parado: zera em poucos quadros.
        for (i in 11..18) out = pad.update(152f, 100f, i * 16L)
        assertEquals(0f to 0f, out)
        // Rápido demais: limita no máximo; mesma hora: não muda.
        for (i in 19..24) out = pad.update(152f, 100f - (i - 18) * 40f, i * 16L)
        assertEquals(-1f, out.second, 0f)
        assertEquals(out, pad.update(152f, 0f, 24 * 16L))
    }

    @Test
    fun mirar_e_atirar_escolhe_um_tiro_diferente_do_botao_da_mira() {
        assertEquals(RetroPadButton.R, AimFireControls.hold("r"))
        assertEquals(RetroPadButton.L2, AimFireControls.hold("l2"))
        assertEquals(RetroPadButton.R, AimFireControls.hold("?"))
        // PSP: tiro padrão no R; com a mira no R, o tiro vai para o ✕ (B).
        assertEquals(RetroPadButton.B, AimFireControls.shot(RetroPadButton.R, RetroPadButton.R))
        assertEquals(RetroPadButton.Y, AimFireControls.shot(RetroPadButton.Y, RetroPadButton.R))
        assertEquals(AimArea.TOUCHPAD, AimArea.of("x"))
        assertEquals(AimFireMode.OFF, AimFireMode.of("x"))
    }

    @Test
    fun perfil_do_gta_so_no_psp() {
        val psp = SystemRegistry.Ids.PSP
        assertTrue(GameProfiles.gta(psp, "Grand Theft Auto: Liberty City Stories"))
        assertTrue(GameProfiles.gta(psp, "GTA - Vice City Stories"))
        assertTrue(!GameProfiles.gta(psp, "Gtaxyz Racing"))
        assertTrue(!GameProfiles.gta(psp, null))
        assertTrue(!GameProfiles.gta(SystemRegistry.Ids.PLAYSTATION, "Grand Theft Auto"))
        assertEquals(GyroAimMode.TOUCH, GyroAimMode.of("touch"))
    }
}

/** Controle pronto por jogo: pergunta só na primeira vez de cada estilo e depois lembra. */
class StyleChoiceTest {
    @org.junit.Test
    fun primeira_vez_pergunta_depois_usa_a_escolha() {
        org.junit.Assert.assertNull(StyleChoice.resolve(TouchPreset.RACING, StyleChoice.ASK))
        org.junit.Assert.assertEquals(TouchPreset.RACING, StyleChoice.resolve(TouchPreset.RACING, "racing"))
        org.junit.Assert.assertEquals(TouchPreset.CLASSIC, StyleChoice.resolve(TouchPreset.SHOOTER, "classic"))
        org.junit.Assert.assertEquals(TouchPreset.SHOOTER, StyleChoice.resolve(TouchPreset.SHOOTER, "shooter"))
        // Valor de outro estilo não vale: pergunta.
        org.junit.Assert.assertNull(StyleChoice.resolve(TouchPreset.SHOOTER, "racing"))
    }
}

class SoccerControlsTest {
    @Test
    fun reconhece_jogos_de_futebol_pelo_genero_ou_pelo_nome() {
        assertEquals(TouchPreset.SOCCER, TouchPreset.suggest("Sports - soccer"))
        assertEquals(TouchPreset.SOCCER, TouchPreset.suggest("Sports", "Winning Eleven 2002 (Japan)"))
        assertEquals(TouchPreset.SOCCER, TouchPreset.suggest(null, "FIFA Soccer 96 (USA)"))
        assertEquals(TouchPreset.SOCCER, TouchPreset.suggest("Sports", "International Superstar Soccer Deluxe (Europe)"))
        assertEquals(null, TouchPreset.suggest("Sports", "Madden NFL 97 (USA)"))
        assertEquals(null, TouchPreset.suggest("Sports", "Premier Manager 97"))
        assertEquals(null, TouchPreset.suggest("Platform", "Super Mario World"))
        // Corrida e tiro continuam ganhando pelo gênero.
        assertEquals(TouchPreset.RACING, TouchPreset.suggest("Racing", "World Cup Rally"))
    }

    @Test
    fun botoes_seguem_o_padrao_de_cada_console() {
        val ps = SoccerControls.defaults(SystemRegistry.Ids.PLAYSTATION)
        assertEquals(RetroPadButton.B, ps.pass)
        assertEquals(RetroPadButton.Y, ps.shoot)
        assertEquals(RetroPadButton.L, ps.switch)
        assertEquals(null, SoccerControls.defaults(SystemRegistry.Ids.MEGA_DRIVE).switch)
    }
}

class FaceAimPulseTest {
    private fun frames(rx: Float, ry: Float, n: Int = 60): Map<RetroPadButton, Int> {
        val p = FaceAimPulse()
        return (1..n).flatMap { p.next(rx, ry) }.groupingBy { it }.eachCount()
    }

    @Test
    fun arrastar_pouco_gira_devagar_e_muito_gira_rapido() {
        // △ cima, ○ direita, ✕ baixo, □ esquerda.
        val slow = frames(0.25f, 0f)[RetroPadButton.A] ?: 0
        val fast = frames(0.75f, 0f)[RetroPadButton.A] ?: 0
        assertTrue("devagar $slow", slow in 14..17)
        assertTrue("rápido $fast", fast in 44..47)
        // Fim do arrasto: apertado direto.
        assertEquals(60, frames(1f, 0f)[RetroPadButton.A])
        assertEquals(setOf(RetroPadButton.Y, RetroPadButton.X), frames(-0.5f, -0.5f).keys)
        assertEquals(setOf(RetroPadButton.B), frames(0f, 0.5f).keys)
    }

    @Test
    fun responde_no_primeiro_quadro_e_solta_ao_parar() {
        val p = FaceAimPulse()
        assertEquals(setOf(RetroPadButton.A), p.next(0.1f, 0f))
        assertEquals(emptySet<RetroPadButton>(), p.next(0f, 0f))
    }
}

class AimTuningTest {
    @Test
    fun padrao_nao_muda_nada() {
        val t = AimTuning()
        assertEquals(0.3f to -0.2f, t.finish(0.3f, -0.2f))
        assertEquals(1.35f, t.exponent(1.35f), 0f)
        assertEquals(0.5f, t.accelerate(0.5f), 0f)
    }

    @Test
    fun le_os_ajustes_e_aplica_inverter_e_zona_morta() {
        val t = AimTuning.of("150", "75", "high", invertX = true, antiDeadzone = "20")
        assertEquals(1.5f, t.scaleX, 0f)
        assertEquals(0.75f, t.scaleY, 0f)
        assertEquals(AimAccel.HIGH, t.accel)
        // Movimento mínimo já sai em 20% (passa da zona morta do jogo), na mesma direção; o horizontal inverte.
        val (x, y) = t.finish(0.01f, 0f)
        assertEquals(-0.208f, x, 0.001f)
        assertEquals(0f, y, 0f)
        // No fim continua 100%.
        assertEquals(-1f, t.finish(1f, 0f).first, 1e-5f)
    }

    @Test
    fun aceleracao_deixa_o_centro_mais_lento_e_a_ponta_igual() {
        val t = AimTuning(accel = AimAccel.LOW)
        assertTrue(t.accelerate(0.3f) < 0.3f)
        assertEquals(1f, t.accelerate(1f), 0f)
        assertEquals(-t.accelerate(0.3f), t.accelerate(-0.3f), 0f)
        assertEquals(1.75f, t.exponent(1.35f), 1e-5f)
    }
}
