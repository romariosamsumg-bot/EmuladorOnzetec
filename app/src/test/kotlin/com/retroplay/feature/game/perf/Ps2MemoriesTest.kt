package com.retroplay.feature.game.perf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.domain.settings.Ps2Class
import com.retroplay.domain.settings.Ps2Memory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class Ps2MemoriesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences("ps2_learning_test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    @Test
    fun aprendido_por_jogo_celular_e_motor() {
        val mem = Ps2Memories(prefs, "celular A")
        mem.write("armsx2|ps2:jogo", vulkan = true, Ps2Memory(Ps2Class.OK, Ps2Class.STRONG))
        assertEquals(Ps2Memory(Ps2Class.OK, Ps2Class.STRONG), Ps2Memories(prefs, "celular A").read("armsx2|ps2:jogo", true))
        // Outro motor de vídeo, outro jogo e outro celular começam do zero.
        assertEquals(Ps2Memory(), mem.read("armsx2|ps2:jogo", false))
        assertEquals(Ps2Memory(), mem.read("armsx2|ps2:outro", true))
        assertEquals(Ps2Memory(), Ps2Memories(prefs, "celular B").read("armsx2|ps2:jogo", true))
        assertTrue(mem.firstTime("armsx2|ps2:jogo", true))
        mem.markSeen("armsx2|ps2:jogo", true)
        assertFalse(mem.firstTime("armsx2|ps2:jogo", true))
        mem.forgetAll()
        assertEquals(Ps2Memory(), mem.read("armsx2|ps2:jogo", true))
    }

    @Test
    fun memoria_de_efeitos_fica_na_pasta_do_nucleo_e_pode_ser_apagada() {
        val files = File(context.filesDir, "ps2test").apply { deleteRecursively() }
        val dir = Ps2Memories.effectsDir(files)
        assertEquals(File(files, "system/pcsx2/cache"), dir)
        dir.mkdirs()
        File(dir, "vulkan_shaders.bin").writeBytes(ByteArray(1000))
        File(dir, "vulkan_pipelines.bin").writeBytes(ByteArray(500))
        assertEquals(1500L, Ps2Memories.effectsBytes(files))
        Ps2Memories.clearEffects(files)
        assertEquals(0L, Ps2Memories.effectsBytes(files))
        assertTrue(dir.isDirectory)
        // Sem a pasta: zero, sem erro.
        files.deleteRecursively()
        assertEquals(0L, Ps2Memories.effectsBytes(files))
        Ps2Memories.clearEffects(files)
    }
}
