package com.retroplay.data.scan

import androidx.room.withTransaction
import com.retroplay.data.library.BiosEntity
import com.retroplay.data.library.FolderEntity
import com.retroplay.data.library.GameEntity
import com.retroplay.data.library.LibraryDatabase
import com.retroplay.domain.library.ArchiveEntry
import com.retroplay.domain.library.GameSource
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.library.IdentifyOutcome
import com.retroplay.domain.library.RomIdentifier
import com.retroplay.domain.library.RomsetStatus
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.library.ScanTarget
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemDetector
import com.retroplay.domain.system.SystemId
import kotlinx.coroutines.yield

data class ScanSummary(val scanned: Int, val added: Int, val updated: Int, val removed: Int, val unreadableFolders: Int)

/**
 * Varre as pastas monitoradas de forma incremental: só (re)identifica arquivos novos ou
 * alterados, grava em lotes e remove da biblioteca o que sumiu da pasta.
 */
class LibraryScanner(
    private val db: LibraryDatabase,
    private val files: FileAccess,
    private val identifier: RomIdentifier,
    catalog: SystemCatalog,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val supportsPs2 = catalog.all.any { it.id.value == "ps2" }
    private fun isPs2Folder(name: String) = name.equals("PS2", true) || name.equals("PlayStation 2", true)

    private val extensions = catalog.all.flatMap { it.extensions }.toSet()

    suspend fun scan(onProgress: suspend (processed: Int, total: Int, current: String?) -> Unit = { _, _, _ -> }): ScanSummary {
        val folders = db.folders().all()
        // 1ª passada: lista tudo (rápido) para ter o total e mostrar progresso real.
        // Lista tudo (inclusive arquivos que não são jogos, como as trilhas .bin de um .cue):
        // os discos procuram os vizinhos na mesma pasta.
        val everything = folders.associateWith { folder ->
            runCatching { files.walk(folder.uri, GameSource.valueOf(folder.source)).toList() }.getOrNull()
        }
        val listing = everything.mapValues { (folder, all) ->
            all?.filter { file ->
                SystemDetector.extensionOf(file.name) in extensions &&
                    (supportsPs2 || (!isPs2Folder(folder.displayName) && file.parents.none(::isPs2Folder)))
            }
        }
        val total = listing.values.sumOf { it?.size ?: 0 }
        var processed = 0
        var added = 0
        var updated = 0
        var removed = 0
        onProgress(0, total, null)
        // Romsets "pai" de clones de arcade podem estar em qualquer pasta da biblioteca: ao abrir
        // o jogo, o app monta os arquivos lado a lado para o núcleo.
        val allNames = listing.values.filterNotNull().flatten().map { it.name.substringBeforeLast('.').lowercase() }.toSet()

        for ((folder, found) in listing) {
            if (found == null) continue // pasta inacessível (pendrive removido?): mantém os jogos
            val byDir = everything[folder].orEmpty().groupBy { it.parents }
            val existing = db.games().byFolder(folder.id).associateBy { it.uri }
            val existingBios = db.bios().byFolder(folder.id).associateBy { it.uri }
            val batch = ArrayList<GameEntity>(BATCH)
            val toDelete = ArrayList<Long>()

            for (file in found) {
                yield()
                processed++
                val old = existing[file.uri]
                if (!supportsPs2 && old?.system == "ps2") continue
                // Clones à espera do pai são reavaliados (o pai pode ter chegado depois).
                if (old != null && old.sizeBytes == file.size && old.lastModified == file.lastModified && old.romsetStatus != RomsetStatus.NEEDS_PARENT.name) {
                    if (processed % 25 == 0) onProgress(processed, total, file.name)
                    continue
                }
                onProgress(processed, total, file.name)
                // A pasta selecionada diretamente pelo usuário não aparece em parents.
                val targetFile = if (supportsPs2 && file.parents.isEmpty() && isPs2Folder(folder.displayName)) {
                    file.copy(parents = listOf(folder.displayName))
                } else file
                val target = FileScanTarget(targetFile, files, allNames, byDir[file.parents].orEmpty())
                val outcome = try {
                    identifier.identify(target, old?.userSystem?.let(::SystemId))
                } catch (e: Exception) {
                    null // arquivo ilegível/corrompido
                }
                when (outcome) {
                    is IdentifyOutcome.Bios -> {
                        db.bios().upsert(
                            BiosEntity(existingBios[file.uri]?.id ?: 0, outcome.bios.system.value, outcome.bios.setName, file.uri, folder.id, outcome.bios.complete,
                                com.retroplay.data.library.RoomLibraryRepository.formatCoreStatus(outcome.bios.byCore)),
                        )
                        old?.let { toDelete += it.id }
                    }
                    IdentifyOutcome.NotAGame -> old?.let { toDelete += it.id }
                    is IdentifyOutcome.GameResult -> {
                        batch += toEntity(folder, file, outcome, old)
                        if (old == null) added++ else updated++
                    }
                    null -> {
                        batch += corruptedEntity(folder, file, old)
                        if (old == null) added++ else updated++
                    }
                }
                if (batch.size >= BATCH) flush(batch)
            }
            flush(batch)
            val present = found.map { it.uri }.toSet()
            toDelete += existing.values.filter { it.uri !in present && (supportsPs2 || it.system != "ps2") }.map { it.id }
            if (toDelete.isNotEmpty()) {
                db.games().delete(toDelete)
                removed += toDelete.size
            }
            existingBios.values.filter { it.uri !in present && (supportsPs2 || it.system != "ps2") }.map { it.id }.takeIf { it.isNotEmpty() }?.let { db.bios().delete(it) }
            db.folders().markScanned(folder.id, clock())
        }
        onProgress(total, total, null)
        return ScanSummary(processed, added, updated, removed, listing.values.count { it == null })
    }

    private suspend fun flush(batch: MutableList<GameEntity>) {
        if (batch.isEmpty()) return
        db.withTransaction { db.games().upsert(batch.toList()) }
        batch.clear()
    }

    private fun toEntity(folder: FolderEntity, file: FoundFile, outcome: IdentifyOutcome.GameResult, old: GameEntity?): GameEntity {
        var id = outcome.identification
        // "Não é esse jogo?": a escolha do usuário vale também depois que o arquivo muda.
        val chosen = old?.userMatch?.let { name -> id.system?.let { s -> identifier.datByName(s, name) } }
        if (chosen != null) id = id.copy(dat = chosen, status = IdentStatus.IDENTIFIED, basedOn = false)
        val dat = id.dat
        return GameEntity(
            id = old?.id ?: 0,
            uri = file.uri,
            source = folder.source,
            folderId = folder.id,
            fileName = file.name,
            sizeBytes = file.size,
            lastModified = file.lastModified,
            system = id.system?.value,
            userSystem = old?.userSystem,
            candidates = id.candidates.takeIf { it.isNotEmpty() }?.joinToString(",") { it.value },
            // Hack/tradução: o título é o do arquivo; a ficha (capa, ano, resumo) é a do original.
            title = if (id.basedOn || dat == null) com.retroplay.domain.library.TitleMatcher.prettyFileTitle(file.name) else dat.title,
            basedOn = if (id.basedOn) dat?.title else null,
            userMatch = old?.userMatch,
            customTitle = old?.customTitle,
            datName = dat?.name,
            region = dat?.region,
            year = dat?.year,
            developer = dat?.developer,
            genre = dat?.genre,
            players = dat?.players,
            thumbs = dat?.thumbs ?: 0,
            thumbName = dat?.thumbName,
            coverOverride = old?.coverOverride,
            crc = id.crc,
            status = id.status.name,
            romsetStatus = id.romsetStatus.name,
            missingFiles = id.missingFiles,
            corrupted = false,
            addedAt = old?.addedAt ?: clock(),
            gameKey = id.system?.let { GameKey.of(it, file.name) },
            coreHint = id.coreHint,
        )
    }

    private fun corruptedEntity(folder: FolderEntity, file: FoundFile, old: GameEntity?): GameEntity {
        val ext = SystemDetector.extensionOf(file.name)
        val system = old?.userSystem ?: old?.system ?: if (ext == "bin") "megadrive" else null
        return GameEntity(
            id = old?.id ?: 0, uri = file.uri, source = folder.source, folderId = folder.id, fileName = file.name,
            sizeBytes = file.size, lastModified = file.lastModified,
            system = system,
            userSystem = old?.userSystem, title = com.retroplay.domain.library.TitleMatcher.prettyFileTitle(file.name), customTitle = old?.customTitle, datName = null, region = null,
            year = null, developer = null, genre = null, players = null, thumbs = 0, thumbName = null, crc = null,
            status = (if (old?.userSystem != null) IdentStatus.UNIDENTIFIED else IdentStatus.NEEDS_SYSTEM).name,
            romsetStatus = RomsetStatus.NOT_APPLICABLE.name, missingFiles = 0, corrupted = true,
            addedAt = old?.addedAt ?: clock(), gameKey = system?.let { GameKey.of(SystemId(it), file.name) },
        )
    }

    private companion object {
        const val BATCH = 50
    }
}

