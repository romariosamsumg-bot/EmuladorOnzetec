package com.retroplay.ui

import com.retroplay.ui.components.DpadRepeatGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DpadRepeatGateTest {
    /** Segura a seta de 0 até [ms] com o Android repetindo a cada 50 ms; devolve os instantes que passaram. */
    private fun hold(gate: DpadRepeatGate, ms: Long, caughtUp: (Long) -> Boolean = { true }): List<Long> =
        (0..ms step 50).withIndex().filter { (i, t) -> gate.accept(i, t, 0, caughtUp(t)) }.map { it.value }

    @Test
    fun primeiro_toque_passa_e_repeticoes_rapidas_sao_descartadas() {
        val gate = DpadRepeatGate()
        assertTrue(gate.accept(0, 1_000, 1_000))
        assertFalse(gate.accept(1, 1_050, 1_000))
        assertTrue(gate.accept(2, 1_150, 1_000))
        // Soltou e apertou de novo: passa sempre, mesmo logo depois.
        assertTrue(gate.accept(0, 1_160, 1_160))
    }

    @Test
    fun segurando_a_seta_a_rolagem_acelera() {
        assertEquals(110L, DpadRepeatGate.intervalFor(0))
        assertEquals(75L, DpadRepeatGate.intervalFor(600))
        assertEquals(50L, DpadRepeatGate.intervalFor(1_500))
        val steps = hold(DpadRepeatGate(), 3_000)
        val slow = steps.count { it < 600 }
        val fast = steps.count { it >= 1_500 }
        // Primeiros 0,6 s: um passo a cada ~150 ms; depois de 1,5 s: todos os repetidos (a cada 50 ms).
        assertEquals(listOf(0L, 150L, 300L, 450L), steps.filter { it < 600 })
        assertEquals(slow, 4)
        assertEquals(31, fast)
    }

    @Test
    fun tela_atrasada_segura_os_passos_ate_desenhar() {
        // TV fraca: a tela só alcança a cada 200 ms; nada passa no meio, nada se acumula.
        val steps = hold(DpadRepeatGate(), 3_000) { t -> t % 200 == 0L }
        assertTrue(steps.drop(1).all { it % 200 == 0L })
        assertEquals(16, steps.size)
    }
}
