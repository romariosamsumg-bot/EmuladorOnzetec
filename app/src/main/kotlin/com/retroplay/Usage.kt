package com.retroplay

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

object Usage {
    private const val WEEK = 7L * 86400000
    private fun prefs(c: Context) = c.getSharedPreferences("optional_totals", Context.MODE_PRIVATE)
    private fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
    }.format(Date())

    @Synchronized fun record(c: Context, enabled: Boolean, type: String, console: String = "", file: String = "") {
        val p = prefs(c)
        if (!enabled) { if (p.contains("counts") || p.contains("batch")) p.edit().clear().apply(); return }
        val game = if (file.isEmpty()) "" else MessageDigest.getInstance("SHA-256")
            .digest((console + "/" + file).toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        val key = listOf(day(), type, console, game).joinToString("|")
        val counts = JSONObject(p.getString("counts", "{}") ?: "{}")
        if (counts.has(key) || counts.length() < 80) counts.put(key, minOf(999, counts.optInt(key) + 1))
        val editor = p.edit().putString("counts", counts.toString())
        if (!p.contains("last")) editor.putLong("last", System.currentTimeMillis())
        editor.apply()
    }

    @Synchronized fun batch(c: Context, enabled: Boolean, flavor: String): String? {
        val p = prefs(c)
        if (!enabled) { p.edit().clear().apply(); return null }
        if (System.currentTimeMillis() - p.getLong("last", System.currentTimeMillis()) < WEEK ||
            System.currentTimeMillis() - p.getLong("attempt", 0L) < WEEK) return null
        var batch = p.getString("batch", null)
        if (batch == null) {
            val counts = JSONObject(p.getString("counts", "{}") ?: "{}")
            if (counts.length() == 0) return null
            batch = JSONArray().put(UUID.randomUUID().toString()).put(flavor).put(counts).toString()
            p.edit().putString("batch", batch).remove("counts").apply()
        }
        p.edit().putLong("attempt", System.currentTimeMillis()).apply()
        return Base64.encodeToString(batch.toByteArray(), Base64.NO_WRAP)
    }

    @Synchronized fun ack(c: Context, id: String) {
        val p = prefs(c)
        val batch = p.getString("batch", null) ?: return
        if (JSONArray(batch).getString(0) == id) p.edit().remove("batch").putLong("last", System.currentTimeMillis()).apply()
    }
}
