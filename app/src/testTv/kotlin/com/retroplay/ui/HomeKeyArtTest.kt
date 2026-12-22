package com.retroplay.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.fakes.FakeLibraryRepository.Companion.game
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Collections
import javax.inject.Inject

/** Fundo nítido da Início: tela de título; sem ela, captura do jogo. */
@OptIn(DelicateCoilApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "b+pt+BR-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeKeyArtTest {
    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var library: FakeLibraryRepository

    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Pixel art de mentira (256×224, como a tela de um Super Nintendo). */
    private fun pixelArt(sky: Int, ground: Int): Bitmap = Bitmap.createBitmap(256, 224, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        val p = Paint()
        c.drawColor(sky)
        p.color = ground
        c.drawRect(0f, 176f, 256f, 224f, p)
        p.color = 0xFFFFD040.toInt()
        for (i in 0 until 8) c.drawRect(32f + i * 24, 48f, 48f + i * 24, 64f, p)
        p.color = 0xFFE04020.toInt()
        c.drawRect(112f, 144f, 128f, 176f, p)
    }

    private fun install() {
        val ctx = compose.activity
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(ctx).components {
                add(Interceptor { chain ->
                    val url = chain.request.data.toString()
                    asked += url
                    when {
                        // Este jogo não tem tela de título no acervo: tem de cair na captura.
                        "Named_Titles" in url && "Super%20Mario%20World" in url ->
                            ErrorResult(null, chain.request, IllegalStateException("404"))
                        "Named_Titles" in url -> SuccessResult(pixelArt(0xFF2040A0.toInt(), 0xFF208040.toInt()).asImage(), chain.request)
                        "Named_Snaps" in url -> SuccessResult(pixelArt(0xFF60A0F0.toInt(), 0xFF805020.toInt()).asImage(), chain.request)
                        else -> SuccessResult(pixelArt(0xFFC03030.toInt(), 0xFF202020.toInt()).asImage(), chain.request)
                    }
                })
            }.build(),
        )
    }

    @After fun reset() = SingletonImageLoader.reset()

    @Test
    fun usa_a_tela_de_titulo_e_cai_na_captura_quando_falta() {
        hiltRule.inject()
        install()
        library.games.value = listOf(
            game(1, SystemRegistry.Ids.SNES, "Super Mario World", lastPlayedAt = 5_000, playCount = 4),
            game(2, SystemRegistry.Ids.SNES, "Donkey Kong Country", lastPlayedAt = 4_000),
        )
        compose.waitUntil(8_000) { compose.onAllNodes(hasTestTag("home_key_art"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertTrue(asked.toString(), asked.any { "Named_Titles" in it && "Super%20Mario%20World" in it })
        assertTrue(asked.toString(), asked.any { "Named_Snaps" in it && "Super%20Mario%20World" in it })
        if (System.getProperty("retroplay.screenshots") == "true") {
            val dir = "build/navshots"
            val b = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
            File(dir).mkdirs()
            File(dir, "keyart.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
