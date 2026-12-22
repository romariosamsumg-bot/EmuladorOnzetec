package com.retroplay.di

import com.retroplay.core.common.AbiDetector
import com.retroplay.core.common.CpuAbi
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemRegistry

/**
 * PS2 disponível apenas em processos ARM64, no celular ou na TV.
 */
object AppCatalog {
    val catalog: SystemCatalog by lazy {
        if (AbiDetector.detect() == CpuAbi.ARM64_V8A) SystemRegistry.withExperimental else SystemRegistry
    }
}
