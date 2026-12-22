package com.retroplay.feature.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.retroplay.MainActivity
import com.retroplay.R
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/** De hora em hora: procura versão nova e avisa com uma notificação (uma vez por versão). */
@HiltWorker
class UpdateWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val updates: UpdateManager,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val info = updates.check() ?: return Result.success()
        val notified = settings.current().value(AppSettings.UPDATE_NOTIFIED)
        if (notified == info.versionName) return Result.success()
        if (notify(applicationContext, info)) settings.set(AppSettings.UPDATE_NOTIFIED, ScopeRef.Global, info.versionName)
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val NOTIFICATION_ID = 4101

        /**
         * Agenda a checagem de hora em hora (só com internet). UPDATE troca o agendamento antigo
         * (diário) de quem atualizou o app, sem recomeçar a contagem a cada abertura.
         */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(UpdateManager.UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        private const val CONFIRM_ID = 4103
        private const val UPDATED_ID = 4104

        private fun canNotify(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.notif_channel_updates), NotificationManager.IMPORTANCE_DEFAULT))
            return true
        }

        private fun openApp(context: Context, code: Int) = PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun brandedNotification(context: Context): NotificationCompat.Builder {
            val icon = context.applicationInfo.loadIcon(context.packageManager)
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_onzetec)
                .setLargeIcon(icon.toBitmap(96, 96))
        }

        private fun simple(context: Context, id: Int, title: String, text: String) {
            if (!canNotify(context)) return
            val n = brandedNotification(context)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(context, id))
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(id, n) }
        }

        /** A instalação espera o "Instalar?" do Android e o app não está na tela: um toque abre. */
        fun notifyConfirm(context: Context, version: String) =
            simple(context, CONFIRM_ID, context.getString(R.string.notif_confirm_title, version), context.getString(R.string.notif_confirm_text))

        fun cancelConfirm(context: Context) = NotificationManagerCompat.from(context).cancel(CONFIRM_ID)

        /** Versão nova instalada (o Android fechou o app): um toque abre já atualizado. */
        fun notifyUpdated(context: Context) {
            val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            simple(context, UPDATED_ID, context.getString(R.string.notif_updated_title, version), context.getString(R.string.notif_updated_text))
        }

        /** O app abriu: some o aviso "Atualizado" e o da versão nova (já instalada). */
        fun clearDone(context: Context) {
            NotificationManagerCompat.from(context).cancel(UPDATED_ID)
            NotificationManagerCompat.from(context).cancel(CONFIRM_ID)
        }

        fun notify(context: Context, info: UpdateInfo, catalog: Boolean = false): Boolean {
            if (!canNotify(context)) return false
            // Versão nova: o toque já começa a atualizar (sem procurar o botão na tela).
            val open = PendingIntent.getActivity(
                context, if (catalog) 1 else 0,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_GO_HOME, true)
                    .putExtra(MainActivity.EXTRA_START_UPDATE, !catalog)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = brandedNotification(context)
                .setContentTitle(if (catalog) "Novidades da loja" else context.getString(R.string.notif_update_title, info.versionName))
                .setContentText(info.notes.firstOrNull() ?: context.getString(R.string.notif_update_text))
                .setStyle(NotificationCompat.BigTextStyle().bigText(
                    (info.notes.take(4).joinToString("\n") { "• $it" } + if (catalog) "" else "\n" + context.getString(R.string.notif_update_text)).trim(),
                ))
                .setContentIntent(open)
                .setAutoCancel(true)
                .apply { if (!catalog) addAction(0, context.getString(R.string.update_now), open) }
                .build()
            return runCatching { NotificationManagerCompat.from(context).notify(if (catalog) NOTIFICATION_ID + 1 else NOTIFICATION_ID, notification) }.isSuccess
        }
    }
}
