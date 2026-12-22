package com.retroplay.feature.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Formato para redes: jogo grande no centro, fundo desfocado (nunca preto), nome em cima e marca embaixo. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VerticalClipTest {

    @Test
    fun jogo_ocupa_a_largura_toda_e_fica_no_centro() {
        // SNES 4:3 → 720×540 no meio de 720×1280.
        assertEquals(Rect(0, 370, 720, 910), VerticalClip.gameRect(640, 480))
        // Arcade vertical (3:4) não passa de 70% da altura.
        val v = VerticalClip.gameRect(480, 640)
        assertEquals(896, v.height())
        assertEquals(672, v.width())
        assertEquals(640, v.centerY())
        // Fundo: recorte central com o formato 9:16.
        val c = VerticalClip.coverSource(640, 480, 720, 1280)
        assertEquals(480, c.height())
        assertEquals(270, c.width())
        assertEquals(320, c.centerX())
    }

    @Test
    fun quadro_tem_fundo_colorido_jogo_nitido_e_textos() {
        val frame = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 40, 40)) }
        val out = Bitmap.createBitmap(VerticalClip.WIDTH, VerticalClip.HEIGHT, Bitmap.Config.ARGB_8888)
        VerticalClip.Painter("Super Mario World").draw(Canvas(out), frame)
        // Jogo no meio com a cor original.
        assertEquals(Color.rgb(200, 40, 40), out.getPixel(360, 640))
        // Fundo nunca preto: é a própria imagem escurecida.
        val bg = out.getPixel(20, 1200)
        assertNotEquals(Color.BLACK, bg)
        assertTrue(Color.red(bg) > 60)
        // Nome do jogo em cima: há pixels claros (texto branco) na faixa superior.
        assertTrue((0 until 720).any { x -> (150 until 220).any { y -> Color.green(out.getPixel(x, y)) > 200 } })
        if (System.getProperty("retroplay.screenshots") == "true") {
            val dir = File("build/screenshots/mobile").apply { mkdirs() }
            File(dir, "41_formato_vertical.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
