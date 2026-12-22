package com.retroplay.feature.game.perf

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.retroplay.domain.settings.Ps2Memory
import java.io.File

/**
 * Memórias do PS2 que ficam no celular (sobrevivem a fechar o app e a atualizar):
 * - o ajuste aprendido por jogo, por celular e por motor de vídeo ([read]/[write]);
 * - a "memória de efeitos": os efeitos visuais que o ARMSX2 monta na primeira vez e guarda em
 *   `files/system/pcsx2/cache` (nas próximas aberturas o jogo não engasga montando de novo).
 */
class Ps2Memories(private val prefs: SharedPreferences, private val device: String) {

    private fun key(gameKey: String, vulkan: Boolean) = "$device|${if (vulkan) "vk" else "gl"}|$gameKey"

    fun read(gameKey: String, vulkan: Boolean): Ps2Memory = Ps2Memory.decode(prefs.getString(key(gameKey, vulkan), null))

    fun write(gameKey: String, vulkan: Boolean, memory: Ps2Memory) {
        prefs.edit().putString(key(gameKey, vulkan), memory.encode()).apply()
    }

    /** Primeira vez deste jogo neste motor de vídeo (os efeitos ainda vão ser montados). */
    fun firstTime(gameKey: String, vulkan: Boolean): Boolean = !prefs.getBoolean("seen|" + key(gameKey, vulkan), false)

    fun markSeen(gameKey: String, vulkan: Boolean) {
        prefs.edit().putBoolean("seen|" + key(gameKey, vulkan), true).apply()
    }

    /** Esquece todos os ajustes aprendidos (o app volta a medir do zero). */
    fun forgetAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        fun of(context: Context) = Ps2Memories(
            context.getSharedPreferences("ps2_learning", Context.MODE_PRIVATE),
            "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        )

        /** Pasta da memória de efeitos do ARMSX2 (pasta de dados `<system>/pcsx2`). */
        fun effectsDir(filesDir: File) = File(filesDir, "system/pcsx2/cache")

        fun effectsBytes(filesDir: File): Long =
            effectsDir(filesDir).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

        /** Apaga a memória de efeitos (o núcleo monta de novo na próxima vez). Só com o jogo fechado. */
        fun clearEffects(filesDir: File) {
            effectsDir(filesDir).listFiles()?.forEach { it.deleteRecursively() }
        }
    }
}
