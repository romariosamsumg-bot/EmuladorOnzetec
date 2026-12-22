package com.retroplay.domain.patch

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TexturePacksTest {

    /** Cabeçalho de N64 inventado (.z64) com o nome "SUPER MARIO 64" e espaços no fim. */
    private fun z64(): ByteArray = ByteArray(0x40).also { h ->
        byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(h)
        "SUPER MARIO 64      ".toByteArray(Charsets.ISO_8859_1).copyInto(h, 0x20)
    }

    @Test
    fun nome_interno_do_cartucho_nos_tres_formatos_de_n64() {
        val z = z64()
        val v64 = ByteArray(z.size) { z[it xor 1] }
        val n64 = ByteArray(z.size) { z[(it and 3.inv()) or (3 - (it and 3))] }
        assertEquals("SUPER MARIO 64", TexturePacks.n64RomName(z))
        assertEquals("SUPER MARIO 64", TexturePacks.n64RomName(v64))
        assertEquals("SUPER MARIO 64", TexturePacks.n64RomName(n64))
        assertNull(TexturePacks.n64RomName(ByteArray(0x40)))
    }

    @Test
    fun nomes_procurados_ao_lado_do_jogo() {
        val n64 = TexturePacks.candidates(SystemRegistry.Ids.NINTENDO_64, "Mario 64 (USA).z64")
        assertEquals("Mario 64 (USA).texturas.zip", n64.first())
        assertTrue("Mario 64 (USA).hts" in n64)
        assertTrue(TexturePacks.candidates(SystemRegistry.Ids.PSP, "GTA.iso").none { it.endsWith(".hts") })
        assertTrue(TexturePacks.candidates(SystemRegistry.Ids.SNES, "Mario.sfc").isEmpty())
    }

    @Test
    fun pasta_do_psp_e_caminhos_seguros() {
        assertEquals("ULUS10041", TexturePacks.pspFolder("ULUS-10041"))
        assertEquals("ULES00151", TexturePacks.pspFolderIn("ules-00151 texturas"))
        assertNull(TexturePacks.pspFolder("SLUS-0059"))
        assertEquals("ULUS10041", TexturePacks.commonRoot(listOf("ULUS10041/", "ULUS10041/textures.ini", "ULUS10041/new/a.png")))
        assertNull(TexturePacks.commonRoot(listOf("textures.ini", "new/a.png")))
        assertEquals("new/a.png", TexturePacks.safePath("ULUS10041/new/a.png", "ULUS10041"))
        assertNull(TexturePacks.safePath("../../etc/x.png", null))
        assertNull(TexturePacks.safePath("C:/x.png", null))
        assertEquals("a.png", TexturePacks.safePath("/a.png", null))
    }
}
