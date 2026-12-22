package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/** TV: "Jogar com amigos" pelo menu lateral e pelos detalhes do jogo, só com o controle remoto. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetplayTvTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var library: FakeLibraryRepository

    @Before
    fun setUp() = hiltRule.inject()

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun waitFor(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun focused(tag: String) = compose.onAllNodes(hasTestTag(tag) and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seed() {
        library.games.value = listOf(
            FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World"),
            FakeLibraryRepository.game(2, SystemRegistry.Ids.MEGA_DRIVE, "Sonic The Hedgehog", "sonic.md"),
        )
    }

    @Test
    fun menu_lateral_abre_jogar_com_amigos_e_escolhe_o_jogo() {
        seed()
        waitFor("hero_play")
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        repeat(5) { if (!focused("nav_home")) back() }
        node("nav_home").assertIsFocused()
        // "Jogar com amigos" abre o segundo bloco, depois de Início, Biblioteca e Revista.
        press(Key.DirectionDown, 3)
        node("nav_netplay").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("screen_netplay")
        waitFor("np_create")
        node("np_searching").assertIsDisplayed()
        node("np_by_address").assertIsDisplayed()
        // O foco entra direto no "Escolher jogo e criar sala".
        compose.waitUntil(5_000) { focused("np_create") }
        screenshot("60_tv_jogar_com_amigos")
        press(Key.DirectionCenter)
        waitFor("np_pick_list")
        node("np_pick_1").assertIsDisplayed()
        screenshot("61_tv_amigos_escolher_jogo")
    }

    @Test
    fun detalhes_do_jogo_tem_jogar_com_amigos() {
        seed()
        waitFor("hero_play")
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitFor("details_play")
        // Jogar → Favoritos → Opções do jogo → Jogar com amigos.
        repeat(2) { press(Key.DirectionRight) }
        node("details_options").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("options_dialog")
        press(Key.DirectionDown)
        node("options_friends").assertIsFocused()
        screenshot("62_tv_opcoes_com_amigos")
        press(Key.DirectionCenter)
        waitFor("screen_netplay")
        waitFor("np_create")
        node("np_searching").assertIsDisplayed()
        screenshot("63_tv_amigos_pelo_jogo")
    }
}
