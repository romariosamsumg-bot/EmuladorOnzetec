package com.retroplay.fakes

import com.retroplay.di.StoreModule
import com.retroplay.feature.store.DownloadState
import com.retroplay.feature.store.GameStore
import com.retroplay.feature.store.StoreCatalogState
import com.retroplay.feature.store.StoreEntry
import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Singleton

/** Loja controlada pelo teste: começa com o catálogo vazio (como o app é publicado). */
class FakeGameStore : GameStore {
    override val catalog = MutableStateFlow<StoreCatalogState>(StoreCatalogState.Ready(emptyList()))
    override val downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    override val installed = MutableStateFlow<Map<String, String>>(emptyMap())
    val requested = mutableListOf<String>()
    var refreshes = 0
    override fun refresh() { refreshes++ }
    override fun download(entry: StoreEntry) {
        requested += entry.id
        downloads.value = downloads.value + (entry.id to DownloadState.Running(entry.sizeBytes / 2, entry.sizeBytes))
    }
    override fun cancel(entry: StoreEntry) { downloads.value = downloads.value - entry.id }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [StoreModule::class])
object FakeStoreModule {
    @Provides
    @Singleton
    fun fake(): FakeGameStore = FakeGameStore()

    @Provides
    fun store(fake: FakeGameStore): GameStore = fake
}
