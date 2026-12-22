package com.retroplay.domain.settings

import com.retroplay.domain.settings.SettingDef.Bool
import com.retroplay.domain.settings.SettingDef.Choice
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry

/**
 * Opções próprias de cada console, com nomes amigáveis. Valem por console e por jogo e são
 * traduzidas para as variáveis do núcleo em uso por [ConsoleCoreOptions].
 */
object ConsoleSettings {
    /** Neo Geo: MVS (arcade), AES (console doméstico) ou UniBIOS (se estiver na neogeo.zip). */
    val NEOGEO_MODE = Choice("console.neogeo_mode", "mvs", listOf("mvs", "aes", "unibios"), scoped = true)

    /** Neo Geo: jogar sem fichas (DIP "Free play" do MVS). */
    val NEOGEO_FREEPLAY = Bool("console.neogeo_freeplay", false, scoped = true)

    /** Mega Drive: controle de 3 ou 6 botões. */
    val MD_PAD = Choice("console.md_pad", "6", listOf("3", "6"), scoped = true)

    /** Mega Drive: região do console. */
    val MD_REGION = Choice("console.md_region", "auto", listOf("auto", "ntsc-u", "ntsc-j", "pal"), scoped = true)

    /** Master System: som FM (YM2413). */
    val SMS_FM = Bool("console.sms_fm", true, scoped = true)

    /** Super Nintendo: reduzir lentidão (overclock da CPU e do SuperFX). */
    val SNES_REDUCE_SLOWDOWN = Bool("console.snes_slowdown", false, scoped = true)

    /**
     * PlayStation: controle DualShock (dois analógicos, vibração; o jogo liga o modo analógico
     * sozinho e L1+R1+Select troca como o botão Analog do original) ou o comum (só digital,
     * para jogos antigos que estranham o DualShock).
     */
    val PS1_PAD = Choice("console.ps1_pad", "dualshock", listOf("dualshock", "standard"), scoped = true)

    val PSP_QUALITY = Choice("console.psp_quality", "original", Ps2Tuning.modes, scoped = true)
    val PS1_QUALITY = Choice("console.ps1_quality", "original", Ps2Tuning.modes - "enhanced", scoped = true)

    fun quality(system: SystemId): Choice? = when (system) {
        SystemRegistry.Ids.PLAYSTATION -> PS1_QUALITY
        SystemRegistry.Ids.PSP -> PSP_QUALITY
        SystemRegistry.Ids.PLAYSTATION_2 -> PS2_QUALITY
        else -> null
    }

    // Valores antigos continuam válidos nos backups e ajustes da 1.2.53.
    val PS2_QUALITY = Choice("console.ps2_quality", "original", Ps2Tuning.modes + listOf("balanced", "beautiful"), scoped = true)

    /**
     * PlayStation 2 (ARMSX2): motor de vídeo. "auto" = Vulkan onde o aparelho aguenta e ainda não
     * falhou; "vulkan" = sempre que o aparelho tiver; "opengl" = nunca Vulkan. Ver [Ps2Tuning.useVulkan].
     */
    val PS2_RENDERER = Choice("console.ps2_renderer", "auto", listOf("auto", "vulkan", "opengl"), scoped = true)

    fun forSystem(system: SystemId): List<SettingDef<*>> = when (system) {
        SystemRegistry.Ids.ARCADE -> listOf(NEOGEO_MODE, NEOGEO_FREEPLAY)
        SystemRegistry.Ids.MEGA_DRIVE -> listOf(MD_PAD, MD_REGION)
        SystemRegistry.Ids.MASTER_SYSTEM -> listOf(SMS_FM)
        SystemRegistry.Ids.SNES -> listOf(SNES_REDUCE_SLOWDOWN)
        SystemRegistry.Ids.PLAYSTATION -> listOf(PS1_QUALITY, PS1_PAD)
        SystemRegistry.Ids.PSP -> listOf(PSP_QUALITY)
        SystemRegistry.Ids.PLAYSTATION_2 -> listOf(PS2_QUALITY, PS2_RENDERER)
        else -> emptyList()
    }
}

/** Tipo de controle pedido ao núcleo (retro_set_controller_port_device). */
enum class PadType { MD_3_BUTTON, MD_6_BUTTON, PS1_STANDARD, PS1_DUALSHOCK }

/**
 * O que o núcleo recebe ao abrir o jogo: variáveis libretro e, se for o caso, o tipo de controle.
 * As opções de núcleo editadas à mão nas Configurações são aplicadas depois e prevalecem.
 */
data class CoreSetup(val variables: Map<String, String>, val padType: PadType? = null)

object ConsoleCoreOptions {

