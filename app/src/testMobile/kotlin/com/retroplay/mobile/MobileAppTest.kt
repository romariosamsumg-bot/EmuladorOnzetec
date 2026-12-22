package com.retroplay.mobile

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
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
import org.junit.Assert.assertTrue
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
    @Inject lateinit var settings: com.retroplay.domain.settings.SettingsRepository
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
    fun meu_perfil_pelos_ajustes() {
        seed()
        library.games.value = library.games.value.map {
            if (it.id == 1L) it.copy(playCount = 3, playTimeMs = 2 * 3_600_000L, lastPlayedAt = 1_000, completedAt = 2_000) else it
        }
        tap("tab_settings")
        tap("settings_profile")
        waitFor("screen_my_profile")
        node("my_profile_name").assertExists()
        node("my_profile_switch").assertExists()
        node("stat_games").assertExists()
        waitFor("my_profile_most_played_1")
        screenshot("70_meu_perfil")
        tap("my_profile_most_played_1")
        waitFor("screen_details")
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
    fun revista_abre_a_materia_e_joga_o_jogo_citado() {
        seed()
        tap("tab_magazine")
        waitFor("magazine_cover")
        node("magazine_edition").assertTextContains("Edição 3", substring = true)
        screenshot("61_revista")
        tap("magazine_tab_curiosidade")
        waitFor("article_seis-em-um")
        node("article_ultima-ficha").assertDoesNotExist()
        tap("magazine_tab_all")
        tap("magazine_cover")
        waitFor("article_title")
        compose.onNodeWithTag("article_title").assertTextContains("A última ficha")
        screenshot("61b_leitura")
        tap("hero_photo")
        tap("close_photo")
        tap("article_font")
        tap("next_article")
        compose.onNodeWithTag("article_title").assertTextContains("Seis jogos, uma máquina")
        tap("previous_article")
        node("story_ultima-ficha").performScrollToNode(hasTestTag("quiz_1"))
        tap("quiz_1")
        node("answer").assertTextContains("Acertou", substring = true)
        tap("back")
        waitFor("magazine_cover")
        // A edição 1 continua lá embaixo, na aba "Tudo".
        compose.onNodeWithTag("magazine_list").performScrollToNode(hasTestTag("magazine_edition_1"))
        node("magazine_edition_1").assertTextContains("Edição 1", substring = true)
        compose.onNodeWithTag("magazine_list").performScrollToNode(hasTestTag("article_guerra-16-bits"))
        // Super Mario World está na biblioteca: a matéria mostra "Na sua biblioteca".
        compose.onNodeWithTag("article_guerra-16-bits").assertTextContains("Na sua biblioteca", substring = true)
        tap("article_guerra-16-bits")
        waitFor("article_title")
        compose.onNodeWithTag("article_title").assertTextContains("A guerra dos 16 bits")
        waitFor("article_play_1")
        screenshot("62_materia")
        tap("back")
        // Volta para a revista, na fileira onde estava.
        waitFor("screen_magazine")
    }

    @Test
    fun revista_folheia_e_reabre_no_mesmo_trecho() {
        seed()
        tap("tab_magazine")
        waitFor("magazine_cover")
        node("shelf").performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        node("magazine_edition").assertTextContains("Edição 2", substring = true)
        tap("magazine_cover")
        waitFor("article_title")
        node("article_title").assertTextContains("PlayStation 2", substring = true)
        node("article_pages").performTouchInput { swipeLeft() }
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        waitFor("story_ps2-em-numeros")
        node("story_ps2-em-numeros").performScrollToNode(hasTestTag("article_sources"))
        compose.waitForIdle()
        tap("back")
        tap("resume_article")
        waitFor("story_ps2-em-numeros")
        node("article_sources").assertIsDisplayed()
    }

    @Test
    fun revista_por_ano_e_voce_sabia_na_ficha_do_jogo() {
        seed()
        tap("tab_magazine")
        waitFor("magazine_tab_years")
        node("magazine_tab_years").performScrollTo()
        tap("magazine_tab_years")
        waitFor("year_1977")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("O Atari 2600 (VCS) chega", substring = true)).fetchSemanticsNodes().isNotEmpty())
        screenshot("65_revista_por_ano")
        // Sonic: o "Você sabia?" leva à matéria do mascote.
        tap("tab_search")
        waitFor("search_field")
        node("search_field").performTextInput("sonic")
        compose.mainClock.advanceTimeBy(500)
        waitFor("game_2")
        tap("game_2")
        waitFor("details_trivia")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Você sabia?")).fetchSemanticsNodes().isNotEmpty())
        node("details_trivia").performScrollTo()
        screenshot("66_voce_sabia")
        tap("details_trivia_read")
        waitFor("article_title")
        compose.onNodeWithTag("article_title").assertTextContains("Sonic", substring = true)
    }

    @Test
    fun como_rodou_vira_selo_e_com_problemas_troca_o_nucleo() {
        seed()
        waitFor("game_1")
        tap("game_1")
        waitFor("compat_rate")
        compose.onNodeWithTag("compat_badge").assertTextContains("Como rodou?", substring = true)
        val snes = SystemRegistry.SNES
        val other = com.retroplay.domain.library.Compat.alternative(snes, snes.defaultCore.id)!!.id
        val key = com.retroplay.domain.settings.ScopeRef.game(com.retroplay.domain.settings.GameKey.of(SystemRegistry.Ids.SNES, "Super Mario World.sfc"))
        fun value(s: com.retroplay.domain.settings.SettingDef<String>, done: (String?) -> Boolean = { it != null }): String? {
            var v: String? = null
            repeat(50) {
                compose.waitForIdle()
                v = kotlinx.coroutines.runBlocking { settings.current().get(s, key) }
                if (done(v)) return v
                Thread.sleep(100)
            }
            return v
        }
        tap("compat_issues")
        assertEquals("issues", value(com.retroplay.domain.settings.AppSettings.COMPAT_MINE))
        assertEquals(other, value(com.retroplay.domain.settings.AppSettings.CORE))
        compose.onNodeWithTag("compat_badge").assertTextContains("Com problemas (pelo seu relato)", substring = true)
        screenshot("60_como_rodou")
        // Tocar de novo no mesmo selo apaga o relato.
        tap("compat_issues")
        assertEquals(null, value(com.retroplay.domain.settings.AppSettings.COMPAT_MINE) { it == null })
    }

    @Test
    fun eu_zerei_gera_o_cartao_e_vai_para_a_estante() {
        seed()
        library.games.value = library.games.value.map { if (it.id == 3L) it.copy(completedAt = 1_000L, playTimeMs = 5_400_000L) else it }
        // Estante na Início com o jogo já zerado; abre o jogo pela estante.
        waitFor("shelf_3")
        screenshot("59_estante")
        tap("shelf_3")
        waitFor("details_completed")
        compose.onNodeWithTag("details_completed").assertTextContains("Zerado em", substring = true)
        tap("details_completed")
        waitFor("completed_dialog")
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("completed_card"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        node("completed_share").assertIsDisplayed()
        screenshot("57_eu_zerei")
        // "Não zerei" desfaz; "Eu zerei!" marca de novo, com a data de hoje.
        tap("completed_undo")
        compose.waitUntil(10_000) { library.games.value.first { it.id == 3L }.completedAt == null }
        compose.onNodeWithTag("details_completed").assertTextContains("Eu zerei!")
        tap("details_completed")
        compose.waitUntil(10_000) { (library.games.value.first { it.id == 3L }.completedAt ?: 0L) > 1_000L }
        waitFor("completed_dialog")
    }

    @Test
    fun inicio_detalhes_e_jogar() {
        seed()
        cores.complete()
        waitFor("game_1")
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
    fun jogo_recente_aparece_em_continuar_no_destaque() {
        // O cartão "Continuar" só existe para quem já jogou; sem isso a Início abre no carrossel.
        library.games.value = listOf(FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World", lastPlayedAt = 1_000L))
        waitFor("hero")
        compose.onNode(
            androidx.compose.ui.test.hasAnyAncestor(hasTestTag("hero")) and androidx.compose.ui.test.hasText("Super Mario World"),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Inject
    lateinit var saves: com.retroplay.data.saves.SaveStateStore

    @Test
    fun continuar_de_onde_parei_volta_para_o_save() {
        cores.complete()
        saves.write(SystemRegistry.Ids.SNES, "Super Mario World.sfc", 0, byteArrayOf(1, 2, 3))
        library.games.value = listOf(FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World", lastPlayedAt = 1_000L))
        waitFor("hero_play")
        compose.onNodeWithTag("hero_play").assertTextContains("Continuar")
        screenshot("43_continuar_de_onde_parei")
        tap("hero_play")
        repeat(200) {
            if (shadowOf(compose.activity).peekNextStartedActivity() != null) return@repeat
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(GameActivity::class.java.name, intent.component!!.className)
        assertEquals(0, intent.getIntExtra(GameLauncher.EXTRA_LOAD_SLOT, -1))
    }

    @Test
    fun jogo_que_fechou_sozinho_oferece_voltar_de_onde_parou() {
        seed()
        cores.complete()
        waitFor("game_1")
        // O jogo (outro processo) caiu: ficou o registro dele e o save automático periódico.
        val recovery = com.retroplay.diagnostics.GameCrashLog.Recovery(
            "snes", "snes9x2010", "/jogos/smw.sfc", "Super Mario World.sfc", "Super Mario World", 1,
        )
        assertEquals(recovery, com.retroplay.diagnostics.GameCrashLog.Recovery.decode(recovery.encode()))
        val pending = File(compose.activity.filesDir, "logs/game-crashed.properties")
        pending.parentFile!!.mkdirs()
        pending.writeText(recovery.encode())
        saves.write(SystemRegistry.Ids.SNES, "Super Mario World.sfc", 0, byteArrayOf(1, 2, 3))
        // Voltar para a Início (como ao sair do jogo que fechou).
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitFor("crash_dialog")
        node("crash_resume").assertIsDisplayed()
        node("crash_other_core").assertIsDisplayed()
        screenshot("40_jogo_fechou_sozinho")
        tap("crash_resume")
        repeat(200) {
            if (shadowOf(compose.activity).peekNextStartedActivity() != null) return@repeat
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(GameActivity::class.java.name, intent.component!!.className)
        assertEquals("/jogos/smw.sfc", intent.getStringExtra(GameLauncher.EXTRA_ROM_PATH))
        assertEquals(0, intent.getIntExtra(GameLauncher.EXTRA_LOAD_SLOT, -1))
        // O aviso aparece uma vez só.
        compose.waitUntil(5_000) { !pending.exists() }
        compose.onAllNodes(hasTestTag("crash_dialog"), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun jogar_com_amigos_pelos_detalhes() {
        seed()
        cores.complete()
        waitFor("game_1")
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
        waitFor("game_1")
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

        // Favoritos saiu da barra (a Revista ficou no lugar): segue na fileira da Início.
        tap("tab_magazine")
        waitFor("magazine_cover")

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
    fun capas_e_fichas_sem_notas() {
        library.games.value = listOf(
            FakeLibraryRepository.game(1, SystemRegistry.Ids.SNES, "Super Mario World"),
            FakeLibraryRepository.game(2, SystemRegistry.Ids.MEGA_DRIVE, "Sonic The Hedgehog", "sonic.md"),
        )
        waitFor("game_1")
        compose.onNodeWithTag("cover_rating", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithTag("game_1", useUnmergedTree = true)[0].performTouchInput { click() }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithTag("details_rating", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun hack_mostra_baseado_em_e_nao_e_esse_jogo() {
        library.games.value = listOf(
            FakeLibraryRepository.game(1, SystemRegistry.Ids.NINTENDO_64, "Ocarina Redux", "ocarina-redux.7z")
                .copy(basedOn = "The Legend of Zelda - Ocarina of Time"),
        )
        waitFor("game_1")
        compose.onAllNodesWithTag("game_1", useUnmergedTree = true)[0].performTouchInput { click() }
        compose.mainClock.advanceTimeBy(400)
        waitFor("details_based_on")
        screenshot("80_ficha_baseado_em")
        tap("details_options")
        tap("options_match")
        waitFor("match_dialog")
        node("match_search").assertExists()
    }

    @Test
    fun deitado_tambem_funciona() {
        seed()
        waitFor("game_1")
        compose.activityRule.scenario.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        org.robolectric.RuntimeEnvironment.setQualifiers("b+pt+BR-w891dp-h411dp-land-xxhdpi")
        compose.waitForIdle()
        waitFor("bottom_bar")
        screenshot("11_inicio_deitado")
    }

    @Test
    fun voltar_na_inicio_pergunta_antes_de_sair() {
        seed()
        waitFor("game_1")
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
    fun destaque_compartilha_original_ou_vertical() {
        seed()
        tap("home_media")
        waitFor("media_grid")
        tap("media_filter_HIGHLIGHTS")
        tap("media_0")
        tap("media_share")
        waitFor("share_choice")
        node("share_original").assertExists()
        node("share_vertical").assertExists()
        screenshot("42_compartilhar_formato")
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
