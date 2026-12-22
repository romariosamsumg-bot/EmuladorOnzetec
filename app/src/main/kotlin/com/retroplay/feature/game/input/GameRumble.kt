package com.retroplay.feature.game.input

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice

/**
 * Vibração pedida pelo jogo (DualShock, Rumble Pak). Vibra enquanto o jogo pedir: o motor fica
 * ligado na força pedida até vir 0. Repetir a mesma força não reinicia o motor.
 */
object GameRumble {
    private val last = HashMap<String, Int>()
    private val active = HashMap<String, Vibrator>()

    /** Controle físico com motor (o id do Android). */
    fun device(deviceId: Int, strength: Float) {
        val device = InputDevice.getDevice(deviceId) ?: return
        val vibrator = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) device.vibratorManager.defaultVibrator
            else @Suppress("DEPRECATION") device.vibrator
        }.getOrNull() ?: return
        apply("pad:$deviceId", vibrator, strength)
    }

    /** O próprio celular (jogando com o controle na tela, ou como controle da TV). */
    fun phone(context: Context, strength: Float) {
        val vibrator = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
        }.getOrNull() ?: return
        apply("phone", vibrator, strength)
    }

    @Synchronized
    fun stopDevice(id:Int) {
        last.remove("pad:$id")
        active.remove("pad:$id")?.let { runCatching { it.cancel() } }
    }

    /** Para tudo (menu aberto, jogo fechado, conexão caiu). */
    @Synchronized
    fun stopAll() {
        active.values.forEach { runCatching { it.cancel() } }
        active.clear()
        last.clear()
    }

    /** Força do jogo (0 a 1) → amplitude do motor (1 a 255; 0 = parado). */
    fun amplitude(strength: Float): Int = if (strength <= 0.01f) 0 else (strength.coerceAtMost(1f) * 255).toInt().coerceIn(1, 255)

    @Synchronized
    private fun apply(key: String, vibrator: Vibrator, strength: Float) {
        if (!vibrator.hasVibrator()) return
        val amp = amplitude(strength)
        if (last[key] == amp) return
        last[key] = amp
        runCatching {
            if (amp == 0) {
                vibrator.cancel()
                active.remove(key)
            } else {
                val a = if (vibrator.hasAmplitudeControl()) amp else VibrationEffect.DEFAULT_AMPLITUDE
                // Liga em ciclos de 1 s que se repetem até o jogo mandar parar.
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 1_000), intArrayOf(0, a), 0))
                active[key] = vibrator
            }
        }
    }
}
