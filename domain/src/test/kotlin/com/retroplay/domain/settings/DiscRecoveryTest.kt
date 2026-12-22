package com.retroplay.domain.settings

import org.junit.Test
import org.junit.Assert.*

class DiscRecoveryTest {
    @Test fun ps1() {
        val setup = DiscRecovery.setup("pcsx_rearmed")
        assertEquals(PadType.PS1_STANDARD,setup.padType)
        assertEquals("disabled",setup.variables["pcsx_rearmed_drc"])
        assertEquals("auto",setup.variables["pcsx_rearmed_bios"])
    }
    @Test fun ps2() {
        val map = DiscRecovery.setup("armsx2").variables
        assertEquals("OpenGL",map["armsx2_renderer"])
        assertEquals("1x",map["armsx2_upscale"])
        assertEquals("100%",map["armsx2_ee_cycle_rate"])
        assertEquals("disabled",map["armsx2_ee_cycle_skip"])
        assertEquals("Accurate",map["armsx2_hw_download_mode"])
        assertEquals("1x",DiscRecovery.setup("play").variables["play_res_multi"])
    }
    @Test fun digest() {
        val sha1 = "a9993e364706816aba3e25717850c26c9cd0d89d"
        val sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        for (hash in listOf(sha1,sha256)) {
            assertTrue(DiscRecovery.matches("abc".byteInputStream(),3,hash))
            assertFalse(DiscRecovery.matches("abd".byteInputStream(),3,hash))
            assertFalse(DiscRecovery.matches("ab".byteInputStream(),3,hash))
            assertFalse(DiscRecovery.matches("abcd".byteInputStream(),3,hash))
        }
    }
}
