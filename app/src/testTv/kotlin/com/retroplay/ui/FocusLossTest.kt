package com.retroplay.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeGameStore
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.fakes.FakeLibraryRepository.Companion.game
import com.retroplay.feature.store.StoreCatalogState
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import javax.inject.Inject

/**
 * Quando o item focado some (o Baixar vira progresso, o destaque troca de jogo, volta de um jogo,
 * fecha uma janela), o Android devolve o foco à janela e ele caía no primeiro item: o menu
 * lateral, que abria sozinho. Agora o foco volta para a tela; o menu só abre quando pedido.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusLossTest {
    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var library: FakeLibraryRepository
    @Inject lateinit var store: FakeGameStore

    @Before fun setUp() {
        hiltRule.inject()
        val sys = listOf(SystemRegistry.Ids.SNES, SystemRegistry.Ids.MEGA_DRIVE)
        library.games.value = (1L..20L).map { i ->
            game(i, sys[(i % 2).toInt()], "Jogo $i", "j$i.sfc", lastPlayedAt = if (i < 5) i * 1000 else null, playCount = if (i < 5) 1 else 0)
        }
    }

    private fun idle(ms: Long = 600) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
    private fun press(k: Key) { compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }; idle(300) }

    private fun focusedTag(): String? = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
        var p: SemanticsNode? = n
        var t: String? = null
        while (p != null && t == null) { t = p.config.getOrElseNullable(SemanticsProperties.TestTag) { null }; p = p.parent }
        t
    }

    private fun menuOpen() = compose.onAllNodes(hasTestTag("drawer_open"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Como na TV: fora do modo de toque, o item focado some e o Android devolve o foco à janela. */
    private fun loseFocusLikeTheSystem() {
        compose.runOnUiThread {
            val root = compose.activity.window.decorView
            val vri = root.parent
            val m = vri.javaClass.declaredMethods.firstOrNull { it.name == "ensureTouchModeLocally" }
                ?: vri.javaClass.declaredMethods.first { it.name == "ensureTouchMode" }
            m.isAccessible = true
            m.invoke(vri, false)
            fun find(v: android.view.View): android.view.View? = if (v.javaClass.simpleName == "AndroidComposeView") v
                else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            val view = find(root)!!
            view.clearFocus()
            view.requestFocus()
        }
        idle(800)
    }

    private fun waitHome() {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("hero_play"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        idle(1500)
    }

    @Test
    fun inicio_foco_perdido_volta_ao_destaque_sem_abrir_o_menu() {
        waitHome()
        press(Key.DirectionDown); press(Key.DirectionUp); idle(1000)
        assertEquals("hero_play", focusedTag())
        // Voltou de um jogo e o destaque trocou de jogo.
        library.games.value = library.games.value.map { if (it.id == 3L) it.copy(lastPlayedAt = 99_999, playCount = 5) else it }
        repeat(10) { Thread.sleep(100); idle(100) }
        loseFocusLikeTheSystem()
        assertFalse("o menu lateral abriu sozinho", menuOpen())
        assertEquals("hero_play", focusedTag())
        // ← continua abrindo o menu quando o jogador pede.
        press(Key.DirectionLeft); idle(800)
        assertTrue(menuOpen())
        assertEquals("nav_home", focusedTag())
    }

    @Test
    fun loja_baixar_mantem_o_foco_no_botao() {
        store.catalog.value = StoreCatalogState.Ready(fakeEntries())
        waitHome()
        compose.onAllNodes(hasTestTag("nav_transfer"), useUnmergedTree = true).onLast().performClick(); idle(1000)
        runCatching { compose.onAllNodes(hasTestTag("transfer_list")).onLast().performScrollToNode(hasTestTag("open_store")) }
        compose.onAllNodes(hasTestTag("open_store"), useUnmergedTree = true).onLast().performClick(); idle(1500)
        org.robolectric.Shadows.shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val tag = "store_action_megadrive/Exemplo C.md"
        // Espera a Loja abrir (com a máquina ocupada, 1,5 s pode não bastar).
        repeat(50) { if (compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) { Thread.sleep(50); idle(100) } }
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).onLast().performSemanticsAction(SemanticsActions.RequestFocus); idle()
        assertEquals(tag, focusedTag())
        press(Key.DirectionCenter); repeat(10) { Thread.sleep(50); idle(100) }
        assertEquals(listOf("megadrive/Exemplo C.md"), store.requested)
        // O botão virou o progresso e continua focado.
        assertEquals(tag, focusedTag())
        assertFalse(menuOpen())
        loseFocusLikeTheSystem()
        assertFalse("o menu lateral abriu sozinho", menuOpen())
        assertTrue(focusedTag().orEmpty().startsWith("store_action_"))
    }

    @Test
    fun configuracoes_foco_perdido_volta_a_categoria() {
        waitHome()
        compose.onAllNodes(hasTestTag("nav_settings"), useUnmergedTree = true).onLast().performClick(); idle(1500)
        press(Key.DirectionDown); idle(500)
        val before = focusedTag()
        assertTrue(before.orEmpty().startsWith("cat_"))
        loseFocusLikeTheSystem()
        assertFalse("o menu lateral abriu sozinho", menuOpen())
        assertEquals(before, focusedTag())
    }
}
