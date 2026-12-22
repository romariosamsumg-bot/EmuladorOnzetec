package com.retroplay.domain.settings

/** Fabricante da placa de vídeo do aparelho (pelo nome que o OpenGL informa). */
enum class GpuFamily { ADRENO, MALI, IMMORTALIS, XCLIPSE, POWERVR, OTHER }

/**
 * Peças do aparelho que importam para o PS2.
 * @param gpuRenderer nome da placa de vídeo dado pelo OpenGL (ex.: "Adreno (TM) 740", "Mali-G710 MC10").
 */
data class ChipInfo(val gpuRenderer: String, val ramMb: Long, val cores: Int) {
    val gpu: GpuFamily get() = Ps2Tuning.family(gpuRenderer)
}

/**
 * Quanto o aparelho aguenta de PS2:
 * - [STRONG]: celulares de topo (Snapdragon 865 / Dimensity 9000 para cima): a maioria dos jogos, com nitidez;
 * - [OK]: intermediários bons: boa parte dos jogos, na resolução original;
 * - [WEAK]: o resto: só jogos leves, com tudo no mínimo.
 */
enum class Ps2Class { STRONG, OK, WEAK }

/**
 * Configuração automática do PS2 pelo aparelho. O jogador não precisa entender "EE cycle skip"
 * nem "blending": o app escolhe pelo chip e pela memória, pela "Qualidade do PS2" (Automática,
 * Original, Gráficos ou Levíssimo) e baixa um degrau quando o aparelho esquenta.
 *
 * Valores das opções conferidos no núcleo ARMSX2 do buildbot (opções v2) e no Play!.
 */
object Ps2Tuning {
    val modes = listOf("auto", "original", "enhanced", "maximum", "light")

    fun internalGraphics(quality: String, active: Ps2Class, general: GraphicsMode, limited: Boolean): GraphicsMode =
        when {
            limited || quality == "original" || quality == "light" -> GraphicsMode.ORIGINAL
            quality == "enhanced" || quality == "maximum" -> GraphicsMode.HD
            quality == "auto" && active != Ps2Class.STRONG -> GraphicsMode.ORIGINAL
            else -> general
        }


    fun family(renderer: String): GpuFamily {
        val r = renderer.lowercase()
        return when {
            "adreno" in r -> GpuFamily.ADRENO
            "immortalis" in r -> GpuFamily.IMMORTALIS
            "mali" in r -> GpuFamily.MALI
            "xclipse" in r -> GpuFamily.XCLIPSE
            "powervr" in r -> GpuFamily.POWERVR
            else -> GpuFamily.OTHER
        }
    }

    /** Número do modelo (Adreno 740 → 740; Mali-G710 → 710; Mali-G78 → 78). */
    private fun model(renderer: String): Int? =
        Regex("(?:adreno[^0-9]*|mali-?g|immortalis-?g|xclipse\\s*)(\\d{2,3})", RegexOption.IGNORE_CASE).find(renderer)?.groupValues?.get(1)?.toIntOrNull()

    /** Classe do aparelho pela placa de vídeo, limitada pela memória (PS2 precisa de folga). */
    fun classify(chip: ChipInfo): Ps2Class {
        val n = model(chip.gpuRenderer)
        val byGpu = when (chip.gpu) {
            // Adreno 650 (Snapdragon 865) é o piso dos "fortes"; 7xx: 725/730/740/750; 8xx: 8 Elite.
            GpuFamily.ADRENO -> when {
                n == null -> Ps2Class.OK
                n >= 800 -> Ps2Class.STRONG
                n >= 725 -> Ps2Class.STRONG
                n >= 700 -> Ps2Class.OK
                n >= 650 -> Ps2Class.STRONG
                n >= 620 -> Ps2Class.OK
                else -> Ps2Class.WEAK
            }
            GpuFamily.IMMORTALIS -> Ps2Class.STRONG
            // Mali-G710/G715/G720/G925 (Dimensity 9000+): fortes; G610/G615/G77/G78: médios; o resto fraco.
            GpuFamily.MALI -> when {
                n == null -> Ps2Class.WEAK
                n >= 700 -> Ps2Class.STRONG
                n >= 600 -> Ps2Class.OK
                n in 77..99 -> Ps2Class.OK
                else -> Ps2Class.WEAK
            }
            GpuFamily.XCLIPSE -> Ps2Class.OK
            GpuFamily.POWERVR, GpuFamily.OTHER -> Ps2Class.WEAK
        }
        return when {
            chip.ramMb in 1 until 3_500 || chip.cores in 1 until 6 -> Ps2Class.WEAK
            chip.ramMb in 1 until 5_500 && byGpu == Ps2Class.STRONG -> Ps2Class.OK
            else -> byGpu
        }
    }

