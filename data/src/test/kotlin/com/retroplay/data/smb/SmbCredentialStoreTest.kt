package com.retroplay.data.smb

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmbCredentialStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("smb_credentials", Context.MODE_PRIVATE)
    private val loc = SmbLocation("192.168.0.10", 445, "Jogos", "")
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = AesGcmCipher { key }

    @Before
    fun clear() = prefs.edit().clear().commit().let { }

    private fun storedPass() = prefs.all.entries.single { it.key.endsWith("|pass") }.value as String

    @Test
    fun senha_fica_cifrada_no_aparelho_e_volta_igual() {
        val store = SmbCredentialStore(context, cipher)
        store.put(loc, SmbCredentials("ana", "Senha123", "CASA"))
        assertTrue(storedPass().startsWith("v1:"))
        assertFalse(prefs.all.values.any { it.toString().contains("Senha123") })
        assertEquals(SmbCredentials("ana", "Senha123", "CASA"), store.get(loc))
    }

    @Test
    fun cada_gravacao_usa_um_iv_novo() {
        val store = SmbCredentialStore(context, cipher)
        store.put(loc, SmbCredentials("ana", "Senha123"))
        val first = storedPass()
        store.put(loc, SmbCredentials("ana", "Senha123"))
        assertTrue(first != storedPass())
    }

    @Test
    fun senha_antiga_em_texto_puro_e_migrada() {
        prefs.edit().putString("192.168.0.10:445/jogos|user", "ana").putString("192.168.0.10:445/jogos|pass", "Antiga1")
            .putString("192.168.0.10:445/jogos|domain", "").commit()
        val store = SmbCredentialStore(context, cipher)
        assertEquals("Antiga1", store.get(loc)!!.password)
        assertTrue(storedPass().startsWith("v1:"))
        assertEquals("Antiga1", store.get(loc)!!.password)
    }

    @Test
    fun senha_que_nao_abre_pede_de_novo() {
        SmbCredentialStore(context, cipher).put(loc, SmbCredentials("ana", "Senha123"))
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertNull(SmbCredentialStore(context, AesGcmCipher { other }).get(loc))
    }

    @Test
    fun sem_senha_continua_sem_senha() {
        val store = SmbCredentialStore(context, cipher)
        store.put(loc, SmbCredentials("convidado", ""))
        assertEquals("", storedPass())
        assertEquals("", store.get(loc)!!.password)
    }
}
