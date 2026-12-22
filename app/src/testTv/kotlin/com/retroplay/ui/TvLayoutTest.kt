package com.retroplay.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.library.*
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.domain.transfer.*
import com.retroplay.fakes.FakeLibraryRepository
import com.retroplay.feature.home.*
import com.retroplay.feature.transfer.TransferContent
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun node(tag:String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun press(key:Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }
    private fun shot(name:String) {
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    @Test fun normal() = transfer(1f, true)
    @Test fun enlarged() = transfer(1.6f, false)
    private fun transfer(scale:Float, ready:Boolean) {
        val url="http://192.168.100.115:8080"
        compose.setContent {
            TvRoot {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                    Box(Modifier.fillMaxSize().padding(start=88.dp)) {
                        TransferContent(DefaultFolders("/storage/emulated/0/Jogos",ready,"app"), emptyList(),
                            ScanState.Idle(null), 43, emptyList(), CopyState.Idle,
                            PhoneTransferState.Running(url,emptyList(),"4821",url),
                            if (ready) emptyList() else (1L..3L).map { IncomingFile(it,"Teste $it.zip",it,5, IncomingFile.Status.RECEIVING) },
                            false,{},{},{},{},{},{},{})
                    }
                }
            }
        }
        node(if(ready) "scan_now" else "grant_access").assertIsFocused()
        val qr=node("transfer_qr").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pin=node("transfer_pin").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val panel=node("phone_section").fetchSemanticsNode().boundsInRoot
        check(qr.width >= 160 && qr.height == qr.width && qr.bottom <= pin.top && pin.bottom <= panel.bottom)
        shot("tv_transfer_$scale")
        press(Key.DirectionDown)
        node("open_store").assertIsFocused()
        check(qr == node("transfer_qr").fetchSemanticsNode().boundsInRoot)
        repeat(if(ready) 1 else 2) { press(Key.DirectionDown) }
        node("add_folder").assertIsFocused()
    }
    @Test fun cards() {
        val games=(1L..12L).map { FakeLibraryRepository.game(it,SystemRegistry.SNES.id,"Jogo $it") }
        compose.setContent {
            TvRoot {
                Box(Modifier.fillMaxSize().padding(start=88.dp)) {
                    HomeScreen(HomeState(games.first(), listOf(HomeRow(RowType.RecentlyAdded,games)),true),
                        SystemRegistry,{},{},{},{})
                }
            }
        }
        node("hero_play").assertIsFocused()
        press(Key.DirectionDown)
        val selected=(1..3).first { compose.onAllNodes(hasTestTag("card_recent/$it") and isFocused(), useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() }
        repeat(selected-1){ press(Key.DirectionLeft) }
        node("card_recent/1").assertIsFocused()
        val pos=node("card_recent/1").fetchSemanticsNode().boundsInRoot
        press(Key.DirectionRight)
        node("card_recent/2").assertIsFocused()
        fun left(id: Int) = node("card_recent/$id").fetchSemanticsNode().boundsInRoot.left
        val pivot = left(2)
        check(kotlin.math.abs(pivot - pos.left) < pos.width * 0.08f) { "pivô inicial: $pos, $pivot" }
        node("focus_title").assertTextContains("Jogo 2", substring = true)
        shot("tv_home")
        press(Key.DirectionRight)
        node("card_recent/3").assertIsFocused()
        check(kotlin.math.abs(left(3) - pivot) <= 2f) { "pivô: $pivot, ${left(3)}" }
        press(Key.DirectionLeft)
        node("card_recent/2").assertIsFocused()
        check(kotlin.math.abs(left(2) - pivot) <= 2f)
        repeat(10){press(Key.DirectionRight)}
        node("card_recent/12").assertIsFocused().assertIsDisplayed()
    }

    /** Beta 1.2.82: Top 10 numerado, "Continuar" com "há quanto tempo" e fileira editorial. */
    @Test fun streaming_rows() {
        val now = System.currentTimeMillis()
        val games=(1L..12L).map { FakeLibraryRepository.game(it,SystemRegistry.SNES.id,"Jogo $it").copy(lastPlayedAt = now - it * 86_400_000L, playTimeMs = 80 * 60_000L, playCount = 20 - it.toInt()) }
        val rows = listOf(
            HomeRow(RowType.ContinuePlaying, games.take(3)),
            HomeRow(RowType.MostPlayed, games),
            HomeRow(RowType.Editorial(EditorialKind.BECAUSE, "Jogo 1"), games.drop(4)),
        )
        compose.setContent {
            TvRoot {
                Box(Modifier.fillMaxSize().padding(start=88.dp)) {
                    HomeScreen(HomeState(games.first(), rows, true), SystemRegistry,{},{},{},{})
                }
            }
        }
        node("hero_play").assertIsFocused()
        // Continuar: "há 1 dia · 1 h 20 min".
        node("card_continue/2_ago").assertTextContains("·", substring = true)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        node("card_most_played/1").assertIsFocused()
        compose.onNodeWithText("Top 10", substring = true).assertExists()
        // O número fica à esquerda da capa e à vista.
        fun bounds(tag: String) = node(tag).fetchSemanticsNode().boundsInRoot
        // (O card em foco cresce um pouco e pode cobrir a beira do número, como na Netflix.)
        check(bounds("rank_2").right <= bounds("card_most_played/2").left + 2f) { "número sobre a capa: ${bounds("rank_2")} ${bounds("card_most_played/2")}" }
        check(bounds("rank_1").left >= 0f)
        shot("tv_home_top10")
        press(Key.DirectionRight)
        val pivot = bounds("card_most_played/2").left
        repeat(2) { press(Key.DirectionRight) }
        node("card_most_played/4").assertIsFocused()
        // O card em foco para no mesmo lugar e o número dele continua à vista.
        check(kotlin.math.abs(bounds("card_most_played/4").left - pivot) <= 2f) { "pivô: $pivot, ${bounds("card_most_played/4")}" }
        check(bounds("rank_4").left >= 0f)
        // Só 10 na fileira.
        repeat(7) { press(Key.DirectionRight) }
        node("card_most_played/10").assertIsFocused()
        node("rank_10").assertIsDisplayed()
        node("rank_11").assertDoesNotExist()
        node("card_most_played/11").assertDoesNotExist()
        // "10" é mais largo, mas não invade o card anterior.
        check(bounds("rank_10").left >= bounds("card_most_played/9").right - 2f) { "${bounds("rank_10")} ${bounds("card_most_played/9")}" }
        shot("tv_home_top10_end")
        press(Key.DirectionDown)
        // Desce para a fileira editorial (no card logo abaixo, como nas outras fileiras).
        val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } }
        check(focused.any { it.startsWith("card_ed_because/") }) { "foco: $focused" }
        compose.onNodeWithText("Porque você jogou Jogo 1").assertExists()
    }

    @androidx.compose.runtime.Composable
    private fun TvRoot(content: @androidx.compose.runtime.Composable () -> Unit) {
        RetroPlayTheme {
            androidx.tv.material3.Surface(
                modifier = Modifier.fillMaxSize(),
                shape = androidx.compose.ui.graphics.RectangleShape,
                colors = androidx.tv.material3.SurfaceDefaults.colors(containerColor = androidx.tv.material3.MaterialTheme.colorScheme.background)
            ) { com.retroplay.ui.components.TvCanvas { content() } }
        }
    }

    @Test fun settings() {
        val ctx = compose.activity
        val prefs = com.retroplay.fakes.InMemorySettings()
        val vm = com.retroplay.feature.settings.SettingsViewModel(
            androidx.lifecycle.SavedStateHandle(),ctx,prefs,FakeLibraryRepository(),
            com.retroplay.fakes.FakeCoreRepository(),SystemRegistry,
            com.retroplay.data.settings.CoreOptionsCache(ctx.cacheDir),
            com.retroplay.data.library.GamesFolderManager(ctx,SystemRegistry),
            com.retroplay.fakes.FakeProfiles(prefs),
            { error("backup") }, { error("smb") }, { error("credentials") },
            com.retroplay.feature.update.UpdateManager(ctx,okhttp3.OkHttpClient(),prefs,com.retroplay.feature.update.UpdateConfig(null)),
            com.retroplay.feature.family.FamilyGate(prefs),
        )
        compose.setContent {
            TvRoot {
                Box(Modifier.fillMaxSize().padding(start=88.dp)) {
                    com.retroplay.feature.settings.SettingsScreen(vm, prefs.snapshots.value, {})
                }
            }
        }
        node("cat_VIDEO").assertIsFocused()
        repeat(2){press(Key.DirectionDown)}
        node("cat_CONTROLS").assertIsFocused()
        shot("tv_settings")
        node("settings_list").performScrollToNode(hasTestTag("advanced_controller"))
        node("remap").assertDoesNotExist()
        node("advanced_controller").performClick()
        node("settings_list").performScrollToNode(hasTestTag("remap"))
        node("remap").assertIsDisplayed()
        node("settings_list").performScrollToNode(hasTestTag("advanced_controller"))
        node("advanced_controller").performClick()
        node("remap").assertDoesNotExist()
    }
}
