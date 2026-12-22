package com.retroplay.data.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WikidataGameFactsTest {

    private fun ids(prop: String, vararg q: String) =
        "\"$prop\":[" + q.joinToString(",") { """{"mainsnak":{"datavalue":{"value":{"id":"$it"}}}}""" } + "]"

    private fun entity(id: String, label: String, claims: String) =
        """"$id":{"id":"$id","labels":{"en":{"value":"$label"}},"claims":{$claims}}"""

    private val oot = entity(
        "Q1", "The Legend of Zelda: Ocarina of Time",
        ids("P31", "Q7889") + "," + ids("P400", "Q184839") + "," + ids("P178", "Q2") + "," + ids("P136", "Q3") +
            ""","P577":[{"mainsnak":{"datavalue":{"value":{"time":"+2011-06-16T00:00:00Z"}}}},{"mainsnak":{"datavalue":{"value":{"time":"+1998-11-21T00:00:00Z"}}}}]""",
    )
    private val oot3d = entity("Q9", "The Legend of Zelda: Ocarina of Time", ids("P31", "Q7889") + "," + ids("P400", "Q203597"))
    private val album = entity("Q5", "The Legend of Zelda: Ocarina of Time", ids("P31", "Q482994"))
    private val other = entity("Q6", "The Legend of Zelda: Majora's Mask", ids("P31", "Q7889") + "," + ids("P400", "Q184839"))

    @Test
    fun `escolhe o jogo do console com o mesmo nome e o primeiro ano`() {
        val json = """{"entities":{$album,$oot3d,$other,$oot}}"""
        val p = WikidataGameFacts.pickGame(json, "The Legend of Zelda - Ocarina of Time", WikidataGameFacts.PLATFORMS["n64"])
        assertEquals(WikidataGameFacts.Pick("Q1", "1998", "Q2", "Q3"), p)
    }

    @Test
    fun `nome diferente ou nao jogo nunca vira ficha`() {
        assertNull(WikidataGameFacts.pickGame("""{"entities":{$other,$album}}""", "Ocarina of Time", null))
        assertNull(WikidataGameFacts.pickGame("""{"entities":{}}""", "Zelda", null))
    }

    @Test
    fun `busca, rotulos e genero`() {
        assertEquals("The Legend of Zelda: Ocarina of Time", WikidataGameFacts.searchTitle("The Legend of Zelda - Ocarina of Time (USA)"))
        assertEquals(listOf("Q1", "Q9"), WikidataGameFacts.searchIds("""{"search":[{"id":"Q1"},{"id":"Q9"}]}"""))
        val labels = """{"entities":{"Q2":{"labels":{"en":{"value":"Nintendo EAD"}}},"Q3":{"labels":{"pt-br":{"value":"jogo eletrônico de ação-aventura"},"en":{"value":"action-adventure game"}}}}}"""
        assertEquals(mapOf("Q2" to "Nintendo EAD", "Q3" to "jogo eletrônico de ação-aventura"), WikidataGameFacts.parseLabels(labels, listOf("pt-br", "en")))
        assertEquals("Ação-aventura", WikidataGameFacts.cleanGenre("jogo eletrônico de ação-aventura"))
        assertEquals("Platform game", WikidataGameFacts.cleanGenre("platform game"))
    }

}
