package com.retroplay.feature.tvhome

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.media.tv.TvContract
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.feature.game.LastPlayed
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException

/** "Continuar jogando" na tela inicial da TV: cartões certos, só os nossos, nada fora da pasta. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class TvContinueTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Provedor de canais de mentira (o do sistema não existe no teste). */
    class FakeTvProvider : ContentProvider() {
        val rows = LinkedHashMap<Long, ContentValues>()
        private var next = 1L
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            val cols = projection ?: arrayOf(TvContract.WatchNextPrograms._ID)
            val c = MatrixCursor(cols)
            rows.forEach { (id, v) -> c.addRow(cols.map { if (it == TvContract.WatchNextPrograms._ID) id else v.get(it) }) }
            return c
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = next++
            rows[id] = ContentValues(values)
            return ContentUris.withAppendedId(uri, id)
        }
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int =
            if (rows.remove(ContentUris.parseId(uri)) != null) 1 else 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
        override fun getType(uri: Uri): String? = null
    }

    private fun game(name: String, at: Long, thumb: String? = null) =
        LastPlayed("snes", "snes9x2010", "/jogos/$name.sfc", "$name.sfc", name, 7, at, thumb)

    private fun tvBox(): FakeTvProvider {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        return Robolectric.setupContentProvider(FakeTvProvider::class.java, TvContract.AUTHORITY)
    }

    @After
    fun limpa() {
        TvContinue.dir(context).deleteRecursively()
    }

    @Test
    fun identificador_fixo_e_por_perfil() {
        val a = TvContinue.idFor("1", "snes", "Mario.sfc")
        assertEquals(a, TvContinue.idFor("1", "snes", "Mario.sfc"))
        assertNotEquals(a, TvContinue.idFor("2", "snes", "Mario.sfc"))
        assertTrue(TvContinue.isValidId(a))
        listOf(null, "", "../../etc", "ABCDEF0123456789", "0123456789abcde", "0123456789abcdef0", "0123456789abcdeg")
            .forEach { assertFalse(it.toString(), TvContinue.isValidId(it)) }
    }

    @Test
    fun guarda_e_le_o_cartao() {
        val e = TvContinue.Entry("3", game("Mario", 10))
        assertEquals(e, TvContinue.Entry.decode(e.encode()))
        assertNull(TvContinue.Entry.decode("lixo"))
        assertNull(TvContinue.read(context, "../last_played"))
        assertNull(TvContinue.read(context, "0123456789abcdef"))
    }

    @Test
    fun sem_tela_inicial_de_tv_nao_faz_nada() {
        // Sem leanback/provedor (Fire TV, TV Box): nada é gravado e nada quebra.
        assertFalse(TvContinue.available(context))
        TvContinue.publish(context, game("Mario", 10), "1", true, "SNES")
        assertFalse(TvContinue.dir(context).exists())
        TvContinue.clear(context)
    }

    @Test
    fun publica_atualiza_e_guarda_so_os_mais_recentes() {
        val tv = tvBox()
        assertTrue(TvContinue.available(context))
        val png = File(context.cacheDir, "slot.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        TvContinue.publish(context, game("Mario", 10, png.absolutePath), "1", true, "SNES · continue")
        assertEquals(1, tv.rows.size)
        val row = tv.rows.values.single()
        val id = TvContinue.idFor("1", "snes", "Mario.sfc")
        assertEquals(id, row.getAsString(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID))
        assertEquals("Mario", row.getAsString(TvContract.WatchNextPrograms.COLUMN_TITLE))
        assertEquals(TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE, row.getAsInteger(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE))
        val art = Uri.parse(row.getAsString(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI))
        assertEquals("${context.packageName}.tvcontinue", art.authority)
        assertEquals("$id.png", art.lastPathSegment)
        // O cartão leva só o identificador; o jogo fica guardado aqui.
        val open = Intent.parseUri(row.getAsString(TvContract.WatchNextPrograms.COLUMN_INTENT_URI), Intent.URI_INTENT_SCHEME)
        assertEquals(ContinueActivity::class.java.name, open.component?.className)
        assertEquals(id, open.getStringExtra(TvContinue.EXTRA_ID))
        assertNull(open.getStringExtra(com.retroplay.feature.game.GameLauncher.EXTRA_ROM_PATH))
        assertEquals("/jogos/Mario.sfc", TvContinue.read(context, id)?.last?.uri)
        assertTrue(File(TvContinue.dir(context), "$id.png").readBytes().contentEquals(byteArrayOf(1, 2, 3)))

        // O mesmo jogo de novo: continua um cartão só.
        TvContinue.publish(context, game("Mario", 20), "1", true, "SNES")
        assertEquals(1, tv.rows.size)

        // Seis jogos: ficam os quatro mais recentes (e os arquivos dos que saíram somem).
        listOf("A", "B", "C", "D", "E").forEachIndexed { i, n ->
            Thread.sleep(2)
            TvContinue.publish(context, game(n, 30L + i), "1", true, "SNES")
        }
        assertEquals(TvContinue.MAX, tv.rows.size)
        val ids = tv.rows.values.map { it.getAsString(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID) }.toSet()
        assertEquals(listOf("B", "C", "D", "E").map { TvContinue.idFor("1", "snes", "$it.sfc") }.toSet(), ids)
        assertNull(TvContinue.read(context, id))

        // Desligado: limpa tudo.
        TvContinue.publish(context, game("F", 99), "1", false, "SNES")
        assertTrue(tv.rows.isEmpty())
        assertTrue(TvContinue.dir(context).listFiles().isNullOrEmpty())
    }

    @Test
    fun imagem_so_leitura_e_so_da_pasta() {
        val provider = Robolectric.setupContentProvider(ContinueArtProvider::class.java, "${context.packageName}.tvcontinue")
        val id = "0123456789abcdef"
        File(TvContinue.dir(context).apply { mkdirs() }, "$id.png").writeBytes(byteArrayOf(9))
        File(context.filesDir, "last_played.json").writeText("{}")
        fun uri(path: String) = Uri.parse("content://${context.packageName}.tvcontinue/$path")

        assertNotNull(provider.openFile(uri("$id.png?v=5"), "r"))
        assertEquals("image/png", provider.getType(uri("$id.png")))
        for (bad in listOf("$id.json", "..%2Flast_played.json", "x/$id.png", "ABCDEF0123456789.png", "nada.png")) {
            try { provider.openFile(uri(bad), "r"); fail(bad) } catch (_: FileNotFoundException) {}
        }
        try { provider.openFile(uri("$id.png"), "w"); fail("escrita") } catch (_: SecurityException) {}
    }
}
