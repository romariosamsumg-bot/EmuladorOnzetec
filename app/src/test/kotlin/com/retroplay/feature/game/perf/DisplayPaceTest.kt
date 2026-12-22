package com.retroplay.feature.game.perf

import com.retroplay.feature.game.perf.DisplayPace.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayPaceTest {
    private val fhd60 = Mode(1, 1080, 2400, 60f)
    private val fhd90 = Mode(2, 1080, 2400, 90f)
    private val fhd120 = Mode(3, 1080, 2400, 120f)
    private val qhd60 = Mode(4, 1440, 3200, 60f)
    private val qhd120 = Mode(5, 1440, 3200, 120f)

    @Test
    fun tela_rapida_pede_o_modo_de_60_hz_da_mesma_resolucao() {
        val modes = listOf(fhd60, fhd90, fhd120, qhd60, qhd120)
        assertEquals(1, DisplayPace.pickMode(modes, fhd120, 60.0988))
        assertEquals(1, DisplayPace.pickMode(modes, fhd90, 59.94))
        assertEquals(4, DisplayPace.pickMode(modes, qhd120, 59.73))
    }

    @Test
    fun tela_ja_no_ritmo_do_jogo_fica_como_esta() {
        assertNull(DisplayPace.pickMode(listOf(fhd60, fhd120), fhd60, 59.94))
        assertNull(DisplayPace.pickMode(listOf(Mode(1, 1920, 1080, 59.94f)), Mode(1, 1920, 1080, 59.94f), 60.0))
    }

    @Test
    fun sem_modo_compativel_ou_ritmo_desconhecido_nao_mexe() {
        // Só 120 Hz nessa resolução (o 60 Hz é de outra): não troca a resolução da tela.
        assertNull(DisplayPace.pickMode(listOf(fhd120, qhd60), fhd120, 60.0))
        // Jogo europeu (50 Hz) sem modo de 50 Hz: deixa a tela como está.
        assertNull(DisplayPace.pickMode(listOf(fhd60, fhd120), fhd120, 50.0))
        // Ritmo ainda desconhecido.
        assertNull(DisplayPace.pickMode(listOf(fhd60, fhd120), fhd120, 0.0))
    }

    @Test
    fun escolhe_o_modo_mais_proximo_do_jogo() {
        val modes = listOf(Mode(1, 1080, 2400, 57f), Mode(2, 1080, 2400, 60f), Mode(3, 1080, 2400, 120f))
        assertEquals(2, DisplayPace.pickMode(modes, modes[2], 59.94))
        assertEquals(1, DisplayPace.pickMode(modes, modes[2], 56.5))
    }
}
