package com.retroplay.data.di

import android.content.Context
import androidx.work.WorkManager
import com.retroplay.core.common.AbiDetector
import com.retroplay.core.common.DefaultDispatcherProvider
import com.retroplay.core.common.DispatcherProvider
import com.retroplay.data.core.CoreInstaller
import com.retroplay.data.core.CoreStorage
import com.retroplay.data.core.WorkManagerCoreRepository
import com.retroplay.data.rom.RomPreparer
import com.retroplay.domain.core.CoreRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun dispatchers(): DispatcherProvider = DefaultDispatcherProvider

    @Provides
    @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun coreStorage(@ApplicationContext context: Context): CoreStorage =
        CoreStorage(File(context.filesDir, "cores"))

    @Provides
    @Singleton
    fun coreInstaller(client: OkHttpClient, storage: CoreStorage, trust: com.retroplay.data.core.CoreTrust): CoreInstaller =
        CoreInstaller(client, storage, trust = trust::load)

    @Provides
    @Singleton
    fun saveStates(@ApplicationContext context: Context, cache: com.retroplay.data.settings.SettingsCache): com.retroplay.data.saves.SaveStateStore =
        // Saves do perfil ativo (o processo do jogo usa forProfile com o perfil lido ao abrir).
        com.retroplay.data.saves.SaveStateStore(File(context.filesDir, "states")) {
            cache.latest.value.value(com.retroplay.domain.settings.AppSettings.ACTIVE_PROFILE).toLongOrNull() ?: 1L
        }

    @Provides
    @Singleton
    fun romPreparer(@ApplicationContext context: Context, files: com.retroplay.data.scan.FileAccess): RomPreparer =
        RomPreparer(context.cacheDir, files)
}

/** Separado para que os testes possam trocar por um repositório falso. */
@Module
@InstallIn(SingletonComponent::class)
object CoreRepositoryModule {
    @Provides
    @Singleton
    fun coreRepository(
        @ApplicationContext context: Context,
        storage: CoreStorage,
        installer: CoreInstaller,
        dispatchers: DispatcherProvider,
    ): CoreRepository = WorkManagerCoreRepository(
        workManager = WorkManager.getInstance(context),
        storage = storage,
        installer = installer,
        abi = AbiDetector.detect()?.abiName,
        dispatchers = dispatchers,
    )
}

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {
    @Provides
    @Singleton
    fun settings(@ApplicationContext context: Context): com.retroplay.domain.settings.SettingsRepository =
        com.retroplay.data.settings.DataStoreSettingsRepository(File(context.filesDir, "datastore/settings.preferences_pb"))

    @Provides
    @Singleton
    fun settingsCache(repo: com.retroplay.domain.settings.SettingsRepository) = com.retroplay.data.settings.SettingsCache(repo)

    @Provides
    @Singleton
    fun coreOptionsCache(@ApplicationContext context: Context) =
        com.retroplay.data.settings.CoreOptionsCache(File(context.filesDir, "coreoptions"))

    @Provides
    @Singleton
    fun backupManager(
        @ApplicationContext context: Context,
        db: com.retroplay.data.library.LibraryDatabase,
        settings: com.retroplay.domain.settings.SettingsRepository,
    ) = com.retroplay.data.backup.BackupManager(context.filesDir, db, settings)
}
