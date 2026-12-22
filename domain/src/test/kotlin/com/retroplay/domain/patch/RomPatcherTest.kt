package com.retroplay.domain.patch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Patches gerados para o teste (dados sintéticos, nenhum jogo): o alvo troca um texto, ganha
 * um trecho repetido, um bloco copiado de outro lugar e 1 KB a mais no fim. O .xdelta foi feito
 * com o próprio xdelta3.
 */
class RomPatcherTest {

    private fun res(name: String) = javaClass.getResourceAsStream("/patch/$name")!!.use { it.readBytes() }
    private val source = res("source.bin")
    private val target = res("target.bin")

    private fun reason(block: () -> Unit): PatchException.Reason? =
        try { block(); null } catch (e: PatchException) { e.reason }

    @Test
    fun os_quatro_formatos_chegam_no_mesmo_jogo() {
        for ((f, name) in listOf(PatchFormat.IPS to "game.ips", PatchFormat.UPS to "game.ups", PatchFormat.BPS to "game.bps", PatchFormat.XDELTA to "game.xdelta")) {
            val out = try { RomPatcher.apply(f, source, res(name)) } catch (e: PatchException) { throw AssertionError("$name: ${e.message}") }
            assertArrayEquals(name, target, out)
        }
    }

    @Test
    fun patch_de_outra_versao_do_jogo_e_avisado() {
        val other = res("other.bin")
        assertEquals(PatchException.Reason.WRONG_GAME, reason { RomPatcher.apply(PatchFormat.BPS, other, res("game.bps")) })
        assertEquals(PatchException.Reason.WRONG_GAME, reason { RomPatcher.apply(PatchFormat.UPS, other, res("game.ups")) })
    }

    @Test
    fun patch_quebrado_ou_sem_suporte() {
        val bps = res("game.bps").copyOf(500)
        assertEquals(PatchException.Reason.CORRUPTED, reason { RomPatcher.apply(PatchFormat.BPS, source, bps) })
        assertEquals(PatchException.Reason.CORRUPTED, reason { RomPatcher.apply(PatchFormat.IPS, source, "PATCH".toByteArray() + byteArrayOf(0, 1)) })
        assertEquals(PatchException.Reason.CORRUPTED, reason { RomPatcher.apply(PatchFormat.XDELTA, source, "nada".toByteArray()) })
        // DJW (compressão própria do xdelta3) não é aberto; LZMA sem o descompactador também não.
        assertEquals(PatchException.Reason.UNSUPPORTED, reason { RomPatcher.apply(PatchFormat.XDELTA, source, res("game-djw.xdelta")) })
        assertEquals(PatchException.Reason.UNSUPPORTED, reason { RomPatcher.apply(PatchFormat.XDELTA, source, res("game-default.xdelta")) })
    }

    @Test
    fun formato_pela_extensao() {
        assertEquals(PatchFormat.XDELTA, PatchFormat.of("Chrono Trigger (PT-BR).xdelta"))
        assertEquals(PatchFormat.IPS, PatchFormat.of("x.IPS"))
        assertNull(PatchFormat.of("x.sfc"))
        assertEquals(listOf("bps", "ups", "ips", "xdelta", "vcdiff"), PatchFormat.ALL_EXTENSIONS)
    }
}
