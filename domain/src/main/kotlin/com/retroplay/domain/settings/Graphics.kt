package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry

/** Força do aparelho, para escolher os gráficos no modo Automático. */
enum class DeviceTier { LOW, MID, HIGH }

/**
 * Gráficos de um jeito só para todos os consoles:
 * - [ORIGINAL]: como o console mostrava, sem filtro e na resolução original;
 * - [SHARP] (Nítido): pixels quadradinhos sem borrão; nos consoles 3D, o dobro da resolução;
 * - [HD]: nos consoles 3D, resolução bem maior (o triplo); nos 2D, imagem ampliada e lisa;
 * - [RETRO] (Retrô): cara de TV de tubo (ou da tela do portátil), na resolução original.
 */
enum class GraphicsMode(val key: String) {
    ORIGINAL("original"), SHARP("sharp"), HD("hd"), RETRO("retro");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }
    }
}

object Graphics {
    /** Consoles 3D: a resolução interna muda com os gráficos. */
    val THREE_D = setOf(SystemRegistry.Ids.NINTENDO_64, SystemRegistry.Ids.PSP, SystemRegistry.Ids.PLAYSTATION, SystemRegistry.Ids.PLAYSTATION_2)

    /** Portáteis: o Retrô imita a tela de LCD em vez da TV de tubo. */
    val HANDHELD = setOf(SystemRegistry.Ids.GBA, SystemRegistry.Ids.PSP)

    /** Automático pela força do aparelho (no modo econômico, sempre o Original, o mais leve). */
    fun auto(tier: DeviceTier, lowPower: Boolean): GraphicsMode = when {
        lowPower -> GraphicsMode.ORIGINAL
        tier == DeviceTier.HIGH -> GraphicsMode.HD
        tier == DeviceTier.MID -> GraphicsMode.SHARP
        else -> GraphicsMode.ORIGINAL
    }

    /** Gráficos em uso: o escolhido (console/jogo/geral) ou o automático. */
    fun resolve(snap: SettingsSnapshot, system: SystemId, gameKey: String?, tier: DeviceTier): GraphicsMode {
        val low = snap.value(AppSettings.LOW_POWER)
        ConsoleSettings.quality(system)?.let { def ->
            if (low) return GraphicsMode.ORIGINAL
            when (snap.value(def, system, gameKey)) {
                "light", "original" -> return GraphicsMode.ORIGINAL
                "enhanced", "maximum" -> return GraphicsMode.HD
            }
        }
        GraphicsMode.of(snap.value(AppSettings.GRAPHICS, system, gameKey))?.let { return it }
        return auto(tier, low)
    }

    /** Filtro de imagem de cada modo ("none", "sharp", "smooth", "crt", "tv", "lcd"); [tvRoom] = TV da sala no Retrô. */
    fun shader(mode: GraphicsMode, system: SystemId, tvRoom: Boolean = false): String = when (mode) {
        GraphicsMode.ORIGINAL -> "none"
        GraphicsMode.SHARP -> "sharp"
        // Nos 3D a resolução já sobe; nos 2D a imagem fica ampliada e lisa.
        GraphicsMode.HD -> if (system in THREE_D) "sharp" else "smooth"
        GraphicsMode.RETRO -> if (system in HANDHELD) "lcd" else if (tvRoom) "tv" else "crt"
    }

    /** Filtro final: o "Filtro de imagem" avançado, se escolhido, vale mais que os gráficos. */
    fun shader(snap: SettingsSnapshot, system: SystemId, gameKey: String?, tier: DeviceTier): String =
        if (ConsoleSettings.quality(system)?.let { snap.value(it, system, gameKey) } == "light") "none" else
        snap.value(AppSettings.SHADER, system, gameKey).takeIf { it != "auto" } ?: shader(resolve(snap, system, gameKey, tier), system, snap.value(AppSettings.TV_ROOM, system, gameKey))

    /** Resolução interna do Nintendo 64 (largura x altura). */
    fun n64Size(mode: GraphicsMode): String = when (mode) {
        GraphicsMode.HD -> "960x720"
        GraphicsMode.SHARP -> "640x480"
        else -> "320x240"
    }

    /** Resolução interna do PSP (1x, 2x, 3x). */
    fun pspSize(mode: GraphicsMode): String = when (mode) {
        GraphicsMode.HD -> "1440x816"
        GraphicsMode.SHARP -> "960x544"
        else -> "480x272"
    }

    /**
     * Linhas de imagem dos jogos de pixel de cada console (0 = varia, como no fliperama e no
     * Atari, ou é 3D). Usado no destaque para ampliar em múltiplos exatos.
     */
    fun pixelLines(system: SystemId): Int = when (system) {
        SystemRegistry.Ids.SNES, SystemRegistry.Ids.MEGA_DRIVE -> 224
        SystemRegistry.Ids.NES -> 240
        SystemRegistry.Ids.MASTER_SYSTEM -> 192
        SystemRegistry.Ids.GBA -> 160
        else -> 0
    }

    /**
     * Altura do vídeo de destaque: o maior múltiplo exato de [lines] que cabe em [target]
     * (ex.: Super Nintendo, 224 linhas: 448 no 480p, 672 no 720p), para cada pixel do jogo virar
     * um quadradinho do mesmo tamanho. Sem linhas conhecidas (ou menos de [min]): [target].
     */
    fun highlightHeight(lines: Int, target: Int, min: Int = 360): Int {
        if (lines <= 0) return target
        val h = (target / lines) * lines
        return if (h >= min) h else target
    }
}
