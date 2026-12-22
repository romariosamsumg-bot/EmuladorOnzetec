package com.retroplay.mobile

import android.app.*
import android.content.*
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.retroplay.R
import com.retroplay.feature.console.LocalRomSource
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

/** A seleção fica no processo, sem estourar o limite do Binder em grandes lotes. */
@Singleton
class ImportQueue @Inject constructor(@ApplicationContext private val context: Context,
                                     private val roms: LocalRomSource) {
    val progress = MutableStateFlow("")
    val busy = MutableStateFlow(false)
    private val completed = Channel<LocalRomSource.ImportSummary>(Channel.CONFLATED)
    val results = completed.receiveAsFlow()
    private var pending: List<Uri>? = null
    fun submit(uris: List<Uri>, fallback: CoroutineScope) {
        if (uris.isEmpty() || !busy.compareAndSet(false,true)) return
        pending = uris.toList()
        progress.value = "Preparando arquivos…"
        try {
            ContextCompat.startForegroundService(context, Intent(context,ImportService::class.java))
        } catch (_: RuntimeException) {
            fallback.launch { runBatch() }
        }
    }
    suspend fun runBatch(): String {
        val list = pending ?: return "Nenhum arquivo selecionado"
        pending = null
        try {
            val result = try {
                withContext(Dispatchers.IO) { roms.importMany(list) { progress.value = it } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { LocalRomSource.ImportSummary(0,0,LocalRomSource.ImportResult.Failed) }
            completed.trySend(result)
            return when {
                result.error == LocalRomSource.ImportResult.NoSpace -> "Espaço insuficiente para concluir a importação"
                result.error != null || result.unsupported > 0 -> "Alguns arquivos não puderam ser importados"
                else -> context.resources.getQuantityString(R.plurals.mobile_import_done,result.copied,result.copied)
            }
        } finally { busy.value = false }
    }
}

@AndroidEntryPoint
class ImportService : Service() {
    @Inject lateinit var queue: ImportQueue
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val channel = "import_games"
    private val notificationId = 65028
    private fun notice(text: String, active: Boolean) = NotificationCompat.Builder(this,channel)
        .setSmallIcon(R.drawable.ic_notification_onzetec).setContentTitle(if (active) "Adicionando jogos" else "Importação de jogos")
        .setContentText(text).setOnlyAlertOnce(true).setOngoing(active).setProgress(0,0,active)
        .setContentIntent(PendingIntent.getActivity(this,notificationId,Intent(this,com.retroplay.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setAutoCancel(!active).build()

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifications.createNotificationChannel(NotificationChannel(channel,"Importação de jogos",NotificationManager.IMPORTANCE_LOW))
        startForeground(notificationId,notice(queue.progress.value,true))
        scope.launch {
            val watcher = launch {
                var last = ""
                while (isActive) {
                    val p = queue.progress.value
                    if (last != p) runCatching { notifications.notify(notificationId,notice(p,true)) }
                    last = p
                    delay(750)
                }
            }
            try {
                val result = queue.runBatch()
                watcher.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                runCatching { notifications.notify(notificationId+1,notice(result,false)) }
            } finally { watcher.cancel(); stopSelf(startId) }
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
