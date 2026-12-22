package com.retroplay.di

import com.retroplay.BuildConfig
import com.retroplay.data.core.CoreTrust
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** Lista de núcleos aprovados: `nucleos.json`, ao lado do version.json no site. */
@Module
@InstallIn(SingletonComponent::class)
object CoreTrustModule {
    @Provides
    @Singleton
    fun coreTrust(client: OkHttpClient): CoreTrust =
        CoreTrust(client, BuildConfig.UPDATE_URL.substringBeforeLast('/') + "/nucleos.json")
}
