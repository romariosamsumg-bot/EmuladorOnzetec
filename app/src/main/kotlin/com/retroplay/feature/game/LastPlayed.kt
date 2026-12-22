package com.retroplay.feature.game

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

/**
 * O último jogo jogado, para o widget "Continuar" do celular: gravado pelo processo do jogo a
 * cada save automático, lido pelo widget. Um arquivo pequeno (os dois processos enxergam).
 */
data class LastPlayed(
    val system: String,
    val core: String,
    val uri: String,
    val fileName: String,
    val title: String,
    val gameId: Long,
    /** Quando parou (hora do save automático). */
    val at: Long,
    /** Imagem de onde parou (miniatura do save automático), se houver. */
    val thumbnail: String?,
) {
    /** Abre o jogo no save automático: volta no ponto exato. */
    fun intent(context: Context): Intent = Intent(context, GameActivity::class.java)
        .putExtra(GameLauncher.EXTRA_GAME_ID, gameId)
        .putExtra(GameLauncher.EXTRA_LOAD_SLOT, com.retroplay.domain.saves.SaveSlot.AUTO)
        .putExtra(GameLauncher.EXTRA_SYSTEM, system)
        .putExtra(GameLauncher.EXTRA_CORE, core)
        .putExtra(GameLauncher.EXTRA_ROM_PATH, uri)
        .putExtra(GameLauncher.EXTRA_FILE_NAME, fileName)
        .putExtra(GameLauncher.EXTRA_TITLE, title)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun encode(): String = JSONObject()
        .put("system", system).put("core", core).put("uri", uri).put("fileName", fileName)
        .put("title", title).put("gameId", gameId).put("at", at).put("thumbnail", thumbnail ?: "")
        .toString()

    companion object {
        /** Widget do celular (só existe no app do celular; na TV não há widget e nada acontece). */
        const val WIDGET = "com.retroplay.mobile.ContinueWidget"

        private fun file(context: Context) = File(context.filesDir, "last_played.json")

        fun decode(text: String): LastPlayed? = runCatching {
            val o = JSONObject(text)
            LastPlayed(
                o.getString("system"), o.getString("core"), o.getString("uri"), o.getString("fileName"),
                o.getString("title"), o.optLong("gameId", -1), o.getLong("at"), o.optString("thumbnail").ifEmpty { null },
            )
        }.getOrNull()

        fun read(context: Context): LastPlayed? =
            file(context).takeIf { it.isFile }?.let { f -> runCatching { decode(f.readText()) }.getOrNull() }

        /** Guarda o jogo e atualiza o widget (se houver algum na tela inicial). */
        fun remember(context: Context, last: LastPlayed) {
            runCatching {
                val f = file(context)
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(last.encode())
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
            refreshWidget(context)
        }

        fun refreshWidget(context: Context) {
            runCatching {
                val widget = ComponentName(context.packageName, WIDGET)
                val ids = AppWidgetManager.getInstance(context)?.getAppWidgetIds(widget) ?: return
                if (ids.isEmpty()) return
                context.sendBroadcast(
                    Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(widget)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
                )
            }
        }

        /** "Parou há…": minutos (até 1 h), horas (até 1 dia) ou dias. */
        enum class Ago { NOW, MINUTES, HOURS, DAYS }

        fun ago(now: Long, then: Long): Pair<Ago, Int> {
            val min = ((now - then).coerceAtLeast(0) / 60_000L).toInt()
            return when {
                min < 1 -> Ago.NOW to 0
                min < 60 -> Ago.MINUTES to min
                min < 24 * 60 -> Ago.HOURS to min / 60
                else -> Ago.DAYS to min / (24 * 60)
            }
        }
    }
}
