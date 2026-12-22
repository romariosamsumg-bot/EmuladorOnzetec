package com.retroplay.di

import com.retroplay.BuildConfig
import com.retroplay.feature.store.GameStore
import com.retroplay.feature.store.HttpGameStore
import com.retroplay.feature.store.StoreConfig
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object StoreConfigModule {
    @Provides
    fun storeConfig(@dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context): StoreConfig =
        StoreConfig(BuildConfig.STORE_URL, context.assets)
}

/** Separado para os testes de UI trocarem por uma loja falsa. */
@Module
@InstallIn(SingletonComponent::class)
abstract class StoreModule {
    @Binds
    abstract fun gameStore(impl: com.retroplay.feature.store.BackgroundGameStore): GameStore
}
