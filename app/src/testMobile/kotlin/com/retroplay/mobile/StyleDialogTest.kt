package com.retroplay.mobile

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.R
import com.retroplay.feature.settings.ChoiceDialog
import com.retroplay.core.ui.theme.RetroPlayTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** O pop-up da primeira vez com um jogo de corrida: as duas opções com explicação. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "b+pt+BR-w891dp-h411dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StyleDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun corrida_mostra_as_duas_opcoes_explicadas() {
        var picked: String? = null
        compose.setContent {
            RetroPlayTheme {
                ChoiceDialog(
                    title = stringResource(R.string.style_title_racing),
                    options = listOf("racing" to stringResource(R.string.style_option_racing), "classic" to stringResource(R.string.style_option_classic)),
                    selected = "racing", inheritedLabel = null,
                    onPick = { picked = it }, onDismiss = {},
                    subtitle = stringResource(R.string.style_subtitle),
                    details = mapOf("racing" to stringResource(R.string.preset_racing_desc), "classic" to stringResource(R.string.preset_classic_desc)),
                    preview = { v ->
                        com.retroplay.feature.game.touch.PresetPreview(
                            com.retroplay.domain.input.TouchPreset.of(v), androidx.tv.material3.MaterialTheme.colorScheme.primary,
                            androidx.compose.ui.Modifier.size(width = 128.dp, height = 72.dp).testTag("style_preview_$v"),
                        )
                    },
                )
            }
        }
        compose.waitForIdle()
        if (System.getProperty("retroplay.screenshots") == "true") {
            val bmp = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots/mobile").apply { mkdirs() }
            File(dir, "44_estilo_primeira_vez.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithTag("style_preview_racing", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("style_preview_classic", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("choice_classic").performClick()
        assertEquals("classic", picked)
    }

    @Test
    fun tiro_mostra_o_desenho_de_cada_controle() {
        compose.setContent {
            RetroPlayTheme {
                ChoiceDialog(
                    title = stringResource(R.string.style_title_shooter),
                    options = listOf("shooter" to stringResource(R.string.style_option_shooter), "classic" to stringResource(R.string.style_option_classic)),
                    selected = "shooter", inheritedLabel = null,
                    onPick = {}, onDismiss = {},
                    subtitle = stringResource(R.string.style_subtitle),
                    details = mapOf("shooter" to stringResource(R.string.preset_shooter_desc), "classic" to stringResource(R.string.preset_classic_desc)),
                    preview = { v ->
                        com.retroplay.feature.game.touch.PresetPreview(
                            com.retroplay.domain.input.TouchPreset.of(v), androidx.tv.material3.MaterialTheme.colorScheme.primary,
                            androidx.compose.ui.Modifier.size(width = 128.dp, height = 72.dp).testTag("style_preview_$v"),
                        )
                    },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("style_preview_shooter", useUnmergedTree = true).assertExists()
        if (System.getProperty("retroplay.screenshots") == "true") {
            val bmp = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots/mobile").apply { mkdirs() }
            File(dir, "45_estilo_tiro.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun futebol_mostra_o_desenho_de_cada_controle() {
        compose.setContent {
            RetroPlayTheme {
                ChoiceDialog(
                    title = stringResource(R.string.style_title_soccer),
                    options = listOf("soccer" to stringResource(R.string.style_option_soccer), "classic" to stringResource(R.string.style_option_classic)),
                    selected = "soccer", inheritedLabel = null,
                    onPick = {}, onDismiss = {},
                    subtitle = stringResource(R.string.style_subtitle),
                    details = mapOf("soccer" to stringResource(R.string.preset_soccer_desc), "classic" to stringResource(R.string.preset_classic_desc)),
                    preview = { v ->
                        com.retroplay.feature.game.touch.PresetPreview(
                            com.retroplay.domain.input.TouchPreset.of(v), androidx.tv.material3.MaterialTheme.colorScheme.primary,
                            androidx.compose.ui.Modifier.size(width = 128.dp, height = 72.dp).testTag("style_preview_$v"),
                        )
                    },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("style_preview_soccer", useUnmergedTree = true).assertExists()
        if (System.getProperty("retroplay.screenshots") == "true") {
            val bmp = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots/mobile").apply { mkdirs() }
            File(dir, "46_estilo_futebol.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
