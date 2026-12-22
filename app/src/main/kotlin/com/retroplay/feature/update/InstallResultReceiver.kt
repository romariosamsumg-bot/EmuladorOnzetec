package com.retroplay.feature.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Resultado da instalação: pede a confirmação do usuário quando o Android exigir. */
@AndroidEntryPoint
class InstallResultReceiver : BroadcastReceiver() {
    @Inject lateinit var updates: UpdateManager

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) updates.confirmNeeded(confirm) else updates.installEnded(false)
            }
            PackageInstaller.STATUS_SUCCESS -> updates.installEnded(true)
            else -> updates.installEnded(false)
        }
    }
}

/**
 * O Android acabou de instalar a versão nova (o app foi fechado para isso): reabre o app e,
 * se o Android não deixar abrir sozinho, avisa "Atualizado. Toque para abrir".
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
        // Só quando a atualização foi feita pelo próprio app (não pelo computador, loja etc.).
        prefs.getString("installing", null) ?: return
        prefs.edit().remove("installing").apply()
        UpdateWorker.notifyUpdated(context)
        runCatching {
            context.startActivity(Intent(context, com.retroplay.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
