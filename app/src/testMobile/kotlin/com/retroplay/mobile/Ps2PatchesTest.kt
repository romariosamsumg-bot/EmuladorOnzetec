package com.retroplay.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.retroplay.feature.game.perf.Ps2Launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class Ps2PatchesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun ajustes_do_ps2_vem_no_apk_e_vao_para_a_pasta_do_nucleo() {
        val system = tmp.newFolder("system")
        assertTrue(Ps2Launch.installPatches(context, system, 357))
        val dest = File(system, "pcsx2/resources/patches.zip")
        // O arquivo oficial do PCSX2, sem alteração.
        assertEquals("bb21a32a32d6d817252e28217647db536a85894ada3db77913929c7283a4b459", sha256(dest))

        // Mesma versão do app: não copia de novo; versão nova: copia.
        dest.writeText("velho")
        assertTrue(Ps2Launch.installPatches(context, system, 357))
        assertEquals("velho", dest.readText())
        assertTrue(Ps2Launch.installPatches(context, system, 358))
        assertEquals(2_184_203L, dest.length())
    }
}
