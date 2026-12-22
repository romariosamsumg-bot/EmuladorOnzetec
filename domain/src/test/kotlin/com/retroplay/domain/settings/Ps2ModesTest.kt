package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.*
import org.junit.Test

class Ps2ModesTest {
    private val sys = SystemRegistry.Ids.PLAYSTATION_2
    private val game = GameKey.of(sys, "A.iso")
    private val def = ConsoleSettings.PS2_QUALITY
    private val local = ScopeRef.game(game).prefix + def.key
    private val console = ScopeRef.system(sys).prefix + def.key
    private val global = ScopeRef.Global.prefix

    @Test fun jogo_independente_e_retorno_ao_padrao() {
        val raw = mapOf(console to "light", local to "auto", global + def.key to "original")
        val snap = SettingsSnapshot(raw)
        assertEquals("auto", snap.value(def, sys, game))
        assertEquals("light", snap.value(def, sys, GameKey.of(sys, "B.chd")))
        assertEquals("light", SettingsSnapshot(raw - local).value(def, sys, game))
        assertEquals("original", SettingsSnapshot(raw - local - console).value(def, sys, game))
        assertEquals("original", SettingsSnapshot().value(def, sys, game))
        assertEquals("light", SettingsSnapshot(raw + (local to "???")).value(def, sys, game))
    }

    @Test fun compatibilidade_de_backups() {
        assertEquals(listOf("auto", "original", "enhanced", "maximum", "light"), Ps2Tuning.modes)
        for (q in Ps2Tuning.modes + listOf("beautiful", "balanced")) assertEquals(q, def.decode(def.encode(q)))
        assertNull(def.decode("other"))
    }

    @Test fun modos_por_jogo_em_1800_combinacoes() {
        var count = 0
        for (tier in DeviceTier.entries) for (chip in Ps2Class.entries)
        for (core in listOf("armsx2","play")) for (quality in Ps2Tuning.modes)
        for (style in listOf("auto","hd","sharp","original","retro"))
        for (eco in listOf(true,false)) for (hot in listOf(true,false)) {
            val snap = SettingsSnapshot(mapOf(local to quality, global + AppSettings.GRAPHICS.key to style,
                global + AppSettings.LOW_POWER.key to eco.toString()))
            val v = ConsoleCoreOptions.setup(sys, core, snap, game, tier=tier, ps2=chip, hot=hot).variables
            val key = if (core == "armsx2") "armsx2_upscale" else "play_res_multi"
            val expected = when {
                hot || eco -> "1x"
                quality == "maximum" -> "4x"
                quality == "enhanced" -> "2x"
                quality != "auto" || chip != Ps2Class.STRONG -> "1x"
                style in listOf("retro","original") || style == "auto" && tier == DeviceTier.LOW -> "1x"
                else -> "2x"
            }
            assertEquals("$core $quality $style $chip $tier $eco $hot", expected, v[key])
            if (core == "armsx2") {
                assertEquals("disabled",v["armsx2_ee_cycle_skip"])
                if (quality == "original" || quality == "enhanced") {
                    assertEquals("100%", v["armsx2_ee_cycle_rate"])
                    if (!hot && !eco) assertEquals("Accurate", v["armsx2_hw_download_mode"])
                }
                if (quality == "light") {
                    assertEquals("100%", v["armsx2_ee_cycle_rate"])
                    assertEquals("enabled", v["armsx2_mipmapping"])
                    assertEquals("Accurate", v["armsx2_hw_download_mode"])
                }
            }
            if (quality == "light" || quality == "original")
                assertNotEquals(Ps2Class.STRONG, ConsoleCoreOptions.ps2Class(snap,game,tier,chip,hot))
            count++
        }
        assertEquals(1800,count)
    }

    @Test fun filtros_e_prioridade_manual() {
        for (q in listOf("light","original")) {
            val snap = SettingsSnapshot(mapOf(local to q))
            assertEquals("none",Graphics.shader(snap,sys,game,DeviceTier.HIGH))
            assertEquals("none",Graphics.shader(snap,sys,"outro",DeviceTier.HIGH))
            val manual = SettingsSnapshot(snap.raw + ((global+AppSettings.SHADER.key) to "smooth"))
            assertEquals(if (q == "light") "none" else "smooth",Graphics.shader(manual,sys,game,DeviceTier.HIGH))
        }
        assertEquals("sharp",Graphics.shader(SettingsSnapshot(mapOf(local to "enhanced")),sys,game,DeviceTier.LOW))
    }

    @Test fun modos_ps2_nao_afetam_psp() {
        for (q in Ps2Tuning.modes) {
            val snap = SettingsSnapshot(mapOf((global + def.key) to q))
            assertEquals(GraphicsMode.ORIGINAL, Graphics.resolve(snap,SystemRegistry.Ids.PSP,"psp/A",DeviceTier.HIGH))
            assertEquals(GraphicsMode.ORIGINAL, Graphics.resolve(snap,SystemRegistry.Ids.PSP,"psp/A",DeviceTier.LOW))
        }
    }
}
