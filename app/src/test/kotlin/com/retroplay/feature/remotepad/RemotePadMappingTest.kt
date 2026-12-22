package com.retroplay.feature.remotepad

import com.retroplay.domain.system.RetroPadButton
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.game.touch.PadState
import com.retroplay.feature.game.touch.VirtualPadSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePadMappingTest {
    @Test
    fun `SNES manda botoes e direcional sem analogico`() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        val input = RemotePadMapping.toInput(PadState(setOf(RetroPadButton.B, RetroPadButton.Y), dx = 1, dy = -1), spec, SystemRegistry.Ids.SNES)
        assertEquals(setOf(RetroPadButton.B, RetroPadButton.Y), input.buttons)
        assertEquals(1, input.dx)
        assertEquals(-1, input.dy)
        assertEquals(0f, input.lx)
        assertEquals(0f, input.ly)
    }

    @Test
    fun `menu do controle vai junto`() {
        val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
        assertTrue(RemotePadMapping.toInput(PadState(menu = true), spec, SystemRegistry.Ids.SNES).menu)
    }

    @Test
    fun `N64 usa o analogico da tela quando existe e o direcional na diagonal nao passa do alcance`() {
        val system = SystemRegistry.byId(SystemRegistry.Ids.NINTENDO_64)!!
        val spec = VirtualPadSpecs.forSystem(system)
        val stick = RemotePadMapping.toInput(PadState(kx = 0.4f, ky = -0.9f, lx = 0.4f, ly = -0.9f), spec, system.id)
        assertEquals(0.4f, stick.lx, 0.001f)
        assertEquals(-0.9f, stick.ly, 0.001f)
        val diag = RemotePadMapping.toInput(PadState(dx = 1, dy = 1), spec, system.id)
        if (!spec.dualAnalog && !spec.leftAnalog) {
            assertEquals(0.7071f, diag.lx, 0.001f)
            assertEquals(0.7071f, diag.ly, 0.001f)
        }
        assertEquals(1, diag.dx)
    }

    @Test
    fun `PS1 com DualShock manda os dois analogicos e sem DualShock nao`() {
        val ds = VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION, dualShock = true)
        assertTrue(ds.dualAnalog)
        assertEquals(listOf(RetroPadButton.L3, RetroPadButton.R3), ds.stickButtons.map { it.retroPad })
        val state = PadState(setOf(RetroPadButton.L3), lx = -1f, ly = 0.5f, rx = 0.25f, ry = -0.75f)
        val input = RemotePadMapping.toInput(state, ds, SystemRegistry.Ids.PLAYSTATION)
        assertEquals(setOf(RetroPadButton.L3), input.buttons)
        assertEquals(-1f, input.lx)
        assertEquals(-0.75f, input.ry)

        val plain = VirtualPadSpecs.forSystem(SystemRegistry.PLAYSTATION)
        assertTrue(!plain.dualAnalog && plain.stickButtons.isEmpty())
        val digital = RemotePadMapping.toInput(state.copy(dx = 1), plain, SystemRegistry.Ids.PLAYSTATION)
        assertEquals(0f, digital.lx)
        assertEquals(1, digital.dx)
    }
}
