package com.retroplay.feature.game

import android.content.Context
import android.content.Intent
import com.retroplay.domain.system.CoreDescriptor
import com.retroplay.domain.system.GameSystem

/** Abre um jogo na [GameActivity] (processo ":game"). Só passa strings entre processos. */
object GameLauncher {
    const val EXTRA_DISC_RECOVERY = "disc_recovery"
    const val EXTRA_SYSTEM = "system"
    const val EXTRA_CORE = "core"
    const val EXTRA_ROM_PATH = "rom"
    const val EXTRA_TITLE = "title"
    const val EXTRA_FILE_NAME = "file_name"
    const val EXTRA_GAME_ID = "game_id"
    /** Save state a carregar ao abrir (0 = automático, 1–9 = manual; ausente = nenhum). */
    const val EXTRA_LOAD_SLOT = "load_slot"

    /** @param romUri caminho de arquivo ou URI content:// (pendrive/SAF). */
    fun intent(
        context: Context,
        system: GameSystem,
        core: CoreDescriptor,
        romUri: String,
        fileName: String,
        title: String,
        gameId: Long? = null,
        loadSlot: Int? = null,
    ): Intent =
        Intent(context, GameActivity::class.java)
            .putExtra(EXTRA_GAME_ID, gameId ?: -1L)
            .putExtra(EXTRA_LOAD_SLOT, loadSlot ?: -1)
            .putExtra(EXTRA_SYSTEM, system.id.value)
            .putExtra(EXTRA_CORE, core.id)
            .putExtra(EXTRA_ROM_PATH, romUri)
            .putExtra(EXTRA_FILE_NAME, fileName)
            .putExtra(EXTRA_TITLE, title)
}
