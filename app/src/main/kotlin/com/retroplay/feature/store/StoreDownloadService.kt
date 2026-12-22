package com.retroplay.feature.store

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import com.retroplay.MainActivity
import com.retroplay.R
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class BackgroundGameStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: HttpGameStore,
) : GameStore by engine {
    override fun download(entry: StoreEntry) {
        if (entry.browserLink || entry.referenceOnly) return
        val request = Intent(context, StoreDownloadService::class.java).putExtra("entry", entry)
        runCatching { ContextCompat.startForegroundService(context, request) }
            .onFailure { engine.schedulingFailed(entry.id) }
    }

    override fun cancel(entry: StoreEntry) {
        context.startService(StoreDownloadService.cancelIntent(context, entry.id))
    }
}

@AndroidEntryPoint
class StoreDownloadService : Service() {
    @Inject lateinit var engine: HttpGameStore
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val mark by lazy { applicationInfo.loadIcon(packageManager).toBitmap(96, 96) }
    private val active = linkedMapOf<String, StoreEntry>()
    private val handler = Handler(Looper.getMainLooper())
    private val children = mutableMapOf<String, String>()
    private val wakeLock by lazy {
        getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Onzetec:StoreDownload")
            .apply { setReferenceCounted(false) }
    }
    private var previousSummary = ""
    private val refresh = Runnable { render() }

    override fun onCreate() {
        super.onCreate()
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads da loja", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val entry = intent?.let { IntentCompat.getSerializableExtra(it, "entry", StoreEntry::class.java) }
        if (entry != null && active.putIfAbsent(entry.id, entry) == null) {
            if (active.size == 1) {
                wakeLock.acquire(6 * 60 * 60 * 1000L)
                startForeground(SUMMARY, builder(entry.title).setContentText("Iniciando download").setOngoing(true).build())
            }
            manager.cancel(entry.id, FINISHED)
            engine.download(entry)
        } else if (intent?.action == CANCEL) {
            active.remove(intent.getStringExtra("id"))?.let {
                engine.cancel(it)
                removeChild(it.id)
            }
        }
        render()
        return START_NOT_STICKY
    }

    private fun render() {
        handler.removeCallbacks(refresh)
        val states = engine.downloads.value
        for (entry in active.values.toList()) {
            val state = states[entry.id]
            if (state is DownloadState.Done || state is DownloadState.Failed) {
                active.remove(entry.id)
                removeChild(entry.id)
                val path = engine.installedPaths.remove(entry.id)
                val text = when (state) {
                    DownloadState.Done -> if (path != null) "Download concluído · Abrir jogo" else "Arquivo instalado"
                    else -> when ((state as DownloadState.Failed).reason) {
                        DownloadState.Reason.NO_SPACE -> "Espaço insuficiente no aparelho"
                        DownloadState.Reason.CORRUPT -> "Arquivo incompleto ou inválido"
                        DownloadState.Reason.NOT_A_GAME -> "Arquivo incompatível"
                        DownloadState.Reason.NETWORK -> "Falha no download"
                    }
                }
                manager.notify(entry.id, FINISHED, builder(entry.title, path).setContentText(text).setAutoCancel(true).build())
            }
        }
        if (active.isEmpty()) {
            previousSummary = ""
            if (wakeLock.isHeld) wakeLock.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val single = active.values.singleOrNull()
        if (single != null) removeChild(single.id)
        else for (entry in active.values) {
            val state = states[entry.id]
            val stamp = progressLabel(state)
            if (children.put(entry.id, stamp) != stamp) {
                manager.notify(entry.id, CHILD, progress(entry, state).setGroup(GROUP).build())
            }
        }
        val summaryKey = if (single != null) single.id + ":" + progressLabel(states[single.id]) else "group:" + active.size
        if (previousSummary != summaryKey) {
            previousSummary = summaryKey
            val summary = if (single != null) progress(single, states[single.id]) else
                builder("Downloads da loja").setContentText("${active.size} jogos em andamento")
                    .setGroup(GROUP).setGroupSummary(true).setOngoing(true)
            manager.notify(SUMMARY, summary.build())
        }
        handler.postDelayed(refresh, 1000)
    }

    private fun progressLabel(state: DownloadState?) = when (state) {
        is DownloadState.Running -> "${state.percent}%"
        DownloadState.Verifying -> "Verificando arquivo"
        else -> "Iniciando download"
    }

    private fun progress(entry: StoreEntry, state: DownloadState?): NotificationCompat.Builder {
        val running = state as? DownloadState.Running
        val cancel = PendingIntent.getService(this, 0, cancelIntent(this, entry.id), FLAGS)
        return builder(entry.title).setContentText(progressLabel(state))
            .setProgress(100, running?.percent ?: 0, running == null)
            .setOngoing(true).addAction(0, "Cancelar", cancel)
    }

    private fun builder(title: String, path: String? = null): NotificationCompat.Builder {
        val target = Intent(this, MainActivity::class.java).setAction("com.retroplay.OPEN_DOWNLOAD")
            .setData(Uri.fromParts("onzetec-download", path ?: "loja", null))
            .putExtra("installedPath", path)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification_onzetec)
            .setLargeIcon(mark).setContentTitle(title).setOnlyAlertOnce(true).setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, target, FLAGS))
    }

    private fun removeChild(id: String) {
        if (children.remove(id) != null) manager.cancel(id, CHILD)
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        active.values.forEach { engine.cancel(it); removeChild(it.id) }
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "store_downloads"
        private const val GROUP = "onzetec.store.downloads"
        private const val SUMMARY = 4200
        private const val CHILD = 4201
        private const val FINISHED = 4202
        private const val CANCEL = "com.retroplay.CANCEL_STORE_DOWNLOAD"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        fun cancelIntent(context: Context, id: String): Intent =
            Intent(context, StoreDownloadService::class.java).setAction(CANCEL)
                .setData(Uri.fromParts("onzetec-cancel", id, null)).putExtra("id", id)
    }
}
