package com.retroplay.feature.remotepad

import com.retroplay.domain.remotepad.RemoteInput
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.game.touch.PadState
import com.retroplay.feature.game.touch.VirtualPadSpec

/**
 * Controle na tela do celular → o que vai para a TV, com as mesmas regras do controle na tela
 * quando o jogo roda no próprio celular: analógicos da tela quando existem; nos consoles com
 * analógico sem analógico na tela, o direcional também move o analógico esquerdo.
 */
object RemotePadMapping {
    private val ANALOG = setOf(SystemRegistry.Ids.NINTENDO_64, SystemRegistry.Ids.PSP, SystemRegistry.Ids.PLAYSTATION_2)

    fun toInput(state: PadState, spec: VirtualPadSpec, system: SystemId): RemoteInput {
        var lx = 0f
        var ly = 0f
        var rx = 0f
        var ry = 0f
        if (spec.dualAnalog || spec.leftAnalog) {
            lx = state.lx; ly = state.ly; rx = state.rx; ry = state.ry
        } else if (system in ANALOG) {
            if (state.kx != 0f || state.ky != 0f) {
                lx = state.kx; ly = state.ky
            } else {
                val d = if (state.dx != 0 && state.dy != 0) 0.7071f else 1f // diagonal: mesmo alcance que reto
                lx = state.dx * d; ly = state.dy * d
            }
        }
        return RemoteInput(state.buttons, state.dx, state.dy, lx, ly, rx, ry, menu = state.menu)
    }
}
