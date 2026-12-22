package com.retroplay.ui

import android.app.AlertDialog
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.R
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeCoreRepository
import com.retroplay.feature.game.GameActivity
import com.retroplay.feature.game.GameLauncher
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import javax.inject.Inject

/** Erro ao abrir o jogo: diz o que aconteceu e oferece o que fazer com um botão. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class GameErrorTvTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject lateinit var cores: FakeCoreRepository

    @Before
    fun setUp() = hiltRule.inject()

    private fun waitForDialog(): AlertDialog {
        repeat(300) {
            (ShadowAlertDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }?.let { return it }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        error("o aviso de erro não apareceu")
    }

    @Test
    fun na_tv_ver_como_mostra_o_qr_code_do_manual() {
        cores.complete()
        val snes = SystemRegistry.byId(SystemRegistry.Ids.SNES)!!
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val intent = GameLauncher.intent(app, snes, snes.defaultCore, "/nao/existe/Super Mario World.sfc", "Super Mario World.sfc", "Super Mario World", 1)
        ActivityScenario.launch<GameActivity>(intent).use { scenario ->
            val dialog = waitForDialog()
            val message = shadowOf(dialog).message.toString()
            assertTrue(message, message.startsWith(app.getString(R.string.rom_error_not_found)))
            val fix = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            assertEquals(app.getString(R.string.error_fix_help), fix.text.toString())
            assertEquals(app.getString(R.string.error_fix_back), dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
            fix.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            // TV costuma não ter navegador: mostra o QR code do manual para ler no celular.
            val help = waitForDialog()
            assertTrue(help !== dialog)
            val text = shadowOf(help).message.toString()
            assertTrue(text, text.endsWith("manual.html#colocar-jogos"))
            scenario.onActivity { activity -> assertEquals(null, shadowOf(activity).nextStartedActivity) }
        }
    }
}
