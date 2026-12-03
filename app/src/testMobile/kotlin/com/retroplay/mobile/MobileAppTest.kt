package com.retroplay.mobile

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.BuildConfig
import com.retroplay.MainActivity
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeCoreRepository
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.feature.game.GameActivity
import com.retroplay.feature.game.GameLauncher
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.inject.Inject

/** App de celular em pé (Pixel-like 411×891 dp): barra inferior, telas em coluna, toque. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, qualifiers = "b+pt+BR-w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MobileAppTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var library: FakeLibraryRepository
    @Inject lateinit var cores: FakeCoreRepository
    @Inject lateinit var store: com.retroplay.fakes.FakeGameStore

    @Before
    fun setUp() = hiltRule.inject()

    private fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun waitFor(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        waitFor(tag)
        node(tag).performClick()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        if (System.getProperty("retroplay.screenshots") != "true") return
        val dir = File("build/screenshots/mobile").apply { mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seed() {
        library.games.value = listOf(
            FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World"),
            FakeLibraryRepository.game(2, SystemRegistry.Ids.MEGA_DRIVE, "Sonic The Hedgehog", "sonic.md"),
            FakeLibraryRepository.game(3, SystemRegistry.Ids.SNES, "Donkey Kong Country", favorite = true),
        )
    }

    @Test
    fun e_o_app_de_celular() {
        assertFalse(BuildConfig.TV_APP)
    }

    @Test
    fun biblioteca_vazia_leva_a_adicionar_jogos() {
        waitFor("home_empty_state")
        node("bottom_bar").assertIsDisplayed()
        screenshot("01_inicio_vazia")
        tap("home_empty_state_action")
        waitFor("screen_library")
        node("import_files").assertIsDisplayed()
        screenshot("02_adicionar_jogos")
    }

    @Test
    fun inicio_detalhes_e_jogar() {
        seed()
        cores.complete()
        waitFor("hero")
        screenshot("03_inicio")
        tap("game_1")
        waitFor("screen_details")
        node("details_title").assertTextContains("Super Mario World")
        screenshot("04_detalhes")
        node("details_play").performClick()
        repeat(200) {
            if (shadowOf(compose.activity).peekNextStartedActivity() != null) return@repeat
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(GameActivity::class.java.name, intent.component!!.className)
        assertEquals("snes", intent.getStringExtra(GameLauncher.EXTRA_SYSTEM))
    }

    @Test
    fun jogar_com_amigos_pelos_detalhes() {
        seed()
        cores.complete()
        waitFor("hero")
        tap("game_1")
        waitFor("screen_details")
        tap("details_friends")
        waitFor("screen_netplay")
        waitFor("np_create")
        node("np_searching").assertIsDisplayed()
        node("np_by_address").assertIsDisplayed()
        screenshot("30_jogar_com_amigos")
    }

    @Test
    fun jogar_com_amigos_pela_inicio_escolhe_o_jogo() {
        seed()
        waitFor("hero")
        tap("home_friends")
        waitFor("screen_netplay")
        node("np_searching").assertIsDisplayed()
        screenshot("31_amigos_pela_inicio")
        tap("np_create")
        waitFor("np_pick_list")
        node("np_pick_1").assertIsDisplayed()
        screenshot("32_amigos_escolher_jogo")
    }

    @Test
    fun abas_consoles_busca_favoritos_e_ajustes() {
        seed()
        tap("tab_library")
        tap("lib_tab_consoles")
        waitFor("system_snes")
        node("count_snes").assertTextContains("2 jogos", substring = true)
        screenshot("05_consoles")
        tap("system_snes")
        waitFor("screen_console_snes")
        waitFor("game_3")
        node("game_2").assertDoesNotExist()
        screenshot("06_console")

        tap("tab_search")
        waitFor("search_field")
        node("search_field").performTextInput("sonic")
        compose.mainClock.advanceTimeBy(500)
        waitFor("game_2")
        node("game_1").assertDoesNotExist()
        screenshot("07_busca")

        tap("tab_favorites")
        waitFor("game_3")
        node("game_1").assertDoesNotExist()

        tap("tab_settings")
        waitFor("page_CONTROLS")
        screenshot("08_ajustes")
        tap("page_CONTROLS")
        waitFor("settings_list")
        screenshot("09_ajustes_controles")
        tap("settings_back")
        waitFor("page_IMAGE_SOUND")
        tap("page_IMAGE_SOUND")
        waitFor("settings_list")
        screenshot("09b_ajustes_imagem_som")
        tap("settings_back")
        // Avançado: as categorias técnicas, com ajuste por console.
        tap("settings_advanced_open")
        waitFor("cat_VIDEO")
        screenshot("09c_ajustes_avancado")
        tap("cat_VIDEO")
        waitFor("settings_list")
        screenshot("09d_avancado_video")
        tap("settings_back")
        waitFor("cat_VIDEO")
        tap("settings_back")
        waitFor("page_CONTROLS")
    }

    @Test
    fun opcoes_do_jogo_em_folha_inferior() {
        seed()
        waitFor("game_1")
        tap("game_1")
        tap("details_options")
        waitFor("options_sheet")
        screenshot("10_opcoes")
        // Campo de texto dentro de janela não fica "ocioso" no Robolectric: confere só as opções.
        node("options_rename").assertExists()
        node("options_settings").assertExists()
        node("cover_AUTO").assertExists()
    }

    @Test
    fun deitado_tambem_funciona() {
        seed()
        waitFor("hero")
        compose.activityRule.scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        org.robolectric.RuntimeEnvironment.setQualifiers("b+pt+BR-w891dp-h411dp-land-xxhdpi")
        compose.waitForIdle()
        waitFor("bottom_bar")
        screenshot("11_inicio_deitado")
    }

    @Test
    fun voltar_na_inicio_pergunta_antes_de_sair() {
        seed()
        waitFor("hero")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("exit_dialog")
        screenshot("12_sair")
        tap("exit_cancel")
        org.junit.Assert.assertFalse(compose.activity.isFinishing)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        tap("exit_confirm")
        org.junit.Assert.assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun midia_pela_inicio() {
        seed()
        tap("home_media")
        waitFor("media_grid")
        node("media_0").assertExists()
        screenshot("13_midia")
        tap("media_filter_HIGHLIGHTS")
        node("media_1").assertDoesNotExist()
    }

    @Test
    fun direcional_na_tela_explica_cada_opcao() {
        tap("tab_settings")
        tap("page_CONTROLS")
        waitFor("settings_list")
        compose.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("set_controls.touch_dpad"))
        tap("set_controls.touch_dpad")
        waitFor("choice_dialog")
        waitFor("dpad_preview_arcade")
        compose.mainClock.advanceTimeBy(1100)
        screenshot("14_direcional_opcoes")
        compose.onNodeWithText("bolinha se inclina", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun biblioteca_filtra_por_console_e_estilo_e_tem_aba_de_consoles() {
        library.games.value = listOf(
            FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World").copy(year = "1990", developer = "Nintendo EAD"),
            FakeLibraryRepository.game(2, SystemRegistry.Ids.MEGA_DRIVE, "Sonic The Hedgehog", "sonic.md").copy(year = "1991", developer = "Sonic Team"),
            FakeLibraryRepository.game(3, SystemRegistry.Ids.SNES, "Donkey Kong Country").copy(year = "1994", developer = "Rare"),
            FakeLibraryRepository.game(4, SystemRegistry.Ids.MEGA_DRIVE, "Streets of Rage 2", "sor2.md", genre = "Beat'em Up").copy(year = "1992", developer = "SEGA"),
            FakeLibraryRepository.game(5, SystemRegistry.Ids.SNES, "Street Fighter II Turbo", genre = "Fighting").copy(year = "1993", developer = "Capcom"),
        )
        tap("tab_library")
        waitFor("lib_grid")
        compose.onNodeWithTag("lib_count").assertTextContains("5 de 5 jogos")
        screenshot("15_biblioteca")
        tap("lib_f_console")
        waitFor("lib_sheet_console")
        tap("lib_opt_megadrive")
        screenshot("16_biblioteca_filtro")
        tap("lib_opt_done")
        compose.onNodeWithTag("lib_count").assertTextContains("2 de 5 jogos")
        tap("lib_f_genre")
        tap("lib_opt_g_beatemup")
        tap("lib_opt_done")
        compose.onNodeWithTag("lib_count").assertTextContains("1 de 5 jogos")
        node("game_4").assertExists()
        // Espera a folha terminar de descer (senão o toque cai no fundo escurecido dela).
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("lib_sheet_genre"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        tap("lib_f_clear")
        compose.onNodeWithTag("lib_count").assertTextContains("5 de 5 jogos")
        tap("lib_tab_consoles")
        waitFor("system_snes")
        screenshot("17_biblioteca_consoles")
    }

    @Test
    fun loja_baixar_jogos_vazia_e_com_itens() {
        tap("home_empty_state_action")
        waitFor("screen_library")
        compose.onNodeWithTag("screen_library").performScrollToNode(hasTestTag("open_store"))
        tap("open_store")
        waitFor("store_soon")
        screenshot("18_loja_em_breve")
        // Com jogos no catálogo (fictícios, só no teste): lista, filtro e Baixar.
        store.catalog.value = com.retroplay.feature.store.StoreCatalogState.Ready(
            listOf(
                com.retroplay.feature.store.StoreEntry(
                    "nes/Exemplo A.nes", "Exemplo A", com.retroplay.domain.system.SystemId("nes"), "2024", "Estúdio Fictício", "CC BY 4.0",
                    "https://exemplo.invalid/a", "Jogo fictício usado só nos testes.", null, "https://exemplo.invalid/a.nes", "Exemplo A.nes", 40_976, "a".repeat(64),
                ),
                com.retroplay.feature.store.StoreEntry(
                    "gba/Exemplo B.gba", "Exemplo B", com.retroplay.domain.system.SystemId("gba"), "2023", "Autora Fictícia", "MIT",
                    "https://exemplo.invalid/b", null, null, "https://exemplo.invalid/b.gba", "Exemplo B.gba", 262_144, "b".repeat(64),
                ),
            ),
        )
        waitFor("store_list")
        tap("store_action_gba/Exemplo B.gba")
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Baixando 50%"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        screenshot("19_loja_lista")
        assertEquals(listOf("gba/Exemplo B.gba"), store.requested)
    }
}
