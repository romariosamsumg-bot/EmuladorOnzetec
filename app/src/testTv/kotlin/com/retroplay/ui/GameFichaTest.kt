package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.library.IdentStatus
import androidx.compose.ui.test.assertTextContains
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.fakes.FakeLibraryRepository.Companion.game
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/** Ficha de hacks/traduções: "Baseado em", "Não é esse jogo?" e a busca pelo nome. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameFichaTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var library: FakeLibraryRepository
    @Inject lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        hiltRule.inject()
        library.games.value = listOf(
            game(1, SystemRegistry.Ids.NINTENDO_64, "Ocarina Redux", "ocarina-redux.7z", lastPlayedAt = 9_000, playCount = 1)
                .copy(basedOn = "The Legend of Zelda - Ocarina of Time", year = "1998", developer = "Nintendo EAD"),
            game(2, SystemRegistry.Ids.SNES, "meu hack", "meu hack.sfc", status = IdentStatus.UNIDENTIFIED, lastPlayedAt = 5_000, playCount = 1),
            game(3, SystemRegistry.Ids.SNES, "Super Mario World", lastPlayedAt = 12_000, playCount = 3)
        )
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun waitFor(tag: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(tag: String) {
        waitFor(tag)
        node(tag).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    @Test
    fun hack_mostra_baseado_em_e_troca_pelo_menu() {
        tap("card_continue/1")
        node("screen_details").assertExists()
        node("details_system").assertExists()
        node("details_based_on").assertExists()
        screenshot("ficha_baseado_em")
        tap("details_options")
        tap("options_match")
        waitFor("match_dialog")
        node("match_search").assertExists()
        node("match_auto").assertExists()
        // A busca começa pelo jogo original, com as sugestões do banco.
        compose.waitUntil(10_000) {
            compose.onAllNodes(SemanticsMatcher("sugestão") { n ->
                n.config.getOrNull(SemanticsProperties.TestTag)?.let { Regex("match_\\d+").matches(it) } == true
            }, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.advanceTimeBy(400)
        screenshot("ficha_nao_e_esse_jogo")
    }

    @Test
    fun jogo_nao_identificado_oferece_buscar_pelo_nome() {
        tap("card_continue/2")
        tap("details_find_match")
        waitFor("match_dialog")
        node("match_search").assertExists()
    }

    @Test
    fun capas_e_fichas_sem_notas() {
        waitFor("card_continue/3")
        assertEquals(0, compose.onAllNodesWithTag("cover_rating", useUnmergedTree = true).fetchSemanticsNodes().size)
        tap("card_continue/3")
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("details_rating", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithTag("cover_rating", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
