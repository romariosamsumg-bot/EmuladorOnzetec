package com.retroplay.domain.library

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RomHeadersTest {

    private fun put(b: ByteArray, at: Int, s: String) = s.toByteArray().copyInto(b, at)

    private fun n64(title: String, code: String = "NZLE"): ByteArray {
        val b = ByteArray(0x1000)
        byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(b)
        put(b, 0x20, title.padEnd(20))
        put(b, 0x3B, code)
        return b
    }

    @Test
    fun `n64 le o nome nas tres ordens de bytes`() {
        val z64 = n64("THE LEGEND OF ZELDA")
        assertEquals(RomHeaders.Header("THE LEGEND OF ZELDA", "NZLE"), RomHeaders.read(SystemRegistry.Ids.NINTENDO_64, z64))
        val v64 = z64.copyOf().also { for (i in 0 until it.size step 2) { val t = it[i]; it[i] = it[i + 1]; it[i + 1] = t } }
        assertEquals("THE LEGEND OF ZELDA", RomHeaders.read(SystemRegistry.Ids.NINTENDO_64, v64)?.title)
        val n64le = z64.copyOf().also { for (i in 0 until it.size step 4) { it.copyOfRange(i, i + 4).reversedArray().copyInto(it, i) } }
        assertEquals("THE LEGEND OF ZELDA", RomHeaders.read(SystemRegistry.Ids.NINTENDO_64, n64le)?.title)
    }

    @Test
    fun `snes lorom e hirom com copiadora`() {
        val lo = ByteArray(0x8000)
        put(lo, 0x7FC0, "SUPER MARIOWORLD     ")
        lo[0x7FDC] = 0x34; lo[0x7FDD] = 0x12; lo[0x7FDE] = (0xCB).toByte(); lo[0x7FDF] = (0xED).toByte()
        assertEquals("SUPER MARIOWORLD", RomHeaders.read(SystemRegistry.Ids.SNES, lo, 512L * 1024)?.title)

        val hi = ByteArray(0x10000 + 512)
        val at = 512 + 0xFFC0
        put(hi, at, "CHRONO TRIGGER")
        hi[at + 0x1C] = 0x00; hi[at + 0x1D] = 0x00; hi[at + 0x1E] = (0xFF).toByte(); hi[at + 0x1F] = (0xFF).toByte()
        assertEquals("CHRONO TRIGGER", RomHeaders.read(SystemRegistry.Ids.SNES, hi, 4L * 1024 * 1024 + 512)?.title)
        // Sem checksum coerente: não inventa nome.
        assertNull(RomHeaders.read(SystemRegistry.Ids.SNES, ByteArray(0x10000), 1024L * 1024))
    }

    @Test
    fun `gba exige o byte fixo e mega drive exige SEGA`() {
        val gba = ByteArray(0x200)
        put(gba, 0xA0, "POKEMON EMER"); put(gba, 0xAC, "BPEE"); gba[0xB2] = 0x96.toByte()
        assertEquals(RomHeaders.Header("POKEMON EMER", "BPEE"), RomHeaders.read(SystemRegistry.Ids.GBA, gba))
        gba[0xB2] = 0
        assertNull(RomHeaders.read(SystemRegistry.Ids.GBA, gba))

        val md = ByteArray(0x200)
        put(md, 0x100, "SEGA MEGA DRIVE ")
        put(md, 0x120, "SONIC THE               HEDGEHOG")
        assertEquals("SONIC THE HEDGEHOG", RomHeaders.read(SystemRegistry.Ids.MEGA_DRIVE, md)?.title)
        put(md, 0x100, "XXXX")
        assertNull(RomHeaders.read(SystemRegistry.Ids.MEGA_DRIVE, md))
    }

    @Test
    fun `nomes genericos e consoles sem cabecalho sao ignorados`() {
        assertNull(RomHeaders.read(SystemRegistry.Ids.NINTENDO_64, n64("TEST")))
        assertNull(RomHeaders.read(SystemRegistry.Ids.NINTENDO_64, n64("    ")))
        assertNull(RomHeaders.read(SystemRegistry.Ids.NES, n64("THE LEGEND OF ZELDA")))
    }
}
