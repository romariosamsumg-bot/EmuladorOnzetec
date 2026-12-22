package com.retroplay.mobile

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.feature.console.OpeningProgress
import com.retroplay.feature.console.OpeningStep
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk=[35], application=android.app.Application::class,qualifiers="b+pt+BR-w360dp-h780dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenGameScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name:String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots/mobile").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun copyProgressAndCancel() {
        var close = false
        compose.setContent {
            RetroPlayTheme { MobileTheme {
                OpenGameScreen(OpeningProgress(OpeningStep.COPY,"Gran Turismo 4.iso",2_500_000_000L,4_000_000_000L),
                    null,false,{close=true},{})
            } }
        }
        compose.onNodeWithText("62%").assertIsDisplayed()
        compose.onNodeWithText("Gran Turismo 4.iso").assertIsDisplayed()
        capture("importando")
        compose.onNodeWithText("Cancelar importação").performClick()
        compose.runOnIdle { assertTrue(close) }
    }
    @Test @Config(qualifiers="b+pt+BR-w780dp-h360dp-land-xhdpi")
    fun unknownSizeLandscape() {
        compose.setContent { RetroPlayTheme { MobileTheme {
            OpenGameScreen(OpeningProgress(OpeningStep.EXTRACT,"Pacote de jogos.zip",2097152L),
                null,false,{},{})
        } } }
        compose.onNodeWithText("Extraindo arquivo").assertIsDisplayed()
        compose.onNodeWithText("2,0 MB processados").assertIsDisplayed()
        compose.onNodeWithText("%",substring=true).assertDoesNotExist()
        capture("extraindo")
    }
    @Test fun cannotRead() {
        var home = false
        compose.setContent { RetroPlayTheme { MobileTheme {
            OpenGameScreen(OpeningProgress(),"Escolha o arquivo em Adicionar jogos.",false,{},{home=true})
        } } }
        compose.onNodeWithTag("opening_bar").assertDoesNotExist()
        compose.onNodeWithText("Abrir o aplicativo").performClick()
        compose.runOnIdle { assertTrue(home) }
    }
}
