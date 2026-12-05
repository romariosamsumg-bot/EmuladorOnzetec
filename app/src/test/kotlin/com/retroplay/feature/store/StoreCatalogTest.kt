package com.retroplay.feature.store

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class StoreCatalogTest {
    private val base = "https://exemplo.pages.dev/data/jogos.json"
    private val sha = "a".repeat(64)

    private fun jogo(extra: String = "", without: String? = null): String {
        val fields = linkedMapOf(
            "titulo" to "\"Jogo Exemplo\"", "console" to "\"nes\"", "autor" to "\"Estúdio Fictício\"",
            "licenca" to "\"CC BY 4.0\"", "fonte" to "\"https://autor.exemplo/jogo\"", "url" to "\"../jogos/Jogo Exemplo.nes\"",
            "bytes" to "40976", "sha256" to "\"$sha\"",
        )
        without?.let { fields.remove(it) }
        return "{" + fields.entries.joinToString(",") { "\"${it.key}\":${it.value}" } + extra + "}"
    }

    @Test
    fun le_jogo_completo_e_resolve_enderecos_relativos() {
        val p = StoreCatalog.parse("""{"jogos":[${jogo(",\"capa\":\"capas/x.png\",\"ano\":\"2024\"")}]}""", base, SystemRegistry)!!
        val e = p.entries.single()
        assertEquals("Jogo Exemplo", e.title)
        assertEquals("nes", e.system.value)
        assertEquals("https://exemplo.pages.dev/jogos/Jogo%20Exemplo.nes", e.fileUrl)
        assertEquals("Jogo Exemplo.nes", e.fileName)
        assertEquals("https://exemplo.pages.dev/data/capas/x.png", e.coverUrl)
        assertEquals(40976L, e.sizeBytes)
        assertEquals("nes/Jogo Exemplo.nes", e.id)
    }

    @Test
    fun sem_licenca_fonte_hash_ou_tamanho_o_jogo_nao_aparece() {
        for (field in listOf("licenca", "fonte", "sha256", "bytes", "autor", "url", "console")) {
            val p = StoreCatalog.parse("""{"jogos":[${jogo(without = field)}]}""", base, SystemRegistry)!!
            assertEquals("sem $field", 0, p.entries.size)
            assertEquals(1, p.skipped)
        }
        // Console desconhecido, link sem https e hash inválido também ficam de fora.
        val ruins = listOf(
            jogo().replace("\"nes\"", "\"n64\""),
            jogo().replace("\"../jogos/Jogo Exemplo.nes\"", "\"http://inseguro.exemplo/j.nes\""),
            jogo().replace(sha, "123"),
        )
        assertEquals(0, StoreCatalog.parse("""{"jogos":[${ruins.joinToString(",")}]}""", base, SystemRegistry)!!.entries.size)
    }

    @Test
    fun catalogo_embutido_le_fichas_e_json_invalido_da_erro() {
        val site = File("src/main/assets/store/jogos.json").readText()
        val parsed = StoreCatalog.parse(site, base, SystemRegistry)!!
        val atari = parsed.entries.filter { it.system.value == "atari2600" }
        assertEquals(200, atari.size)
        check(atari.all { !it.genre.isNullOrBlank() && !it.description.isNullOrBlank() })
        val bully = StoreCatalog.parse(site, base, SystemRegistry.withExperimental)!!.entries.first { it.title == "Bully" }
        assertEquals("Rockstar Vancouver", bully.developer)
        assertEquals("Ação e aventura", bully.genre)
        assertNull(StoreCatalog.parse("isto não é json", base, SystemRegistry))
    }

    @Test
    fun jogo_de_ps2_so_aparece_onde_o_ps2_existe() {
        val ps2 = """{"jogos":[${jogo().replace("\"nes\"", "\"ps2\"")}]}"""
        // Celular de 64 bits (com PS2): entra na loja; TV: fica de fora.
        assertEquals("ps2", StoreCatalog.parse(ps2, base, SystemRegistry.withExperimental)!!.entries.single().system.value)
        assertEquals(0, StoreCatalog.parse(ps2, base, SystemRegistry)!!.entries.size)
    }
}
