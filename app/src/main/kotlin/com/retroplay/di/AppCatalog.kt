package com.retroplay.di

import com.retroplay.BuildConfig
import com.retroplay.core.common.AbiDetector
import com.retroplay.core.common.CpuAbi
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemRegistry

/**
 * Consoles deste aparelho. O PlayStation 2 (experimental) só aparece no app de celular e em
 * aparelhos de 64 bits (os núcleos de PS2 só existem para arm64). A TV fica com os 10 de sempre.
 */
object AppCatalog {
    val catalog: SystemCatalog by lazy {
        if (!BuildConfig.TV_APP && AbiDetector.detect() == CpuAbi.ARM64_V8A) SystemRegistry.withExperimental else SystemRegistry
    }
}
