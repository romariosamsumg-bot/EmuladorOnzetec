package com.retroplay.data.saves

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SaveBackupsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun srm() = File(tmp.root, "saves/snes/Jogo.srm")

    @Test
    fun `memoria vazia nunca apaga um save com conteudo`() {
        val f = srm()
        assertEquals(SaveBackups.Result.WRITTEN, SaveBackups.write(f, byteArrayOf(1, 2, 3)))
        assertEquals(SaveBackups.Result.KEPT_OLD, SaveBackups.write(f, ByteArray(8)))
        assertEquals(SaveBackups.Result.KEPT_OLD, SaveBackups.write(f, ByteArray(8) { 0xFF.toByte() }))
        assertArrayEquals(byteArrayOf(1, 2, 3), f.readBytes())
        // Sem save anterior, a memória vazia é gravada normalmente (jogo novo).
        val novo = File(tmp.root, "saves/snes/Novo.srm")
        assertEquals(SaveBackups.Result.WRITTEN, SaveBackups.write(novo, ByteArray(4)))
        assertEquals(SaveBackups.Result.EMPTY, SaveBackups.write(novo, ByteArray(0)))
    }

    @Test
    fun `guarda ate tres copias anteriores sem repetir`() {
        val f = srm()
        val t0 = 1_700_000_000_000L
        SaveBackups.write(f, byteArrayOf(1), t0)
        assertEquals(SaveBackups.Result.UNCHANGED, SaveBackups.write(f, byteArrayOf(1), t0))
        assertTrue(SaveBackups.backups(f).isEmpty())
        val step = SaveBackups.BACKUP_EVERY_MS
        SaveBackups.write(f, byteArrayOf(2), t0 + step)
        // Gravação periódica logo em seguida: atualiza o save, mas não gasta outra cópia.
        SaveBackups.write(f, byteArrayOf(3), t0 + step + 30_000)
        assertEquals(listOf(1), SaveBackups.backups(f).map { it.readBytes()[0].toInt() })
        SaveBackups.write(f, byteArrayOf(4), t0 + 2 * step + 30_000)
        SaveBackups.write(f, byteArrayOf(5), t0 + 3 * step + 30_000)
        SaveBackups.write(f, byteArrayOf(6), t0 + 4 * step + 30_000)
        assertArrayEquals(byteArrayOf(6), f.readBytes())
        assertEquals(listOf(5, 4, 3), SaveBackups.backups(f).map { it.readBytes()[0].toInt() })
        // As cópias são arquivos ocultos ao lado do save; o temporário não sobra.
        assertTrue(SaveBackups.backups(f).all { it.name.startsWith(".") })
        assertFalse(File(f.parentFile, ".Jogo.srm.tmp").exists())
    }

    @Test
    fun `save state guarda a versao anterior do slot`() {
        val store = SaveStateStore(tmp.root)
        val snes = SystemRegistry.Ids.SNES
        assertNull(store.readPrevious(snes, "a.sfc", 0))
        store.write(snes, "a.sfc", 0, byteArrayOf(1))
        assertNull(store.readPrevious(snes, "a.sfc", 0))
        store.write(snes, "a.sfc", 0, byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), store.read(snes, "a.sfc", 0))
        assertArrayEquals(byteArrayOf(1), store.readPrevious(snes, "a.sfc", 0))
        // A cópia não aparece como um slot a mais.
        assertEquals(listOf(0), store.list(snes, "a.sfc").map { it.slot })
        store.delete(snes, "a.sfc", 0)
        assertNull(store.readPrevious(snes, "a.sfc", 0))
    }
}
