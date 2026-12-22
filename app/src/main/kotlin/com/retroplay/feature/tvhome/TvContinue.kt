package com.retroplay.feature.tvhome

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract
import android.net.Uri
import android.util.Log
import com.retroplay.BuildConfig
import com.retroplay.feature.game.LastPlayed
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * "Continuar jogando" na tela inicial da TV: a fileira "Play Next" do Android TV (Watch Next do
 * sistema). Cada jogo que o jogador deixou no meio vira um cartão com a imagem de onde parou; um
 * clique volta no save automático.
 *
 * Só no app da TV e só onde o sistema tem o provedor de canais (Android TV / Google TV). No Fire TV
 * e em TV Box sem ele, nada acontece. Tudo aqui é chamado fora da thread principal (é IPC).
 *
 * O cartão leva só um identificador (16 letras hexadecimais); o jogo e a imagem ficam guardados
 * aqui dentro. Quem abre o cartão de fora não consegue apontar outro arquivo.
 */
object TvContinue {
    private const val TAG = "TvContinue"
    const val EXTRA_ID = "com.retroplay.tvcontinue.ID"
    /** Quantos jogos ficam na fileira (os mais recentes). */
    const val MAX = 4

    private val ID = Regex("^[0-9a-f]{16}$")

    fun authority(context: Context) = "${context.packageName}.tvcontinue"

    fun isValidId(id: String?): Boolean = id != null && ID.matches(id)

    /** Um jogo por perfil: o mesmo jogo em dois perfis são dois cartões (cada um com o seu save). */
    fun idFor(profile: String, system: String, fileName: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest("$profile|$system/$fileName".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.substring(0, 16)
    }

    fun dir(context: Context) = File(context.filesDir, "tv_continue")

    /** O que o cartão abre: o jogo e de qual perfil ele é. */
    data class Entry(val profile: String, val last: LastPlayed) {
        fun encode(): String = JSONObject().put("profile", profile).put("last", last.encode()).toString()

        companion object {
            fun decode(text: String): Entry? = runCatching {
                val o = JSONObject(text)
                val last = LastPlayed.decode(o.getString("last")) ?: return null
                Entry(o.getString("profile"), last)
            }.getOrNull()
        }
    }

    fun read(context: Context, id: String?): Entry? {
        if (!isValidId(id)) return null
        val f = File(dir(context), "$id.json")
        return if (f.isFile) runCatching { Entry.decode(f.readText()) }.getOrNull() else null
    }

    /** Há fileira "Play Next" neste aparelho. */
    fun available(context: Context): Boolean {
        if (!BuildConfig.TV_APP) return false
        return runCatching {
            if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return false
            val client = context.contentResolver.acquireContentProviderClient(TvContract.AUTHORITY) ?: return false
            client.close()
            true
        }.getOrDefault(false)
    }

    private class Row(val rowId: Long, val id: String, val at: Long)

    /** Cartões deste app na fileira (o sistema só devolve os nossos). */
    private fun rows(context: Context): List<Row> {
        val out = ArrayList<Row>()
        context.contentResolver.query(
            TvContract.WatchNextPrograms.CONTENT_URI,
            arrayOf(
                TvContract.WatchNextPrograms._ID,
                TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) out += Row(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2))
        }
        return out
    }

    private fun deleteRow(context: Context, rowId: Long) {
        context.contentResolver.delete(ContentUris.withAppendedId(TvContract.WatchNextPrograms.CONTENT_URI, rowId), null, null)
    }

    private fun deleteFiles(context: Context, id: String) {
        if (!isValidId(id)) return
        File(dir(context), "$id.json").delete()
        File(dir(context), "$id.png").delete()
    }

    /**
     * Põe (ou atualiza) o jogo no começo da fileira. Chamado quando o jogador sai do jogo ou
     * aperta Home (o save automático acabou de ser gravado). Com a opção desligada, limpa a fileira.
     */
    @Synchronized
    fun publish(context: Context, last: LastPlayed, profile: String, enabled: Boolean, subtitle: String) {
        if (!available(context)) return
        if (!enabled) return clear(context)
        runCatching {
            val id = idFor(profile, last.system, last.fileName)
            val folder = dir(context).apply { mkdirs() }
            // Imagem de onde parou: cópia própria (o save pode ser apagado ou trocado a qualquer hora).
            val png = File(folder, "$id.png")
            val hasArt = last.thumbnail?.let { File(it) }?.takeIf { it.isFile && it.length() > 0 }?.let { src ->
                val tmp = File(folder, "$id.png.tmp")
                src.copyTo(tmp, overwrite = true)
                tmp.renameTo(png) || (png.delete() && tmp.renameTo(png))
            } ?: png.isFile
            val json = File(folder, "$id.json")
            val tmp = File(folder, "$id.json.tmp")
            tmp.writeText(Entry(profile, last).encode())
            if (!tmp.renameTo(json)) { json.delete(); tmp.renameTo(json) }

            val now = System.currentTimeMillis()
            val existing = rows(context)
            existing.filter { it.id == id }.forEach { deleteRow(context, it.rowId) }

            val open = Intent(Intent.ACTION_VIEW)
                .setClassName(context.packageName, ContinueActivity::class.java.name)
                .putExtra(EXTRA_ID, id)
            val values = ContentValues().apply {
                // O sistema não tem um tipo "jogo" no Watch Next; "clipe" é o genérico que todo launcher mostra.
                put(TvContract.WatchNextPrograms.COLUMN_TYPE, TvContract.WatchNextPrograms.TYPE_CLIP)
                put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, now)
                put(TvContract.WatchNextPrograms.COLUMN_TITLE, last.title)
                put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, subtitle)
                if (hasArt) {
                    // "?v=" muda a cada vez: o sistema guarda a imagem antiga em cache pelo endereço.
                    val art = Uri.Builder().scheme("content").authority(authority(context)).appendPath("$id.png")
                        .appendQueryParameter("v", now.toString()).build()
                    put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, art.toString())
                    put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_4_3)
                }
                put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, open.toUri(Intent.URI_INTENT_SCHEME))
                put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, id)
            }
            context.contentResolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, values)

            // Só os mais recentes ficam (o próprio jogo acabou de entrar como o mais novo).
            existing.filter { it.id != id }.sortedByDescending { it.at }.drop(MAX - 1).forEach {
                deleteRow(context, it.rowId)
                deleteFiles(context, it.id)
            }
        }.onFailure { Log.w(TAG, "Não deu para atualizar a fileira da tela inicial", it) }
    }

    /** Tira todos os nossos cartões da tela inicial e apaga as cópias. */
    @Synchronized
    fun clear(context: Context) {
        runCatching {
            if (available(context)) rows(context).forEach { deleteRow(context, it.rowId) }
        }.onFailure { Log.w(TAG, "Não deu para limpar a fileira da tela inicial", it) }
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }
}
