package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry.Ids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RunAheadTest {
    @Test
    fun consoles_leves_usam_a_escolha() {
        assertEquals(1, RunAhead.frames(Ids.NES, "1", multiplayer = false))
        assertEquals(2, RunAhead.frames(Ids.SNES, "2", multiplayer = false))
        assertEquals(2, RunAhead.frames(Ids.MEGA_DRIVE, "2", multiplayer = false))
        assertEquals(0, RunAhead.frames(Ids.GBA, "off", multiplayer = false))
    }

    @Test
    fun consoles_pesados_e_jogo_em_grupo_ficam_desligados() {
        for (id in listOf(Ids.PLAYSTATION, Ids.NINTENDO_64, Ids.PSP, Ids.PLAYSTATION_2, Ids.ARCADE)) {
            assertFalse(RunAhead.supports(id))
            assertEquals(0, RunAhead.frames(id, "2", multiplayer = false))
        }
        assertEquals(0, RunAhead.frames(Ids.NES, "2", multiplayer = true))
    }

    @Test
    fun valor_estranho_vira_desligado_ou_limite() {
        assertEquals(0, RunAhead.frames(Ids.NES, "", multiplayer = false))
        assertEquals(2, RunAhead.frames(Ids.NES, "9", multiplayer = false))
        assertEquals("off", AppSettings.RUN_AHEAD.default)
    }
}
