package com.retroplay.feature.game.touch

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.ui.components.TvCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Os 11 tipos de direcional na tela: toque → direção, e o desenho de cada um. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "w873dp-h393dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DirectionStyleTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val w = 1200f
    private val h = 540f
    private val spec = VirtualPadSpecs.forSystem(SystemRegistry.SNES)
    private fun model(style: DirectionStyle) = VirtualPadModel(spec, w, h, style = style)

    @Test
    fun padrao_do_console_vira_alavanca_no_fliperama() {
        assertEquals(DirectionStyle.ARCADE, DirectionStyle.resolve("auto", stick = true))
        assertEquals(DirectionStyle.CROSS, DirectionStyle.resolve("auto", stick = false))
        assertEquals(DirectionStyle.TILT, DirectionStyle.resolve("tilt", stick = true))
        assertEquals(11, DirectionStyle.entries.size)
    }

    @Test
    fun cruz_4_direcoes_nao_tem_diagonal() {
        val m = model(DirectionStyle.CROSS4)
        val d = m.dpad
        val diag = m.state(listOf(Touch(d.x + 60f, d.y - 50f)))
        assertTrue((diag.dx == 0) != (diag.dy == 0)) // só um eixo
        val cross = model(DirectionStyle.CROSS).state(listOf(Touch(d.x + 60f, d.y - 50f)))
        assertEquals(1 to -1, cross.dx to cross.dy)
    }

    @Test
    fun setas_e_teclado_numerico() {
        val arrows = model(DirectionStyle.ARROWS)
        val up = arrows.elements.first { it.id == "dir_up" }
        val left = arrows.elements.first { it.id == "dir_left" }
        assertEquals(0 to -1, arrows.state(listOf(Touch(up.x, up.y))).let { it.dx to it.dy })
        // Dois dedos: diagonal.
        assertEquals(-1 to -1, arrows.state(listOf(Touch(up.x, up.y), Touch(left.x, left.y))).let { it.dx to it.dy })
        val pad = model(DirectionStyle.NUMPAD)
        val ne = pad.elements.first { it.dir == (1 to -1) }
        assertEquals(1 to -1, pad.state(listOf(Touch(ne.x, ne.y))).let { it.dx to it.dy })
        // O editor move o grupo inteiro (pelo direcional).
        assertEquals("dpad", pad.elementAt(ne.x, ne.y)?.id)
    }

    @Test
    fun analogico_flutuante_nasce_onde_o_dedo_toca() {
        val m = model(DirectionStyle.FLOATING)
        val s = m.state(listOf(Touch(300f, 300f, startX = 240f, startY = 300f)))
        assertEquals(1 to 0, s.dx to s.dy)
        assertEquals(240f, s.ox)
        assertTrue(s.kx > 0.5f)
        // Fora da metade esquerda não é direcional.
        assertNull(m.state(listOf(Touch(900f, 300f, 840f, 300f))).ox)
    }

    @Test
    fun deslizar_e_analogico() {
        val swipe = model(DirectionStyle.SWIPE).state(listOf(Touch(200f, 400f, startX = 200f, startY = 420f)))
        assertEquals(0 to -1, swipe.dx to swipe.dy)
        val m = model(DirectionStyle.ANALOG)
        val d = m.dpad
        // Área maior: um pouco fora do círculo ainda conta.
        val s = m.state(listOf(Touch(d.x - d.width / 2 - 20f, d.y)))
        assertEquals(-1 to 0, s.dx to s.dy)
        assertNotNull(s)
    }

    @Test
    fun galeria_dos_11_direcionais() {
        val styles = DirectionStyle.entries.filter { it != DirectionStyle.AUTO }
        val dir = File("build/screenshots/direcionais").apply { mkdirs() }
        var current by androidx.compose.runtime.mutableStateOf(styles.first())
        compose.setContent {
            RetroPlayTheme {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1B3A5C), Color(0xFF3B6E3A))))) {
                    TvCanvas { VirtualPadOverlay(spec, 0.8f, Color(0xFFFF7A1A), onState = {}, skin = PadSkins.forSystem(SystemRegistry.Ids.SNES), style = current) }
                }
            }
        }
        styles.forEach { style ->
            compose.runOnUiThread { current = style }
            compose.waitForIdle()
            if (System.getProperty("retroplay.screenshots") == "true") {
                val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
                File(dir, "${style.key}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
