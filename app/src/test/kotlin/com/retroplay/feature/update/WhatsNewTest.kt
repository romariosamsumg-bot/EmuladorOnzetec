package com.retroplay.feature.update

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.BuildConfig
import com.retroplay.domain.whatsnew.Release
import com.retroplay.domain.whatsnew.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhatsNewTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = WhatsNewStore(context.getSharedPreferences("whats_new_test", Context.MODE_PRIVATE).also { it.edit().clear().commit() })

    @Test
    fun instalacao_nova_nao_mostra_e_registra() {
        assertTrue(store.pending(context, 360, tv = false, freshInstall = true).isEmpty())
        assertEquals(360, store.lastSeen)
    }

    @Test
    fun atualizacao_mostra_o_que_veio_depois_uma_vez() {
        store.lastSeen = 358
        val phone = store.pending(context, 360, tv = false, freshInstall = false)
        assertEquals(listOf(360, 359), phone.map { it.code })
        assertTrue(phone.flatMap { it.items }.any { ".zso" in it })
        // Na TV, o que é só do celular não aparece.
        val tv = store.pending(context, 360, tv = true, freshInstall = false)
        assertFalse(tv.flatMap { it.items }.any { ".zso" in it })
        // Depois de visto ("Entendi"), não aparece de novo.
        store.lastSeen = 360
        assertTrue(store.pending(context, 360, tv = false, freshInstall = false).isEmpty())
    }

    @Test
    fun a_versao_atual_tem_o_que_mudou_escrito() {
        val text = context.assets.open(WhatsNewStore.ASSET).bufferedReader().use { it.readText() }
        // Versão só de um dos apps (ex.: [tv]): o outro app não mostra o popup, mas a versão precisa estar escrita.
        assertTrue("novidades.txt sem ## ${BuildConfig.VERSION_CODE}", listOf(true, false).any { tv -> WhatsNew.parse(text, tv).any { it.code == BuildConfig.VERSION_CODE } })
    }

    @Test
    fun popup_lista_e_fecha_no_entendi() {
        var closed = false
        compose.setContent {
            WhatsNewDialog(listOf(Release(2, "Beta 2", listOf("Um", "Dois")), Release(1, "Beta 1", listOf("Três"))), onDismiss = { closed = true })
        }
        compose.onAllNodesWithTag("whats_new_item", useUnmergedTree = true).assertCountEquals(3)
        compose.onNodeWithText("Beta 1").assertExists()
        compose.onNodeWithTag("whats_new_ok").performClick()
        assertTrue(closed)
    }
}
