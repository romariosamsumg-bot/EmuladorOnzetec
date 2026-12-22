package com.retroplay.feature.game.perf

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.retroplay.BuildConfig
import com.swordfish.libretrodroid.LibretroDroid

/**
 * Vulkan no PS2 com rede de proteção. O app tenta Vulkan onde o aparelho tem (Android 10+ com
 * Vulkan 1.1 e troca de imagem com o OpenGL) e lembra o resultado neste aparelho, nesta versão:
 * - antes de abrir: marca "tentando";
 * - quadros saindo em Vulkan: marca "funciona" e tira o "tentando";
 * - a ponte falhou: marca "falhou" (o jogo reabre em OpenGL);
 * - o app fechou no meio (travou): na próxima vez o "tentando" ainda está lá, e vira "falhou".
 * Uma versão nova do app tenta de novo.
 */
class VulkanGate(private val prefs: SharedPreferences, private val device: String, private val version: Int) {

    private val key get() = "$device|$version"

    /** Uma tentativa anterior não terminou (o app fechou ou travou com Vulkan): conta como falha. */
    fun settleUnfinished(): Boolean {
        if (!prefs.getBoolean("trying|$key", false)) return false
        prefs.edit().remove("trying|$key").putBoolean("failed|$key", true).apply()
        return true
    }

    fun failedBefore(): Boolean = prefs.getBoolean("failed|$key", false)

    fun begin() = prefs.edit().putBoolean("trying|$key", true).apply()

    fun worked() = prefs.edit().remove("trying|$key").remove("failed|$key").apply()

    fun failed() = prefs.edit().remove("trying|$key").putBoolean("failed|$key", true).apply()

    /** Saiu do jogo antes de saber (ex.: voltou logo no carregamento): não conta como falha. */
    fun abandon() = prefs.edit().remove("trying|$key").apply()

    companion object {
        fun of(context: Context) = VulkanGate(
            context.getSharedPreferences("vulkan_gate", Context.MODE_PRIVATE),
            Build.FINGERPRINT,
            BuildConfig.VERSION_CODE,
        )

        /** Aparelho com Vulkan utilizável pela ponte (Android 10+; drivers mais antigos falham muito). */
        fun supported(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching { LibretroDroid.isVulkanSupported() }.getOrDefault(false)
    }
}
