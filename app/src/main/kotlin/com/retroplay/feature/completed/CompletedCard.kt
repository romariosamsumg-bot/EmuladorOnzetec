package com.retroplay.feature.completed

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.library.CoverUrls
import coil3.request.allowHardware
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * "Eu zerei!": cartão pronto para compartilhar (1080×1350, formato de post), com a capa, o nome,
 * o console, o tempo jogado, a data e a marca discreta "Onzetec Games".
 */
object CompletedCard {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    /** Textos já traduzidos. */
    data class Texts(val headline: String, val title: String, val console: String, val playTime: String?, val date: String, val brand: String)

    fun texts(context: Context, game: Game, system: GameSystem): Texts {
        val at = game.completedAt ?: System.currentTimeMillis()
        val minutes = game.playTimeMs / 60_000
        val time = when {
            minutes <= 0 -> null
            minutes < 60 -> context.getString(R.string.duration_minutes, minutes)
            else -> context.getString(R.string.duration_hours, minutes / 60, minutes % 60)
        }
        return Texts(
            headline = context.getString(R.string.completed_headline),
            title = game.title,
            console = system.displayName,
            playTime = time?.let { context.getString(R.string.completed_played, it) },
            date = context.getString(R.string.completed_on, DateFormat.getDateInstance(DateFormat.LONG).format(Date(at))),
            brand = "Onzetec Games",
        )
    }

    /** Desenha o cartão. [cover] = capa do jogo (sem capa: um retângulo com o nome). */
    fun render(texts: Texts, cover: Bitmap?, accent: Int = 0xFFFF7A00.toInt()): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // Fundo: azul-noite com um brilho da cor da marca no alto.
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF0B1638.toInt(), 0xFF00103A.toInt(), 0xFF05060F.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = android.graphics.RadialGradient(w / 2, 330f, 620f, intArrayOf((accent and 0x00FFFFFF) or 0x55000000, 0), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null

        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFFFFFFFF.toInt() }

        // Título do cartão.
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.textSize = 96f
        text.color = accent
        c.drawText(texts.headline, w / 2, 150f, text)

        // Capa em pé, com sombra e uma tábua de estante embaixo.
        val boxH = 640f
        val boxW = cover?.let { (boxH * it.width / it.height).coerceIn(420f, 860f) } ?: 480f
        val box = RectF(w / 2 - boxW / 2, 215f, w / 2 + boxW / 2, 215f + boxH)
        p.color = 0x66000000
        c.drawRoundRect(RectF(box.left + 14, box.top + 22, box.right + 14, box.bottom + 22), 18f, 18f, p)
        if (cover != null) {
            c.save()
            val clip = android.graphics.Path().apply { addRoundRect(box, 14f, 14f, android.graphics.Path.Direction.CW) }
            c.clipPath(clip)
            c.drawBitmap(cover, null, box, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            c.restore()
        } else {
            p.color = 0xFF1C2448.toInt()
            c.drawRoundRect(box, 14f, 14f, p)
            text.color = 0xFFFFFFFF.toInt()
            text.textSize = 60f
            drawWrapped(c, texts.title, text, box.centerX(), box.centerY(), box.width() - 60f, 3)
        }
        p.color = 0xFFA0683A.toInt()
        c.drawRect(90f, box.bottom, w - 90f, box.bottom + 10f, p)
        p.color = 0xFF5E3820.toInt()
        c.drawRect(90f, box.bottom + 10f, w - 90f, box.bottom + 28f, p)

        // Nome, console, tempo jogado e data.
        var y = box.bottom + 120f
        text.color = 0xFFFFFFFF.toInt()
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.textSize = 66f
        y = drawWrapped(c, texts.title, text, w / 2, y, w - 140f, 2, centerVertically = false)
        text.typeface = Typeface.DEFAULT
        text.textSize = 42f
        text.color = accent
        y += 58f
        c.drawText(texts.console, w / 2, y, text)
        y += 82f
        text.color = 0xDDFFFFFF.toInt()
        text.textSize = 40f
        texts.playTime?.let { c.drawText(it, w / 2, y, text); y += 58f }
        c.drawText(texts.date, w / 2, y, text)

        // Marca discreta no pé.
        text.textSize = 34f
        text.color = 0x99FFFFFF.toInt()
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.letterSpacing = 0.08f
        c.drawText(texts.brand, w / 2, h - 56f, text)
        return bmp
    }

    /** Texto centralizado em até [maxLines] linhas; devolve a altura da última linha. */
    private fun drawWrapped(c: Canvas, s: String, paint: TextPaint, cx: Float, y: Float, maxW: Float, maxLines: Int, centerVertically: Boolean = true): Float {
        val words = s.split(' ')
        val lines = mutableListOf<String>()
        var cur = ""
        for (word in words) {
            val next = if (cur.isEmpty()) word else "$cur $word"
            if (paint.measureText(next) <= maxW || cur.isEmpty()) cur = next else { lines += cur; cur = word }
        }
        if (cur.isNotEmpty()) lines += cur
        val shown = lines.take(maxLines).toMutableList()
        if (lines.size > maxLines) shown[maxLines - 1] = TextUtils.ellipsize(lines.drop(maxLines - 1).joinToString(" "), paint, maxW, TextUtils.TruncateAt.END).toString()
        val lineH = paint.textSize * 1.18f
        var ly = if (centerVertically) y - lineH * (shown.size - 1) / 2 + paint.textSize / 3 else y
        shown.forEachIndexed { i, line ->
            c.drawText(line, cx, ly, paint)
            if (i < shown.size - 1) ly += lineH
        }
        return ly
    }

    /** Carrega a capa (a mesma das telas) para pôr no cartão. */
    suspend fun loadCover(context: Context, system: GameSystem, game: Game): Bitmap? = runCatching {
        val url = com.retroplay.ui.components.CoverLibrary.models(system.id.value, game.fileName, game.title, game,system).firstOrNull() ?: return null
        val req = coil3.request.ImageRequest.Builder(context).data(url).size(900)
            .allowHardware(false).build()
        val result = coil3.SingletonImageLoader.get(context).execute(req) as? coil3.request.SuccessResult
        (result?.image as? coil3.BitmapImage)?.bitmap
    }.getOrNull()

    /** Salva o cartão na pasta de compartilhar e abre a escolha do app (WhatsApp, Instagram...). */
    fun share(context: Context, card: Bitmap, title: String): Boolean = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "jogo" }.take(40)
        val out = File(dir, "zerei_$safe.png")
        out.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", out)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
