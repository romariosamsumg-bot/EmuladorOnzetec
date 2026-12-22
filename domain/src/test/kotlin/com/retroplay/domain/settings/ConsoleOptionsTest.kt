package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry.Ids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** As chaves e valores foram conferidos nos núcleos reais (tools/cores/list_core_options.py e fonte do FBNeo). */
class ConsoleOptionsTest {

    private fun snap(vararg kv: Pair<String, String>) = SettingsSnapshot(kv.toMap())

    @Test
    fun neo_geo_modo_e_free_play_por_jogo() {
        val empty = ConsoleCoreOptions.setup(Ids.ARCADE, "fbneo", snap(), "arcade/kof98", "kof98")
        assertEquals("MVS_EUR", empty.variables["fbneo-neogeo-mode"])
        assertEquals("Off", empty.variables["fbneo-dipswitch-kof98-Free_play"])

        val s = snap(
            "s|arcade|console.neogeo_mode" to "aes",
            "j|arcade/kof98|console.neogeo_mode" to "unibios",
            "j|arcade/kof98|console.neogeo_freeplay" to "true",
        )
        val kof = ConsoleCoreOptions.setup(Ids.ARCADE, "fbneo", s, "arcade/kof98", "kof98")
        assertEquals("UNIBIOS", kof.variables["fbneo-neogeo-mode"])
        assertEquals("On", kof.variables["fbneo-dipswitch-kof98-Free_play"])
        val mslug = ConsoleCoreOptions.setup(Ids.ARCADE, "fbneo", s, "arcade/mslug", "mslug")
        assertEquals("AES_EUR", mslug.variables["fbneo-neogeo-mode"])
        assertEquals("Off", mslug.variables["fbneo-dipswitch-mslug-Free_play"])
    }

    @Test
    fun mame_2000_pula_aviso_e_pula_quadros_no_modo_economico() {
        val normal = ConsoleCoreOptions.setup(Ids.ARCADE, "mame2000", snap(), null, "sf2")
        assertEquals("enabled", normal.variables["mame2000-skip_disclaimer"])
        assertEquals("disabled", normal.variables["mame2000-frameskip"])
        assertEquals("auto", ConsoleCoreOptions.setup(Ids.ARCADE, "mame2000", snap("g|video.low_power" to "true"), null, "sf2").variables["mame2000-frameskip"])
        // As opções do FBNeo não vão para o MAME.
        assertTrue(normal.variables.keys.none { it.startsWith("fbneo") })
    }

    @Test
    fun mega_drive_seis_botoes_e_regiao_nos_dois_nucleos() {
        val s = snap("s|megadrive|console.md_pad" to "3", "s|megadrive|console.md_region" to "ntsc-j")
        val gpgx = ConsoleCoreOptions.setup(Ids.MEGA_DRIVE, "genesis_plus_gx", s, null)
        assertEquals(PadType.MD_3_BUTTON, gpgx.padType)
        assertEquals("ntsc-j", gpgx.variables["genesis_plus_gx_region_detect"])
        val pico = ConsoleCoreOptions.setup(Ids.MEGA_DRIVE, "picodrive", s, null)
        assertNull(pico.padType)
        assertEquals("3 button pad", pico.variables["picodrive_input1"])
        assertEquals("Japan NTSC", pico.variables["picodrive_region"])
        // Padrão: 6 botões, região automática.
        val def = ConsoleCoreOptions.setup(Ids.MEGA_DRIVE, "genesis_plus_gx", snap(), null)
        assertEquals(PadType.MD_6_BUTTON, def.padType)
        assertEquals("auto", def.variables["genesis_plus_gx_region_detect"])
        assertEquals(513, ConsoleCoreOptions.padFallbackId(PadType.MD_6_BUTTON))
    }

