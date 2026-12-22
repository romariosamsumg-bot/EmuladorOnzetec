package com.retroplay.feature.completed

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** "Eu zerei!": cartão com capa, nome, console, tempo jogado, data e a marca. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "b+pt+BR")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompletedCardTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun textos_do_cartao() {
        val game = FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World")
            .copy(completedAt = 1_765_600_000_000L, playTimeMs = 12 * 3_600_000L + 30 * 60_000L)
        val t = CompletedCard.texts(context, game, SystemRegistry.SNES)
        assertEquals("Super Mario World", t.title)
        assertEquals("Super Nintendo", t.console)
        assertTrue(t.playTime!!.startsWith("Tempo jogado: "))
        assertTrue(t.date.startsWith("Zerado em "))
        assertEquals("Onzetec Games", t.brand)
        // Sem tempo registrado: a linha some.
        assertNull(CompletedCard.texts(context, game.copy(playTimeMs = 0), SystemRegistry.SNES).playTime)
    }

    @Test
    fun cartao_com_e_sem_capa() {
        val t = CompletedCard.Texts("ZEREI!", "Super Mario World", "Super Nintendo", "Tempo jogado: 12 h 30 min", "Zerado em 13 de dezembro de 2026", "Onzetec Games")
        // "Capa" de teste: caixa colorida (o app nunca traz capas de jogos).
        val cover = Bitmap.createBitmap(300, 420, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.rgb(200, 40, 40))
            c.drawRect(20f, 300f, 280f, 400f, Paint().apply { color = Color.rgb(250, 210, 40) })
        }
        val card = CompletedCard.render(t, cover)
        save(card, "58_cartao_zerei")
        assertEquals(CompletedCard.WIDTH, card.width)
        assertEquals(CompletedCard.HEIGHT, card.height)
        // A capa aparece no meio do cartão.
        val px = card.getPixel(CompletedCard.WIDTH / 2, 300)
        assertTrue("pixel ${Integer.toHexString(px)}", Color.red(px) > 150 && Color.green(px) < 90 && Color.blue(px) < 90)
        val plain = CompletedCard.render(t.copy(playTime = null), null)
        assertEquals(CompletedCard.WIDTH, plain.width)
        save(plain, "58b_cartao_zerei_sem_capa")
    }

    private fun save(b: Bitmap, name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots/phone").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
