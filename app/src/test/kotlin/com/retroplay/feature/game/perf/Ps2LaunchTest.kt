package com.retroplay.feature.game.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class Ps2LaunchTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun cartoes_de_memoria_vao_para_os_saves_do_perfil() {
        val system = tmp.newFolder("system")
        val old = File(system, "pcsx2/memcards").apply { mkdirs() }
        File(old, "Mcd001.ps2").writeText("cartao")
        val perfil1 = tmp.newFolder("saves", "ps2")
        Ps2Launch.linkMemcards(system, perfil1)
        // O cartão antigo foi para o perfil e a pasta do núcleo virou um link.
        assertEquals("cartao", File(perfil1, "memcards/Mcd001.ps2").readText())
        assertTrue(Files.isSymbolicLink(old.toPath()))
        assertEquals("cartao", File(old, "Mcd001.ps2").readText())

        // Outro perfil: o link passa a apontar para os cartões dele (vazios).
        val perfil2 = tmp.newFolder("saves", "p2", "ps2")
        Ps2Launch.linkMemcards(system, perfil2)
        assertTrue(Files.isSymbolicLink(old.toPath()))
        assertEquals(File(perfil2, "memcards").canonicalPath, old.canonicalPath)
        assertEquals(false, File(old, "Mcd001.ps2").exists())
        // E os do perfil 1 continuam lá.
        assertEquals("cartao", File(perfil1, "memcards/Mcd001.ps2").readText())
    }

    @Test
    fun disco_1_de_varios_discos_vira_lista() {
        val games = tmp.newFolder("Jogos")
        val d1 = File(games, "Jogo (USA) (Disc 1).iso").apply { writeText("1") }
        File(games, "Jogo (USA) (Disc 2).iso").writeText("2")
        val single = File(games, "Outro (USA).iso").apply { writeText("x") }
        val cache = tmp.newFolder("cache")
        val m3u = Ps2Launch.discSetPlaylist(d1, cache)!!
        assertEquals("Jogo (USA).m3u", m3u.name)
        assertEquals(
            listOf(d1.absolutePath, File(games, "Jogo (USA) (Disc 2).iso").absolutePath),
            m3u.readLines().filter { it.isNotBlank() },
        )
        assertNull(Ps2Launch.discSetPlaylist(single, cache))
    }
}
