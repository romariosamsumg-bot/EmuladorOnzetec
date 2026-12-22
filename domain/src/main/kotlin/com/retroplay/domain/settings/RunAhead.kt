package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry.Ids

/**
 * Resposta instantânea (run-ahead): o jogo roda 1 ou 2 quadros adiantados com o botão de agora e
 * volta ao quadro real, então o botão aparece na tela mais cedo. Custa 2 a 3 vezes o processamento
 * do console, por isso só nos consoles leves (os de 3D e o Arcade ficam de fora).
 */
object RunAhead {
    val SYSTEMS: Set<SystemId> = setOf(Ids.NES, Ids.SNES, Ids.MEGA_DRIVE, Ids.MASTER_SYSTEM, Ids.GBA, Ids.ATARI_2600)

    fun supports(system: SystemId): Boolean = system in SYSTEMS

    /** Quadros adiantados para este jogo (0 = desligada). Jogando em grupo fica desligada. */
    fun frames(system: SystemId, value: String, multiplayer: Boolean): Int =
        if (multiplayer || !supports(system)) 0 else value.toIntOrNull()?.coerceIn(0, 2) ?: 0
}
