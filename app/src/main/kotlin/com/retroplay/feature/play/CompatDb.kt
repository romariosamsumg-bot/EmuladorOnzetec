package com.retroplay.feature.play

import android.content.Context
import com.retroplay.domain.library.CompatList

/** A lista de compatibilidade que vem com o app (assets/compat.txt), lida uma vez. */
object CompatDb {
    @Volatile private var cached: CompatList? = null

    fun get(context: Context): CompatList = cached ?: synchronized(this) {
        cached ?: runCatching {
            context.applicationContext.assets.open("compat.txt").bufferedReader().use { CompatList.parse(it.readText()) }
        }.getOrDefault(CompatList.EMPTY).also { cached = it }
    }
}
