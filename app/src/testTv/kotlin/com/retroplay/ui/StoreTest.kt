package com.retroplay.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemId
import com.retroplay.fakes.FakeGameStore
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.feature.store.StoreCatalogState
import com.retroplay.feature.store.StoreEntry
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

/** Jogos fictícios, só para ver a tela com itens (o catálogo do app sai vazio). */
internal fun fakeEntries() = listOf(
    StoreEntry("nes/Exemplo A.nes", "Exemplo A", SystemId("nes"), "2024", "Estúdio Fictício", "CC BY 4.0", "https://exemplo.invalid/a",
        "Jogo de plataforma fictício usado só nos testes.", null, "https://exemplo.invalid/a.nes", "Exemplo A.nes", 40_976, "a".repeat(64)),
    StoreEntry("gba/Exemplo B.gba", "Exemplo B", SystemId("gba"), "2023", "Autora Fictícia", "MIT", "https://exemplo.invalid/b",
        "Quebra-cabeça fictício usado só nos testes.", null, "https://exemplo.invalid/b.gba", "Exemplo B.gba", 262_144, "b".repeat(64)),
    StoreEntry("megadrive/Exemplo C.md", "Exemplo C", SystemId("megadrive"), "2022", "Grupo Fictício", "Freeware", "https://exemplo.invalid/c",
        null, null, "https://exemplo.invalid/c.md", "Exemplo C.md", 1_048_576, "c".repeat(64)),
)

@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var store: FakeGameStore
    @Inject lateinit var library: FakeLibraryRepository

    @Before
    fun setUp() = hiltRule.inject()

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun waitFor(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    /** A lista é recalculada fora da thread principal: espera o contador mudar. */
    private fun countIs(n: Int) {
        val text = if (n == 1) "1 jogo" else "$n jogos"
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("store_count") and androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun click(tag: String) {
        waitFor(tag)
        node(tag).performClick()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    private fun openStore() {
        click("nav_transfer")
        waitFor("screen_transfer")
        compose.onNodeWithTag("transfer_list").performScrollToNodeSafe("open_store")
        click("open_store")
        waitFor("screen_store")
    }

    private fun SemanticsNodeInteraction.performScrollToNodeSafe(tag: String) =
        runCatching { performScrollToNode(hasTestTag(tag)) }

    @Test
    fun catalogo_vazio_mostra_em_breve() {
        openStore()
        waitFor("store_soon")
        screenshot("44_loja_em_breve")
    }

    @Test
    fun lista_busca_filtro_e_baixar() {
        store.catalog.value = StoreCatalogState.Ready(fakeEntries())
        openStore()
        waitFor("store_list")
        countIs(3)
        screenshot("45_loja_lista")
        // Filtro por console.
        click("store_sys_gba")
        countIs(1)
        click("store_sys_all")
        // Busca pelo teclado do controle (nome do jogo ou do autor): "grupo".
        click("store_search")
        "grupo".forEach { click("store_key_$it") }
        compose.onNodeWithTag("store_query", useUnmergedTree = true).assertTextContains("grupo")
        click("store_key_ok")
        countIs(1)
        node("store_item_megadrive/Exemplo C.md").assertExists()
        // Baixar: o botão vira o progresso. A permissão de notificação já foi respondida
        // (no aparelho, a janela do sistema responde e o download começa do mesmo jeito).
        org.robolectric.Shadows.shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        click("store_action_megadrive/Exemplo C.md")
        assertEquals(listOf("megadrive/Exemplo C.md"), store.requested)
        compose.onNodeWithTag("store_action_megadrive/Exemplo C.md").assertTextContains("Baixando 50%", substring = true)
        screenshot("46_loja_baixando")
    }

    @Test
    fun jogo_ja_baixado_vira_jogar() {
        store.catalog.value = StoreCatalogState.Ready(fakeEntries())
        library.games.value = listOf(FakeLibraryRepository.game(9, SystemId("nes"), "Exemplo A", "Exemplo A.nes"))
        openStore()
        waitFor("store_list")
        compose.onNodeWithTag("store_action_nes/Exemplo A.nes").assertTextContains("Jogar", substring = true)
        click("store_action_nes/Exemplo A.nes")
        waitFor("screen_details")
    }

    @Test
    fun jogo_que_veio_num_pacote_tambem_vira_jogar() {
        // O .7z baixado vira um .cue com outro nome: antes ficava em "Conferindo…" para sempre.
        val entry = fakeEntries().first().copy(id = "psx/Exemplo.7z", system = SystemId("psx"), fileName = "Exemplo.7z")
        store.catalog.value = StoreCatalogState.Ready(listOf(entry))
        store.downloads.value = mapOf(entry.id to com.retroplay.feature.store.DownloadState.Verifying)
        openStore()
        waitFor("store_list")
        val button = "store_action_${entry.id}"
        compose.onNodeWithTag(button).assertTextContains("Preparando", substring = true)
        // Guardado, com a varredura da biblioteca ainda rodando.
        val file = File.createTempFile("disco", ".cue")
        store.installed.value = mapOf(entry.id to file.absolutePath)
        store.downloads.value = mapOf(entry.id to com.retroplay.feature.store.DownloadState.Done)
        fun shows(text: String) = compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag(button) and androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        shows("Pronto")
        library.games.value = listOf(FakeLibraryRepository.game(9, SystemId("psx"), "Exemplo", "disco.cue").copy(uri = file.absolutePath))
        shows("Jogar")
        // Apagado da biblioteca: dá para baixar de novo.
        file.delete()
        library.games.value = emptyList()
        shows("Baixar")
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
