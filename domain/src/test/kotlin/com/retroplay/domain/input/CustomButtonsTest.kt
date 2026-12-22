package com.retroplay.domain.input

import com.retroplay.domain.system.RetroPadButton.A
import com.retroplay.domain.system.RetroPadButton.B
import com.retroplay.domain.system.RetroPadButton.DOWN
import com.retroplay.domain.system.RetroPadButton.RIGHT
import com.retroplay.domain.system.RetroPadButton.Y
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomButtonsTest {
    private val hadouken = CustomButton(
        "cb1", CustomKind.MACRO, 0.7f, 0.4f,
        steps = listOf(MacroStep(setOf(DOWN), 50, 0), MacroStep(setOf(DOWN, RIGHT), 50, 0), MacroStep(setOf(RIGHT, Y), 50, 0)),
        label = "Magia; | 100%",
    )

    @Test
    fun codec_ida_e_volta() {
        val list = listOf(
            CustomButton("cb2", CustomKind.NORMAL, 0.1f, 0.9f, buttons = setOf(A, B)),
            CustomButton("cb3", CustomKind.TURBO, buttons = setOf(B), turboHz = 15),
            CustomButton("cb4", CustomKind.STICK, target = StickTarget.RIGHT),
            hadouken,
            CustomButton("cb5", CustomKind.HOLD), // sem botão: não salva
        )
        val decoded = CustomButtonCodec.decode(CustomButtonCodec.encode(list))
        assertEquals(list.take(4).map { it.id }, decoded.map { it.id })
        assertEquals(hadouken, decoded.first { it.id == "cb1" })
        assertEquals(StickTarget.RIGHT, decoded.first { it.id == "cb4" }.target)
        assertEquals(listOf<CustomButton>(), CustomButtonCodec.decode("lixo;x|y|z"))
        assertEquals("cb6", CustomButton.nextId(list))
    }

    @Test
    fun normal_segurar_e_turbo() {
        val r = CustomButtonRunner()
        val list = listOf(
            CustomButton("cb1", CustomKind.NORMAL, buttons = setOf(A, B)),
            CustomButton("cb2", CustomKind.HOLD, buttons = setOf(Y)),
            CustomButton("cb3", CustomKind.TURBO, buttons = setOf(B), turboHz = 10),
        )
        assertEquals(setOf(A, B), r.update(list, setOf("cb1"), 0))
        assertEquals(emptySet<Any>(), r.update(list, emptySet(), 10))
        // Segurar: toca prende, soltar o dedo continua preso, toca de novo solta.
        assertEquals(setOf(Y), r.update(list, setOf("cb2"), 20))
        assertEquals(setOf(Y), r.update(list, emptySet(), 30))
        assertEquals(emptySet<Any>(), r.update(list, setOf("cb2"), 40))
        r.update(list, emptySet(), 50)
        // Turbo 10/s: 50 ms apertado, 50 ms solto.
        assertEquals(setOf(B), r.update(list, setOf("cb3"), 100))
        assertTrue(r.animating(list, 100))
        assertEquals(emptySet<Any>(), r.update(list, setOf("cb3"), 160))
        assertEquals(setOf(B), r.update(list, setOf("cb3"), 205))
        r.update(list, emptySet(), 220)
        assertFalse(r.animating(list, 220))
    }

    @Test
    fun sequencia_toca_inteira_com_um_toque() {
        val r = CustomButtonRunner()
        val list = listOf(hadouken)
        assertEquals(setOf(DOWN), r.update(list, setOf("cb1"), 1000))
        // Soltou o dedo: a sequência continua.
        assertEquals(setOf(DOWN, RIGHT), r.update(list, emptySet(), 1060))
        assertEquals(setOf(RIGHT, Y), r.update(list, emptySet(), 1120))
        assertTrue(r.animating(list, 1120))
        assertEquals(emptySet<Any>(), r.update(list, emptySet(), 1160))
        assertFalse(r.animating(list, 1160))
        assertEquals(150, hadouken.macroMs)
    }

    @Test
    fun gravador_guarda_o_ritmo_e_junta_botoes() {
        val rec = MacroRecorder()
        rec.tap(DOWN, 0)
        rec.tap(RIGHT, 200)
        rec.together = true
        rec.tap(Y, 210)
        rec.tap(A, 5000) // pausa longa: limitada
        val s = rec.result
        assertEquals(listOf(setOf(DOWN), setOf(RIGHT, Y), setOf(A)), s.map { it.buttons })
        assertEquals(200 - MacroRecorder.HOLD_MS, s[0].gapMs)
        assertEquals(MacroRecorder.MAX_GAP_MS, s[1].gapMs)
        rec.undo()
        assertEquals(2, rec.result.size)
        rec.clear()
        assertTrue(rec.result.isEmpty())
    }
}
