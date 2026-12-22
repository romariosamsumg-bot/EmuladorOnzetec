package com.retroplay.domain.profile

import com.retroplay.domain.library.Game
import com.retroplay.domain.library.GameSource
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.library.RomsetStatus
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileStatsTest {

    private fun g(id: Long, title: String, time: Long = 0, count: Int = 0, last: Long? = null, first: Long? = null, fav: Boolean = false, done: Long? = null) = Game(
        id, "/x/$id", GameSource.FILE, 1, "$title.sfc", 1, SystemRegistry.Ids.SNES, title, null, null, null, null, null, null, 0, null, null,
        IdentStatus.IDENTIFIED, RomsetStatus.NOT_APPLICABLE, 0, fav, count, last, id, time, completedAt = done, firstPlayedAt = first,
    )

    @Test
    fun `resumo do perfil`() {
        val s = ProfileStats.of(
            listOf(
                g(1, "Zelda", time = 5_000, count = 2, last = 300, first = 100, done = 50),
                g(2, "Mario", time = 9_000, count = 1, last = 400, first = 200, fav = true, done = 80),
                g(3, "Sonic", time = 5_000, count = 7, last = 500),
                g(4, "Nunca jogado", fav = true),
            ),
        )
        assertEquals(19_000L, s.playTimeMs)
        assertEquals(3, s.gamesPlayed)
        assertEquals(2, s.completedCount)
        assertEquals(2, s.favorites)
        // Por tempo; no empate, por partidas.
        assertEquals(listOf("Mario", "Sonic", "Zelda"), s.mostPlayed.map { it.title })
        assertEquals(listOf("Mario", "Zelda"), s.completed.map { it.title })
        assertEquals(100L, s.playingSince)
    }

    @Test
    fun `perfil novo esta vazio`() {
        val s = ProfileStats.of(listOf(g(1, "Zelda")))
        assertTrue(s.isEmpty)
        assertNull(s.playingSince)
        assertTrue(ProfileStats.EMPTY.isEmpty)
        assertEquals(2, ProfileStats.of((1L..5L).map { g(it, "J$it", time = it, count = 1) }, top = 2).mostPlayed.size)
    }
}
