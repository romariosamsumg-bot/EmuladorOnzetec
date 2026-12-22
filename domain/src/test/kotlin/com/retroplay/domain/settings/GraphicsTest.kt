package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

/** Gráficos Original / Nítido / HD / Retrô e o Automático pela força do aparelho. */
class GraphicsTest {
    private val snes = SystemRegistry.Ids.SNES
    private val n64 = SystemRegistry.Ids.NINTENDO_64
    private val psp = SystemRegistry.Ids.PSP
    private val gba = SystemRegistry.Ids.GBA

    @Test
    fun automatico_pela_forca_do_aparelho() {
        val none = SettingsSnapshot(mapOf("g|video.graphics" to "auto"))
        assertEquals(GraphicsMode.HD, Graphics.resolve(none, snes, null, DeviceTier.HIGH))
        assertEquals(GraphicsMode.SHARP, Graphics.resolve(none, snes, null, DeviceTier.MID))
        assertEquals(GraphicsMode.ORIGINAL, Graphics.resolve(none, snes, null, DeviceTier.LOW))
        // Modo econômico: sempre o mais leve.
        val low = SettingsSnapshot(mapOf("g|${AppSettings.LOW_POWER.key}" to "true"))
        assertEquals(GraphicsMode.ORIGINAL, Graphics.resolve(low, snes, null, DeviceTier.HIGH))
        // Escolhido para o console vale mais que o automático.
        val chosen = SettingsSnapshot(mapOf("s|snes|video.graphics" to "retro"))
        assertEquals(GraphicsMode.RETRO, Graphics.resolve(chosen, snes, null, DeviceTier.HIGH))
    }

    @Test
    fun filtro_de_cada_modo_e_o_avancado_vale_mais() {
        assertEquals("none", Graphics.shader(GraphicsMode.ORIGINAL, snes))
        assertEquals("sharp", Graphics.shader(GraphicsMode.SHARP, snes))
        assertEquals("smooth", Graphics.shader(GraphicsMode.HD, snes))
        assertEquals("sharp", Graphics.shader(GraphicsMode.HD, n64)) // 3D: a resolução já sobe
        assertEquals("crt", Graphics.shader(GraphicsMode.RETRO, snes))
        assertEquals("lcd", Graphics.shader(GraphicsMode.RETRO, gba))
        val manual = SettingsSnapshot(mapOf("s|snes|video.graphics" to "retro", "g|video.shader" to "lcd"))
        assertEquals("lcd", Graphics.shader(manual, snes, null, DeviceTier.MID))
        assertEquals("crt", Graphics.shader(SettingsSnapshot(mapOf("s|snes|video.graphics" to "retro")), snes, null, DeviceTier.MID))
    }

    @Test
    fun resolucao_dos_consoles_3d() {
        fun vars(sys: com.retroplay.domain.system.SystemId, core: String, raw: Map<String, String>, tier: DeviceTier) =
            ConsoleCoreOptions.setup(sys, core, SettingsSnapshot(raw), null, tier = tier).variables
        assertEquals("640x480", vars(n64, "mupen64plus_next_gles3", mapOf("g|video.graphics" to "auto"), DeviceTier.MID)["mupen64plus-43screensize"])
        assertEquals("960x720", vars(n64, "mupen64plus_next_gles3", mapOf("g|video.graphics" to "auto"), DeviceTier.HIGH)["mupen64plus-43screensize"])
        assertEquals("320x240", vars(n64, "parallel_n64", mapOf("s|n64|video.graphics" to "original"), DeviceTier.HIGH)["parallel-n64-screensize"])
        assertEquals("1440x816", vars(psp, "ppsspp", mapOf("g|video.graphics" to "hd"), DeviceTier.LOW)["ppsspp_internal_resolution"])
        assertEquals("480x272", vars(psp, "ppsspp", emptyMap(), DeviceTier.LOW)["ppsspp_internal_resolution"])
        val psx = SystemRegistry.Ids.PLAYSTATION
        assertEquals("enabled", vars(psx, "pcsx_rearmed", mapOf("g|video.graphics" to "auto"), DeviceTier.HIGH)["pcsx_rearmed_neon_enhancement_enable"])
        assertEquals("disabled", vars(psx, "pcsx_rearmed", mapOf("g|video.graphics" to "auto"), DeviceTier.MID)["pcsx_rearmed_neon_enhancement_enable"])
    }

    @Test
    fun destaque_em_multiplos_exatos_nos_jogos_de_pixel() {
        assertEquals(448, Graphics.highlightHeight(Graphics.pixelLines(snes), 480))
        assertEquals(672, Graphics.highlightHeight(Graphics.pixelLines(snes), 720))
        assertEquals(480, Graphics.highlightHeight(Graphics.pixelLines(SystemRegistry.Ids.NES), 480))
        assertEquals(480, Graphics.highlightHeight(Graphics.pixelLines(gba), 480))
        assertEquals(640, Graphics.highlightHeight(Graphics.pixelLines(gba), 720))
        assertEquals(384, Graphics.highlightHeight(Graphics.pixelLines(SystemRegistry.Ids.MASTER_SYSTEM), 480))
        // 3D e fliperama: altura normal.
        assertEquals(0, Graphics.pixelLines(n64))
        assertEquals(720, Graphics.highlightHeight(Graphics.pixelLines(SystemRegistry.Ids.ARCADE), 720))
        // Múltiplo pequeno demais: fica a altura pedida.
        assertEquals(360, Graphics.highlightHeight(224, 360))
    }
}
