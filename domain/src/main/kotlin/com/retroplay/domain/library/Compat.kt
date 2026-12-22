package com.retroplay.domain.library

import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.CoreDescriptor
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemId

/** Selo de compatibilidade de um jogo. */
enum class CompatLevel(val key: String) {
    PERFECT("perfect"), PLAYABLE("playable"), ISSUES("issues");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/** Linha da lista: o selo e, se houver, o núcleo que roda melhor esse jogo. */
data class CompatEntry(val level: CompatLevel, val core: String? = null)

/** De onde veio o selo mostrado. */
enum class CompatSource { MINE, LIST }

data class CompatBadge(val level: CompatLevel, val source: CompatSource)

/**
 * Lista de compatibilidade (vem com o app: assets/compat.txt). Uma linha por jogo:
 * `console|nome do jogo no banco de dados|perfect/playable/issues|núcleo (opcional)`;
 * linhas com # são comentários. Os selos vêm dos testes e, com o tempo, dos relatos anônimos.
 */
class CompatList(private val entries: Map<String, CompatEntry>) {
    val size: Int get() = entries.size

    fun entry(game: Game): CompatEntry? {
        val system = game.systemId ?: return null
        return listOfNotNull(game.datName, game.title).firstNotNullOfOrNull { entries[key(system, it)] }
    }

    companion object {
        val EMPTY = CompatList(emptyMap())

        fun key(system: SystemId, name: String) = system.value + "/" + SearchMatcher.normalize(name)

        fun parse(text: String): CompatList = CompatList(
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.mapNotNull { line ->
                val p = line.split('|').map { it.trim() }
                if (p.size < 3 || p[0].isEmpty() || p[1].isEmpty()) return@mapNotNull null
                val level = CompatLevel.of(p[2]) ?: return@mapNotNull null
                key(SystemId(p[0]), p[1]) to CompatEntry(level, p.getOrNull(3)?.takeIf { it.isNotEmpty() })
            }.toMap(),
        )
    }
}

object Compat {
    /** O selo: o relato do próprio jogador vale mais que a lista. */
    fun badge(snap: SettingsSnapshot?, game: Game, list: CompatList): CompatBadge? {
        val system = game.systemId ?: return null
        mine(snap, system, game.fileName)?.let { return CompatBadge(it, CompatSource.MINE) }
        return list.entry(game)?.let { CompatBadge(it.level, CompatSource.LIST) }
    }

    fun mine(snap: SettingsSnapshot?, system: SystemId, fileName: String): CompatLevel? =
        CompatLevel.of(snap?.get(AppSettings.COMPAT_MINE, ScopeRef.game(GameKey.of(system, fileName))))

    /**
     * "Com problemas" com o núcleo [current]: o próximo núcleo do console (null = só há um).
     * Volta ao primeiro depois do último, para dar para testar todos.
     */
    fun alternative(system: GameSystem, current: String): CoreDescriptor? {
        if (system.cores.size < 2) return null
        val i = system.cores.indexOfFirst { it.id == current }
        return system.cores[(i + 1).mod(system.cores.size)].takeIf { it.id != current }
    }
}
