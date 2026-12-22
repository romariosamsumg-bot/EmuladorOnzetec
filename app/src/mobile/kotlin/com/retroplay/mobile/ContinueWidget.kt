package com.retroplay.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import com.retroplay.MainActivity
import com.retroplay.R
import com.retroplay.feature.game.LastPlayed
import java.io.File

/**
 * Widget "Continuar" na tela inicial do celular: o último jogo, há quanto tempo parou e a
 * imagem de onde parou; um toque abre o jogo no save automático (ponto exato). Sem
 * notificações: o widget é o lembrete. Atualiza ao salvar e a cada 30 min (o "há X horas").
 */
class ContinueWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context, LastPlayed.read(context), System.currentTimeMillis())
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        fun views(context: Context, last: LastPlayed?, now: Long): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_continue)
            if (last == null) {
                v.setTextViewText(R.id.widget_title, context.getString(R.string.widget_continue_empty))
                v.setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_continue_empty_desc))
                v.setViewVisibility(R.id.widget_image, View.GONE)
                v.setViewVisibility(R.id.widget_play, View.GONE)
                val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                return v
            }
            v.setTextViewText(R.id.widget_title, context.getString(R.string.widget_continue_title, last.title))
            v.setTextViewText(R.id.widget_subtitle, agoText(context, now, last.at))
            v.setViewVisibility(R.id.widget_play, View.VISIBLE)
            val image = last.thumbnail?.let { thumbnail(File(it)) }
            if (image != null) {
                v.setImageViewBitmap(R.id.widget_image, image)
                v.setViewVisibility(R.id.widget_image, View.VISIBLE)
            } else {
                v.setViewVisibility(R.id.widget_image, View.GONE)
            }
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(context, 1, last.intent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            return v
        }

        fun agoText(context: Context, now: Long, then: Long): String {
            val (kind, n) = LastPlayed.ago(now, then)
            val res = context.resources
            return when (kind) {
                LastPlayed.Companion.Ago.NOW -> context.getString(R.string.widget_ago_now)
                LastPlayed.Companion.Ago.MINUTES -> res.getQuantityString(R.plurals.widget_ago_minutes, n, n)
                LastPlayed.Companion.Ago.HOURS -> res.getQuantityString(R.plurals.widget_ago_hours, n, n)
                LastPlayed.Companion.Ago.DAYS -> res.getQuantityString(R.plurals.widget_ago_days, n, n)
            }
        }

        /** Miniatura pequena (o widget tem limite de memória para imagens). */
        private fun thumbnail(file: File): Bitmap? = runCatching {
            if (!file.isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 480) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}
