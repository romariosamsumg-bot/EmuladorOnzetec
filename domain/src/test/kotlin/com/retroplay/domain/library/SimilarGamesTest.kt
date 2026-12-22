package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarGamesTest {

    private fun g(
        id: Long, title: String, system: SystemId? = SystemRegistry.Ids.SNES, genre: String? = null, year: String? = null,
        developer: String? = null, players: Int? = null, count: Int = 0, thumbs: Int = 1,
    ) = Game(
        id, "/x/$id", GameSource.FILE, 1, "$title.sfc", 1, system, title, null, null, year, developer, genre, players, thumbs, null, null,
        IdentStatus.IDENTIFIED, RomsetStatus.NOT_APPLICABLE, 0, false, count, null, id, 0,
    )

    private val sf2 = g(1, "Street Fighter II", genre = "Fighting", year = "1992", developer = "Capcom", players = 2)
    private val games = listOf(
        sf2,
        g(2, "Street Fighter Alpha 2", genre = "Fighting", year = "1996", developer = "Capcom Co., Ltd.", players = 2, system = SystemRegistry.Ids.ARCADE),
        g(3, "Mortal Kombat", genre = "Fighting", year = "1993", developer = "Midway", players = 2),
        g(4, "Fatal Fury", genre = "fighting", year = "1992", developer = "SNK", players = 2, system = SystemRegistry.Ids.MEGA_DRIVE),
        g(5, "Mega Man X", genre = "Platform", year = "1993", developer = "Capcom"),
        g(6, "Tetris", genre = "Puzzle", year = "1989", developer = "Nintendo"),
        g(7, "Street Fighter II (Europe)", genre = "Fighting", year = "1992", developer = "Capcom", players = 2),
        g(8, "Sem console", genre = "Fighting", system = null),
    )

    @Test
    fun a_mesma_serie_vem_primeiro_depois_genero_e_empresa() {
        val list = SimilarGames.find(sf2, games).map { it.title }
        // Série + gênero + empresa (o sufixo "Co., Ltd." não atrapalha) > gênero no mesmo console > gênero em outro.
        assertEquals(listOf("Street Fighter Alpha 2", "Mortal Kombat", "Fatal Fury", "Mega Man X"), list)
    }

    @Test
    fun nao_sugere_o_proprio_jogo_nem_outra_copia_nem_jogos_sem_console() {
        val list = SimilarGames.find(sf2, games)
        assertTrue(list.none { it.id == 1L || it.id == 7L || it.id == 8L })
    }

    @Test
    fun precisa_de_algo_forte_em_comum() {
        // Tetris: outro gênero e outra empresa; o mesmo console sozinho não basta.
        assertTrue(SimilarGames.find(sf2, games).none { it.title == "Tetris" })
        assertEquals(emptyList<Game>(), SimilarGames.find(g(9, "Jogo Novo"), games))
    }

    @Test
    fun empate_nao_jogados_e_com_capa_primeiro() {
        val target = g(10, "Alvo", genre = "Puzzle")
        val list = listOf(
            g(11, "A jogado", genre = "Puzzle", count = 3),
            g(12, "B sem capa", genre = "Puzzle", thumbs = 0),
            g(13, "C novo", genre = "Puzzle"),
        )
        assertEquals(listOf("C novo", "B sem capa", "A jogado"), SimilarGames.find(target, list).map { it.title })
    }

    @Test
    fun limite_de_sugestoes() {
        val many = (20L..60L).map { g(it, "Luta $it", genre = "Fighting") }
        assertEquals(SimilarGames.LIMIT, SimilarGames.find(sf2, many).size)
        assertEquals(3, SimilarGames.find(sf2, many, limit = 3).size)
    }

    @Test
    fun chave_da_serie() {
        assertEquals("street fighter", SimilarGames.seriesKey("Street Fighter II: The World Warrior"))
        assertEquals("mega man", SimilarGames.seriesKey("Mega Man X"))
        assertEquals("mega man", SimilarGames.seriesKey("Mega Man 2"))
        assertEquals("legend zelda", SimilarGames.seriesKey("The Legend of Zelda"))
        assertEquals("pokemon", SimilarGames.seriesKey("Pokémon"))
        assertNull(SimilarGames.seriesKey("Pong"))
    }
}
