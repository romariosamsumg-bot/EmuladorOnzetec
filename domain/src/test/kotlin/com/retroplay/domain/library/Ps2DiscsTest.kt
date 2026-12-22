package com.retroplay.domain.library

import com.retroplay.domain.library.Ps2Discs.Region
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Ps2DiscsTest {

    /** BIOS de mentira com ROMDIR (RESET, ROMDIR, EXTINFO, ROMVER), como as de verdade. */
    private fun bios(romver: String): ByteArray {
        val b = ByteArray(4 * 1024 * 1024)
        fun entry(at: Int, name: String, size: Int) {
            name.toByteArray().copyInto(b, at)
            b[at + 12] = (size and 0xFF).toByte()
            b[at + 13] = ((size shr 8) and 0xFF).toByte()
            b[at + 14] = ((size shr 16) and 0xFF).toByte()
        }
        val dir = 0x2700
        entry(dir, "RESET", 0x2700)
        entry(dir + 16, "ROMDIR", 0x50)
        entry(dir + 32, "EXTINFO", 0x10)
        entry(dir + 48, "ROMVER", 0x10)
        // RESET 0..0x2700, ROMDIR 0x2700..0x2750, EXTINFO 0x2750..0x2760, ROMVER em 0x2760.
        "$romver\n".toByteArray().copyInto(b, 0x2760)
        return b
    }

    @Test
    fun regiao_pelo_codigo_do_disco() {
        assertEquals(Region.USA, Ps2Discs.regionOfSerial("SLUS-20312"))
        assertEquals(Region.EUROPE, Ps2Discs.regionOfSerial("SCES-50490"))
        assertEquals(Region.JAPAN, Ps2Discs.regionOfSerial("SLPM-65495"))
        assertEquals(Region.ASIA, Ps2Discs.regionOfSerial("SCKA-20010"))
        assertNull(Ps2Discs.regionOfSerial("XXXX-00000"))
        assertNull(Ps2Discs.regionOfSerial(null))
    }

    @Test
    fun regiao_da_bios_pelo_romver() {
        assertEquals("0160EC20040812", Ps2Discs.romverOf(bios("0160EC20040812")))
        assertEquals(Region.EUROPE, Ps2Discs.regionOfBios(bios("0160EC20040812")))
        assertEquals(Region.USA, Ps2Discs.regionOfBios(bios("0220AC20060905")))
        assertEquals(Region.JAPAN, Ps2Discs.regionOfBios(bios("0100JC20000117")))
        assertNull(Ps2Discs.regionOfBios(ByteArray(4096)))
    }

    @Test
    fun sem_romdir_procura_o_padrao() {
        val b = ByteArray(8192)
        "0230AC20080220".toByteArray().copyInto(b, 5000)
        assertEquals(Region.USA, Ps2Discs.regionOfBios(b))
    }

    @Test
    fun escolhe_a_bios_da_regiao_do_jogo() {
        val bioses = mapOf("scph39001.bin" to Region.USA, "scph70004.bin" to Region.EUROPE, "x.bin" to null)
        assertEquals("scph70004.bin", Ps2Discs.pickBios(bioses, Region.EUROPE))
        assertEquals("scph39001.bin", Ps2Discs.pickBios(bioses, Region.USA))
        // Sem BIOS japonesa, ou jogo sem região: o núcleo decide.
        assertNull(Ps2Discs.pickBios(bioses, Region.JAPAN))
        assertNull(Ps2Discs.pickBios(bioses, null))
        // Jogo asiático aceita a BIOS japonesa.
        assertEquals("j.bin", Ps2Discs.pickBios(mapOf("j.bin" to Region.JAPAN), Region.ASIA))
    }

    @Test
    fun discos_do_mesmo_jogo_a_partir_do_disco_1() {
        val folder = listOf(
            "Xenosaga III (USA) (Disc 2).iso",
            "Xenosaga III (USA) (Disc 1).iso",
            "Xenosaga III (USA) (Disc 1).chd",
            "Outro Jogo (USA) (Disc 2).iso",
            "God of War (USA).iso",
        )
        assertEquals(
            listOf("Xenosaga III (USA) (Disc 1).iso", "Xenosaga III (USA) (Disc 2).iso"),
            Ps2Discs.discSet("Xenosaga III (USA) (Disc 1).iso", folder),
        )
        // Disco 2, disco único ou sem irmãos: abre como está.
        assertNull(Ps2Discs.discSet("Xenosaga III (USA) (Disc 2).iso", folder))
        assertNull(Ps2Discs.discSet("God of War (USA).iso", folder))
        assertNull(Ps2Discs.discSet("Xenosaga III (USA) (Disc 1).chd", folder))
    }

    @Test
    fun m3u_um_disco_por_linha() {
        assertEquals("/a/1.iso\n/a/2.iso\n", Ps2Discs.m3u(listOf("/a/1.iso", "/a/2.iso")))
    }
}
