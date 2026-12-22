package com.retroplay.data.library

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.retroplay.data.scan.CopyFolderWorker
import com.retroplay.data.scan.LibraryScanWorker
import com.retroplay.domain.library.CopyState
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.DefaultFolders
import com.retroplay.domain.library.DeleteResult
import com.retroplay.domain.library.BiosStatus
import com.retroplay.data.scan.FileAccess
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.GameFolder
import com.retroplay.domain.library.GameSource
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.library.RomsetStatus
import com.retroplay.domain.library.ScanState
import com.retroplay.domain.system.SystemId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.settings.GameKey
import kotlinx.coroutines.withContext

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RoomLibraryRepository(
    private val db: LibraryDatabase,
    private val workManager: WorkManager,
    private val gamesFolder: GamesFolderManager,
    private val files: FileAccess,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Perfil ativo: favoritos e histórico são dele. */
    private val supportsPs2: Boolean = false,
    private val activeProfile: Flow<Long> = flowOf(Profile.DEFAULT_ID),
) : LibraryRepository {

    private val profile = activeProfile.distinctUntilChanged()
    private suspend fun profileId() = activeProfile.first()

    private fun <T> withProfile(query: (Long) -> Flow<T>): Flow<T> = profile.flatMapLatest(query)

    override fun observeGames(system: SystemId): Flow<List<Game>> = withProfile { p -> db.games().observeBySystem(system.value, p, supportsPs2) }.map { it.map(::toGame) }
    override fun observeAll(): Flow<List<Game>> = withProfile { p -> db.games().observeAll(p, supportsPs2) }.map { it.map(::toGame) }
    override fun observeNeedsSystem(): Flow<List<Game>> = withProfile { p -> db.games().observeNeedsSystem(p) }.map { it.map(::toGame) }
    override fun observeCount(): Flow<Int> = db.games().observeCount(supportsPs2)

    override fun observeFolders(): Flow<List<GameFolder>> = db.folders().observe(supportsPs2).map { list ->
        list.map { GameFolder(it.id, it.uri, GameSource.valueOf(it.source), it.displayName, it.isDefault, it.lastScanAt, it.gameCount) }
    }

    override fun observeScan(): Flow<ScanState> =
        combine(workManager.getWorkInfosForUniqueWorkFlow(LibraryScanWorker.UNIQUE_NAME), db.folders().observe(supportsPs2)) { infos, folders ->
            val running = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            when {
                running != null -> ScanState.Scanning(
                    running.progress.getInt(LibraryScanWorker.KEY_PROCESSED, 0),
                    running.progress.getInt(LibraryScanWorker.KEY_TOTAL, 0),
                    running.progress.getString(LibraryScanWorker.KEY_CURRENT),
                )
                infos.any { it.state == WorkInfo.State.ENQUEUED } -> ScanState.Scanning(0, 0, null)
                infos.lastOrNull()?.state == WorkInfo.State.FAILED -> ScanState.Failed
                else -> ScanState.Idle(folders.mapNotNull { it.lastScanAt }.maxOrNull())
            }
        }.distinctUntilChanged()

    override suspend fun game(id: Long): Game? = db.games().byIdWithStats(id, profileId(), supportsPs2)?.let(::toGame)
    override fun observeGame(id: Long): Flow<Game?> = withProfile { p -> db.games().observeById(id, p, supportsPs2) }.map { it?.let(::toGame) }

    override suspend fun setFavorite(id: Long, favorite: Boolean) = db.stats().setFavorite(profileId(), id, favorite)
    override suspend fun setCompleted(id: Long, atMillis: Long?) = db.stats().setCompleted(profileId(), id, atMillis)
    override suspend fun setCover(id: Long, cover: CoverType?) = db.games().setCover(id, cover?.name)
    override suspend fun recordPlayStarted(id: Long, atMillis: Long) = db.stats().recordPlayStarted(profileId(), id, atMillis)
    override suspend fun addPlayTime(id: Long, millis: Long) {
        if (millis > 0) db.stats().addPlayTime(profileId(), id, millis)
    }

    override suspend fun rename(id: Long, title: String?) = db.games().rename(id, title?.trim()?.takeIf { it.isNotEmpty() })
    override fun observeDuplicates(): Flow<List<Game>> = withProfile { p -> db.games().observeDuplicates(p, supportsPs2) }.map { it.map(::toGame) }
    override fun observeBios(): Flow<List<BiosStatus>> = db.bios().observe().map { list ->
        list.map { BiosStatus(SystemId(it.system), it.setName, it.uri, it.complete, parseCoreStatus(it.coreStatus)) }
    }
    override suspend fun rebuild() {
        db.games().deleteAll()
        db.bios().deleteAll()
        scanNow()
    }
    override suspend fun totalBytes(): Long = db.games().totalBytes()

    override suspend fun deleteGame(id: Long): DeleteResult = withContext(Dispatchers.IO) {
        val game = db.games().byId(id) ?: return@withContext DeleteResult.NOT_FOUND
        val ok = try {
            files.delete(game.uri)
        } catch (e: SecurityException) {
            return@withContext DeleteResult.NO_PERMISSION
        } catch (e: Exception) {
            false
        }
        if (!ok) return@withContext DeleteResult.NO_PERMISSION
        db.games().delete(listOf(id))
        DeleteResult.DELETED
    }

    override suspend fun addFolder(uri: String, source: GameSource, displayName: String, isDefault: Boolean): GameFolder {
        val existing = db.folders().byUri(uri)
        val entity = existing ?: FolderEntity(uri = uri, source = source.name, displayName = displayName, isDefault = isDefault, addedAt = clock())
        val id = if (existing != null) existing.id else db.folders().upsert(entity)
        return GameFolder(id, uri, source, displayName, isDefault, entity.lastScanAt)
    }

    override suspend fun removeFolder(id: Long) {
        db.games().deleteByFolder(id)
        db.bios().deleteByFolder(id)
        db.folders().delete(id)
    }

    override fun scanNow() {
        val request = OneTimeWorkRequestBuilder<LibraryScanWorker>().build()
        // Se já há uma varredura rodando, a nova entra na fila e roda em seguida (pega pastas novas).
        workManager.enqueueUniqueWork(LibraryScanWorker.UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    override fun copyFolderToDevice(folderId: Long) {
        val request = OneTimeWorkRequestBuilder<CopyFolderWorker>()
            .setInputData(workDataOf(CopyFolderWorker.KEY_FOLDER to folderId))
            .build()
        workManager.enqueueUniqueWork(CopyFolderWorker.UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    override fun observeCopy(): Flow<CopyState> =
        workManager.getWorkInfosForUniqueWorkFlow(CopyFolderWorker.UNIQUE_NAME).map { infos ->
            val info = infos.lastOrNull() ?: return@map CopyState.Idle
            when (info.state) {
                WorkInfo.State.RUNNING -> CopyState.Copying(
                    info.progress.getInt(CopyFolderWorker.KEY_DONE, 0),
                    info.progress.getInt(CopyFolderWorker.KEY_TOTAL, 0),
                    info.progress.getString(CopyFolderWorker.KEY_CURRENT),
                )
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> CopyState.Copying(0, 0, null)
                WorkInfo.State.SUCCEEDED -> CopyState.Finished(info.outputData.getInt(CopyFolderWorker.KEY_DONE, 0))
                WorkInfo.State.FAILED -> CopyState.Failed(
                    info.outputData.getString(CopyFolderWorker.KEY_ERROR) == CopyFolderWorker.ERROR_NO_SPACE,
                    info.outputData.getInt(CopyFolderWorker.KEY_DONE, 0),
                )
                WorkInfo.State.CANCELLED -> CopyState.Idle
            }
        }.distinctUntilChanged()

    override suspend fun assignSystem(gameId: Long, system: SystemId) {
        val game = db.games().byId(gameId) ?: return
        db.games().assignSystem(gameId, system.value, GameKey.of(system, game.fileName))
        scanNow()
    }

    override suspend fun setMatch(gameId: Long, match: com.retroplay.domain.library.DatGame?) {
        if (match == null) {
            db.games().clearMatch(gameId)
            scanNow()
        } else {
            db.games().setMatch(gameId, match.name, match.title, match.region, match.year, match.developer, match.genre, match.players, match.thumbs, match.thumbName)
        }
    }

    override suspend fun fillFacts(gameId: Long, facts: com.retroplay.domain.library.GameFacts) =
        db.games().fillFacts(gameId, facts.year, facts.developer, facts.genre)

    /** Registra as pastas padrão: a pasta privada do app e, com permissão, a pasta Jogos. */
    override suspend fun ensureDefaultFolders(): DefaultFolders = withContext(Dispatchers.IO) {
        val ok = gamesFolder.hasAllFilesAccess() && gamesFolder.ensureCreated()
        val installed = gamesFolder.installBundledBios(ok)
        addFolder(gamesFolder.appDir.absolutePath, GameSource.FILE, APP_FOLDER_LABEL, isDefault = true)
        if (ok) addFolder(gamesFolder.gamesDir.absolutePath, GameSource.FILE, GamesFolderManager.FOLDER_NAME, isDefault = true)
        if (installed) scanNow()
        runCatching { com.retroplay.data.info.FichasWorker.scheduleWeekly(workManager) }
        DefaultFolders(gamesFolder.gamesDir.absolutePath, ok, gamesFolder.appDir.absolutePath)
    }

    companion object {
        /** "mame2000=1;fbneo=0" → {mame2000: true, fbneo: false}. */
        fun parseCoreStatus(raw: String): Map<String, Boolean> =
            raw.split(';').mapNotNull { it.split('=').takeIf { p -> p.size == 2 && p[0].isNotBlank() }?.let { p -> p[0] to (p[1] == "1") } }.toMap()

        fun formatCoreStatus(m: Map<String, Boolean>): String = m.entries.sortedBy { it.key }.joinToString(";") { "${it.key}=${if (it.value) 1 else 0}" }

        const val APP_FOLDER_LABEL = "app"

        fun toGame(w: GameWithStats) = toGame(w.game).copy(
            isFavorite = w.favorite ?: false,
            playCount = w.playCount ?: 0,
            lastPlayedAt = w.lastPlayedAt,
            playTimeMs = w.playTimeMs ?: 0,
            completedAt = w.completedAt,
            firstPlayedAt = w.firstPlayedAt,
        )

        fun toGame(e: GameEntity) = Game(
            id = e.id,
            uri = e.uri,
            source = GameSource.valueOf(e.source),
            folderId = e.folderId,
            fileName = e.fileName,
            sizeBytes = e.sizeBytes,
            systemId = e.system?.let(::SystemId),
            title = e.customTitle ?: e.title,
            datName = e.datName,
            region = e.region,
            year = e.year,
            developer = e.developer,
            genre = e.genre,
            players = e.players,
            thumbs = e.thumbs,
            thumbName = e.thumbName,
            coverOverride = e.coverOverride?.let { runCatching { CoverType.valueOf(it) }.getOrNull() },
            status = IdentStatus.valueOf(e.status),
            romsetStatus = RomsetStatus.valueOf(e.romsetStatus),
            missingFiles = e.missingFiles,
            isFavorite = false,
            playCount = 0,
            lastPlayedAt = null,
            addedAt = e.addedAt,
            playTimeMs = 0,
            coreHint = e.coreHint,
            basedOn = e.basedOn,
        )
    }
}
