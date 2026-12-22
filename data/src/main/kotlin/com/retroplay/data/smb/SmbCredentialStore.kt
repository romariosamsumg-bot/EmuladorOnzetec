package com.retroplay.data.smb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra pequena para segredos guardados no aparelho. A implementação real usa uma chave do
 * cofre do Android (Keystore), que não sai do aparelho; os testes usam uma chave em memória.
 */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(data: ByteArray): ByteArray
}

/** AES-GCM com IV aleatório: o resultado é IV (12 bytes) + texto cifrado com etiqueta. */
open class AesGcmCipher(private val key: () -> SecretKey) : SecretCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    override fun decrypt(data: ByteArray): ByteArray {
        require(data.size > IV) { "dado curto" }
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV))
        return c.doFinal(data, IV, data.size - IV)
    }

    private companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

/** Chave "smb_credentials" no AndroidKeyStore, criada na primeira vez. */
class KeystoreCipher : AesGcmCipher({ keystoreKey() }) {
    private companion object {
        const val ALIAS = "onzetec_smb_credentials"

        fun keystoreKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return gen.generateKey()
        }
    }
}

/**
 * Usuário e senha de cada compartilhamento, guardados só no armazenamento privado do app
 * (fora do backup e das configurações exportadas). A senha é gravada cifrada ("v1:" + Base64);
 * senhas antigas em texto puro são lidas uma vez e regravadas cifradas.
 * Se a cifra falhar (chave apagada, aparelho com Keystore defeituoso), a senha não é devolvida:
 * o app pede de novo em vez de usar algo corrompido.
 */
class SmbCredentialStore internal constructor(context: Context, private val cipher: SecretCipher) {
    constructor(context: Context) : this(context, KeystoreCipher())

    private val prefs = context.getSharedPreferences("smb_credentials", Context.MODE_PRIVATE)

    private fun key(loc: SmbLocation) = "${loc.host.lowercase()}:${loc.port}/${loc.share.lowercase()}"

    fun get(loc: SmbLocation): SmbCredentials? {
        val k = key(loc)
        if (!prefs.contains("$k|user")) return null
        val stored = prefs.getString("$k|pass", "").orEmpty()
        val password = when {
            stored.isEmpty() -> ""
            stored.startsWith(PREFIX) -> open(stored) ?: return null
            else -> stored.also { seal(it)?.let { s -> prefs.edit().putString("$k|pass", s).apply() } }
        }
        return SmbCredentials(prefs.getString("$k|user", "").orEmpty(), password, prefs.getString("$k|domain", "").orEmpty())
    }

    fun put(loc: SmbLocation, creds: SmbCredentials) {
        val k = key(loc)
        val pass = if (creds.password.isEmpty()) "" else seal(creds.password) ?: ""
        prefs.edit().putString("$k|user", creds.user).putString("$k|pass", pass).putString("$k|domain", creds.domain).apply()
    }

    private fun seal(plain: String): String? = runCatching {
        PREFIX + Base64.encodeToString(cipher.encrypt(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }.getOrNull()

    private fun open(stored: String): String? = runCatching {
        String(cipher.decrypt(Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val PREFIX = "v1:"
    }
}
