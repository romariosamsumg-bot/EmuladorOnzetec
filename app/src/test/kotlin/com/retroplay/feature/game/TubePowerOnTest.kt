package com.retroplay.feature.game

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A tela acendendo como TV de tubo: quadros fixos da animação por cima de uma "imagem de jogo". */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "w873dp-h393dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TubePowerOnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun quadros_da_tv_ligando() {
        var progress by androidx.compose.runtime.mutableStateOf(0.1f)
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                // Imagem colorida no lugar do jogo.
                Column(Modifier.fillMaxSize()) {
                    listOf(Color(0xFF3A7BD5), Color(0xFF2ECC71), Color(0xFFF1C40F), Color(0xFFE67E22), Color(0xFF9B59B6)).forEach { c ->
                        Row(Modifier.fillMaxWidth().weight(1f).background(c)) {}
                    }
                }
                androidx.compose.runtime.key(progress) { TubePowerOn(onDone = {}, progress = progress) }
            }
        }
        listOf(0.1f to "tv_ligando_1_ponto", 0.3f to "tv_ligando_2_linha", 0.6f to "tv_ligando_3_abrindo", 0.85f to "tv_ligando_4_fim").forEach { (p, name) ->
            progress = p
            compose.waitForIdle()
            compose.onNodeWithTag("tube_power_on").assertExists()
            screenshot(name)
        }
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots/phone").apply { mkdirs() }
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
