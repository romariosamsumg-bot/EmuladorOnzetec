package com.retroplay.feature.console

import kotlinx.coroutines.ensureActive
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemDetector
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Importação de um arquivo avulso (seletor do sistema) para a pasta privada do app — que é uma das pastas monitoradas pela biblioteca.
 */
@Singleton
class LocalRomSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val catalog: com.retroplay.domain.system.SystemCatalog,
) {

    private val packs by lazy { GamePackages(catalog.all.flatMap { it.extensions }.toSet()) }

    private suspend fun extract(uri: Uri, name: String, status: (String)->Unit, hint: String? = null,
                                progress: (OpeningProgress)->Unit = {}): List<File> {
        val size = runCatching { context.contentResolver.openAssetFileDescriptor(uri,"r")?.use { it.length } }.getOrNull() ?: 0L
        return packs.install(File(library.ensureDefaultFolders().appPath),name,
            { context.contentResolver.openInputStream(uri) },status,hint,size,progress=progress)
    }

    private suspend fun addPackage(uri: Uri, name: String, status: (String)->Unit, hint: String? = null): Pair<ImportResult,Int> =
        try {
            val files = extract(uri,name,status,hint)
            val count = if (files.any { it.extension.equals("cue",true) }) files.count { !it.extension.equals("bin",true) } else files.size
            (if (count == 0) ImportResult.WrongType else ImportResult.Ok) to count
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            (if (e.message?.contains("ENOSPC") == true) ImportResult.NoSpace else ImportResult.Failed) to 0
        }

    suspend fun import(system: GameSystem, uri: Uri): ImportResult {
        val name = displayName(uri) ?: return ImportResult.Failed
        if (SystemDetector.extensionOf(name) in GamePackages.types && system.id.value != "arcade")
            return addPackage(uri,name,{},system.id.value).first.also { if (it == ImportResult.Ok) library.scanNow() }
        if (SystemDetector.extensionOf(name) !in system.extensions) return ImportResult.WrongType
        return copy(uri, name, system.id.value).also { if (it == ImportResult.Ok) library.scanNow() }
    }

    /**
     * Vários arquivos de uma vez, sem escolher o console (app de celular): a extensão decide a
     * subpasta quando só um console a aceita; .zip, .bin etc. vão para "Outros" e a biblioteca
     * identifica pelo conteúdo. Retorna quantos foram copiados.
     */
    suspend fun importMany(uris: List<Uri>, status: (String)->Unit = {}): ImportSummary {
        var ok = 0
        var wrong = 0
        var failed: ImportResult? = null
        for (uri in uris) {
            val name = displayName(uri)
            val folder = name?.let { folderFor(it) }
            when {
                name == null -> failed = ImportResult.Failed
                SystemDetector.extensionOf(name) in GamePackages.types -> {
                    val (result,count) = addPackage(uri,name,status)
                    when (result) {
                        ImportResult.Ok -> ok += count
                        ImportResult.WrongType -> wrong++
                        else -> failed = result
                    }
                }
                folder == null -> wrong++
                else -> when (val r = copy(uri, name, folder)) {
                    ImportResult.Ok -> ok++
                    else -> failed = r
                }
            }
        }
        if (ok > 0) { status("Atualizando a Biblioteca…"); library.scanNow() }
        return ImportSummary(ok, wrong, failed)
    }

    /** Importação externa: só publica o arquivo depois que a cópia termina e preserva homônimos. */
    suspend fun importOpened(uri: Uri, progress: (OpeningProgress)->Unit = {}): File? {
        val name = displayName(uri)?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
        if (name.startsWith(".") || name.any { it.isISOControl() }) return null
        if (SystemDetector.extensionOf(name) in GamePackages.types) {
            progress(OpeningProgress(OpeningStep.READ,name))
            val files = extract(uri,name,{},progress=progress)
            if (files.isNotEmpty()) { progress(OpeningProgress(OpeningStep.LIBRARY,name)); library.scanNow() }
            return files.firstOrNull()
        }
        val folder = folderFor(name) ?: return null
        progress(OpeningProgress(OpeningStep.READ,name))
        val size = runCatching {
            if (uri.scheme == "file") File(requireNotNull(uri.path)).length()
            else context.contentResolver.query(uri,arrayOf(OpenableColumns.SIZE),null,null,null)?.use { c ->
                val index = c.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && c.moveToFirst() && !c.isNull(index)) c.getLong(index) else -1L
            }
        }.getOrNull() ?: -1L
        val contextJob = kotlinx.coroutines.currentCoroutineContext()
        fun report(step: OpeningStep, bytes: Long = 0L, total: Long = size) {
            progress(OpeningProgress(step,name,bytes,total))
        }
        report(OpeningStep.COPY)
        val dir = File(library.ensureDefaultFolders().appPath, folder).apply { mkdirs() }
        val stage = File.createTempFile(".abrindo-", ".part", dir)
        try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException()
            java.security.DigestInputStream(input, digest).use { source ->
                stage.outputStream().use { out ->
                    val buffer = ByteArray(262144)
                    var copied = 0L
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        copied += count
                        if (copied == size || copied / 1048576 != (copied-count) / 1048576)
                            report(OpeningStep.COPY,copied)
                    }
                }
            }
            val hash = digest.digest()
            val installed = synchronized(this) {
                var target = File(dir, name)
                var suffix = 1
                while (target.exists()) {
                    if (stage.length() == target.length()) {
                        val length = stage.length()
                        report(OpeningStep.VERIFY,0,length)
                        var checked = 0L
                        val previous = java.security.MessageDigest.getInstance("SHA-256")
                        target.inputStream().use { stream ->
                            val buffer = ByteArray(262144)
                            while (true) {
                                contextJob.ensureActive()
                                val count = stream.read(buffer)
                                if (count < 0) break
                                previous.update(buffer, 0, count)
                                checked += count
                                if (checked == length || checked / 1048576 != (checked-count) / 1048576)
                                    report(OpeningStep.VERIFY,checked,length)
                            }
                        }
                        if (previous.digest().contentEquals(hash)) return@synchronized target
                    }
                    suffix++
                    target = File(dir, "${name.substringBeforeLast('.')} ($suffix).${name.substringAfterLast('.')}")
                }
                contextJob.ensureActive()
                java.nio.file.Files.move(stage.toPath(), target.toPath())
                target
            }
            report(OpeningStep.LIBRARY,total = -1)
            library.scanNow()
            return installed
        } finally {
            stage.delete()
        }
    }

    private fun folderFor(name: String): String? = when (val m = SystemDetector(catalog).matchByFileName(name)) {
        is com.retroplay.domain.system.ExtensionMatch.Unique -> m.system.id.value
        is com.retroplay.domain.system.ExtensionMatch.Ambiguous -> OTHER_FOLDER
        com.retroplay.domain.system.ExtensionMatch.Unsupported -> null
    }

    private suspend fun copy(uri: Uri, name: String, folder: String): ImportResult {
        val appDir = File(library.ensureDefaultFolders().appPath, folder).apply { mkdirs() }
        val dest = File(appDir, name.substringAfterLast('/').substringAfterLast('\\'))
        return runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
            ImportResult.Ok
        }.getOrElse {
            dest.delete()
            if (it.message?.contains("ENOSPC") == true) ImportResult.NoSpace else ImportResult.Failed
        }
    }

    private fun displayName(uri: Uri): String? =
        if (uri.scheme == "file") uri.lastPathSegment else context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment

    enum class ImportResult { Ok, WrongType, NoSpace, Failed }

    /** [copied] arquivos copiados, [unsupported] de tipo desconhecido, [error] o último erro (se houve). */
    data class ImportSummary(val copied: Int, val unsupported: Int, val error: ImportResult?)

    private companion object {
        const val OTHER_FOLDER = "outros"
    }
}
