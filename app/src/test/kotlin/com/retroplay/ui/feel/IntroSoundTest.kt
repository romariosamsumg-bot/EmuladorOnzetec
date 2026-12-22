package com.retroplay.ui.feel

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class IntroSoundTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After fun tearDown() = IntroSound.reset()

    @Test
    fun desligada_ou_sem_sons_nao_toca_nem_segura_a_musica() {
        IntroSound.mirror(context, on = false, sounds = true, volume = 0.5f, haptics = true)
        assertFalse(IntroSound.play(context))
        assertFalse(IntroSound.holdingMusic)
        IntroSound.mirror(context, on = true, sounds = false, volume = 0.5f, haptics = true)
        assertFalse(IntroSound.play(context))
        assertFalse(IntroSound.holdingMusic)
    }

    @Test
    fun celular_no_silencioso_nao_toca() {
        IntroSound.mirror(context, on = true, sounds = true, volume = 0.5f, haptics = false)
        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertFalse(IntroSound.play(context))
        assertFalse(IntroSound.holdingMusic)
        assertFalse(IntroSound.hapticsOn(context))
        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_NORMAL
    }

    @Test
    fun musica_so_espera_enquanto_a_vinheta_segura() {
        // Sem vinheta tocando, liberar não faz nada (e não começa a música sem configurações).
        IntroSound.releaseMusic(context)
        assertFalse(IntroSound.holdingMusic)
    }

    @Test
    fun volume_da_vinheta_segue_o_dos_sons_mais_alto() {
        assertEquals(0.55f, IntroSound.gainFor(0.25f), 0.001f)
        assertEquals(0.7f, IntroSound.gainFor(0.5f), 0.001f)
        assertEquals(1f, IntroSound.gainFor(1f), 0.001f)
        assertTrue(IntroSound.gainFor(0.25f) > 0.25f)
    }
}