    /**
     * @param romset nome do romset de arcade (ex.: "kof98"); o free play do FBNeo é um DIP
     *  com o nome do romset na chave.
     * @param tier força do aparelho, para os Gráficos no modo Automático (resolução dos consoles 3D).
     * @param ps2 classe do aparelho para o PS2 (pela placa de vídeo); null = pela força geral.
     * @param hot aparelho esquentando: o PS2 desce um degrau antes de o Android reduzir a velocidade.
     * @param wide "Widescreen real" (patches de tela larga do PS2).
     */
    fun setup(
        system: SystemId,
        coreId: String,
        snap: SettingsSnapshot,
        gameKey: String?,
        romset: String? = null,
        tier: DeviceTier = DeviceTier.MID,
        ps2: Ps2Class? = null,
        hot: Boolean = false,
        wide: Boolean = false,
        vulkan: Boolean = false,
        ps2Hardware: Ps2Class? = ps2,
    ): CoreSetup {
        fun <T : Any> v(def: SettingDef<T>) = snap.value(def, system, gameKey)
        val graphics = Graphics.resolve(snap, system, gameKey, tier)
        val vars = LinkedHashMap<String, String>()
        var pad: PadType? = null
        when (system) {
            SystemRegistry.Ids.ARCADE -> when (coreId) {
                "fbneo" -> {
                    vars["fbneo-neogeo-mode"] = when (v(ConsoleSettings.NEOGEO_MODE)) {
                        "aes" -> "AES_EUR"
                        "unibios" -> "UNIBIOS"
                        else -> "MVS_EUR"
                    }
                    if (romset != null) vars[freePlayKey(romset)] = if (v(ConsoleSettings.NEOGEO_FREEPLAY)) "On" else "Off"
                }
                "mame2000" -> {
                    // Pula o aviso de abertura; no modo econômico, pula quadros quando a TV não dá conta.
                    vars["mame2000-skip_disclaimer"] = "enabled"
                    vars["mame2000-frameskip"] = if (snap.value(AppSettings.LOW_POWER)) "auto" else "disabled"
                }
            }
            SystemRegistry.Ids.MEGA_DRIVE -> {
                val six = v(ConsoleSettings.MD_PAD) == "6"
                val region = v(ConsoleSettings.MD_REGION)
                when (coreId) {
                    "genesis_plus_gx" -> {
                        vars["genesis_plus_gx_region_detect"] = region
                        pad = if (six) PadType.MD_6_BUTTON else PadType.MD_3_BUTTON
                    }
                    "picodrive" -> {
                        vars["picodrive_region"] = when (region) {
                            "ntsc-u" -> "US"
                            "ntsc-j" -> "Japan NTSC"
                            "pal" -> "Europe"
                            else -> "Auto"
                        }
                        val type = if (six) "6 button pad" else "3 button pad"
                        vars["picodrive_input1"] = type
                        vars["picodrive_input2"] = type
                    }
                }
            }
            SystemRegistry.Ids.MASTER_SYSTEM -> {
                val fm = v(ConsoleSettings.SMS_FM)
                when (coreId) {
                    "genesis_plus_gx" -> vars["genesis_plus_gx_ym2413"] = if (fm) "enabled" else "disabled"
                    "picodrive" -> vars["picodrive_smsfm"] = if (fm) "on" else "off"
                }
            }
            SystemRegistry.Ids.SNES -> {
                val reduce = v(ConsoleSettings.SNES_REDUCE_SLOWDOWN)
                when (coreId) {
                    "snes9x2010" -> {
                        vars["snes9x_2010_overclock_cycles"] = if (reduce) "compatible" else "disabled"
                        vars["snes9x_2010_overclock"] = if (reduce) "20 MHz" else "10 MHz (Default)"
                    }
                    "snes9x" -> {
                        vars["snes9x_overclock_cycles"] = if (reduce) "compatible" else "disabled"
                        vars["snes9x_overclock_superfx"] = if (reduce) "200%" else "100%"
                    }
                }
            }
            SystemRegistry.Ids.PLAYSTATION -> if (coreId == "pcsx_rearmed") {
                // Recompilador dinâmico ligado (o que deixa o núcleo leve em ARM) e sem o logo da BIOS.
                vars["pcsx_rearmed_drc"] = "enabled"
                vars["pcsx_rearmed_show_bios_bootlogo"] = "disabled"
                vars["pcsx_rearmed_frameskip_type"] = "disabled"
                // Gráficos HD: dobra a resolução 3D (renderizador NEON).
                vars["pcsx_rearmed_neon_enhancement_enable"] = if (!hot && graphics == GraphicsMode.HD) "enabled" else "disabled"
                // DualShock: vibração do jogo e L1+R1+Select como o botão Analog do controle original.
                val dualShock = v(ConsoleSettings.PS1_PAD) == "dualshock"
                vars["pcsx_rearmed_vibration"] = if (dualShock) "enabled" else "disabled"
                vars["pcsx_rearmed_analog_combo"] = "l1+r1+select"
                pad = if (dualShock) PadType.PS1_DUALSHOCK else PadType.PS1_STANDARD
            }
            // Nintendo 64: o app só oferece OpenGL ES 3 (sem Vulkan). Recompilador dinâmico e
            // resolução dos Gráficos: 320x240 (Original/Retrô), 640x480 (Nítido), 960x720 (HD).
            SystemRegistry.Ids.NINTENDO_64 -> when (coreId) {
                "mupen64plus_next_gles3" -> {
                    vars["mupen64plus-rdp-plugin"] = "gliden64"
                    vars["mupen64plus-rsp-plugin"] = "hle"
                    vars["mupen64plus-cpucore"] = "dynamic_recompiler"
                    vars["mupen64plus-43screensize"] = Graphics.n64Size(graphics)
                }
                "parallel_n64" -> {
                    vars["parallel-n64-gfxplugin"] = "glide64"
                    vars["parallel-n64-cpucore"] = "dynamic_recompiler"
                    vars["parallel-n64-screensize"] = Graphics.n64Size(graphics)
                }
            }
            // PSP: OpenGL, recompilador (JIT) e resolução dos Gráficos (1x, 2x ou 3x); pulo de quadros no modo econômico.
            SystemRegistry.Ids.PSP -> if (coreId == "ppsspp") {
                vars["ppsspp_backend"] = "opengl"
                vars["ppsspp_cpu_core"] = "JIT"
                val profile = v(ConsoleSettings.PSP_QUALITY)
                val low = snap.value(AppSettings.LOW_POWER) || profile == "light"
                val maximum = profile == "maximum" && !low && !hot
                vars["ppsspp_internal_resolution"] = when {
                    low || hot -> "480x272"
                    maximum -> "1920x1088"
                    else -> Graphics.pspSize(graphics)
                }
                vars["ppsspp_texture_anisotropic_filtering"] = if (maximum) "16x" else "disabled"
                vars["ppsspp_texture_replacement"] = "disabled"
                vars["ppsspp_frameskip"] = "disabled"
                vars["ppsspp_auto_frameskip"] = "disabled"
            }
            // PS2: configuração automática pelo aparelho (ver Ps2Tuning).
            SystemRegistry.Ids.PLAYSTATION_2 -> {
                val c = ps2Class(snap, gameKey, tier, ps2, hot)
                val quality = v(ConsoleSettings.PS2_QUALITY)
                // O HD geral (por RAM e núcleos) não pode anular o limite da GPU no PS2.
                val limited = hot || snap.value(AppSettings.LOW_POWER)
                val mode = Ps2Tuning.internalGraphics(quality, c, graphics, limited)
                when (coreId) {
                    "armsx2" -> {
                        vars.putAll(Ps2Tuning.armsx2(c, mode, wide, if (vulkan) "Vulkan" else "OpenGL"))
                    }
                    "play" -> vars.putAll(Ps2Tuning.play(c, mode))
                }
                if (quality == "maximum" && !limited) {
                    when (coreId) {
                        "armsx2" -> {
                            vars["armsx2_upscale"] = "4x"
                            vars["armsx2_anisotropic_filtering"] = "16"
                        }
                        "play" -> vars["play_res_multi"] = "4x"
                    }
                }
            }
        }
        return CoreSetup(vars, pad)
    }