/** Adapta um [FoundFile] ao [ScanTarget] do domínio (leitura sob demanda). */
class FileScanTarget(
    private val file: FoundFile,
    private val access: FileAccess,
    override val siblingNames: Set<String> = emptySet(),
    /** Arquivos da mesma pasta (inclusive os que não são jogos). */
    private val folder: List<FoundFile> = emptyList(),
) : ScanTarget {
    override val folderFiles: List<String> get() = folder.map { it.name }

    override fun sibling(name: String): ScanTarget? =
        folder.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { FileScanTarget(it, access, siblingNames, folder) }

    override fun read(offset: Long, length: Int): ByteArray = access.openChannel(file.uri).use { ch ->
        if (offset >= ch.size()) return@use ByteArray(0)
        ch.position(offset)
        val buf = java.nio.ByteBuffer.allocate(minOf(length.toLong(), ch.size() - offset).toInt())
        while (buf.hasRemaining() && ch.read(buf) > 0) Unit
        buf.array().copyOf(buf.position())
    }

    override val fileName get() = file.name
    override val size get() = file.size
    override val parentNames get() = file.parents
    override fun archiveEntries(): List<ArchiveEntry> = access.openChannel(file.uri).use {
        ArchiveReader.entries(it, SystemDetector.extensionOf(file.name).orEmpty())
    }
    override fun crc32(skipBytes: Long) = ArchiveReader.crc32(access.openStream(file.uri), skipBytes)
    override fun md5(skipBytes: Long) = ArchiveReader.md5(access.openStream(file.uri), skipBytes)
    override fun archiveEntryHead(entryName: String, length: Int): ByteArray? = runCatching {
        access.openChannel(file.uri).use { ArchiveReader.entryHead(it, SystemDetector.extensionOf(file.name).orEmpty(), entryName, length) }
    }.getOrNull()

    override fun archiveEntryCrc(entryName: String): Long? =
        if (SystemDetector.extensionOf(file.name) == "7z") access.openChannel(file.uri).use { ArchiveReader.sevenZipEntryCrc(it, entryName) }
        else null
}
