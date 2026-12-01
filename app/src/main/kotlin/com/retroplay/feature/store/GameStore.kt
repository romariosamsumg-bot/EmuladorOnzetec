package com.retroplay.feature.store

import com.retroplay.data.transfer.Placement
import com.retroplay.data.transfer.TransferDestination
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.system.SystemCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Endereço do catálogo (o mesmo `data/jogos.json` do site). */
data class StoreConfig(val catalogUrl: String)

sealed interface StoreCatalogState {
    data object Loading : StoreCatalogState
    data class Ready(val entries: List<StoreEntry>) : StoreCatalogState
    /** Sem internet ou catálogo ilegível. */
    data object Error : StoreCatalogState
}

sealed interface DownloadState {
    data class Running(val bytes: Long, val total: Long) : DownloadState {
        val percent: Int get() = if (total <= 0) 0 else (bytes * 100 / total).toInt().coerceIn(0, 100)
    }
    data object Verifying : DownloadState
    data object Done : DownloadState
    data class Failed(val reason: Reason) : DownloadState
    enum class Reason { NO_SPACE, NETWORK, CORRUPT, NOT_A_GAME }
}

/** Loja "Baixar jogos": catálogo + downloads (que continuam ao sair da tela). */
interface GameStore {
    val catalog: StateFlow<StoreCatalogState>
    val downloads: StateFlow<Map<String, DownloadState>>
    fun refresh()
    fun download(entry: StoreEntry)
    fun cancel(entry: StoreEntry)
}

@Singleton
class HttpGameStore @Inject constructor(
    private val client: OkHttpClient,
    private val config: StoreConfig,
    private val destination: TransferDestination,
    private val library: LibraryRepository,
    private val systems: SystemCatalog,
) : GameStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _catalog = MutableStateFlow<StoreCatalogState>(StoreCatalogState.Loading)
    override val catalog: StateFlow<StoreCatalogState> = _catalog.asStateFlow()
    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    override val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()
    private val jobs = HashMap<String, Job>()
    private var loading: Job? = null

    override fun refresh() {
        if (loading?.isActive == true) return
        if (_catalog.value !is StoreCatalogState.Ready) _catalog.value = StoreCatalogState.Loading
        loading = scope.launch {
            val parsed = runCatching {
                client.newCall(Request.Builder().url(config.catalogUrl).header("Cache-Control", "no-cache").build()).execute().use { r ->
                    if (!r.isSuccessful) null else StoreCatalog.parse(r.body.string(), config.catalogUrl, systems)
                }
            }.getOrNull()
            _catalog.value = parsed?.let { StoreCatalogState.Ready(it.entries) } ?: StoreCatalogState.Error
        }
    }

    override fun download(entry: StoreEntry) {
        if (jobs[entry.id]?.isActive == true) return
        set(entry.id, DownloadState.Running(0, entry.sizeBytes))
        jobs[entry.id] = scope.launch {
            var temp: File? = null
            try {
                if (destination.freeBytes() < entry.sizeBytes + SPACE_MARGIN) {
                    set(entry.id, DownloadState.Failed(DownloadState.Reason.NO_SPACE)); return@launch
                }
                val file = destination.tempFile(entry.fileName).also { temp = it }
                val digest = MessageDigest.getInstance("SHA-256")
                client.newCall(Request.Builder().url(entry.fileUrl).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L
                            var lastShown = 0L
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                // Arquivo maior que o anunciado: para (não enche o disco).
                                if (total > entry.sizeBytes) throw CorruptException()
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                if (total - lastShown >= 64 * 1024 || total == entry.sizeBytes) {
                                    lastShown = total
                                    set(entry.id, DownloadState.Running(total, entry.sizeBytes))
                                }
                            }
                        }
                    }
                }
                set(entry.id, DownloadState.Verifying)
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (file.length() != entry.sizeBytes || hash != entry.sha256) throw CorruptException()
                // Mesma regra da transferência pelo celular: vai para Jogos/<console>.
                when (destination.accept(file, entry.fileName, entry.system)) {
                    is Placement.Game, is Placement.Bios -> {
                        temp = null
                        library.scanNow()
                        set(entry.id, DownloadState.Done)
                    }
                    Placement.NotAGame -> { temp = null; set(entry.id, DownloadState.Failed(DownloadState.Reason.NOT_A_GAME)) }
                }
            } catch (e: CancellationException) {
                clear(entry.id)
                throw e
            } catch (e: CorruptException) {
                // Apaga o pedaço baixado antes de avisar a falha.
                temp?.delete(); temp = null
                set(entry.id, DownloadState.Failed(DownloadState.Reason.CORRUPT))
            } catch (e: Exception) {
                temp?.delete(); temp = null
                set(entry.id, DownloadState.Failed(DownloadState.Reason.NETWORK))
            } finally {
                temp?.let { withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { it.delete() } }
            }
        }
    }

    override fun cancel(entry: StoreEntry) {
        jobs.remove(entry.id)?.cancel()
        clear(entry.id)
    }

    private fun set(id: String, state: DownloadState) = _downloads.update { it + (id to state) }
    private fun clear(id: String) = _downloads.update { it - id }

    private class CorruptException : IOException()

    private companion object {
        const val SPACE_MARGIN = 20L * 1024 * 1024
    }
}
