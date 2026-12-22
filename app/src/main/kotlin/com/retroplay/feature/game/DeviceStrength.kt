package com.retroplay.feature.game

import android.app.ActivityManager
import android.content.Context
import com.retroplay.domain.settings.DeviceTier

/** Força do aparelho pela memória e pelos núcleos do processador (Gráficos no modo Automático). */
object DeviceStrength {
    @Volatile private var cached: DeviceTier? = null

    fun tier(context: Context): DeviceTier = cached ?: run {
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        of(mem.totalMem, Runtime.getRuntime().availableProcessors(), am?.isLowRamDevice == true).also { cached = it }
    }

    /** Forte: 6 GB+ e 8 núcleos; médio: 3 GB+; o resto (TV boxes simples, celulares de entrada) fraco. */
    fun of(totalMem: Long, cores: Int, lowRam: Boolean): DeviceTier = when {
        lowRam -> DeviceTier.LOW
        totalMem >= 5_500L * MB && cores >= 8 -> DeviceTier.HIGH
        totalMem >= 2_800L * MB -> DeviceTier.MID
        else -> DeviceTier.LOW
    }

    private const val MB = 1024L * 1024
}
