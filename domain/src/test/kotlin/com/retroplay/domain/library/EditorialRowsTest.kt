package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorialRowsTest {

    private fun g(
        id: Long, title: String, system: SystemId = SystemRegistry.Ids.SNES, genre: String? = null, year: String? = null,
        players: Int? = null, played: Long? = null, count: Int = 0, timeMs: Long = 0, completed: Long? = null, thumbs: Int = 1,
    ) = Game(
        id, "/x/$id", GameSource.FILE, 1, "$title.sfc", 1, system, title, null, null, year, null, genre, players, thumbs, null, null,
        IdentStatus.IDENTIFIED, RomsetStatus.NOT_APPLICABLE, 0, false, count, played, id, timeMs, completedAt = completed,
    )

    private val hour = 60 * 60_000L

    private val games = listOf(
        g(1, "Street Fighter II", genre = "Fighting", year = "1992", players = 2, played = 900, count = 5, timeMs = 2 * hour),
        g(2, "Mortal Kombat", genre = "Fighting", year = "1993", players = 2),
        g(3, "Fatal Fury", genre = "Fighting", year = "1992", players = 2, system = SystemRegistry.Ids.MEGA_DRIVE),
        g(4, "Samurai Shodown", genre = "Fighting", year = "1994", players = 2, played = 100, count = 1, timeMs = 40 * 60_000L),
        g(5, "Killer Instinct", genre = "Fighting", year = "1995", players = 2),
        g(6, "Chrono Trigger", genre = "Role-Playing (RPG)", year = "1995", played = 50, count = 2, timeMs = 10 * hour),
        g(7, "Zelda", genre = "Action", year = "1991", played = 40, count = 1, timeMs = 3 * hour, completed = 60),
        g(8, "Tetris", genre = "Puzzle", year = "1989"),
    )

    private fun rows(list: List<Game> = games, day: Long = 3) = EditorialRows.build(list, day)
    private fun row(kind: EditorialKind) = rows().firstOrNull { (it.type as RowType.Editorial).kind == kind }

    @Test
    fun porque_voce_jogou_usa_o_genero_do_ultimo_jogo_e_os_nao_jogados_primeiro() {
        val r = row(EditorialKind.BECAUSE)!!
        assertEquals("Street Fighter II", (r.type as RowType.Editorial).arg)
        assertEquals("ed_because", r.type.key)
        // Não repete o próprio jogo; não jogados primeiro, o mesmo console antes.
        assertEquals(listOf("Killer Instinct", "Mortal Kombat", "Fatal Fury", "Samurai Shodown"), r.games.map { it.title })
    }

    @Test
    fun para_jogar_junto_pede_dois_jogadores_ou_mais() {
        val r = row(EditorialKind.TOGETHER)!!
        assertEquals(5, r.games.size)
        assertEquals("Street Fighter II", r.games.first().title) // o mais jogado primeiro
    }

    @Test
    fun ainda_nao_zerou_tem_tempo_de_jogo_e_nao_foi_zerado() {
        // Só 3 jogos com 30 min ou mais sem zerar: abaixo do mínimo, a fileira não aparece.
        assertNull(row(EditorialKind.NOT_FINISHED))
        val more = games + g(9, "Contra", played = 10, count = 1, timeMs = hour) + g(10, "Metroid", played = 11, count = 1, timeMs = 5 * hour)
        val r = rows(more).first { (it.type as RowType.Editorial).kind == EditorialKind.NOT_FINISHED }
        assertEquals(listOf("Chrono Trigger", "Metroid", "Street Fighter II", "Contra", "Samurai Shodown"), r.games.map { it.title })
        assertFalse(r.games.any { it.title == "Zelda" })
    }

    @Test
    fun decadas_com_jogos_suficientes_e_titulo_estavel_no_mesmo_dia() {
        val decades = rows().filter { (it.type as RowType.Editorial).kind == EditorialKind.DECADE }
        assertEquals(listOf("1990"), decades.map { (it.type as RowType.Editorial).arg })
        assertEquals("ed_decade_1990", decades.single().type.key)
        assertEquals(7, decades.single().games.size)
        // Mesma ordem no mesmo dia (não embaralha enquanto o jogador navega).
        assertEquals(rows(day = 3), rows(day = 3))
        assertEquals(1990, EditorialRows.decadeOf("1994-05-21"))
        assertNull(EditorialRows.decadeOf("19xx"))
        assertNull(EditorialRows.decadeOf("1955"))
    }

    @Test
    fun partidas_rapidas_e_ainda_nao_jogados() {
        val quick = row(EditorialKind.QUICK)!!
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L, 8L), quick.games.map { it.id }.toSet())
        val unplayed = row(EditorialKind.UNPLAYED)!!
        assertEquals(setOf(2L, 3L, 5L, 8L), unplayed.games.map { it.id }.toSet())
    }

    @Test
    fun biblioteca_pequena_nao_ganha_fileira_editorial() {
        assertTrue(rows(games.take(3)).isEmpty())
        // E o construtor da Início só as inclui quando pedido.
        assertTrue(HomeRowsBuilder.build(games, SystemRegistry).none { it.type is RowType.Editorial })
        assertTrue(HomeRowsBuilder.build(games, SystemRegistry, editorial = true).any { it.type is RowType.Editorial })
        assertTrue(HomeRowsBuilder.build(games, SystemRegistry, editorial = true).filter { it.type is RowType.Editorial }.all { it.type.group == "editorial" })
    }
}
