package com.retroplay.feature.remotepad

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.domain.remotepad.MenuKey
import com.retroplay.feature.game.input.GameRumble
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Teclas e texto do celular viram teclas do Android na TV. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class RemoteKeysTest {
    @Test
    fun cada_tecla_aperta_e_solta() {
        val ok = RemoteKeys.press(MenuKey.OK)
        assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), ok.map { it.action })
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ok.first().keyCode)
        assertEquals(KeyEvent.KEYCODE_DEL, RemoteKeys.code(MenuKey.DELETE))
        assertEquals(KeyEvent.KEYCODE_BACK, RemoteKeys.code(MenuKey.BACK))
    }

    @Test
    fun texto_vira_letras_e_acento_que_falta_vai_sem_acento() {
        fun typed(text: String) = RemoteKeys.text(text)
            .filter { it.action == KeyEvent.ACTION_DOWN && it.unicodeChar != 0 }
            .joinToString("") { it.unicodeChar.toChar().toString() }
        assertEquals("Mario 64", typed("Mario 64"))
        assertEquals("Acao", typed("Ação"))
    }

    @Test
    fun forca_da_vibracao_vira_amplitude_do_motor() {
        assertEquals(0, GameRumble.amplitude(0f))
        assertEquals(255, GameRumble.amplitude(1f))
        assertEquals(127, GameRumble.amplitude(0.5f))
    }
}
