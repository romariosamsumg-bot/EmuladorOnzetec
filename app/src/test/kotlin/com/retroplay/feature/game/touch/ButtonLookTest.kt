package com.retroplay.feature.game.touch

import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ficha de cada botão: tamanho, formato, transparência e nome. */
class ButtonLookTest {
    private val w = 1200f
    private val h = 540f
    private val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)

    private fun model(looks: Map<String, ButtonLook>) = VirtualPadModel(spec, w, h, looks = looks)

    @Test
    fun codec_ida_e_volta_com_nome_com_acento_e_simbolos() {
        val looks = mapOf(
            "A" to ButtonLook(scale = 1.3f, shape = ButtonShape.SQUARE, alpha = 0.5f, text = "CHUTE / CARRINHO"),
            "dpad" to ButtonLook(scale = 0.8f),
            "L" to ButtonLook(text = "Ação;,:=%"),
            "B" to ButtonLook(), // padrão não é salvo
        )
        val raw = ButtonLookCodec.encode(looks)
        assertTrue(raw, "B:" !in raw)
        assertEquals(looks - "B", ButtonLookCodec.decode(raw))
        // Valores fora do limite e lixo são ignorados.
        assertEquals(mapOf("A" to ButtonLook(scale = 2f, alpha = 0.15f)), ButtonLookCodec.decode("A:s=9,o=0,f=estrela;:x;Z:"))
    }

    @Test
    fun tamanho_formato_transparencia_e_nome_mudam_o_botao() {
        val base = model(emptyMap()).all.first { it.id == "A" }
        val a = model(mapOf("A" to ButtonLook(scale = 1.5f, shape = ButtonShape.SQUARE, alpha = 0.4f, text = "PULO"))).all.first { it.id == "A" }
        assertEquals(base.x, a.x, 0.01f) // mesmo lugar
        assertEquals(PadShape.PILL, a.shape)
        assertEquals(a.width, a.height, 0.01f) // quadrado
        assertEquals(base.width * 0.92f * 1.5f, a.width, 0.01f)
        assertTrue(a.corner != null && a.corner!! < a.width / 2)
        assertEquals(0.4f, a.alpha, 0f)
        assertEquals("PULO", a.text)
        assertEquals("A", a.label) // a cor do console continua pelo nome original
        // Toque vale na área nova (canto do quadrado).
        assertTrue(a.hit(a.x + a.width / 2 - 2f, a.y + a.height / 2 - 2f, 0f))
        // Retângulo e pílula: mais largos que altos; redondo a partir da pílula.
        val rect = model(mapOf("A" to ButtonLook(shape = ButtonShape.RECT))).all.first { it.id == "A" }
        assertTrue(rect.width > rect.height)
        val sel = model(mapOf("Select" to ButtonLook(shape = ButtonShape.CIRCLE))).all.first { it.id == "Select" }
        assertEquals(PadShape.CIRCLE, sel.shape)
        assertEquals(sel.width, sel.height, 0.01f)
        // Duas linhas com " / ".
        val two = model(mapOf("A" to ButtonLook(text = "CHUTE / CARRINHO"))).all.first { it.id == "A" }
        assertEquals("CHUTE\nCARRINHO", two.text)
        assertEquals("CHUTE / CARRINHO", ButtonLook.editableText(two.text!!))
    }

    @Test
    fun direcional_so_muda_tamanho_e_transparencia() {
        val base = model(emptyMap()).dpad
        val d = model(mapOf("dpad" to ButtonLook(scale = 1.2f, shape = ButtonShape.SQUARE, alpha = 0.5f, text = "X"))).dpad
        assertEquals(PadShape.CIRCLE, d.shape)
        assertEquals(base.width * 1.2f, d.width, 0.01f)
        assertEquals(0.5f, d.alpha, 0f)
        assertNull(d.text)
        // Setas do direcional crescem junto.
        val arrows = VirtualPadModel(spec, w, h, style = DirectionStyle.ARROWS, looks = mapOf("dpad" to ButtonLook(scale = 1.4f))).all.filter { it.dir != null }
        val arrows0 = VirtualPadModel(spec, w, h, style = DirectionStyle.ARROWS).all.filter { it.dir != null }
        assertTrue(arrows.first().width > arrows0.first().width)
        // O menu nunca muda.
        val menu = model(mapOf("menu" to ButtonLook(scale = 2f, alpha = 0.2f))).all.first { it.id == "menu" }
        assertEquals(1f, menu.alpha, 0f)
        assertEquals(model(emptyMap()).all.first { it.id == "menu" }.width, menu.width, 0f)
    }

    @Test
    fun botao_grande_continua_dentro_da_tela_e_funciona() {
        val m = model(mapOf("A" to ButtonLook(scale = 2f)))
        val a = m.elements.first { it.id == "A" }
        assertTrue(a.x + a.width / 2 <= w && a.y + a.height / 2 <= h)
        assertEquals(setOf(com.retroplay.domain.system.RetroPadButton.A), m.state(listOf(Touch(a.x, a.y))).buttons)
    }
}
