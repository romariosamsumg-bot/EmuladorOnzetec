package com.retroplay.data.info

import android.content.Context
import android.os.Process
import androidx.hilt.work.HiltWorker
import androidx.room.withTransaction
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.retroplay.data.library.LibraryDatabase
import com.retroplay.data.library.RoomLibraryRepository
import com.retroplay.domain.library.GameInfoSource
import com.retroplay.domain.system.SystemCatalog
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Completa as fichas em segundo plano, aos poucos: ano, desenvolvedora e gênero que faltam
 * (Wikidata) e o resumo (Wikipédia, que fica guardado). Roda depois de cada varredura (com
 * internet) e uma vez por semana no Wi-Fi. Cada jogo é buscado uma vez; sem resultado, de novo
 * em 7 dias. Só o título do jogo sai do aparelho.
 */
@HiltWorker
class FichasWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val db: LibraryDatabase,
    private val info: GameInfoSource,
    private val catalog: SystemCatalog,
) : CoroutineWorker(context, params) {

    /** Em segundo plano: a busca vai devagar e espera quando há uma ficha aberta ([QuietLookup]). */
    override suspend fun doWork(): Result = withContext(QuietLookup) { complete() }

    private suspend fun complete(): Result {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        // Cada jogo é procurado uma vez por semana, no máximo; vai em lotes até acabar (ou o
        // sistema pedir para parar: continua na próxima vez).
        val before = System.currentTimeMillis() - RETRY_MS
        var rounds = 0
        while (!isStopped && rounds++ < MAX_ROUNDS) {
            val games = runCatching { db.games().missingFacts(before, BATCH) }.getOrElse { return Result.success() }
            if (games.isEmpty()) break
            for (entity in games) {
                if (isStopped) break
                val game = RoomLibraryRepository.toGame(entity)
                val system = game.systemId?.let(catalog::byId)
                if (system == null) {
                    runCatching { db.games().markFactsTried(entity.id, System.currentTimeMillis()) }
                    continue
                }
                val facts = lookup { info.facts(game.basedOn ?: game.title, system.id)?.takeIf { !it.isEmpty } }
                // "Tentei" e a ficha numa gravação só: cada gravação faz as telas abertas (a Início,
                // enquanto o jogador navega) relerem a biblioteca, então uma por jogo, não duas.
                // Marca mesmo se a busca falhou, para não repetir o mesmo jogo sem parar.
                runCatching {
                    db.withTransaction {
                        db.games().markFactsTried(entity.id, System.currentTimeMillis())
                        facts.getOrNull()?.let { f ->
                            db.games().fillFacts(game.id, f.year, f.developer, f.genre)
                        }
                    }
                }
                if (facts.isSuccess) lookup { info.summary(game, system.displayName) }
            }
        }
        return Result.success()
    }

    /** Falha de rede não para a lista; o sistema pedindo para parar, sim. */
    private inline fun <T> lookup(block: () -> T): kotlin.Result<T> =
        runCatching(block).onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    companion object {
        const val UNIQUE_NOW = "fichas-now"
        const val UNIQUE_WEEKLY = "fichas-weekly"
        private const val BATCH = 60
        private const val MAX_ROUNDS = 40
        private const val RETRY_MS = 7L * 24 * 60 * 60 * 1000

        /** Logo (depois de uma varredura), quando houver internet. */
        fun runSoon(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<FichasWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(5, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_NOW, ExistingWorkPolicy.REPLACE, request)
        }

        /** Revisão semanal das fichas incompletas, só no Wi-Fi. */
        fun scheduleWeekly(workManager: WorkManager) {
            val request = PeriodicWorkRequestBuilder<FichasWorker>(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
                .build()
            workManager.enqueueUniquePeriodicWork(UNIQUE_WEEKLY, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
