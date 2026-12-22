package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry.Ids
import org.junit.Assert.*
import org.junit.Test

class SonyProfilesTest {
    @Test fun modos_psp_e_ps1_em_540_combinacoes() {
        var count = 0
        for ((sys,core) in listOf(Ids.PSP to "ppsspp", Ids.PLAYSTATION to "pcsx_rearmed")) {
            val def = requireNotNull(ConsoleSettings.quality(sys))
            val game = GameKey.of(sys,"G.bin")
            assertTrue(def in ConsoleSettings.forSystem(sys))
            for (tier in DeviceTier.entries) for (mode in def.options)
            for (style in listOf("auto","original","sharp","hd","retro"))
            for (eco in listOf(false,true)) for (hot in listOf(false,true)) {
                val snap = SettingsSnapshot(mapOf(
                    ScopeRef.game(game).prefix + def.key to mode,
                    ScopeRef.system(sys).prefix + def.key to "original",
                    ScopeRef.Global.prefix + AppSettings.GRAPHICS.key to style,
                    ScopeRef.Global.prefix + AppSettings.SHADER.key to "smooth",
                    ScopeRef.Global.prefix + AppSettings.LOW_POWER.key to eco.toString()))
                assertEquals("original",snap.value(def,sys,"other"))
                assertEquals(mode,snap.value(def,sys,game))
                if (mode=="light") assertEquals("none",Graphics.shader(snap,sys,game,tier))
                val setup = ConsoleCoreOptions.setup(sys,core,snap,game,tier=tier,hot=hot)
                val v = setup.variables
                val low = eco || mode=="light"
                val original = hot || low || mode=="original"
                val auto = GraphicsMode.of(style) ?: Graphics.auto(tier,eco)
                if (sys==Ids.PSP) {
                    val size = when {
                        original -> "480x272"
                        mode=="maximum" -> "1920x1088"
                        mode=="enhanced" -> "1440x816"
                        else -> Graphics.pspSize(auto)
                    }
                    assertEquals(size,v["ppsspp_internal_resolution"])
                    assertEquals("disabled",v["ppsspp_auto_frameskip"])
                    if (low) assertEquals("disabled",v["ppsspp_texture_replacement"])
                    if (!original && mode=="maximum") assertEquals("16x",v["ppsspp_texture_anisotropic_filtering"])
                } else {
                    val doubled = !original && (mode=="maximum" || auto==GraphicsMode.HD)
                    assertEquals(if (doubled) "enabled" else "disabled",v["pcsx_rearmed_neon_enhancement_enable"])
                    assertEquals("disabled",v["pcsx_rearmed_frameskip_type"])
                    assertEquals(PadType.PS1_DUALSHOCK,setup.padType)
                }
                count++
            }
        }
        assertEquals(540,count)
        assertNull(ConsoleSettings.quality(Ids.NINTENDO_64))
    }
}
