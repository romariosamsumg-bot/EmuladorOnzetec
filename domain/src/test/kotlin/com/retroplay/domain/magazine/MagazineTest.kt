package com.retroplay.domain.magazine

import com.retroplay.domain.library.Game
import com.retroplay.domain.library.GameSource
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.library.RomsetStatus
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagazineTest {
    private val text = """
        # comentário
        edicao: 1
        mes: Dezembro de 2026
        manchete: b

        === a
        secao: curiosidade
        titulo: Matéria A
        linha: Linha fina A
        ano: 1991
        consoles: megadrive, snes
        jogos: megadrive|Sonic the Hedgehog; snes|Super Mario World; ruim
        fontes: Fonte 1; Fonte 2

        Primeira linha
        continua aqui.

        ## Um subtítulo

        > Um destaque

        Último parágrafo.

        === b
        secao: reportagem
        titulo: Matéria B
        minutos: 7

        Texto.

        - Item um
        - Item dois

        === sem-secao
        titulo: Fora
        
        Texto.

        === sem-texto
        secao: noticia
        titulo: Vazia
    """.trimIndent()

    private fun g(id: Long, title: String, dat: String?, system: SystemId) = Game(
        id, "/x/$title", GameSource.FILE, 1, "$title.bin", 1, system, title, dat, null, null, null, null, null, 0, null, null,
        IdentStatus.IDENTIFIED, RomsetStatus.NOT_APPLICABLE, 0, false, 0, null, 0, 0,
    )

    @Test
    fun le_a_edicao_e_as_materias() {
        val e = MagazineParser.parse(text)
        assertEquals(1, e.number)
        assertEquals("Dezembro de 2026", e.month)
        assertEquals(listOf("a", "b"), e.articles.map { it.id })
        assertEquals("b", e.cover!!.id)
        assertEquals(listOf(MagazineSection.REPORTAGEM, MagazineSection.CURIOSIDADE), e.sections)
        val a = e.article("a")!!
        assertEquals("Linha fina A", a.dek)
        assertEquals(1991, a.year)
        assertEquals(listOf(SystemId("megadrive"), SystemId("snes")), a.systems)
        assertEquals(2, a.games.size)
        assertEquals(listOf("Fonte 1", "Fonte 2"), a.sources)
        assertEquals(
            listOf(
                ArticleBlock.Paragraph("Primeira linha continua aqui."),
                ArticleBlock.Heading("Um subtítulo"),
                ArticleBlock.Quote("Um destaque"),
                ArticleBlock.Paragraph("Último parágrafo."),
            ),
            a.body,
        )
        assertEquals(1, a.minutes)
        assertEquals(7, e.article("b")!!.minutes)
        assertNull(e.article("sem-secao"))
    }

    @Test
    fun manchete_invalida_usa_a_primeira() {
        val e = MagazineParser.parse(text.replace("manchete: b", "manchete: nao-existe"))
        assertEquals("a", e.cover!!.id)
        assertNull(Edition.EMPTY.cover)
    }

    @Test
    fun acha_os_jogos_da_materia_na_biblioteca() {
        val a = MagazineParser.parse(text).article("a")!!
        val mario = g(1, "Super Mario World", "Super Mario World (USA)", SystemRegistry.Ids.SNES)
        val sonicSnes = g(2, "Sonic the Hedgehog", null, SystemRegistry.Ids.SNES)
        val sonic = g(3, "SONIC THE HEDGEHOG [!]", null, SystemRegistry.Ids.MEGA_DRIVE)
        assertEquals(listOf(sonic, mario), MagazineLibrary.owned(a, listOf(mario, sonicSnes, sonic)))
        assertTrue(MagazineLibrary.owned(a, listOf(sonicSnes)).isEmpty())
        val b = MagazineParser.parse(text).article("b")!!
        val order = MagazineLibrary.ownedFirst(listOf(b, a), mapOf("a" to listOf(mario)))
        assertEquals(listOf("a", "b"), order.map { it.id })
    }

    @Test
    fun lista_com_marcadores() {
        val b = MagazineParser.parse(text).article("b")!!
        assertEquals(ArticleBlock.Bullets(listOf("Item um", "Item dois")), b.body.last())
    }

    @Test
    fun nomes_com_the_no_fim_casam() {
        assertEquals(MagazineLibrary.key("The Legend of Zelda: Ocarina of Time"), MagazineLibrary.key("Legend of Zelda, The - Ocarina of Time (USA)"))
        assertEquals(MagazineLibrary.key("E.T. the Extra-Terrestrial"), MagazineLibrary.key("E.T. - The Extra-Terrestrial (USA)"))
    }

    @Test
    fun linha_do_tempo_junta_fatos_e_materias_por_ano() {
        val events = MagazineTimeline.parse(
            """
            # comentário
            1991|Sonic chega ao Mega Drive.
            1983|Crise dos videogames.
            1991|Street Fighter II nos fliperamas.
            ruim
            1990|
            """.trimIndent(),
        )
        assertEquals(3, events.size)
        val years = MagazineTimeline.years(events, MagazineParser.parse(text).articles)
        assertEquals(listOf(1983, 1991), years.map { it.year })
        assertEquals(listOf("Sonic chega ao Mega Drive.", "Street Fighter II nos fliperamas."), years[1].events)
        assertEquals(listOf("a"), years[1].articles.map { it.id })
    }

    @Test
    fun voce_sabia_acha_a_curiosidade_do_jogo() {
        val all = MagazineTrivia.parse(
            """
            # console|jogo|texto|matéria
            snes|Super Mario World|Fato 1|guerra-16-bits
            snes|Super Mario World|Fato 2
            n64|The Legend of Zelda: Ocarina of Time|Fato Zelda
            snes|sem texto|
            """.trimIndent(),
        )
        assertEquals(3, all.size)
        val mario = g(1, "Super Mario World", "Super Mario World (USA)", SystemRegistry.Ids.SNES)
        assertEquals("Fato 1", MagazineTrivia.forGame(all, mario, 0)!!.text)
        assertEquals("guerra-16-bits", MagazineTrivia.forGame(all, mario, 0)!!.articleId)
        assertEquals("Fato 2", MagazineTrivia.forGame(all, mario, 1)!!.text)
        val zelda = g(2, "Legend of Zelda, The - Ocarina of Time", "Legend of Zelda, The - Ocarina of Time (USA)", SystemRegistry.Ids.NINTENDO_64)
        assertEquals("Fato Zelda", MagazineTrivia.forGame(all, zelda, 5)!!.text)
        assertNull(MagazineTrivia.forGame(all, g(3, "Super Mario World", null, SystemRegistry.Ids.NES), 0))
    }
}
