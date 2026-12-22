package com.retroplay.domain.whatsnew

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsNewTest {
    private val text = """
        # comentário
        ## 12 | Beta 1.2
        - Novo para todos
        - [celular] Só no celular
        - [tv] Só na TV
        ## 11 | Beta 1.1
        - [celular] Coisa do celular
        ## 10 | Beta 1.0
        - Antigo
    """.trimIndent()

    @Test
    fun le_por_app() {
        val phone = WhatsNew.parse(text, tv = false)
        assertEquals(listOf(12, 11, 10), phone.map { it.code })
        assertEquals(listOf("Novo para todos", "Só no celular"), phone[0].items)
        assertEquals("Beta 1.2", phone[0].name)
        // Na TV, a 1.1 não tem nada e some.
        val tv = WhatsNew.parse(text, tv = true)
        assertEquals(listOf(12, 10), tv.map { it.code })
        assertEquals(listOf("Novo para todos", "Só na TV"), tv[0].items)
    }

    @Test
    fun quando_mostrar() {
        assertNull(WhatsNew.since(null, freshInstall = true, current = 12))
        assertEquals(11, WhatsNew.since(null, freshInstall = false, current = 12))
        assertEquals(10, WhatsNew.since(10, freshInstall = false, current = 12))
        assertNull(WhatsNew.since(12, freshInstall = false, current = 12))
        assertNull(WhatsNew.since(13, freshInstall = false, current = 12))
    }

    @Test
    fun so_o_que_veio_depois_e_com_limite() {
        val all = WhatsNew.parse(text, tv = false)
        assertEquals(listOf(12, 11), WhatsNew.pending(all, 10, 12).map { it.code })
        assertEquals(listOf(12), WhatsNew.pending(all, 11, 12).map { it.code })
        val many = (1..20).map { Release(it, "v$it", listOf("a", "b", "c")) }
        val shown = WhatsNew.pending(many, 0, 20)
        assertEquals(listOf(20, 19, 18), shown.map { it.code })
        assertEquals(WhatsNew.MAX_ITEMS, shown.sumOf { it.items.size })
    }

    @Test
    fun resumoRealPorAparelho() {
        val asset = java.io.File("../app/src/main/assets/novidades.txt").readText()
        for ((tv, arm) in listOf(false to true, false to false, true to true)) {
            val all = WhatsNew.parse(asset, tv, arm)
            for (previous in listOf(null, 317, 359, 360)) {
                val since = WhatsNew.since(previous, false, 361)!!
                val r = WhatsNew.pending(all, since, 361).single()
                assertEquals("Beta 1.2.48", r.name)
                assertEquals(if (arm && !tv) 4 else 3, r.items.size)
                assertEquals(arm && !tv, r.items.any { "oito jogos" in it })
                assertEquals(tv, r.items.any { "quatro celulares" in it })
                assertEquals(true, r.items.all { "|" in it })
            }
        }
        assertNull(WhatsNew.since(null, true, 361))
        assertNull(WhatsNew.since(361, false, 361))
    }
}