    /** Sem saber a placa de vídeo: pela força geral (memória e núcleos). */
    fun fromTier(tier: DeviceTier): Ps2Class = when (tier) {
        DeviceTier.HIGH -> Ps2Class.OK
        DeviceTier.MID -> Ps2Class.WEAK
        DeviceTier.LOW -> Ps2Class.WEAK
    }

    /** Classe em uso: a escolha do jogador vale mais; esquentando, um degrau abaixo. */
    fun effective(detected: Ps2Class, quality: String, lowPower: Boolean, hot: Boolean): Ps2Class {
        val base = when (quality) {
            "light" -> Ps2Class.WEAK
            "balanced", "original" -> Ps2Class.OK
            "beautiful", "enhanced", "maximum" -> Ps2Class.STRONG
            else -> detected
        }
        val cooled = if (hot) down(base) else base
        return if (lowPower) Ps2Class.WEAK else cooled
    }

    fun down(c: Ps2Class) = when (c) {
        Ps2Class.STRONG -> Ps2Class.OK
        else -> Ps2Class.WEAK
    }

    /**
     * Opções do ARMSX2.
     * @param wide "Widescreen real": liga os patches de tela larga do jogo (vale ao abrir o jogo de novo).
     * @param renderer "OpenGL" (o LibretroDroid desenha com OpenGL ES 3) ou "Vulkan".
     */
    fun armsx2(c: Ps2Class, graphics: GraphicsMode, wide: Boolean, renderer: String = "OpenGL"): Map<String, String> = linkedMapOf(
        "armsx2_renderer" to renderer,
        "armsx2_bios" to "auto",
        "armsx2_fast_boot" to "enabled",
        "armsx2_upscale" to upscale(c, graphics),
        "armsx2_blending_accuracy" to "Basic",
        // Sincronizar leituras também no Levíssimo para preservar a composição.
        "armsx2_hw_download_mode" to "Accurate",
        "armsx2_mipmapping" to "enabled",
        "armsx2_trilinear_filtering" to if (c == Ps2Class.STRONG) "Automatic" else "Off",
        "armsx2_anisotropic_filtering" to "0",
        "armsx2_texture_filtering" to "Bilinear (PS2)",
        "armsx2_fxaa" to "disabled",
        "armsx2_dithering" to "Unscaled",
        "armsx2_deinterlacing" to "Automatic",
        "armsx2_ee_cycle_rate" to "100%",
        "armsx2_ee_cycle_skip" to "disabled",
        // O núcleo escolhe a thread VU1 por jogo, respeitando as exceções da base interna.
        "armsx2_vu1_thread" to "auto",
        "armsx2_instant_vu1" to "enabled",
        "armsx2_show_fps" to "disabled",
        "armsx2_widescreen_patches" to if (wide) "enabled" else "disabled",
    )

    /** Resolução interna: o dobro só onde sobra força; 1x nos Gráficos Original/Retrô. */
    fun upscale(c: Ps2Class, graphics: GraphicsMode): String = when {
        graphics == GraphicsMode.ORIGINAL || graphics == GraphicsMode.RETRO -> "1x"
        c == Ps2Class.STRONG -> "2x"
        c == Ps2Class.OK && graphics == GraphicsMode.HD -> "2x"
        else -> "1x"
    }

    /**
     * Vulkan no ARMSX2? [choice] = [ConsoleSettings.PS2_RENDERER]; [supported] = o aparelho tem
     * Vulkan 1.1 com troca de imagem com o OpenGL (Android 10+); [failedBefore] = já falhou neste
     * aparelho nesta versão do app (o "auto" volta para o OpenGL; "vulkan" insiste).
     */
    fun useVulkan(choice: String, supported: Boolean, failedBefore: Boolean): Boolean = when (choice) {
        "opengl" -> false
        "vulkan" -> supported
        else -> supported && !failedBefore
    }

    /** Opções do Play!. */
    fun play(c: Ps2Class, graphics: GraphicsMode): Map<String, String> = linkedMapOf(
        "play_res_multi" to upscale(c, graphics),
        "play_presentation_mode" to "Fit Screen",
    )
}
