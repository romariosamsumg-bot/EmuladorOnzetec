package com.retroplay.feature.store

import androidx.core.content.edit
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
import com.retroplay.feature.console.GamePackages
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Endereço do catálogo (o mesmo `data/jogos.json` do site). */
data class StoreConfig(val catalogUrl: String, val assets: android.content.res.AssetManager? = null)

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

private val NOTHING_INSTALLED = MutableStateFlow<Map<String, String>>(emptyMap())

/** Loja "Baixar jogos": catálogo + downloads (que continuam ao sair da tela). */
interface GameStore {
    /** Onde cada jogo baixado foi guardado (id do catálogo → arquivo na biblioteca). */
    val installed: StateFlow<Map<String, String>> get() = NOTHING_INSTALLED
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
    @dagger.hilt.android.qualifiers.ApplicationContext private val usageContext: android.content.Context,
    private val usageSettings: com.retroplay.domain.settings.SettingsRepository,
) : GameStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _catalog = MutableStateFlow<StoreCatalogState>(StoreCatalogState.Loading)
    override val catalog: StateFlow<StoreCatalogState> = _catalog.asStateFlow()
    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    override val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()
    internal val installedPaths = java.util.concurrent.ConcurrentHashMap<String, String>()
    // Fica gravado: o pacote baixado (.7z, .zip) vira um arquivo com outro nome, e só por aqui a
    // loja sabe, também depois de reabrir o app, que o jogo já está na biblioteca.
    private val places = usageContext.getSharedPreferences("store_installed", android.content.Context.MODE_PRIVATE)
    private val _installed = MutableStateFlow(places.all.mapNotNull { (id, path) -> (path as? String)?.let { id to it } }.toMap())
    override val installed: StateFlow<Map<String, String>> = _installed.asStateFlow()
    private val jobs = HashMap<String, Job>()
    private var loading: Job? = null

    private fun indexProfiles(catalog: ParsedStore) {
        if (systems.all.any { it.id.value == "ps2" }) runCatching {
            Ps2Profiles.publish(usageContext.filesDir, catalog)
        }.onFailure { android.util.Log.w("GameStore", "Não foi possível atualizar os perfis de PS2", it) }
    }

    fun refreshCovers() { lastFetch = -180_000L; refresh() }
    private var lastFetch = -180_000L
    @Synchronized override fun refresh() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (_catalog.value is StoreCatalogState.Ready && now - lastFetch < 180_000L) return
        if (loading?.isActive == true) return
        if (_catalog.value !is StoreCatalogState.Ready) _catalog.value = StoreCatalogState.Loading
        loading = scope.launch {
            val bundled = runCatching {
                config.assets?.open("store/jogos.json")?.bufferedReader()?.use {
                    StoreCatalog.parse(it.readText(), config.catalogUrl, systems)
                }
            }.getOrNull()
            val cache = android.util.AtomicFile(File(usageContext.cacheDir, "store-catalog.json"))
            if (_catalog.value !is StoreCatalogState.Ready) {
                val saved = runCatching { StoreCatalog.parse(cache.readFully().toString(Charsets.UTF_8), config.catalogUrl, systems) }.getOrNull()
                val initial = listOfNotNull(saved, bundled).maxByOrNull { it.revision }
                if (initial != null) {
                    com.retroplay.ui.components.CoverLibrary.publish(initial.entries)
                    if (initial === saved) indexProfiles(initial)
                    _catalog.value = StoreCatalogState.Ready(initial.entries)
                }
            }
            var payload: String? = null
            val parsed = runCatching {
                client.newCall(Request.Builder().url(config.catalogUrl).header("Cache-Control", "no-cache").build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body.string().let { payload = it; StoreCatalog.parse(it, config.catalogUrl, systems) }
                }
            }.getOrNull()
            if (parsed != null && (bundled == null || parsed.revision >= bundled.revision)) {
                lastFetch = android.os.SystemClock.elapsedRealtime()
                com.retroplay.ui.components.CoverLibrary.publish(parsed.entries)
                indexProfiles(parsed)
                _catalog.value = StoreCatalogState.Ready(parsed.entries)
                runCatching {
                    val out = cache.startWrite()
                    try { out.write(payload.orEmpty().toByteArray()); cache.finishWrite(out) }
                    catch (error: Exception) { cache.failWrite(out); throw error }
                }
            } else if (bundled == null) {
                _catalog.value = StoreCatalogState.Error
            }
        }
    }

    override fun download(entry: StoreEntry) {
        if (entry.referenceOnly || entry.browserLink || jobs[entry.id]?.isActive == true) return
        set(entry.id, DownloadState.Running(0, entry.sizeBytes))
        jobs[entry.id] = scope.launch {
            var temp: File? = null
            try {
                if (destination.freeBytes() < entry.sizeBytes + SPACE_MARGIN) {
                    set(entry.id, DownloadState.Failed(DownloadState.Reason.NO_SPACE)); return@launch
                }
                val file = destination.tempFile(entry.fileName).also { temp = it }
                val digest = MessageDigest.getInstance(if (entry.archiveSha1 != null) "SHA-1" else "SHA-256")
                openDownload(entry).use { input ->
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
                ensureActive()
                set(entry.id, DownloadState.Verifying)
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                if (file.length() != entry.sizeBytes || hash != (entry.archiveSha1 ?: entry.sha256)) throw CorruptException()
                // O catálogo de celular inclui PS2. Manter a extração de ISO assinada
                // já usada para os pacotes específicos de PSP e PS2 e os conjuntos Arcade.
                if (entry.system.value != "arcade" && systems.all.any { it.id.value == "ps2" } &&
                    (entry.archiveSha1 == null || entry.system.value == "psx") &&
                    entry.fileName.substringAfterLast('.').lowercase() in GamePackages.types) {
                    val installed = try {
                        GamePackages(systems.all.flatMap { it.extensions }.toSet()).install(
                            File(library.ensureDefaultFolders().appPath),entry.fileName,{ file.inputStream() },{},
                            entry.system.value,entry.sizeBytes,file)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        val reason = if (e.message?.contains("ENOSPC") == true) DownloadState.Reason.NO_SPACE else DownloadState.Reason.CORRUPT
                        set(entry.id,DownloadState.Failed(reason))
                        return@launch
                    }
                    if (installed.isEmpty()) {
                        set(entry.id, DownloadState.Failed(DownloadState.Reason.NOT_A_GAME))
                        return@launch
                    }
                    placed(entry.id, installed.first())
                    library.scanNow()
                    set(entry.id,DownloadState.Done)
                    runCatching { com.retroplay.Usage.record(usageContext, usageSettings.current().value(com.retroplay.domain.settings.AppSettings.SHARE_COUNTS), "download", entry.system.value, entry.fileName) }
                    return@launch
                }
                // Mesma regra da transferência pelo celular: vai para Jogos/<console>.
                val playable = if (entry.archiveSha1 == null || entry.system.value == "psx") file else {
                    val disc = destination.tempFile(entry.fileName)
                    try {
                        java.util.zip.ZipFile(file, java.nio.charset.Charset.forName("CP437")).use { zip ->
                            val iso = zip.entries().asSequence().singleOrNull { !it.isDirectory && it.name.endsWith(".iso", true) }
                                ?: throw CorruptException()
                            if (iso.size <= 0 || iso.size > 9_000_000_000L) throw CorruptException()
                            if (destination.freeBytes() < iso.size + SPACE_MARGIN) {
                                set(entry.id, DownloadState.Failed(DownloadState.Reason.NO_SPACE))
                                return@launch
                            }
                            zip.getInputStream(iso).use { input -> disc.outputStream().use { out ->
                                val crc = java.util.zip.CRC32()
                                val buffer = ByteArray(256 * 1024)
                                var total = 0L
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > iso.size) throw CorruptException()
                                    crc.update(buffer, 0, count)
                                    out.write(buffer, 0, count)
                                }
                                if (total != iso.size || (iso.crc >= 0 && iso.crc != crc.value)) throw CorruptException()
                            } }
                        }
                        temp = disc
                        disc
                    } finally {
                        if (temp !== disc) disc.delete()
                        file.delete()
                    }
                }
                ensureActive()
                when (val placement = destination.accept(playable, entry.fileName, entry.system)) {
                    is Placement.Game, is Placement.Bios -> {
                        temp = null
                        if (placement is Placement.Game) placed(entry.id, placement.file)
                        library.scanNow()
                        set(entry.id, DownloadState.Done)
                        runCatching { com.retroplay.Usage.record(usageContext, usageSettings.current().value(com.retroplay.domain.settings.AppSettings.SHARE_COUNTS), "download", entry.system.value, entry.fileName) }
                    }
                    Placement.NotAGame -> { temp = null; set(entry.id, DownloadState.Failed(DownloadState.Reason.NOT_A_GAME)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CorruptException) {
                // Apaga o pedaço baixado antes de avisar a falha.
                temp?.delete(); temp = null
                set(entry.id, DownloadState.Failed(DownloadState.Reason.CORRUPT))
            } catch (e: Exception) {
                ensureActive()
                temp?.delete(); temp = null
                set(entry.id, DownloadState.Failed(DownloadState.Reason.NETWORK))
            } finally {
                temp?.let { withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { it.delete() } }
            }
        }
    }

    private val bundledFiles by lazy { runCatching { config.assets?.list("store").orEmpty().toSet() }.getOrDefault(emptySet()) }

    private fun openDownload(entry: StoreEntry): java.io.InputStream {
        if (entry.sha256.isNotEmpty() && entry.sha256 in bundledFiles) {
            return requireNotNull(config.assets).open("store/" + entry.sha256)
        }
        entry.member?.let { member ->
            val range = Request.Builder().url(member.url)
                .header("Range", "bytes=${member.start}-${member.end}").header("Accept-Encoding", "identity").build()
            val part = try { client.newCall(range).execute() } catch (_: IOException) { null }
            if (part != null) {
                if (part.code == 206 && part.header("Content-Range")?.startsWith("bytes ${member.start}-${member.end}/") == true) {
                    val stream = part.body.byteStream()
                    if (!member.deflated) return stream
                    val inflater = java.util.zip.Inflater(true)
                    return object : java.util.zip.InflaterInputStream(stream, inflater, 65536) {
                        override fun close() {
                            try { super.close() } finally { inflater.end() }
                        }
                    }
                }
                part.close()
            }
        }
        val response = client.newCall(Request.Builder().url(entry.fileUrl).build()).execute()
        if (!response.isSuccessful) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        return response.body.byteStream()
    }

    override fun cancel(entry: StoreEntry) {
        jobs.remove(entry.id)?.cancel()
        clear(entry.id)
    }

    internal fun schedulingFailed(id: String) = set(id, DownloadState.Failed(DownloadState.Reason.NETWORK))

    private fun placed(id: String, file: File) {
        installedPaths[id] = file.absolutePath
        places.edit { putString(id, file.absolutePath) }
        _installed.update { it + (id to file.absolutePath) }
    }

    private fun set(id: String, state: DownloadState) = _downloads.update { it + (id to state) }
    private fun clear(id: String) = _downloads.update { it - id }

    private class CorruptException : IOException()

    private companion object {
        const val SPACE_MARGIN = 20L * 1024 * 1024
    }
}
