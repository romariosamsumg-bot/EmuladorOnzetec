package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ligar a TV de tubo e o modo TV da sala. */
class TubeTvTest {
    @Test
    fun liga_com_o_retro_sempre_ou_nunca() {
        assertTrue(TubeTv.powerOn("retro", "crt"))
        assertTrue(TubeTv.powerOn("retro", "tv"))
        assertFalse(TubeTv.powerOn("retro", "sharp"))
        assertTrue(TubeTv.powerOn("always", "none"))
        assertFalse(TubeTv.powerOn("off", "tv"))
        assertTrue(TubeTv.POWER_ON_MS < 1000) // menos de um segundo
    }

    @Test
    fun ponto_linha_imagem_abrindo_e_fim() {
        val start = TubeTv.frame(0f)
        assertEquals(0f, start.lineW, 0f)
        val dot = TubeTv.frame(0.15f)
        assertEquals(1f, dot.dot, 0.001f)
        assertEquals(0f, dot.openH, 0f)
        val line = TubeTv.frame(0.4f)
        assertEquals(1f, line.lineW, 0.001f)
        assertEquals(0f, line.openH, 0.001f)
        val opening = TubeTv.frame(0.6f)
        assertTrue(opening.openH in 0.2f..0.9f)
        assertTrue(opening.noise > 0f)
        val end = TubeTv.frame(1f)
        assertTrue(end.done)
        assertEquals(0f, end.noise, 0f)
        // Sempre crescendo: a imagem não fecha no meio.
        var last = 0f
        for (i in 0..100) {
            val f = TubeTv.frame(i / 100f)
            assertTrue(f.openH >= last)
            last = f.openH
        }
    }

    @Test
    fun tv_da_sala_no_retro() {
        val snes = SystemRegistry.Ids.SNES
        val room = SettingsSnapshot(mapOf("g|video.graphics" to "retro", "g|video.tv_room" to "true"))
        assertEquals("tv", Graphics.shader(room, snes, null, DeviceTier.MID))
        assertEquals("crt", Graphics.shader(SettingsSnapshot(mapOf("g|video.graphics" to "retro")), snes, null, DeviceTier.MID))
        // Portátil continua com a tela de LCD.
        assertEquals("lcd", Graphics.shader(room, SystemRegistry.Ids.GBA, null, DeviceTier.MID))
    }
}
