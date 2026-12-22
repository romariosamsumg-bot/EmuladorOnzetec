package com.retroplay

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import android.net.ConnectivityManager
import com.retroplay.data.settings.SettingsCache
import com.retroplay.diagnostics.CoverPolicyInterceptor
import com.retroplay.diagnostics.ErrorLog
import com.retroplay.domain.settings.AppSettings
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class RetroPlayApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var okHttp: Lazy<OkHttpClient>

    @Inject
    lateinit var settingsCache: Lazy<SettingsCache>

    override fun onCreate() {
        super.onCreate()
        ErrorLog.install(this)
        // Processo principal: registra fechamentos do jogo por erro do núcleo (ver GameCrashLog).
        if (android.os.Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) {
            Thread { runCatching { com.retroplay.diagnostics.GameCrashLog.collect(this) } }.start()
        }
    }

    // WorkManager é inicializado sob demanda (inicializador padrão removido no manifest).
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.WARN)
            .build()

    /** Capas: cache em disco limitado a 200 MB e memória pequena (a TV tem só 2 GB). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = buildImageLoader(context, cacheDir) {
        val settings = settingsCache.get().latest
        val connectivity = getSystemService(ConnectivityManager::class.java)
        val policy = CoverPolicyInterceptor(
            downloadEnabled = { settings.value.value(AppSettings.COVERS_DOWNLOAD) },
            wifiOnly = { settings.value.value(AppSettings.COVERS_WIFI_ONLY) },
            isMetered = { connectivity?.isActiveNetworkMetered ?: false },
        )
        okHttp.get().newBuilder().addInterceptor(policy).build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Libera as capas da memória quando o sistema pede (ex.: ao entrar num jogo).
        val cache = SingletonImageLoader.get(this).memoryCache ?: return
        when {
            // O sistema está sem memória: libera tudo.
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.clear()
            // Saiu da tela (ex.: entrou num jogo, que roda em outro processo): libera a maior
            // parte, mas guarda as capas mais recentes para a Início voltar pronta, sem piscar.
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.trimToSize(cache.maxSize / 4)
        }
    }

    companion object {
        const val COVER_CACHE_BYTES = 200L * 1024 * 1024

        fun buildImageLoader(context: PlatformContext, cacheDir: java.io.File, okHttp: () -> OkHttpClient): ImageLoader =
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp() })) }
                // Capas na memória: 20% (10% em aparelho de pouca RAM). Com pouco, rolar uma fileira
                // descarta as capas de outra e voltar a ela decodifica tudo de novo (engasga).
                .memoryCache {
                    val lowRam = (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true
                    MemoryCache.Builder().maxSizePercent(context, if (lowRam) 0.10 else 0.20).build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("covers"))
                        .maxSizeBytes(COVER_CACHE_BYTES)
                        .build()
                }
                .crossfade(false) // sem transição por capa: rolar as fileiras fica mais leve
                .build()
    }
}