    @Test
    fun master_system_fm_e_snes_slowdown() {
        assertEquals("enabled", ConsoleCoreOptions.setup(Ids.MASTER_SYSTEM, "genesis_plus_gx", snap(), null).variables["genesis_plus_gx_ym2413"])
        val off = snap("s|mastersystem|console.sms_fm" to "false")
        assertEquals("disabled", ConsoleCoreOptions.setup(Ids.MASTER_SYSTEM, "genesis_plus_gx", off, null).variables["genesis_plus_gx_ym2413"])
        assertEquals("off", ConsoleCoreOptions.setup(Ids.MASTER_SYSTEM, "picodrive", off, null).variables["picodrive_smsfm"])
        // Master System não recebe opções de Mega Drive mesmo usando o mesmo núcleo.
        assertTrue(ConsoleCoreOptions.setup(Ids.MASTER_SYSTEM, "genesis_plus_gx", snap(), null).variables.keys.none { it.contains("region") })

        val on = snap("g|console.snes_slowdown" to "true")
        assertEquals("compatible", ConsoleCoreOptions.setup(Ids.SNES, "snes9x2010", on, null).variables["snes9x_2010_overclock_cycles"])
        assertEquals("200%", ConsoleCoreOptions.setup(Ids.SNES, "snes9x", on, null).variables["snes9x_overclock_superfx"])
        assertEquals("disabled", ConsoleCoreOptions.setup(Ids.SNES, "snes9x", snap(), null).variables["snes9x_overclock_cycles"])
    }

    @Test
    fun opcoes_listadas_por_console() {
        assertEquals(listOf(ConsoleSettings.NEOGEO_MODE, ConsoleSettings.NEOGEO_FREEPLAY), ConsoleSettings.forSystem(Ids.ARCADE))
        assertEquals(listOf(ConsoleSettings.SMS_FM), ConsoleSettings.forSystem(Ids.MASTER_SYSTEM))
    }

    @Test
    fun playstation_recompilador_ligado_e_pula_quadros_no_modo_economico() {
        val normal = ConsoleCoreOptions.setup(Ids.PLAYSTATION, "pcsx_rearmed", snap("g|console.ps1_quality" to "auto"), null).variables
        assertEquals("enabled", normal["pcsx_rearmed_drc"])
        assertEquals("disabled", normal["pcsx_rearmed_show_bios_bootlogo"])
        assertEquals("disabled", normal["pcsx_rearmed_frameskip_type"])
        val eco = ConsoleCoreOptions.setup(Ids.PLAYSTATION, "pcsx_rearmed", snap("g|video.low_power" to "true"), null).variables
        assertEquals("disabled", eco["pcsx_rearmed_frameskip_type"])
    }

    /** Chaves e valores conferidos no núcleo (pcsx_rearmed_libretro.so: opções e "standard"/"dualshock"). */
    @Test
    fun playstation_dualshock_por_padrao_com_vibracao_e_botao_analog() {
        assertEquals(listOf(ConsoleSettings.PS1_QUALITY, ConsoleSettings.PS1_PAD), ConsoleSettings.forSystem(Ids.PLAYSTATION))
        val ds = ConsoleCoreOptions.setup(Ids.PLAYSTATION, "pcsx_rearmed", snap(), null)
        assertEquals(PadType.PS1_DUALSHOCK, ds.padType)
        assertEquals("enabled", ds.variables["pcsx_rearmed_vibration"])
        assertEquals("l1+r1+select", ds.variables["pcsx_rearmed_analog_combo"])
        assertEquals("dualshock", ConsoleCoreOptions.padDescription(PadType.PS1_DUALSHOCK))
        assertEquals(517, ConsoleCoreOptions.padFallbackId(PadType.PS1_DUALSHOCK))

        // Um jogo antigo no controle comum; os outros continuam com DualShock.
        val s = snap("j|psx/crash|console.ps1_pad" to "standard")
        val crash = ConsoleCoreOptions.setup(Ids.PLAYSTATION, "pcsx_rearmed", s, "psx/crash")
        assertEquals(PadType.PS1_STANDARD, crash.padType)
        assertEquals("disabled", crash.variables["pcsx_rearmed_vibration"])
        assertEquals(1, ConsoleCoreOptions.padFallbackId(PadType.PS1_STANDARD))
        assertEquals(PadType.PS1_DUALSHOCK, ConsoleCoreOptions.setup(Ids.PLAYSTATION, "pcsx_rearmed", s, "psx/gt").padType)
    }
}
