package com.retroplay.feature.game.perf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfTest {
    @Test fun meta_de_quadro_do_ps2() {
        assertEquals(20_000_000L, PerfBoost.frameBudget(50.0))
        assertEquals(16_666_667L, PerfBoost.frameBudget(60.0))
        assertEquals(16_683_350L, PerfBoost.frameBudget(59.94))
        assertEquals(16_666_667L, PerfBoost.frameBudget(Double.NaN))
    }


    @Test
    fun esquenta_e_esfria_com_folga() {
        // Frio → quente: estado moderado ou folga quase no fim.
        assertFalse(DeviceHeat.decide(false, 1, 0.5f))
        assertTrue(DeviceHeat.decide(false, 2, Float.NaN))
        assertTrue(DeviceHeat.decide(false, 0, 0.97f))
        assertFalse(DeviceHeat.decide(false, 0, Float.NaN))
        // Quente → frio só com estado leve e folga abaixo de 80% (sem ficar trocando).
        assertTrue(DeviceHeat.decide(true, 1, 0.9f))
        assertTrue(DeviceHeat.decide(true, 2, 0.1f))
        assertFalse(DeviceHeat.decide(true, 1, 0.7f))
        assertFalse(DeviceHeat.decide(true, 0, Float.NaN))
    }

    @Test
    fun tempo_de_processador_da_linha() {
        // Nome com espaço e parênteses: o campo depois do último ')' é o estado.
        val stat = "1234 (Emu (VU1) th) S 1 2 3 4 5 6 7 8 9 10 150 40 0 0 20 0 1 0"
        assertEquals(190L, PerfBoost.cpuTime(stat))
        assertNull(PerfBoost.cpuTime("lixo"))
    }

    @Test
    fun linhas_mais_ocupadas() {
        val before = mapOf(1 to 100L, 2 to 100L, 3 to 100L, 4 to 100L, 5 to 100L)
        val after = mapOf(1 to 900L, 2 to 150L, 3 to 600L, 4 to 100L, 5 to 400L, 6 to 9999L)
        assertArrayEquals(intArrayOf(1, 3, 5), PerfBoost.busiest(before, after, max = 3))
        assertArrayEquals(intArrayOf(3, 5), PerfBoost.busiest(before, after, max = 2, skip = setOf(1)))
    }
}
