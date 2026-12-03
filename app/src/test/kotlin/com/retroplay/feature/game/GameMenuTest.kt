package com.retroplay.feature.game

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.game.session.AspectChoice
import com.retroplay.feature.game.session.ControlsState
import com.retroplay.feature.game.session.MenuChoice
import com.retroplay.feature.game.session.GameMenu
import com.retroplay.feature.game.session.GameMenuActions
import com.retroplay.feature.game.session.GameMenuState
import com.retroplay.feature.game.session.MenuPage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameMenuTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tmp = TemporaryFolder()

    private val calls = mutableListOf<String>()

    /** Ações gravadas; a navegação de páginas altera o estado como a GameActivity faz. */
    private inner class Actions(private val update: (GameMenuState.() -> GameMenuState) -> Unit) : GameMenuActions {
        override fun resume() { calls += "resume" }
        override fun openPage(page: MenuPage) { calls += "page:$page"; update { copy(page = page) } }
        override fun save(slot: Int) { calls += "save:$slot" }
        override fun load(slot: Int) { calls += "load:$slot" }
        override fun reset() { calls += "reset" }
        override fun insertCoin() { calls += "coin" }
        override fun cycleSpeed() { calls += "speed" }
        override fun toggleRewind() { calls += "rewind" }
        override fun rewindSeconds() { calls += "rewind5" }
        override fun openChoice(id: String) {
            calls += "choice:$id"
            val back = if (id == "aspect" || id == "shader") MenuPage.MAIN else MenuPage.CONTROLS
            val options = if (id == "aspect") AspectChoice.entries.map { it.key to it.name } else listOf("a" to "A", "b" to "B")
            update { copy(page = MenuPage.CHOICE, choice = MenuChoice(id, id, options, options.first().first, back)) }
        }
        override fun choose(id: String, value: String) { calls += "choose:$id=$value" }
        override fun toggle(id: String) { calls += "toggle:$id" }
        override fun editPad() { calls += "edit" }
        override fun remap() { calls += "remap" }
        override fun toggleFps() { calls += "fps" }
        override fun screenshot() { calls += "shot" }
        override fun exit() { calls += "exit" }
        override fun saveHighlight(seconds: Int) { calls += "highlight:$seconds" }
    }

    private fun show(
        system: GameSystem,
        slots: List<SaveSlot> = emptyList(),
        aspect: AspectChoice = AspectChoice.ORIGINAL,
        highlightSeconds: Int = 0,
        mobile: Boolean = false,
        controls: ControlsState = ControlsState(),
    ) {
        compose.setContent {
            var state by remember {
                mutableStateOf(
                    GameMenuState(
                        "Super Mario World", system, slots = slots, aspect = aspect, highlightSeconds = highlightSeconds, highlightsOn = true,
                        mobile = mobile, focusFirst = !mobile, controls = controls,
                    ),
                )
            }
            RetroPlayTheme { GameMenu(state, Actions { f -> state = state.f() }) }
        }
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun thumb(color: Int): String {
        val f = File(tmp.root, "t$color.png")
        val b = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f.absolutePath
    }

    @Test
    fun menu_principal_por_dpad_e_voltar_continua() {
        show(SystemRegistry.SNES)
        node("menu_resume").assertIsFocused()
        node("menu_load").assertIsNotEnabled() // sem saves
        press(Key.DirectionDown)
        node("menu_save").assertIsFocused()
        // "Carregar" desabilitado é pulado pelo D-pad.
        press(Key.DirectionDown)
        node("menu_rewind").assertIsFocused()
        press(Key.DirectionCenter)
        node("menu_coin").assertDoesNotExist() // ficha só no Neo Geo
        back()
        assertEquals(listOf("rewind", "resume"), calls)
    }

    @Test
    fun salvar_no_espaco_1() {
        show(SystemRegistry.SNES)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        node("slots_save").assertExists()
        node("slot_0").assertDoesNotExist() // o automático não é escolhido à mão
        node("slot_1").assertIsFocused()
        press(Key.DirectionRight)
        node("slot_2").assertIsFocused()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals(listOf("page:SAVE", "save:1"), calls)
        back()
        node("menu_resume").assertExists()
    }

    @Test
    fun carregar_so_espacos_com_save() {
        val slots = listOf(SaveSlot(0, 1_000, thumb(0xFF2266DD.toInt()), 10), SaveSlot(3, 2_000, thumb(0xFF22AA44.toInt()), 10))
        show(SystemRegistry.SNES, slots)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        node("menu_load").assertIsFocused()
        press(Key.DirectionCenter)
        node("slot_0").assertIsFocused()
        node("slot_5").assertIsNotEnabled()
        compose.onNodeWithTag("slot_0").assertTextContains("Automático", substring = true)
        screenshot("50_menu_carregar")
        press(Key.DirectionRight) // espaços 1 e 2 vazios são pulados
        node("slot_3").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("load:3", calls.last())
    }

    @Test
    fun neo_geo_tem_ficha_e_proporcao_em_qualquer_nucleo() {
        show(SystemRegistry.ARCADE)
        node("menu_coin").assertExists()
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_aspect"))
        node("menu_aspect").assertIsEnabled()
        screenshot("51_menu_neogeo")
    }

    @Test
    fun proporcao_abre_lista_e_voltar_retorna_ao_menu() {
        show(SystemRegistry.SNES)
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_aspect"))
        node("menu_aspect").performClick()
        compose.waitForIdle()
        node("choice_aspect").assertExists()
        node("opt_aspect_original").assertIsFocused()
        node("opt_aspect_fill").performClick()
        back()
        node("menu_resume").assertExists()
        assertEquals(listOf("choice:aspect", "choose:aspect=fill", "page:MAIN"), calls)
    }

    @Test
    fun celular_tem_cabecalho_acoes_rapidas_e_botao_voltar() {
        show(SystemRegistry.SNES, mobile = true)
        node("mobile_menu").assertExists()
        node("menu_close").assertExists()
        node("menu_resume").assertExists()
        node("menu_screenshot").assertExists()
        node("menu_exit").assertExists()
        node("menu_load").assertIsNotEnabled()
        screenshot("52_menu_celular")
        // Controles: abre a central, e o botão ← volta ao menu principal.
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_controls"))
        node("menu_controls").performClick()
        compose.waitForIdle()
        node("menu_back").assertExists()
        node("menu_close").assertDoesNotExist()
        node("menu_back").performClick()
        compose.waitForIdle()
        node("menu_close").performClick()
        assertEquals(listOf("page:CONTROLS", "page:MAIN", "resume"), calls)
    }

    @Test
    fun central_de_controles_no_celular() {
        val controls = ControlsState(touch = true, scope = "Este console", padMode = "Automático", aimAvailable = true, aim = true, gamepads = emptyList())
        show(SystemRegistry.SNES, mobile = true, controls = controls)
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_controls"))
        node("menu_controls").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("ctl_scope").assertTextContains("Este console", substring = true)
        node("ctl_edit").performClick()
        compose.onNodeWithTag("controls_page").performScrollToNode(androidx.compose.ui.test.hasTestTag("ctl_aim"))
        node("ctl_aim").performClick()
        screenshot("53_central_controles")
        compose.onNodeWithTag("controls_page").performScrollToNode(androidx.compose.ui.test.hasTestTag("ctl_gamepad"))
        node("ctl_gamepad").performClick()
        compose.waitForIdle()
        node("gamepad_page").assertExists()
        node("ctl_remap").performClick()
        node("ctl_remap_reset").assertIsNotEnabled() // nada remapeado
        back()
        node("controls_page").assertExists()
        node("ctl_pad").performClick()
        compose.waitForIdle()
        node("choice_pad_mode").assertExists()
        back()
        node("controls_page").assertExists()
        assertEquals(listOf("page:CONTROLS", "edit", "toggle:aim", "page:GAMEPAD", "remap", "page:CONTROLS", "choice:pad_mode", "page:CONTROLS"), calls)
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun highlight_salva_os_ultimos_segundos_escolhidos() {
        // 8 s gravados: 5 s salva inteiro; 10 e 15 s mostram quanto há e salvam o que tem.
        show(SystemRegistry.SNES, highlightSeconds = 8)
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_highlight"))
        node("menu_highlight").performClick()
        compose.waitForIdle()
        node("highlight_5").assertIsFocused()
        compose.onNodeWithTag("highlight_10").assertTextContains("8s", substring = true)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(listOf("page:HIGHLIGHT", "highlight:10"), calls)
        back()
        node("menu_resume").assertExists()
    }

    @Test
    fun highlight_sem_gravacao_fica_desabilitado() {
        show(SystemRegistry.SNES, highlightSeconds = 0)
        compose.onNodeWithTag("menu_list").performScrollToNode(androidx.compose.ui.test.hasTestTag("menu_highlight"))
        node("menu_highlight").performClick()
        compose.waitForIdle()
        node("highlight_5").assertIsNotEnabled()
    }
}
