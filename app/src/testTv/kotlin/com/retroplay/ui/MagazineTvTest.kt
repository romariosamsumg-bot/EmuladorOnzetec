package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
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
import androidx.compose.ui.semantics.getOrNull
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

/** TV: Revista logo abaixo da Início; a capa abre a matéria com "Jogar" em foco. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MagazineTvTest {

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

    private fun waitFocused(tag: String) {
        compose.waitUntil(5_000) { focused(tag) }
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun revista_abre_a_materia_pelo_controle() {
        library.games.value = listOf(FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World"))
        waitFor("hero_play")
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        repeat(5) { if (!focused("nav_home")) back() }
        node("nav_home").assertIsFocused()
        // Revista fica abaixo da Início e da Biblioteca.
        press(Key.DirectionDown, 2)
        node("nav_magazine").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("magazine_cover")
        waitFocused("magazine_cover")
        screenshot("63_revista_tv")
        // Abaixo da capa, a fileira de Reportagens (edição 2, do PS2).
        press(Key.DirectionDown)
        compose.waitUntil(5_000) { focused("article_ps2-recordista") || focused("article_ico-colossus") || focused("article_pcsx2-emulacao") }
        press(Key.DirectionUp)
        waitFocused("magazine_cover")
        // Mais abaixo, a fileira da edição 1.
        repeat(12) { if (!editionOneFocused()) press(Key.DirectionDown) }
        compose.waitUntil(3_000) { editionOneFocused() }
        press(Key.DirectionCenter)
        waitFor("article_title")
        // O jogador tem Super Mario World: "Jogar" recebe o foco.
        waitFocused("article_play_1")
        // ↓ lê o texto parágrafo por parágrafo.
        press(Key.DirectionDown, 3)
        compose.waitUntil(3_000) { !focused("article_play_1") }
        screenshot("64_materia_tv")
        back()
        // Volta para a revista, na fileira onde estava.
        waitFor("screen_magazine")
    }

    private fun editionOneFocused() = compose.onAllNodes(
        androidx.compose.ui.test.SemanticsMatcher("edição 1") { n ->
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("article_") == true &&
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true
        } and androidx.compose.ui.test.hasAnyAncestor(hasTestTag("magazine_row_edition_1")),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    private fun yearFocused() = compose.onAllNodes(
        androidx.compose.ui.test.SemanticsMatcher("ano") { n ->
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("year_") == true &&
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true
        },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun por_ano_abre_a_pagina_do_ano() {
        library.games.value = listOf(FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World"))
        waitFor("hero_play")
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        repeat(5) { if (!focused("nav_home")) back() }
        press(Key.DirectionDown, 2) // Biblioteca → Revista
        press(Key.DirectionCenter)
        waitFocused("magazine_cover")
        // Desce até a fileira "Por ano" (a última).
        repeat(10) { if (!yearFocused()) press(Key.DirectionDown) }
        compose.waitUntil(3_000) { yearFocused() }
        screenshot("67_por_ano_tv")
        press(Key.DirectionCenter)
        waitFor("year_title")
        node("screen_year").assertExists()
        screenshot("68_ano_tv")
    }
}
