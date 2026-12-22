package com.retroplay.domain.cheats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheatsTest {

    @Test
    fun le_o_arquivo_do_retroarch_e_pula_trapacas_sem_codigo() {
        val text = """
            cheats = 4

            cheat0_desc = "Infinite Lives"
            cheat0_code = "7E0DBE:05"
            cheat0_enable = false

            cheat1_desc = "Max \"Coins\""
            cheat1_code = "7E0DBF63+7E0DC063"
            cheat1_enable = true

            cheat2_desc = "Busca de memória"
            cheat2_handler = "1"
            cheat2_enable = false

            cheat3_code = "ABCD-1234"
        """.trimIndent()
        val list = ChtFormat.parse(text)
        assertEquals(3, list.size)
        assertEquals(Cheat("Infinite Lives", "7E0DBE:05", false), list[0])
        assertEquals(Cheat("Max \"Coins\"", "7E0DBF63+7E0DC063", true), list[1])
        // Sem descrição: mostra o próprio código.
        assertEquals("ABCD-1234", list[2].description)
    }

    @Test
    fun grava_e_le_de_volta_igual() {
        val list = listOf(Cheat("Vidas \"infinitas\"", "7E0DBE05", true), Cheat("Todas as fases", "C0DE+BEEF", false))
        assertEquals(list, ChtFormat.parse(ChtFormat.write(list)))
        assertTrue(ChtFormat.write(list).startsWith("cheats = 2"))
    }

    @Test
    fun endereco_do_banco_com_espacos_e_parenteses() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro/libretro-database/master/cht/" +
                "Nintendo%20-%20Super%20Nintendo%20Entertainment%20System/Super%20Mario%20World%20%28USA%29.cht",
            CheatSource.fileUrl("Nintendo - Super Nintendo Entertainment System", "Super Mario World (USA)"),
        )
        assertEquals(listOf("Super Mario World (USA)", "smw"), CheatSource.candidates("Super Mario World (USA)", "smw.sfc"))
        assertEquals(listOf("Sonic (Brazil)"), CheatSource.candidates(null, "Sonic (Brazil).md"))
    }

    @Test
    fun escolhe_o_arquivo_da_pasta_pelo_titulo_e_pela_regiao() {
        val json = """[{"name":"Crash Bandicoot (Europe).cht","path":"x"},{"name":"Crash Bandicoot (USA) (Rev 1).cht"},""" +
            """{"name":"Crash Bandicoot 2 - Cortex Strikes Back (USA).cht"},{"name":"README.md"}]"""
        val names = CheatSource.namesFromListing(json)
        assertEquals(3, names.size)
        assertEquals("Crash Bandicoot (USA) (Rev 1)", CheatSource.bestMatch(names, "Crash Bandicoot (USA)", "Crash Bandicoot", "crash.bin"))
        assertEquals("Crash Bandicoot (Europe)", CheatSource.bestMatch(names, null, "Crash Bandicoot", "Crash Bandicoot (Europe).cue"))
        // Nome igual ganha de tudo.
        assertEquals("Crash Bandicoot (Europe)", CheatSource.bestMatch(names, "crash bandicoot (europe)", "x", "y.bin"))
        assertNull(CheatSource.bestMatch(names, null, "Spyro the Dragon", "spyro.bin"))
    }
}
