package com.retroplay.mobile

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.retroplay.domain.remotepad.MenuKey
import com.retroplay.domain.remotepad.RemotePhone
import java.util.concurrent.CopyOnWriteArrayList
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.remotepad.RemotePad
import com.retroplay.domain.remotepad.RemotePadServer
import com.retroplay.domain.remotepad.TvGame
import com.retroplay.domain.remotepad.TvInfo
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.SystemRegistry
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Celular como controle da TV: achar a TV, conectar, esperar o jogo e o controle do console. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "b+pt+BR-w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemotePadUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val session = RemotePadSession(ApplicationProvider.getApplicationContext())
    private var server: RemotePadServer? = null

    @After
    fun tearDown() {
        session.close()
        server?.let { s -> Thread { s.close() }.apply { start(); join(3_000) } }
    }

    private fun shot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        compose.waitForIdle()
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots/mobile").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show() = compose.setContent {
        RetroPlayTheme { RemotePadApp(session, flowOf(SettingsSnapshot()), onClose = {}) }
    }

    private fun waitTag(tag: String) = compose.waitUntil(8_000) {
        compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun tela_de_conectar_lista_as_tvs_achadas() {
        session.finder.found(TvInfo("192.168.0.20", "TV da Sala", "snes", "Super Mario World", 1, RemotePad.PROTOCOL))
        session.finder.found(TvInfo("192.168.0.31", "TV do Quarto", "", "", 0, RemotePad.PROTOCOL))
        show()
        waitTag("rp_tv_192.168.0.20")
        compose.onNodeWithTag("rp_tv_192.168.0.31", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("rp_search_again").assertExists()
        shot("72_controle_conectar")
    }

    @Test
    @Config(qualifiers = "b+pt+BR-w873dp-h393dp-land-xxhdpi")
    fun conecta_espera_o_jogo_e_vira_o_controle_do_console() {
        val s = RemotePadServer("TV da Sala", TvGame(), object : RemotePadServer.Listener {}, controlPort = 0, inputPort = 0, beacon = false)
        server = s
        compose.waitUntil(5_000) { s.localControlPort > 0 && s.localInputPort > 0 }
        show()
        session.connect(TvInfo("127.0.0.1", "TV da Sala", "", "", 0, RemotePad.PROTOCOL, s.localControlPort))
        // Sem jogo aberto: o celular é o controle remoto do Início da TV.
        waitTag("rp_remote")
        waitTag("rp_player")
        compose.waitUntil(5_000) { s.phones.size == 1 }

        s.setGame(TvGame(SystemRegistry.Ids.SNES.value, "Super Mario World"))
        waitTag("rp_pad_snes")
        shot("74_controle_snes")

        s.setGame(TvGame(SystemRegistry.Ids.NINTENDO_64.value, "Mario Kart 64"))
        waitTag("rp_pad_n64")
        shot("75_controle_n64")

        s.setGame(TvGame(SystemRegistry.Ids.ARCADE.value, "Metal Slug"))
        waitTag("rp_pad_arcade")
        shot("76_controle_arcade")

        // Desconectar pelo menu volta para a tela de achar a TV.
        compose.onNodeWithTag("rp_menu").performClick()
        compose.onNodeWithTag("rp_disconnect").performClick()
        waitTag("rp_search_again")
        compose.waitUntil(5_000) { s.phones.isEmpty() }
        assertEquals(0, s.phones.size)
    }

    @Test
    @Config(qualifiers = "b+pt+BR-w873dp-h393dp-land-xxhdpi")
    fun sem_jogo_vira_controle_remoto_da_tv_com_teclado() {
        val keys = CopyOnWriteArrayList<MenuKey>()
        val texts = CopyOnWriteArrayList<String>()
        val s = RemotePadServer("TV da Sala", TvGame(), object : RemotePadServer.Listener {
            override fun onKey(phone: RemotePhone, key: MenuKey) { keys += key }
            override fun onText(phone: RemotePhone, text: String) { texts += text }
        }, controlPort = 0, inputPort = 0, beacon = false)
        server = s
        compose.waitUntil(5_000) { s.localControlPort > 0 }
        show()
        session.connect(TvInfo("127.0.0.1", "TV da Sala", "", "", 0, RemotePad.PROTOCOL, s.localControlPort))
        waitTag("rp_remote")
        waitTag("rp_player")
        shot("77_controle_remoto_tv")

        compose.onNodeWithTag("rp_key_down", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("rp_key_ok", useUnmergedTree = true).performClick()
        compose.waitUntil(5_000) { keys.size >= 2 }
        assertEquals(listOf(MenuKey.DOWN, MenuKey.OK), keys.take(2))

        // Teclado: o que é digitado no celular vai para a busca da TV.
        compose.onNodeWithTag("rp_keyboard").performClick()
        waitTag("rp_keyboard_field")
        compose.onNodeWithTag("rp_keyboard_field").performTextInput("zelda")
        compose.waitUntil(5_000) { texts.joinToString("") == "zelda" }
        shot("78_controle_teclado")

        // PS1 com DualShock: o controle ganha os dois analógicos.
        s.setGame(TvGame(SystemRegistry.Ids.PLAYSTATION.value, "Gran Turismo", dualShock = true))
        waitTag("rp_pad_psx")
        shot("79_controle_ps1_dualshock")
    }

    @Test
    fun endereco_digitado_sem_tv_avisa() {
        show()
        compose.onNodeWithTag("rp_type_address").performClick()
        waitTag("rp_address_field")
        compose.onNodeWithTag("rp_address_field").performTextInput("127.0.0.1")
        compose.onNodeWithTag("rp_address_connect").performClick()
        compose.waitUntil(8_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("Não achei o Onzetec", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        shot("80_controle_endereco")
    }
}
