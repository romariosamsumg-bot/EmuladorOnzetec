package com.retroplay.domain.achievements

import com.retroplay.domain.system.SystemRegistry.Ids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroAchievementsTest {
    @Test
    fun consoles_com_o_numero_do_retroachievements() {
        assertEquals(7, RetroAchievements.consoleId(Ids.NES))
        assertEquals(3, RetroAchievements.consoleId(Ids.SNES))
        assertEquals(1, RetroAchievements.consoleId(Ids.MEGA_DRIVE))
        assertEquals(12, RetroAchievements.consoleId(Ids.PLAYSTATION))
        assertEquals(41, RetroAchievements.consoleId(Ids.PSP))
        assertEquals(0, RetroAchievements.consoleId(Ids.PLAYSTATION_2))
        assertFalse(RetroAchievements.supports(Ids.PLAYSTATION_2))
        assertTrue(RetroAchievements.supports(Ids.GBA))
    }

    @Test
    fun le_o_usuario_e_o_resumo_do_jogo() {
        val user = RetroAchievements.parseUser("Tester\u001FTOKEN\u001F13\u001F")!!
        assertEquals("Tester", user.username)
        assertEquals("TOKEN", user.token)
        assertEquals(13, user.score)
        assertEquals("Tester", user.displayName)
        assertNull(RetroAchievements.parseUser(""))
        assertNull(RetroAchievements.parseUser("Tester\u001F\u001F0\u001FX"))

        val s = RetroAchievements.parseSummary("Teste \uD83C\uDFAE\u001Fhttp://x/1.png\u001F1\u001F2\u001F5\u001F15\u001F1234")!!
        assertEquals("Teste \uD83C\uDFAE", s.title)
        assertEquals(1, s.unlocked)
        assertEquals(2, s.total)
        assertEquals(15, s.pointsTotal)
        assertEquals(1234, s.gameId)
        assertNull(RetroAchievements.parseSummary(""))
        assertNull(RetroAchievements.parseSummary("a\u001Fb\u001F0\u001F0\u001F0\u001F0\u001F0"))
    }

    @Test
    fun le_a_lista_com_as_ganhas_primeiro() {
        val raw = "5502\u001FNunca\u001FImpossível\u001F10\u001F0\u001Fhttp://x/l.png\u001F\u001E" +
            "5501\u001FAperta A\u001FBotão A\u001F5\u001F1\u001Fhttp://x/u.png\u001F3/10"
        val list = RetroAchievements.parseList(raw)
        assertEquals(listOf(5501, 5502), list.map { it.id })
        assertTrue(list[0].unlocked)
        assertEquals("3/10", list[0].progress)
        assertEquals("Impossível", list[1].description)
        assertTrue(RetroAchievements.parseList("").isEmpty())
        assertTrue(RetroAchievements.parseList("lixo").isEmpty())
    }

    @Test
    fun identificacao_do_app_so_com_numeros_na_versao() {
        assertEquals("1.2.90", RetroAchievements.numericVersion("Beta 1.2.90"))
        assertEquals("0", RetroAchievements.numericVersion("Beta"))
        assertEquals(
            "Onzetec/1.2.90 (Android 15) rcheevos/12.5.0",
            RetroAchievements.userAgent("Beta 1.2.90", "15", "rcheevos/12.5.0"),
        )
    }
}
