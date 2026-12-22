package com.retroplay.domain.library

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMatcherTest {

    private val n64 = SystemRegistry.Ids.NINTENDO_64
    private var next = 1L
    private fun g(title: String, name: String = "$title (USA)") =
        DatGame(next++, n64, name, title, "USA", null, null, null, null, 1, null)

    private val oot = g("The Legend of Zelda - Ocarina of Time")
    private val mq = g("The Legend of Zelda - Ocarina of Time - Master Quest")
    private val mm = g("The Legend of Zelda - Majora's Mask")
    private val mario = g("Super Mario 64")
    private val kart = g("Mario Kart 64")
    private val titles = listOf(oot, mq, mm, mario, kart)

    @Test
    fun `ocarina redux vira ocarina of time pelo cartucho`() {
        val h = RomHeaders.Header("THE LEGEND OF ZELDA")
        assertEquals(oot, TitleMatcher.byHeader(h, "ocarina-redux.7z", titles))
        assertEquals(mm, TitleMatcher.byHeader(h, "majora_mask_ptbr.z64", titles))
        // Sem pista no nome: entre poucos candidatos fica o mais curto (ou o mais popular).
        assertEquals(oot, TitleMatcher.byHeader(h, "zelda.z64", titles) { if (it == oot) 1 else null })
        assertEquals(mario, TitleMatcher.byHeader(RomHeaders.Header("SUPER MARIO 64"), "x.z64", titles))
        assertNull(TitleMatcher.byHeader(RomHeaders.Header("GOLDENEYE"), "x.z64", titles))
    }

    @Test
    fun `muitos candidatos sem pista nao arrisca`() {
        val many = (1..5).map { g("Mega Game $it") }
        assertNull(TitleMatcher.byHeader(RomHeaders.Header("MEGA GAME"), "hack.z64", many))
    }

    @Test
    fun `pelo nome do arquivo so com quase todas as palavras e sem empate`() {
        assertEquals(mario, TitleMatcher.byFileName("Super Mario 64 (PT-BR) [T-Por].z64", titles))
        assertEquals(kart, TitleMatcher.byFileName("mario_kart_64_redux.z64", titles))
        assertNull(TitleMatcher.byFileName("mario.z64", titles))
        assertNull(TitleMatcher.byFileName("meu jogo.z64", titles))
    }

    @Test
    fun `busca para nao e esse jogo`() {
        val r = TitleMatcher.search("ocarina", titles)
        assertEquals(oot, r.first())
        assertTrue(mq in r)
        assertTrue(mm !in r)
        assertEquals(kart, TitleMatcher.search("mario kart", titles).first())
        assertTrue(TitleMatcher.search("  ", titles).isEmpty())
    }

    @Test
    fun `titulo legivel do arquivo`() {
        assertEquals("Ocarina Redux", TitleMatcher.prettyFileTitle("ocarina-redux.7z"))
        assertEquals("Zelda (PT-BR)", TitleMatcher.prettyFileTitle("Zelda_(PT-BR).z64"))
        assertEquals(listOf("ocarina", "time"), TitleMatcher.tokens("Ocarina_of-time (PT-BR) [T-Por]").filter { it != "ptbr" })
    }
}
