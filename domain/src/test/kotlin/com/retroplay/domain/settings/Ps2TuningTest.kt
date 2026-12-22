package com.retroplay.domain.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Ps2TuningTest {
    private fun cls(gpu: String, ram: Long = 8_000, cores: Int = 8) = Ps2Tuning.classify(ChipInfo(gpu, ram, cores))

    @Test
    fun familia_pelo_nome_da_placa() {
        assertEquals(GpuFamily.ADRENO, Ps2Tuning.family("Adreno (TM) 740"))
        assertEquals(GpuFamily.MALI, Ps2Tuning.family("Mali-G57 MC2"))
        assertEquals(GpuFamily.IMMORTALIS, Ps2Tuning.family("Immortalis-G715 MC11"))
        assertEquals(GpuFamily.XCLIPSE, Ps2Tuning.family("Samsung Xclipse 920"))
        assertEquals(GpuFamily.POWERVR, Ps2Tuning.family("PowerVR Rogue GE8320"))
        assertEquals(GpuFamily.OTHER, Ps2Tuning.family(""))
    }

    @Test
    fun classe_pela_placa_de_video() {
        assertEquals(Ps2Class.STRONG, cls("Adreno (TM) 740"))
        assertEquals(Ps2Class.STRONG, cls("Adreno (TM) 830"))
        assertEquals(Ps2Class.STRONG, cls("Adreno (TM) 650"))
        assertEquals(Ps2Class.OK, cls("Adreno (TM) 710"))
        assertEquals(Ps2Class.OK, cls("Adreno (TM) 642L"))
        assertEquals(Ps2Class.WEAK, cls("Adreno (TM) 618"))
        assertEquals(Ps2Class.STRONG, cls("Mali-G710 MC10"))
        assertEquals(Ps2Class.OK, cls("Mali-G78 MP14"))
        assertEquals(Ps2Class.OK, cls("Mali-G615 MC2"))
        assertEquals(Ps2Class.WEAK, cls("Mali-G57 MC2"))
        assertEquals(Ps2Class.STRONG, cls("Immortalis-G715 MC11"))
        assertEquals(Ps2Class.OK, cls("Samsung Xclipse 920"))
        assertEquals(Ps2Class.WEAK, cls("PowerVR Rogue GE8320"))
    }

    @Test
    fun pouca_memoria_ou_poucos_nucleos_limitam() {
        assertEquals(Ps2Class.OK, cls("Adreno (TM) 740", ram = 4_000))
        assertEquals(Ps2Class.WEAK, cls("Adreno (TM) 740", ram = 3_000))
        assertEquals(Ps2Class.WEAK, cls("Adreno (TM) 740", cores = 4))
        // Memória desconhecida (0) não rebaixa.
        assertEquals(Ps2Class.STRONG, cls("Adreno (TM) 740", ram = 0, cores = 0))
    }

    @Test
    fun escolha_do_jogador_calor_e_economia() {
        assertEquals(Ps2Class.OK, Ps2Tuning.effective(Ps2Class.OK, "auto", lowPower = false, hot = false))
        assertEquals(Ps2Class.STRONG, Ps2Tuning.effective(Ps2Class.WEAK, "beautiful", lowPower = false, hot = false))
        assertEquals(Ps2Class.WEAK, Ps2Tuning.effective(Ps2Class.STRONG, "light", lowPower = false, hot = false))
        assertEquals(Ps2Class.OK, Ps2Tuning.effective(Ps2Class.STRONG, "auto", lowPower = false, hot = true))
        assertEquals(Ps2Class.WEAK, Ps2Tuning.effective(Ps2Class.OK, "balanced", lowPower = false, hot = true))
        assertEquals(Ps2Class.WEAK, Ps2Tuning.effective(Ps2Class.STRONG, "beautiful", lowPower = true, hot = false))
        assertEquals(Ps2Class.OK, Ps2Tuning.fromTier(DeviceTier.HIGH))
        assertEquals(Ps2Class.WEAK, Ps2Tuning.fromTier(DeviceTier.LOW))
    }

    /** Valores aceitos pelo núcleo ARMSX2 (opções v2 do buildbot). Valor fora da lista o núcleo ignora. */
    private val allowed = mapOf(
        "armsx2_renderer" to setOf("Vulkan", "OpenGL", "Software"),
        "armsx2_upscale" to setOf("1x", "2x", "3x", "4x"),
        "armsx2_blending_accuracy" to setOf("Minimum", "Basic", "Medium", "High", "Full", "Maximum"),
        "armsx2_hw_download_mode" to setOf("Accurate", "Disable Readbacks", "Unsynchronized", "Disabled"),
        "armsx2_ee_cycle_rate" to setOf("50%", "60%", "75%", "100%", "130%", "180%", "300%"),
        "armsx2_ee_cycle_skip" to setOf("disabled", "mild", "moderate", "maximum"),
        "armsx2_mipmapping" to setOf("enabled", "disabled"),
        "armsx2_trilinear_filtering" to setOf("Automatic", "Off", "Trilinear (PS2)", "Trilinear (Forced)"),
        "armsx2_anisotropic_filtering" to setOf("0", "2", "4", "8", "16"),
        "armsx2_texture_filtering" to setOf("Nearest", "Bilinear (Forced)", "Bilinear (PS2)", "Bilinear (Forced excluding sprites)"),
        "armsx2_fxaa" to setOf("disabled", "enabled"),
        "armsx2_dithering" to setOf("Unscaled", "Off", "Scaled"),
        "armsx2_deinterlacing" to setOf("Automatic"),
        "armsx2_vu1_thread" to setOf("auto", "on", "off"),
        "armsx2_instant_vu1" to setOf("enabled", "disabled"),
        "armsx2_fast_boot" to setOf("enabled", "disabled"),
        "armsx2_widescreen_patches" to setOf("disabled", "enabled"),
        "armsx2_show_fps" to setOf("disabled", "enabled"),
        "armsx2_bios" to setOf("auto"),
    )

    @Test
    fun todos_os_valores_existem_no_nucleo() {
        for (c in Ps2Class.values()) for (g in GraphicsMode.values()) for (wide in listOf(false, true)) {
            val vars = Ps2Tuning.armsx2(c, g, wide)
            for ((k, v) in vars) {
                val ok = allowed[k] ?: error("opção desconhecida: $k")
                assertTrue("$k=$v ($c, $g)", v in ok)
            }
            assertTrue(Ps2Tuning.play(c, g)["play_res_multi"] in setOf("1x", "2x", "4x", "8x"))
        }
    }

    @Test
    fun resolucao_original_e_retro_ficam_em_1x() {
        assertEquals("1x", Ps2Tuning.upscale(Ps2Class.STRONG, GraphicsMode.ORIGINAL))
        assertEquals("1x", Ps2Tuning.upscale(Ps2Class.STRONG, GraphicsMode.RETRO))
        assertEquals("2x", Ps2Tuning.upscale(Ps2Class.STRONG, GraphicsMode.SHARP))
        assertEquals("2x", Ps2Tuning.upscale(Ps2Class.OK, GraphicsMode.HD))
        assertEquals("1x", Ps2Tuning.upscale(Ps2Class.OK, GraphicsMode.SHARP))
        assertEquals("1x", Ps2Tuning.upscale(Ps2Class.WEAK, GraphicsMode.HD))
    }

    @Test
    fun vulkan_pela_escolha_aparelho_e_historico() {
        // Automático: Vulkan se o aparelho tem e nunca falhou aqui.
        assertTrue(Ps2Tuning.useVulkan("auto", supported = true, failedBefore = false))
        assertEquals(false, Ps2Tuning.useVulkan("auto", supported = true, failedBefore = true))
        assertEquals(false, Ps2Tuning.useVulkan("auto", supported = false, failedBefore = false))
        // Escolhido à mão: insiste, desde que o aparelho tenha.
        assertTrue(Ps2Tuning.useVulkan("vulkan", supported = true, failedBefore = true))
        assertEquals(false, Ps2Tuning.useVulkan("vulkan", supported = false, failedBefore = false))
        assertEquals(false, Ps2Tuning.useVulkan("opengl", supported = true, failedBefore = false))
        assertEquals("Vulkan", Ps2Tuning.armsx2(Ps2Class.OK, GraphicsMode.SHARP, false, "Vulkan")["armsx2_renderer"])
    }
}
