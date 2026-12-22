package com.retroplay.domain.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ps2LearningTest {

    @Test
    fun memoria_vai_e_volta_em_texto() {
        val m = Ps2Memory(Ps2Class.OK, Ps2Class.STRONG)
        assertEquals(m, Ps2Memory.decode(m.encode()))
        assertEquals(Ps2Memory(), Ps2Memory.decode(null))
        assertEquals(Ps2Memory(), Ps2Memory.decode("lixo"))
        assertEquals(Ps2Memory(null, Ps2Class.WEAK), Ps2Memory.decode(",WEAK"))
    }

    @Test
    fun abre_na_aprendida_senao_na_do_aparelho() {
        assertEquals(Ps2Class.STRONG, Ps2Learning.start(Ps2Class.STRONG, Ps2Memory()))
        assertEquals(Ps2Class.OK, Ps2Learning.start(Ps2Class.STRONG, Ps2Memory(learned = Ps2Class.OK)))
    }

    @Test
    fun lento_desce_e_nao_volta_ao_degrau_lento() {
        var m = Ps2Learning.slow(Ps2Class.STRONG, Ps2Memory())
        assertEquals(Ps2Memory(Ps2Class.OK, Ps2Class.STRONG), m)
        // Liso no OK: o STRONG já ficou lento, então fica no OK.
        assertEquals(Ps2Class.OK, Ps2Learning.start(Ps2Class.STRONG, m))
        // Lento também no OK: desce para o WEAK e o limite passa a ser o OK.
        m = Ps2Learning.slow(Ps2Class.OK, m)
        assertEquals(Ps2Memory(Ps2Class.WEAK, Ps2Class.OK), m)
        // Lento no WEAK: não tem mais para onde descer.
        assertEquals(Ps2Memory(Ps2Class.WEAK, Ps2Class.WEAK), Ps2Learning.slow(Ps2Class.WEAK, m))
    }

    @Test
    fun aprendizado_respeita_o_teto_do_aparelho() {
        for (hw in Ps2Class.entries) for (stored in Ps2Class.entries) {
            val result = Ps2Learning.start(hw, Ps2Memory(stored))
            assertEquals(minOf(Ps2Learning.rank(hw), Ps2Learning.rank(stored)), Ps2Learning.rank(result))
        }
    }

    @Test
    fun medidor_desce_so_com_lentidao_de_verdade() {
        val meter = Ps2SpeedMeter(span = 30, slowNeeded = 20, smoothNeeded = 150)
        // Engasgos curtos (montando efeitos) não bastam.
        repeat(30) { i -> meter.add(if (i % 3 == 0) 0.6 else 1.0) }
        assertFalse(meter.tooSlow)
        // Um minuto andando a 80%: lento.
        repeat(30) { meter.add(0.8) }
        assertTrue(meter.tooSlow)
        meter.reset()
        assertFalse(meter.tooSlow)
        // Janelas inválidas (pausado, sem medida) não contam.
        repeat(40) { meter.add(0.0); meter.add(Double.NaN) }
        assertFalse(meter.tooSlow)
    }

    @Test
    fun medidor_chama_de_lisa_partida_longa_na_velocidade() {
        val meter = Ps2SpeedMeter(span = 30, slowNeeded = 20, smoothNeeded = 150)
        repeat(149) { meter.add(1.0) }
        assertFalse(meter.smooth)
        meter.add(0.99)
        assertTrue(meter.smooth)
        // Muitas janelas abaixo de 97%: não é lisa.
        val so = Ps2SpeedMeter(span = 30, slowNeeded = 20, smoothNeeded = 150)
        repeat(140) { so.add(1.0) }
        repeat(20) { so.add(0.93) }
        assertFalse(so.smooth)
        assertTrue(so.tooSlow) // 93% sustentados agora pedem redução.
        so.reset()
        repeat(30) { so.add(0.96) }
        assertFalse(so.tooSlow)
    }
}
