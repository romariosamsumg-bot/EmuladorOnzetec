package com.retroplay.di

import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemRegistry

/** Consoles deste aparelho (TV e celular têm os mesmos). */
object AppCatalog {
    val catalog: SystemCatalog get() = SystemRegistry
}
