package com.retroplay.data.migration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PersonalSettingsMigrationTest {

    @Test
    fun `preferencias globais vao para todos os perfis e saem do global`() {
        val raw = mapOf(
            "g|ui.theme" to "oled",
            "g|controls.touch_opacity" to "60",
            "g|controls.ports" to "2",
            "g|video.shader" to "crt",
            "p|2|ui.theme" to "dark",
        )
        val (out, copied) = PersonalSettingsMigration.migrate(raw, listOf(1, 2))
        assertEquals("oled", out["p|1|ui.theme"])
        // O que o perfil já tinha vale mais.
        assertEquals("dark", out["p|2|ui.theme"])
        assertEquals("60", out["p|1|controls.touch_opacity"])
        assertEquals("60", out["p|2|controls.touch_opacity"])
        assertFalse("g|ui.theme" in out)
        assertFalse("g|controls.touch_opacity" in out)
        assertEquals("2", out["g|controls.ports"])
        assertEquals("crt", out["g|video.shader"])
        assertEquals("1", out[PersonalSettingsMigration.DONE])
        assertEquals(3, copied)
    }

    @Test
    fun `sem preferencias so marca como feito`() {
        val (out, copied) = PersonalSettingsMigration.migrate(mapOf("g|video.shader" to "crt"), listOf(1))
        assertEquals(mapOf("g|video.shader" to "crt", PersonalSettingsMigration.DONE to "1"), out)
        assertEquals(0, copied)
    }
}
