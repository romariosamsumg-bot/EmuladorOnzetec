package com.retroplay.feature.update

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.retroplay.BuildConfig
import com.retroplay.fakes.InMemorySettings
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** "Novidades da loja": postagens do painel avisadas uma vez, e nunca as antigas. */
@RunWith(RobolectricTestRunner::class)
class CatalogNoticeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("catalog_notes", Context.MODE_PRIVATE)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() = server.close()

    /** O app procura novidades com a postagem [post] no ar; devolve o texto avisado (null = nenhum aviso). */
    private fun check(post: Int, note: String): String? = runBlocking {
        notifications.cancelAll()
        server.enqueue(MockResponse.Builder().body(
            """{"versionCode":${BuildConfig.VERSION_CODE},"versionName":"x","notes":["$note"],"publicacao":$post,
                "apk":{"tv":"https://exemplo.test/a.apk","mobile":"https://exemplo.test/b.apk"}}""",
        ).build())
        UpdateManager(context, OkHttpClient(), InMemorySettings(), UpdateConfig(server.url("/version.json").toString())).check()
        notifications.activeNotifications.singleOrNull()?.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
    }

    @Test
    fun depois_de_atualizar_nao_avisa_a_postagem_que_ja_estava_no_ar() {
        // Na versão anterior a última postagem vista era a 8; lançar a versão nova criou a 9.
        prefs.edit().putInt("last", 8).putInt("version", BuildConfig.VERSION_CODE - 1).commit()
        assertEquals(null, check(9, "Postagem antiga"))
        assertEquals(null, check(9, "Postagem antiga"))
        // Uma postagem nova de verdade continua avisando, uma vez.
        assertEquals("Jogo novo na loja", check(10, "Jogo novo na loja"))
        assertEquals(null, check(10, "Jogo novo na loja"))
    }

    @Test
    fun quem_vem_de_uma_versao_que_nao_guardava_isso_tambem_nao_recebe() {
        prefs.edit().putInt("last", 8).commit()
        assertEquals(null, check(9, "Postagem antiga"))
        assertEquals("Jogo novo na loja", check(10, "Jogo novo na loja"))
    }

    @Test
    fun quem_acabou_de_instalar_nao_recebe_postagem_antiga() {
        assertEquals(null, check(9, "Postagem antiga"))
        assertEquals("Jogo novo na loja", check(10, "Jogo novo na loja"))
    }
}
