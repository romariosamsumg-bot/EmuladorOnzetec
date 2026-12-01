package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.fakes.FakeLibraryRepository.Companion.game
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

@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var library: FakeLibraryRepository

    private val snes = SystemRegistry.Ids.SNES
    private val md = SystemRegistry.Ids.MEGA_DRIVE

    @Before
    fun setUp() {
        hiltRule.inject()
        library.games.value = listOf(
            game(1, snes, "Super Mario World", favorite = true).copy(year = "1990", developer = "Nintendo EAD"),
            game(2, snes, "Street Fighter II Turbo", genre = "Fighting").copy(year = "1993", developer = "Capcom"),
            game(3, md, "Streets of Rage 2", "sor2.md", genre = "Beat'em Up").copy(year = "1992", developer = "SEGA"),
            game(4, md, "Sonic The Hedgehog", "sonic.md").copy(year = "1991", developer = "Sonic Team"),
            game(5, md, "Golden Axe", "axe.md", genre = "Action").copy(year = "1989", developer = "Sega"),
            game(6, snes, "Donkey Kong Country").copy(year = "1994", developer = "Rare"),
            game(7, SystemRegistry.Ids.ARCADE, "Metal Slug", "mslug.zip", genre = "Shooter").copy(year = "1996", developer = "Nazca"),
            game(8, snes, "The Legend of Zelda - A Link to the Past", genre = "Adventure").copy(year = "1991", developer = "Nintendo"),
        )
    }

    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    /** Botões juntam o texto dos filhos: para conferir o texto, usa a árvore "mesclada". */
    private fun merged(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag)

    private fun waitFor(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        node(tag).performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun openLibrary() {
        waitFor("hero_play")
        repeat(5) {
            if (compose.onAllNodes(hasTestTag("nav_home") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) press(Key.DirectionLeft)
        }
        node("nav_home").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        node("nav_library").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("lib_f_sort")
        compose.waitUntil(3_000) { compose.onAllNodes(hasTestTag("lib_f_sort") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun filtros_combinados_contagens_e_voltar_limpa() {
        openLibrary()
        node("lib_count").assertTextEquals("8 de 8 jogos")
        screenshot("40_biblioteca")

        // Console pelo controle: → Console, OK, ↓↓ Mega Drive (Todos, SNES, Mega Drive), OK.
        press(Key.DirectionRight)
        node("lib_f_console").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("lib_dialog_console")
        node("lib_opt_all").assertIsFocused()
        merged("lib_opt_megadrive").assertTextContains("(3)", substring = true)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        node("lib_opt_megadrive").assertIsFocused()
        press(Key.DirectionCenter)
        click("lib_opt_done") // fecha o diálogo
        node("lib_count").assertTextEquals("3 de 8 jogos")
        node("lib_active_megadrive").assertExists()

        // Estilo: as contagens já consideram o Mega Drive.
        click("lib_f_genre")
        waitFor("lib_dialog_genre")
        merged("lib_opt_g_platform").assertTextContains("(1)", substring = true)
        click("lib_opt_g_platform")
        click("lib_opt_done")
        node("lib_count").assertTextEquals("1 de 8 jogos")
        node("lib_4").assertExists()
        screenshot("41_biblioteca_filtros")

        // Voltar na tela com filtros: limpa tudo.
        back()
        node("lib_count").assertTextEquals("8 de 8 jogos")
    }

    @Test
    fun empresas_juntas_e_letras_pulam_a_grade() {
        openLibrary()
        click("lib_f_dev")
        waitFor("lib_dialog_dev")
        // "Nintendo EAD" e "Nintendo" viram uma empresa só; "SEGA" e "Sega" também.
        merged("lib_opt_dev_Nintendo").assertTextContains("Nintendo (2)", substring = true)
        merged("lib_opt_dev_Sega").assertTextContains("Sega (2)", substring = true)
        screenshot("42_biblioteca_empresas")
        click("lib_opt_dev_Nintendo")
        click("lib_opt_done")
        node("lib_count").assertTextEquals("2 de 8 jogos")
        back() // limpa

        // Letra S: pula para o primeiro jogo com S (Sonic), "The Legend of Zelda" fica no L.
        click("lib_letter_S")
        compose.waitUntil(3_000) { compose.onAllNodes(hasTestTag("lib_4") and isFocused(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        node("lib_4").assertIsFocused()
        node("lib_letter_L").assertExists()
    }

    @Test
    fun aba_consoles_e_ordenar_por_mais_novos() {
        openLibrary()
        press(Key.DirectionCenter) // Ordenar
        waitFor("lib_dialog_sort")
        click("lib_sort_NEWEST")
        merged("lib_f_sort").assertTextContains("Mais novos", substring = true)
        node("lib_letters").assertDoesNotExist() // letras só nas ordens alfabéticas
        click("lib_tab_consoles")
        waitFor("system_snes")
        screenshot("43_biblioteca_consoles")
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
