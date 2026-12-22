package com.retroplay.domain.library
import org.junit.Assert.*
import org.junit.Test
class CoverMatchTest {
    @Test fun nomes(){
        val key=CoverMatch.key("Need for Speed: Underground 2")
        assertEquals("needforspeedunderground2",key)
        assertEquals(key,CoverMatch.key("Need_for_Speed_Underground_2 (USA) [PT-BR]"))
        assertNotEquals(key,CoverMatch.key("Need for Speed Underground"))
        assertEquals("acao",CoverMatch.key("Ação Dublado"))
        assertNotEquals(CoverMatch.key("Crash 2"),CoverMatch.key("Crash 3"))
    }
    @Test fun discosERegioes(){
        assertEquals("residentevil2",CoverMatch.key("Resident Evil 2 (USA) (Disc 1) [PT-BR]"))
        assertEquals("sonic2",CoverMatch.key("Sonic 2 (U) [!]"))
        assertEquals("tekken3",CoverMatch.key("Tekken 3 - PS1"))
        assertEquals("crash2",CoverMatch.key("Crash 2 CD 1"))
        assertTrue(CoverMatch.serialUrl("psx","SCUS-94900")!!.contains("/psx-covers/"))
        assertNull(CoverMatch.serialUrl("psp","ULUS-10041"))
        assertNull(CoverMatch.serialUrl("psx","../"))
    }
    @Test fun fontes(){
        val u=CoverMatch.serialUrl("SLUS-21065")
        assertTrue(u!!.endsWith("/SLUS-21065.jpg"))
        assertNull(CoverMatch.serialUrl("../img"))
        val list=CoverMatch.alternatives(listOf(null,"https://x/consoles/n.webp","custom",u,u))
        assertEquals("custom",list.first())
        assertEquals(3,list.size)
    }
}