    /** Classe do PS2 em uso (aparelho + Qualidade do PS2 + modo econômico + temperatura). */
    fun ps2Class(snap: SettingsSnapshot, gameKey: String?, tier: DeviceTier, detected: Ps2Class?, hot: Boolean): Ps2Class =
        Ps2Tuning.effective(
            detected ?: Ps2Tuning.fromTier(tier),
            snap.value(ConsoleSettings.PS2_QUALITY, SystemRegistry.Ids.PLAYSTATION_2, gameKey),
            snap.value(AppSettings.LOW_POWER),
            hot,
        )

    /** Chave do DIP "Free play" criada pelo FBNeo: "fbneo-dipswitch-<romset>-Free_play". */
    fun freePlayKey(romset: String) = "fbneo-dipswitch-$romset-Free_play"

    /** Descrição do tipo de controle no genesis_plus_gx (SET_CONTROLLER_INFO) e o id libretro. */
    fun padDescription(type: PadType) = when (type) {
        PadType.MD_3_BUTTON -> "MD Joypad 3 Button"
        PadType.MD_6_BUTTON -> "MD Joypad 6 Button"
        PadType.PS1_STANDARD -> "standard"
        PadType.PS1_DUALSHOCK -> "dualshock"
    }

    /**
     * RETRO_DEVICE_SUBCLASS(JOYPAD, n): 3 botões = 257, 6 botões = 513 (conferido no núcleo).
     * PS1: comum = RETRO_DEVICE_JOYPAD (1); DualShock = RETRO_DEVICE_SUBCLASS(ANALOG, 1) = 517.
     */
    fun padFallbackId(type: PadType) = when (type) {
        PadType.MD_3_BUTTON -> 257
        PadType.MD_6_BUTTON -> 513
        PadType.PS1_STANDARD -> 1
        PadType.PS1_DUALSHOCK -> 517
    }
}
