package com.retroplay.feature.store

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
            jogo().replace("\"nes\"", "\"ps2\""),
            jogo().replace("\"../jogos/Jogo Exemplo.nes\"", "\"http://inseguro.exemplo/j.nes\""),
            jogo().replace(sha, "123"),
        )
        assertEquals(0, StoreCatalog.parse("""{"jogos":[${ruins.joinToString(",")}]}""", base, SystemRegistry)!!.entries.size)
    }

    @Test
    fun json_invalido_da_erro() {
        assertNull(StoreCatalog.parse("isto não é json", base, SystemRegistry))
    }

    @Test
    fun jogo_de_ps2_fica_de_fora() {
        val ps2 = """{"jogos":[${jogo().replace("\"nes\"", "\"ps2\"")}]}"""
        assertEquals(0, StoreCatalog.parse(ps2, base, SystemRegistry)!!.entries.size)
    }

    @Test
    fun lojaPs2DisponivelApenasEmArm64Mobile() {
        val payload = java.io.File("src/main/assets/store/jogos.json").readText()
        val arm = StoreCatalog.parse(payload, base, SystemRegistry.withExperimental)!!.entries.filter { it.system.value == "ps2" }
        assertEquals(8, arm.size)
        assertEquals(5, arm.count { it.browserLink })
        assertEquals(3, arm.count { it.archiveSha1 != null })
        assertEquals(0, StoreCatalog.parse(payload, base, SystemRegistry)!!.entries.count { it.system.value == "ps2" })
    }
}
