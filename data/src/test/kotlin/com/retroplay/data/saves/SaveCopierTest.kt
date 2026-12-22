package com.retroplay.data.saves

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SaveCopierTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val snes = SystemRegistry.Ids.SNES
    private val rom = "Super Mario World (USA).sfc"

    private fun states(profile: Long) = SaveStateStore(File(tmp.root, "states")).forProfile(profile)

    @Test
    fun `copia states e bateria e substitui o do outro perfil`() {
        val copier = SaveCopier(tmp.root)
        assertFalse(copier.hasSave(1, snes, rom))
        assertEquals(0, copier.copy(1, 2, snes, rom))

        states(1).write(snes, rom, 1, byteArrayOf(1, 2))
        states(1).write(snes, rom, 2, byteArrayOf(3))
        File(tmp.root, "saves/snes").apply { mkdirs() }.resolve("Super Mario World (USA).srm").writeBytes(byteArrayOf(9))
        File(tmp.root, "saves/snes/Outro.srm").writeBytes(byteArrayOf(7))
        // O perfil 2 tinha outro progresso, que vai embora.
        states(2).write(snes, rom, 3, byteArrayOf(5))
        assertTrue(copier.hasSave(1, snes, rom))
        assertTrue(copier.hasSave(2, snes, rom))

        assertTrue(copier.copy(1, 2, snes, rom) >= 3)
        assertArrayEquals(byteArrayOf(1, 2), states(2).read(snes, rom, 1))
        assertArrayEquals(byteArrayOf(3), states(2).read(snes, rom, 2))
        assertEquals(null, states(2).read(snes, rom, 3))
        val p2 = File(tmp.root, "saves/p2/snes")
        assertArrayEquals(byteArrayOf(9), File(p2, "Super Mario World (USA).srm").readBytes())
        assertFalse(File(p2, "Outro.srm").exists())
        // A origem fica intacta.
        assertArrayEquals(byteArrayOf(1, 2), states(1).read(snes, rom, 1))
        assertEquals(0, copier.copy(2, 2, snes, rom))
    }
}
