package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBrowserTest {

    private val snes = SystemRegistry.Ids.SNES
    private val md = SystemRegistry.Ids.MEGA_DRIVE

    private fun g(
        id: Long, system: SystemId, title: String, year: String? = null, genre: String? = null, dev: String? = null,
        fav: Boolean = false, plays: Int = 0,
    ) = Game(
        id = id, uri = "/x/$id", source = GameSource.FILE, folderId = 1, fileName = "$title.bin", sizeBytes = 1,
        systemId = system, title = title, datName = null, region = "USA", year = year, developer = dev, genre = genre, players = null,
        thumbs = 0, thumbName = null, coverOverride = null, status = IdentStatus.IDENTIFIED, romsetStatus = RomsetStatus.NOT_APPLICABLE,
        missingFiles = 0, playCount = plays, lastPlayedAt = null, addedAt = id, playTimeMs = 0, isFavorite = fav,
    )

    private val games = listOf(
        g(1, snes, "Super Mario World", "1990", "Platform", "Nintendo EAD", fav = true, plays = 5),
        g(2, snes, "Street Fighter II Turbo", "1993", "Fighting", "Capcom"),
        g(3, md, "Streets of Rage 2", "1992", "Beat'em Up", "SEGA"),
        g(4, md, "Sonic The Hedgehog", "1991", "Platform", "Sonic Team"),
        g(5, md, "The Revenge of Shinobi", "1989", "Action", "Sega ???"),
        g(6, snes, "3 Ninjas Kick Back", null, null, "bootleg"),
        g(7, snes, "Ácaro Aventura", "1994?", "Shoot'em Up", "Taito Corporation Japan"),
    )
    private val order = listOf(snes, md)

    @Test
    fun ordem_alfabetica_ignora_the_e_acentos_e_tem_indice_de_letras() {
        val page = LibraryBrowser.page(games, LibraryQuery(), order)
        assertEquals(listOf(6L, 7L, 5L, 4L, 2L, 3L, 1L), page.games.map { it.id })
        assertEquals(0, page.letters['#'])
        assertEquals(1, page.letters['A'])
        assertEquals(2, page.letters['R']) // "The Revenge of Shinobi" fica no R
        assertEquals(7, page.total)
    }

    @Test
    fun filtros_se_combinam_entre_dimensoes_e_somam_dentro() {
        val q = LibraryQuery(systems = setOf("snes", "megadrive"), genres = setOf("platform"))
        assertEquals(listOf(4L, 1L), LibraryBrowser.page(games, q, order).games.map { it.id })
        val anos90sega = LibraryQuery(decades = setOf(1990), developers = setOf("Sega"))
        assertEquals(listOf(3L), LibraryBrowser.page(games, anos90sega, order).games.map { it.id })
        val favoritos = LibraryQuery(favorites = true)
        assertEquals(listOf(1L), LibraryBrowser.page(games, favoritos, order).games.map { it.id })
    }

    @Test
    fun contagens_consideram_os_outros_filtros_mas_nao_o_proprio() {
        val page = LibraryBrowser.page(games, LibraryQuery(systems = setOf("megadrive")), order)
        // Consoles: contagem sem o próprio filtro (dá para trocar ou somar consoles).
        assertEquals(listOf(snes to 4, md to 3), page.facets.systems.map { it.value to it.count })
        // Estilos: só dos jogos do Mega Drive.
        assertEquals(mapOf("platform" to 1, "beatemup" to 1, "action" to 1), page.facets.genres.associate { it.value to it.count })
        assertEquals(listOf(1980 to 1, 1990 to 2), page.facets.decades.map { it.value to it.count })
    }

    @Test
    fun sem_informacao_tem_grupo_proprio_e_fica_no_fim() {
        val page = LibraryBrowser.page(games, LibraryQuery(), order)
        assertEquals(LibraryBrowser.UNKNOWN_YEAR, page.facets.decades.last().value)
        assertEquals(LibraryBrowser.UNKNOWN, page.facets.genres.last().value)
        assertEquals(LibraryBrowser.UNKNOWN, page.facets.developers.last().value)
        val semAno = LibraryQuery(decades = setOf(LibraryBrowser.UNKNOWN_YEAR))
        assertEquals(listOf(6L), LibraryBrowser.page(games, semAno, order).games.map { it.id })
    }

    @Test
    fun ordens_por_ano_e_mais_jogados() {
        val novos = LibraryBrowser.page(games, LibraryQuery(sort = LibrarySort.NEWEST), order).games.map { it.id }
        assertEquals(listOf(7L, 2L, 3L, 4L, 1L, 5L, 6L), novos) // sem ano no fim
        val antigos = LibraryBrowser.page(games, LibraryQuery(sort = LibrarySort.OLDEST), order).games.map { it.id }
        assertEquals(listOf(5L, 1L, 4L, 3L, 2L, 7L, 6L), antigos)
        assertEquals(1L, LibraryBrowser.page(games, LibraryQuery(sort = LibrarySort.MOST_PLAYED), order).games.first().id)
        assertTrue(LibraryBrowser.page(games, LibraryQuery(sort = LibrarySort.NEWEST), order).letters.isEmpty())
    }

    @Test
    fun empresas_com_nomes_variados_viram_uma_so() {
        assertEquals("Nintendo", LibraryBrowser.developerName("Nintendo EAD"))
        assertEquals("Nintendo", LibraryBrowser.developerName("Nintendo R&D1"))
        assertEquals("Sega", LibraryBrowser.developerName("SEGA"))
        assertEquals("Sega", LibraryBrowser.developerName("Sega ???"))
        assertEquals("Taito", LibraryBrowser.developerName("Taito Corporation Japan"))
        assertEquals("Capcom", LibraryBrowser.developerName("Capcom Production Studio 2"))
        assertEquals("Konami", LibraryBrowser.developerName("Konami Computer Entertainment Tokyo"))
        assertEquals("Hudson", LibraryBrowser.developerName("Hudson Soft"))
        assertEquals("Midway", LibraryBrowser.developerName("Bally Midway"))
        assertEquals("Ocean", LibraryBrowser.developerName("Ocean Software"))
        assertEquals("Technos", LibraryBrowser.developerName("Technos Japan Corp."))
        assertEquals("Cave", LibraryBrowser.developerName("Cave (AMI license)"))
        assertEquals("Alpha Denshi", LibraryBrowser.developerName("Alpha Denshi Co."))
        assertEquals("Strata", LibraryBrowser.developerName("Strata / Incredible Technologies"))
        assertNull(LibraryBrowser.developerName("bootleg"))
        assertNull(LibraryBrowser.developerName("hack (Paul Goes)"))
        assertNull(LibraryBrowser.developerName(null))
    }

    @Test
    fun ano_e_estilo_do_banco() {
        assertEquals(1994, LibraryBrowser.yearOf("1994?"))
        assertEquals(1979, LibraryBrowser.yearOf("1979-2023"))
        assertEquals(LibraryBrowser.UNKNOWN_YEAR, LibraryBrowser.yearOf("19??"))
        assertEquals("shooter", LibraryBrowser.genreKey("Shoot'em Up"))
        assertEquals("beatemup", LibraryBrowser.genreKey("Beat 'em up"))
        assertEquals("rpg", LibraryBrowser.genreKey("Role-playing (RPG)"))
        assertEquals("board", LibraryBrowser.genreKey("Gambling"))
        assertEquals("other", LibraryBrowser.genreKey("Adult"))
        assertEquals(LibraryBrowser.UNKNOWN, LibraryBrowser.genreKey(null))
    }
}
