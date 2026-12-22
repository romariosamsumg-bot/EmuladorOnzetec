package com.retroplay.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.R
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.feature.game.GameLauncher
import com.retroplay.feature.game.LastPlayed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Widget "Continuar": último jogo, há quanto tempo parou, imagem de onde parou, volta no ponto exato. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "b+pt+BR-w400dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContinueWidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val hour = 3_600_000L

    private fun game(at: Long, thumb: String? = null) = LastPlayed(
        "snes", "snes9x2010", "/jogos/Super Mario World (USA).sfc", "Super Mario World (USA).sfc",
        "Super Mario World", 42, at, thumb,
    )

    private fun render(views: android.widget.RemoteViews): View {
        val host = FrameLayout(context)
        val v = views.apply(context, host)
        val w = 330 * 3
        val h = 160 * 3
        v.layoutParams = ViewGroup.LayoutParams(w, h)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return v
    }

    private fun save(v: View, name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(40, 52, 70))
        v.draw(Canvas(bmp))
        val dir = File("build/screenshots/phone").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun ha_quanto_tempo_parou() {
        assertEquals(LastPlayed.Companion.Ago.NOW to 0, LastPlayed.ago(10 * hour, 10 * hour - 20_000))
        assertEquals(LastPlayed.Companion.Ago.MINUTES to 15, LastPlayed.ago(10 * hour, 10 * hour - 15 * 60_000))
        assertEquals(LastPlayed.Companion.Ago.HOURS to 2, LastPlayed.ago(10 * hour, 8 * hour))
        assertEquals(LastPlayed.Companion.Ago.DAYS to 3, LastPlayed.ago(100 * hour, 28 * hour))
        assertEquals("Parou há 2 horas", ContinueWidget.agoText(context, 10 * hour, 8 * hour))
        assertEquals("Parou há 1 dia", ContinueWidget.agoText(context, 40 * hour, 10 * hour))
    }

    @Test
    fun guarda_e_le_o_ultimo_jogo() {
        val g = game(123L, "/saves/snes/x/slot_0.png")
        assertEquals(g, LastPlayed.decode(g.encode()))
        assertEquals(game(5L), LastPlayed.decode(game(5L).encode()))
        assertNull(LastPlayed.decode("lixo"))
        LastPlayed.remember(context, g)
        assertEquals(g, LastPlayed.read(context))
    }

    @Test
    fun um_toque_volta_no_ponto_exato() {
        val i = game(0L).intent(context)
        assertEquals(SaveSlot.AUTO, i.getIntExtra(GameLauncher.EXTRA_LOAD_SLOT, -1))
        assertEquals("snes", i.getStringExtra(GameLauncher.EXTRA_SYSTEM))
        assertEquals("snes9x2010", i.getStringExtra(GameLauncher.EXTRA_CORE))
        assertEquals("/jogos/Super Mario World (USA).sfc", i.getStringExtra(GameLauncher.EXTRA_ROM_PATH))
        assertEquals(42L, i.getLongExtra(GameLauncher.EXTRA_GAME_ID, -1))
    }

    @Test
    fun widget_mostra_jogo_tempo_e_imagem() {
        // Imagem de onde parou: um "jogo" colorido.
        val png = File(context.filesDir, "slot_0.png")
        val img = Bitmap.createBitmap(256, 224, Bitmap.Config.ARGB_8888)
        val c = Canvas(img)
        c.drawColor(Color.rgb(92, 148, 252))
        val p = android.graphics.Paint().apply { color = Color.rgb(0, 168, 0) }
        c.drawRect(0f, 176f, 256f, 224f, p)
        p.color = Color.rgb(228, 92, 16)
        c.drawRect(60f, 140f, 76f, 176f, p)
        png.outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val v = render(ContinueWidget.views(context, game(8 * hour, png.absolutePath), 10 * hour))
        assertEquals("Continuar Super Mario World", v.findViewById<TextView>(R.id.widget_title).text.toString())
        assertEquals("Parou há 2 horas", v.findViewById<TextView>(R.id.widget_subtitle).text.toString())
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.widget_image).visibility)
        assertEquals(View.VISIBLE, v.findViewById<View>(R.id.widget_play).visibility)
        save(v, "widget_continuar")

        // Sem jogo ainda: convite, sem botão de continuar.
        val empty = render(ContinueWidget.views(context, null, 0L))
        assertEquals("Jogue algo e ele aparece aqui", empty.findViewById<TextView>(R.id.widget_subtitle).text.toString())
        assertEquals(View.GONE, empty.findViewById<View>(R.id.widget_play).visibility)
        save(empty, "widget_vazio")
    }
}
