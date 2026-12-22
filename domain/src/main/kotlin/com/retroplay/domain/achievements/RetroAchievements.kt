package com.retroplay.domain.achievements

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry.Ids

/**
 * Conquistas do RetroAchievements: quais consoles têm, e a leitura dos textos que o motor nativo
 * devolve (campos separados por \u001F, linhas por \u001E).
 */
object RetroAchievements {
    private const val FIELD = '\u001F'
    private const val LINE = '\u001E'

    /** Número do console no RetroAchievements. PS2 fica de fora (pesado, e o jogo pode abrir sem arquivo de verdade). */
    private val CONSOLES: Map<SystemId, Int> = mapOf(
        Ids.MEGA_DRIVE to 1,
        Ids.NINTENDO_64 to 2,
        Ids.SNES to 3,
        Ids.GBA to 5,
        Ids.NES to 7,
        Ids.MASTER_SYSTEM to 11,
        Ids.PLAYSTATION to 12,
        Ids.ATARI_2600 to 25,
        Ids.ARCADE to 27,
        Ids.PSP to 41,
    )

    /** 0 = este console não tem conquistas no app. */
    fun consoleId(system: SystemId): Int = CONSOLES[system] ?: 0

    fun supports(system: SystemId): Boolean = consoleId(system) != 0

    data class User(val username: String, val token: String, val score: Int, val displayName: String)

    data class Summary(
        val title: String,
        val imageUrl: String,
        val unlocked: Int,
        val total: Int,
        val pointsUnlocked: Int,
        val pointsTotal: Int,
        val gameId: Int,
    )

    data class Achievement(
        val id: Int,
        val title: String,
        val description: String,
        val points: Int,
        val unlocked: Boolean,
        val imageUrl: String,
        val progress: String,
    )

    fun parseUser(raw: String): User? {
        val f = raw.split(FIELD)
        if (f.size < 4 || f[0].isBlank() || f[1].isBlank()) return null
        return User(f[0], f[1], f[2].toIntOrNull() ?: 0, f[3].ifBlank { f[0] })
    }

    fun parseSummary(raw: String): Summary? {
        val f = raw.split(FIELD)
        if (f.size < 7) return null
        val gameId = f[6].toIntOrNull() ?: return null
        if (gameId <= 0) return null
        return Summary(
            title = f[0],
            imageUrl = f[1],
            unlocked = f[2].toIntOrNull() ?: 0,
            total = f[3].toIntOrNull() ?: 0,
            pointsUnlocked = f[4].toIntOrNull() ?: 0,
            pointsTotal = f[5].toIntOrNull() ?: 0,
            gameId = gameId,
        )
    }

    /** Ganhas primeiro (na ordem do motor), depois as que faltam. */
    fun parseList(raw: String): List<Achievement> {
        if (raw.isEmpty()) return emptyList()
        return raw.split(LINE).mapNotNull { line ->
            val f = line.split(FIELD)
            if (f.size < 7) return@mapNotNull null
            Achievement(
                id = f[0].toIntOrNull() ?: return@mapNotNull null,
                title = f[1],
                description = f[2],
                points = f[3].toIntOrNull() ?: 0,
                unlocked = f[4] == "1",
                imageUrl = f[5],
                progress = f[6],
            )
        }.sortedBy { !it.unlocked }
    }

    /** "Beta 1.2.90" -> "1.2.90" (o RetroAchievements pede a versão só com números). */
    fun numericVersion(versionName: String): String =
        Regex("""\d+(\.\d+)*""").find(versionName)?.value ?: "0"

    /** Identificação do app para o servidor: "Onzetec/1.2.90 (Android 15) rcheevos/12.5.0". */
    fun userAgent(versionName: String, androidRelease: String, clause: String): String =
        buildString {
            append("Onzetec/").append(numericVersion(versionName))
            append(" (Android ").append(androidRelease.ifBlank { "?" }).append(')')
            if (clause.isNotBlank()) append(' ').append(clause)
        }
}
