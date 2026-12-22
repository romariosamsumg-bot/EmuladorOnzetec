package com.retroplay.feature.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * "Formato para redes": transforma um destaque em vídeo vertical 9:16 (Status, Reels, TikTok).
 * Jogo grande no centro, fundo com a própria imagem desfocada (nunca preto), nome do jogo
 * em cima e a marca discreta "Onzetec Games" embaixo. O áudio é copiado sem recodificar.
 */
class VerticalClip(private val context: Context) {

    /** Converte [source] em [out]. Devolve false se não deu (o arquivo parcial é apagado). */
    fun convert(source: Uri, title: String, out: File): Boolean {
        if (!supported) return false
        val ok = runCatching { encode(source, title, out) }.getOrDefault(false)
        if (!ok) out.delete()
        return ok
    }

    private fun encode(source: Uri, title: String, out: File): Boolean {
        val retriever = MediaMetadataRetriever()
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        val extractor = MediaExtractor()
        try {
            retriever.setDataSource(context, source)
            val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (frames <= 0 || durationMs <= 0) return false
            val frameUs = durationMs * 1000L / frames

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, (1_000_000L / max(1L, frameUs)).toInt().coerceIn(1, 60))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { encoder = it }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()

            val mux = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            extractor.setDataSource(context, source, null)
            val audioIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            val state = MuxState()
            val painter = Painter(title)

            var index = 0
            while (index < frames) {
                val count = minOf(BATCH, frames - index)
                val batch = retriever.getFramesAtIndex(index, count)
                if (batch.isEmpty()) break
                for (frame in batch) {
                    val canvas = surface.lockHardwareCanvas()
                    try {
                        painter.draw(canvas, frame)
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }
                    frame.recycle()
                    drain(codec, mux, extractor, audioIndex, state, frameUs, false)
                }
                index += batch.size
            }
            codec.signalEndOfInputStream()
            drain(codec, mux, extractor, audioIndex, state, frameUs, true)
            surface.release()
            if (!state.started || state.written == 0) return false
            if (audioIndex != null) copyAudio(extractor, audioIndex, mux, state.audioTrack)
            return true
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { retriever.release() }
        }
    }

    private class MuxState {
        var started = false
        var videoTrack = -1
        var audioTrack = -1
        var written = 0
    }

    private fun drain(
        codec: MediaCodec, mux: MediaMuxer, extractor: MediaExtractor, audioIndex: Int?,
        state: MuxState, frameUs: Long, endOfStream: Boolean,
    ) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    state.videoTrack = mux.addTrack(codec.outputFormat)
                    if (audioIndex != null) state.audioTrack = mux.addTrack(extractor.getTrackFormat(audioIndex))
                    mux.start()
                    state.started = true
                }
                outIndex >= 0 -> {
                    val buffer = codec.getOutputBuffer(outIndex)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (buffer != null && !config && info.size > 0 && state.started) {
                        // O tempo vem da posição do quadro: o vídeo final tem a mesma duração do original.
                        info.presentationTimeUs = state.written * frameUs
                        buffer.position(info.offset).limit(info.offset + info.size)
                        mux.writeSampleData(state.videoTrack, buffer, info)
                        state.written++
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun copyAudio(extractor: MediaExtractor, track: Int, mux: MediaMuxer, muxTrack: Int) {
        if (muxTrack < 0) return
        extractor.selectTrack(track)
        val buffer = ByteBuffer.allocate(256 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.set(0, size, extractor.sampleTime, if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            mux.writeSampleData(muxTrack, buffer, info)
            extractor.advance()
        }
    }

    /** Desenha um quadro vertical. Reaproveita bitmaps e pincéis entre quadros. */
    class Painter(title: String, private val width: Int = WIDTH, private val height: Int = HEIGHT) {
        private val small = Bitmap.createBitmap(max(1, width / BLUR_DIV), max(1, height / BLUR_DIV), Bitmap.Config.ARGB_8888)
        private val smallCanvas = Canvas(small)
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val sharp = Paint().apply { isFilterBitmap = false }
        private val shade = Paint().apply { color = Color.argb(115, 0, 0, 0) }
        private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = height * 0.036f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            setShadowLayer(8f, 0f, 2f, Color.argb(160, 0, 0, 0))
        }
        private val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 255, 255, 255)
            textSize = height * 0.024f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        private val title = TextUtils.ellipsize(title, titlePaint, width - 2 * MARGIN, TextUtils.TruncateAt.END).toString()

        fun draw(canvas: Canvas, frame: Bitmap) {
            val full = Rect(0, 0, width, height)
            // Fundo: a própria imagem, cobrindo a tela, reduzida e ampliada de novo (desfoque barato).
            smallCanvas.drawBitmap(frame, coverSource(frame.width, frame.height, width, height), Rect(0, 0, small.width, small.height), smooth)
            canvas.drawBitmap(small, null, full, smooth)
            canvas.drawRect(full, shade)
            // Jogo nítido no centro.
            val game = gameRect(frame.width, frame.height, width, height)
            canvas.drawBitmap(frame, null, game, if (game.width() >= frame.width) sharp else smooth)
            // Nome do jogo em cima e a marca embaixo.
            val topY = game.top / 2f - (titlePaint.descent() + titlePaint.ascent()) / 2f
            canvas.drawText(title, width / 2f, topY, titlePaint)
            val bottomY = (game.bottom + height) / 2f - (brandPaint.descent() + brandPaint.ascent()) / 2f
            canvas.drawText(BRAND, width / 2f, bottomY, brandPaint)
        }
    }

    companion object {
        const val WIDTH = 720
        const val HEIGHT = 1280
        const val BITRATE = 4_000_000
        const val BRAND = "Onzetec Games"
        private const val BATCH = 8
        private const val BLUR_DIV = 24
        private const val MARGIN = 48f

        /** O app precisa ler quadros por índice (Android 9+). */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        /** Onde o jogo fica: largura toda, centralizado; jogos altos (arcade vertical) até 70% da altura. */
        fun gameRect(frameW: Int, frameH: Int, outW: Int = WIDTH, outH: Int = HEIGHT): Rect {
            val aspect = frameW.toFloat() / max(1, frameH)
            var w = outW.toFloat()
            var h = w / aspect
            val maxH = outH * 0.7f
            if (h > maxH) {
                h = maxH
                w = h * aspect
            }
            val r = RectF((outW - w) / 2f, (outH - h) / 2f, (outW + w) / 2f, (outH + h) / 2f)
            return Rect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
        }

        /** Recorte central do quadro com o formato da tela (para o fundo cobrir tudo). */
        fun coverSource(frameW: Int, frameH: Int, outW: Int, outH: Int): Rect {
            val target = outW.toFloat() / outH
            val aspect = frameW.toFloat() / max(1, frameH)
            return if (aspect > target) {
                val w = (frameH * target).roundToInt()
                Rect((frameW - w) / 2, 0, (frameW - w) / 2 + w, frameH)
            } else {
                val h = (frameW / target).roundToInt()
                Rect(0, (frameH - h) / 2, frameW, (frameH - h) / 2 + h)
            }
        }
    }
}
