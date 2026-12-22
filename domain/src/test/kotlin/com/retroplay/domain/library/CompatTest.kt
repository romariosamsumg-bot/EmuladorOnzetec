package com.retroplay.domain.library

import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lista de compatibilidade: selo por jogo e o núcleo mais compatível. */
class CompatTest {
    private fun g(title: String, dat: String? = null, file: String = "$title.sfc", system: SystemId = SystemRegistry.Ids.SNES) = Game(
        1, "/x/$file", GameSource.FILE, 1, file, 1, system, title, dat, null, null, null, null, null, 0, null, null,
        IdentStatus.IDENTIFIED, RomsetStatus.NOT_APPLICABLE, 0, false, 0, null, 0, 0,
    )

    private val list = CompatList.parse(
        """
        # comentário
        snes|Jogo Teste (USA)|perfect|snes9x
        megadrive|Outro Jogo|issues
        snes|linha ruim
        snes|Sem Selo|talvez
        """.trimIndent(),
    )

    @Test
    fun le_a_lista_e_acha_pelo_nome_do_banco_ou_titulo() {
        assertEquals(2, list.size)
        // Nome do banco de dados, sem diferenciar maiúsculas/acentos.
        assertEquals(CompatEntry(CompatLevel.PERFECT, "snes9x"), list.entry(g("Qualquer", dat = "JOGO TESTE (USA)")))
        // Sem nome do banco: pelo título.
        assertEquals(CompatEntry(CompatLevel.ISSUES), list.entry(g("Outro Jogo", system = SystemRegistry.Ids.MEGA_DRIVE)))
        // Mesmo nome em outro console não vale.
        assertNull(list.entry(g("Outro Jogo")))
        assertNull(CompatList.EMPTY.entry(g("Jogo Teste (USA)")))
    }

    @Test
    fun o_relato_do_jogador_vale_mais_que_a_lista() {
        val game = g("Jogo", dat = "Jogo Teste (USA)", file = "jogo.sfc")
        assertEquals(CompatBadge(CompatLevel.PERFECT, CompatSource.LIST), Compat.badge(SettingsSnapshot(emptyMap()), game, list))
        val mine = SettingsSnapshot(mapOf("j|snes/jogo|game.compat" to "issues"))
        assertEquals(CompatBadge(CompatLevel.ISSUES, CompatSource.MINE), Compat.badge(mine, game, list))
        // "none" = sem relato: volta a lista.
        assertEquals(CompatSource.LIST, Compat.badge(SettingsSnapshot(mapOf("j|snes/jogo|game.compat" to "none")), game, list)!!.source)
        assertNull(Compat.badge(null, g("Desconhecido"), list))
    }

    @Test
    fun com_problemas_passa_para_o_proximo_nucleo() {
        val snes = SystemRegistry.SNES
        assertEquals("snes9x", Compat.alternative(snes, "snes9x2010")!!.id)
        assertEquals("snes9x2010", Compat.alternative(snes, "snes9x")!!.id)
        // Console com um núcleo só: nada a trocar.
        val one = SystemRegistry.all.first { it.cores.size == 1 }
        assertNull(Compat.alternative(one, one.cores[0].id))
    }
}
