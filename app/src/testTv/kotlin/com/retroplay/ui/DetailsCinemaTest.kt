package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.fakes.FakeLibraryRepository.Companion.game
import com.retroplay.ui.components.FlyingCover
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject
import kotlin.math.hypot

/** Detalhes no estilo cinema (TV): "Mais como este" e a capa que voa do cartão. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DetailsCinemaTest {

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
        FlyingCover.clear()
        library.games.value = listOf(
            game(1, snes, "Super Mario World", lastPlayedAt = 5_000, playCount = 4),
            game(2, snes, "Donkey Kong Country"),
            game(3, md, "Sonic The Hedgehog", "sonic.md", favorite = true),
            game(4, md, "Streets of Rage 2", "sor2.md", genre = "Fighting"),
            game(5, snes, "Super Mario Kart", genre = "Racing"),
        )
    }

    private fun press(key: Key, advance: Long = 300) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(advance)
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun waitFor(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun focusedTags() = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrElseNullable(SemanticsProperties.TestTag) { null } }

    private fun bounds(tag: String): Rect = node(tag).fetchSemanticsNode().boundsInRoot

    private fun dist(a: Rect, b: Rect) = hypot(a.center.x - b.center.x, a.center.y - b.center.y)

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    @Test
    fun capa_voa_do_cartao_ate_o_lugar_dela() {
        waitFor("hero_play")
        press(Key.DirectionDown) // Continuar
        press(Key.DirectionDown) // Favoritos: Sonic
        node("card_favorites/3").assertIsFocused()
        val card = bounds("card_favorites/3")
        compose.mainClock.autoAdvance = false
        press(Key.DirectionCenter, advance = 16)
        // Espera a tela carregar o jogo, quadro a quadro (o relógio está parado).
        repeat(60) {
            if (compose.onAllNodesWithTag("details_cover", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) return@repeat
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.advanceTimeBy(64)
        val early = bounds("details_cover")
        screenshot("38_capa_voando")
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val final = bounds("details_cover")
        screenshot("39_capa_chegou")
        // No começo do voo a capa ainda está bem mais perto do cartão do que do lugar final.
        assertTrue("início $early, cartão $card, final $final", dist(early, card) < dist(final, card) * 0.6f)
        // E chega inteira, no tamanho dela.
        assertTrue(final.height > card.height)
        node("details_title").assertTextEquals("Sonic The Hedgehog")
        assertFalse(FlyingCover.pending()) // o voo foi usado e não se repete
    }

    @Test
    fun mais_como_este_abre_outro_jogo_e_voltar_retorna() {
        waitFor("hero_play")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitFor("details_more")
        node("details_title").assertTextEquals("Sonic The Hedgehog")
        node("details_play").assertIsFocused()
        // Mesma série/gênero/empresa: os de plataforma vêm; o de luta e o de corrida, que só
        // compartilham a empresa, vêm depois.
        node("more_1").assertExists()
        node("more_3").assertDoesNotExist() // nunca o próprio jogo
        repeat(4) { if (focusedTags().none { it.startsWith("more_") }) press(Key.DirectionDown) }
        assertTrue("foco: ${focusedTags()}", focusedTags().any { it.startsWith("more_") })
        screenshot("40_mais_como_este")
        // A fileira aparece inteira: a etiqueta com o nome, embaixo da capa em foco, cabe na tela.
        val focused = focusedTags().first { it.startsWith("more_") }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(bounds("${focused}_title").bottom <= screen.bottom)
        // ↑ volta para o jogo e a página volta ao topo.
        press(Key.DirectionUp)
        compose.mainClock.advanceTimeBy(600)
        assertTrue("foco: ${focusedTags()}", focusedTags().none { it.startsWith("more_") })
        assertTrue(bounds("details_system").top >= 0f)
        repeat(3) { if (focusedTags().none { it.startsWith("more_") }) press(Key.DirectionDown) }
        val target = focusedTags().first { it.startsWith("more_") }.removePrefix("more_").toLong()
        press(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        val title = library.games.value.first { it.id == target }.title
        compose.waitUntil(5_000) {
            runCatching { node("details_title").assertTextEquals(title) }.isSuccess
        }
        back()
        compose.waitUntil(5_000) {
            runCatching { node("details_title").assertTextEquals("Sonic The Hedgehog") }.isSuccess
        }
    }

    /** Aparelho de TV de verdade: o Android puxa o item em foco para ~30% da altura da tela. */
    private fun realTv() =
        org.robolectric.Shadows.shadowOf(compose.activity.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK, true)

    @Test
    fun na_tv_a_ficha_abre_no_topo_e_nao_se_mexe_ao_andar_nos_botoes() {
        realTv()
        waitFor("hero_play")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        compose.mainClock.autoAdvance = false
        press(Key.DirectionCenter, advance = 16)
        // Quadro a quadro: desde que aparece, o título não sai do lugar (nem quando "Mais como este" chega).
        val tops = mutableListOf<Float>()
        fun shows(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        repeat(120) {
            compose.mainClock.advanceTimeByFrame()
            // Nunca uma tela vazia no meio, nem o foco passando pelo menu lateral.
            assertTrue("tela vazia no quadro $it", shows("screen_home") || shows("details_title"))
            assertTrue("foco no quadro $it: ${focusedTags()}", focusedTags().none { t -> t.startsWith("nav_") })
            compose.onAllNodesWithTag("details_title", useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { tops += it.positionInRoot.y }
        }
        compose.mainClock.autoAdvance = true
        waitFor("details_more")
        tops += compose.onNodeWithTag("details_title", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertEquals("posições do título: ${tops.distinct()}", 1, tops.distinct().size)
        screenshot("41_ficha_na_tv")
        val system = bounds("details_system")
        assertTrue("console cortado: $system", system.height > 0f && system.top >= 0f)
        node("details_play").assertIsFocused()
        for (tag in listOf("details_favorite", "details_options", "details_completed")) {
            press(Key.DirectionRight)
            node(tag).assertIsFocused()
            assertEquals(tag, tops.last(), node("details_title").fetchSemanticsNode().positionInRoot.y, 0.5f)
        }
        // ↓ até "Mais como este": a fileira aparece inteira, com o título dela.
        repeat(4) { if (focusedTags().none { it.startsWith("more_") }) press(Key.DirectionDown, advance = 900) }
        val more = focusedTags().first { it.startsWith("more_") }
        screenshot("42_ficha_na_tv_mais_como_este")
        assertTrue(bounds("details_more_title").height > 0f)
        assertTrue(bounds("${more}_title").bottom <= compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom)
        press(Key.DirectionDown, advance = 900)
        screenshot("43_ficha_na_tv_cenas")
        repeat(4) { if (focusedTags().none { it.startsWith("details_") && it != "details_trailer" }) press(Key.DirectionUp, advance = 900) }
        assertEquals(tops.last(), node("details_title").fetchSemanticsNode().positionInRoot.y, 0.5f)
    }

    @Test
    fun o_resumo_que_demora_nao_mexe_na_tela() {
        realTv()
        com.retroplay.fakes.FakeGameInfo.delayMs = 1_500
        try {
            waitFor("hero_play")
            press(Key.DirectionDown)
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            waitFor("details_summary")
            val top = node("details_title").fetchSemanticsNode().positionInRoot.y
            node("details_summary").assertTextEquals("Buscando informações…")
            compose.waitUntil(5_000) { runCatching { node("details_summary").assertTextEquals("Sonic the Hedgehog é um jogo de plataforma de 1991 para o Mega Drive.") }.isSuccess }
            assertEquals(top, node("details_title").fetchSemanticsNode().positionInRoot.y, 0.5f)
        } finally {
            com.retroplay.fakes.FakeGameInfo.delayMs = 0
        }
    }

    @Test
    fun sem_artigo_a_ficha_conta_o_que_o_app_ja_sabe() {
        library.games.value = listOf(
            game(1, snes, "Super Mario World", lastPlayedAt = 5_000, playCount = 4),
            game(2, snes, "Um Jogo Sem Artigo 3 - Com um Nome Bem Comprido!", favorite = true, lastPlayedAt = 4_000, playCount = 2).copy(playTimeMs = 3_900_000, genre = "Platform", year = "1996", developer = "Rare", players = 2),
        )
        waitFor("hero_play")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitFor("details_summary")
        compose.waitUntil(5_000) {
            runCatching { node("details_summary").assertTextEquals("Jogo de plataforma para Super Nintendo, lançado em 1996 e feito por Rare. Para até 2 jogadores.") }.isSuccess
        }
        screenshot("44_ficha_sem_artigo")
        // Nome comprido, resumo e progresso cabem juntos, com o console inteiro no topo.
        assertTrue(bounds("details_system").top >= 0f)
        assertTrue(bounds("details_summary").bottom <= compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom)
    }

    @Test
    fun ao_voltar_a_inicio_ja_mostra_o_jogo_que_estava_escolhido() {
        waitFor("hero_play")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        node("card_favorites/3").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor("details_title")
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        val titles = mutableSetOf<String>()
        repeat(60) {
            compose.mainClock.advanceTimeByFrame()
            listOf("hero_title", "focus_title").flatMap { compose.onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes() }.forEach { n ->
                titles += n.config.getOrElseNullable(SemanticsProperties.Text) { null }.orEmpty().joinToString("")
            }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(setOf("Sonic The Hedgehog"), titles)
        node("card_favorites/3").assertIsFocused()
    }

    @Test
    fun voo_so_vale_para_o_mesmo_jogo_e_uma_vez() {
        val r = Rect(10f, 10f, 110f, 150f)
        FlyingCover.mark(7, r)
        assertTrue(FlyingCover.pending())
        assertNull(FlyingCover.take(8)) // outro jogo: descarta
        assertFalse(FlyingCover.pending())
        FlyingCover.mark(7, r)
        assertEquals(r, FlyingCover.take(7))
        assertNull(FlyingCover.take(7)) // só uma vez
        FlyingCover.mark(7, Rect(0f, 0f, 0f, 0f)) // sem tamanho: não voa
        assertFalse(FlyingCover.pending())
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
