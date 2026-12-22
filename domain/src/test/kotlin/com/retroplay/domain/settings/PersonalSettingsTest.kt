package com.retroplay.domain.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalSettingsTest {

    @Test
    fun `quais preferencias sao de cada perfil`() {
        assertTrue(PersonalSettings.isPersonal("ui.theme"))
        assertTrue(PersonalSettings.isPersonal("ui.music_volume"))
        assertTrue(PersonalSettings.isPersonal("controls.touch_opacity"))
        // Portas, controle do celular e controle remoto são do aparelho, não de quem joga.
        assertFalse(PersonalSettings.isPersonal("controls.ports"))
        assertFalse(PersonalSettings.isPersonal("controls.phone_pad"))
        assertFalse(PersonalSettings.isPersonal("controls.remote"))
        assertFalse(PersonalSettings.isPersonal("video.shader"))
        assertFalse(PersonalSettings.isPersonal("profile.active"))
    }

    @Test
    fun `gravar no global vai para o perfil ativo`() {
        assertEquals("p|3|ui.theme", PersonalSettings.storedKey(ScopeRef.Global, "ui.theme", "3"))
        assertEquals("g|video.shader", PersonalSettings.storedKey(ScopeRef.Global, "video.shader", "3"))
        assertEquals("s|snes|controls.touch_opacity", PersonalSettings.storedKey(ScopeRef(Scope.SYSTEM, "snes"), "controls.touch_opacity", "3"))
        assertEquals("1", PersonalSettings.activeProfile(emptyMap()))
    }

    @Test
    fun `cada perfil le a sua preferencia, com o global antigo de reserva`() {
        val raw = mapOf("g|ui.theme" to "dark", "p|2|ui.theme" to "oled", "g|ui.music" to "false")
        assertEquals("dark", SettingsSnapshot(raw).value(AppSettings.THEME))
        val two = SettingsSnapshot(raw + ("g|profile.active" to "2"))
        assertEquals("oled", two.value(AppSettings.THEME))
        assertEquals(Scope.GLOBAL, two.resolve(AppSettings.THEME).source)
        assertEquals(false, two.value(AppSettings.MUSIC))
        assertEquals(mapOf("ui.theme" to "oled", "ui.music" to "false", "profile.active" to "2"), two.keysIn(ScopeRef.Global))
        assertEquals("dark", SettingsSnapshot(mapOf("p|2|ui.theme" to "oled", "g|profile.active" to "3")).value(AppSettings.THEME))
    }

    @Test
    fun `chave do perfil e reconhecida no backup`() {
        assertEquals(ScopeRef.profile(4) to "ui.theme", SettingsKeys.parse("p|4|ui.theme"))
        assertNull(SettingsKeys.parse("p||ui.theme"))
        assertEquals("p|4|", ScopeRef.profile(4).prefix)
    }
}
