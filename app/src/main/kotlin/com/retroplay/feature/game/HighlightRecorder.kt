package com.retroplay.feature.game

import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import java.io.FileDescriptor

/**
 * Highlights: grava continuamente os últimos segundos do jogo num buffer em memória: o vídeo já
 * comprimido em H.264 e o som do jogo em PCM (lido do grampo de áudio do LibretroDroid modificado,
 * third_party/libretrodroid). "Salvar" junta os últimos 5/10/15 s num MP4 com vídeo e som (AAC),
 * sem parar o jogo.
 *
 * - Só o retângulo do jogo é copiado (sem as barras pretas dos lados nem os botões da tela),
 *   no formato do console: a proporção vem do próprio LibretroDroid. ~[FPS] vezes por segundo
 *   (PixelCopy, em 480p, ou 720p nos aparelhos bons; nos jogos de pixel, em múltiplos exatos) e desenhado, sem borrar, na superfície de
 *   entrada do codificador de vídeo do aparelho.
 * - Um quadro-chave por segundo: o clipe sempre começa num quadro-chave.
 * - Pausas (menu do jogo) não viram "vídeo parado": os tempos são refeitos ao salvar.
 * Memória: ~3–6 Mbit/s × [KEEP_SECONDS] ≈ 6–12 MB.
 */
class HighlightRecorder(
    private val view: SurfaceView,
    /** Altura do vídeo (ver [heightFor]). */
    private val height: Int = HEIGHT,
    /**
     * Jogo de pixel (2D): a tela é copiada inteira e reduzida sem misturar cores, para os pixels
     * ficarem quadradinhos (a altura já vem em múltiplo exato, ver Graphics.highlightHeight).
     */
    private val pixel: Boolean = false,
    /**
     * Procura bordas pretas dentro da imagem (reserva, para quando a proporção não basta: núcleo
     * que desenha faixas pretas, modo "Preencher"). Desligado na TV da sala (a tela curva tem
     * cantos pretos de propósito).
     */
    private val findBorders: () -> Boolean = { true },
    /** Proporção do jogo na tela (<= 0: ocupa a tela toda). */
    private val aspect: () -> Float = {
        runCatching { com.swordfish.libretrodroid.LibretroDroid.getAspectRatio() }.getOrDefault(-1f)
    },
) {

    private class Sample(val data: ByteArray, val ptsUs: Long, val key: Boolean)

    /** Trecho de som: PCM estéreo intercalado, na taxa do núcleo, começando em [startNs]. */
    private class AudioChunk(val pcm: ShortArray, val startNs: Long)

    private val audioLock = Any()
    private val audio = ArrayDeque<AudioChunk>()
    private var audioRate = 0
    private val audioBuf = ShortArray(16384)
    @Volatile private var audioOn = false

    private val main = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("highlights").apply { start() }
    private val workerHandler = Handler(worker.looper)
    private val lock = Any()
    private val samples = ArrayDeque<Sample>()
    private var format: MediaFormat? = null
    @Volatile private var codec: MediaCodec? = null
    private var input: Surface? = null
    private var frame: Bitmap? = null
    /** Jogo de pixel: cópia no tamanho da tela, antes de reduzir sem borrão. */
    private var full: Bitmap? = null
    /** Proporção do retângulo gravado (se o jogo mudar de formato, o gravador recomeça). */
    private var recordedAspect = 0f
    private val noBlur = android.graphics.Paint().apply { isFilterBitmap = false }
    /** Bordas pretas confirmadas (frações de cada lado) e as que estão sendo conferidas. */
    private var borders = Borders.NONE
    private var candidate = Borders.NONE
    private var candidateSeen = 0
    private var probeAt = 0L
    private var probePixels = IntArray(0)
    private var lastGame = Rect()
    @Volatile private var running = false
    private var copying = false
    private var failed = false

    /** Segundos de jogo já guardados (para o menu mostrar o que dá para salvar). */
    val availableSeconds: Int get() = synchronized(lock) { (activeUs(samples) / 1_000_000L).toInt() }

    fun start() {
        if (running || failed) return
        if (codec == null && !setUp()) return
        running = true
        main.post(tick)
        startAudio()
    }

    /** Liga o grampo de áudio do núcleo e drena a cada 100 ms (sem o grampo: highlight sem som). */
    private fun startAudio() {
        if (!audioOn) {
            audioOn = runCatching { com.swordfish.libretrodroid.LibretroDroid.setAudioTapEnabled(true) }.isSuccess
        }
        if (audioOn) {
            workerHandler.removeCallbacks(drainAudio)
            workerHandler.post(drainAudio)
        }
    }

    private val drainAudio = object : Runnable {
        override fun run() {
            if (!audioOn) return
            runCatching { pullAudio() }
            if (running) workerHandler.postDelayed(this, 100)
        }
    }

    @Synchronized
    private fun pullAudio() {
        val rate = com.swordfish.libretrodroid.LibretroDroid.audioTapSampleRate()
        if (rate <= 0) return
        val endNs = com.swordfish.libretrodroid.LibretroDroid.audioTapLastWriteNs()
        val parts = ArrayList<ShortArray>()
        var total = 0
        while (true) {
            val n = com.swordfish.libretrodroid.LibretroDroid.readAudioTap(audioBuf)
            if (n <= 0) break
            parts += audioBuf.copyOf(n)
            total += n
            if (n < audioBuf.size) break
        }
        if (total == 0) return
        val pcm = ShortArray(total)
        var o = 0
        parts.forEach { System.arraycopy(it, 0, pcm, o, it.size); o += it.size }
        // O último quadro do lote foi escrito em [endNs]: o lote começa (amostras / taxa) antes.
        val startNs = endNs - (total / 2) * 1_000_000_000L / rate
        synchronized(audioLock) {
            if (rate != audioRate) { audio.clear(); audioRate = rate }
            audio.addLast(AudioChunk(pcm, startNs))
            var frames = audio.sumOf { it.pcm.size / 2 }.toLong()
            while (audio.size > 1 && frames > (KEEP_SECONDS + 2L) * rate) {
                frames -= audio.removeFirst().pcm.size / 2
            }
        }
    }

    /** Pausa a captura (menu aberto, app em segundo plano); o que já foi gravado fica. */
    fun pause() {
        running = false
        main.removeCallbacks(tick)
    }

    /** Mantém o trecho já capturado, sem novas cópias de áudio e vídeo sob carga. */
    fun suspendCapture() {
        pause()
        workerHandler.removeCallbacks(drainAudio)
        if (audioOn) runCatching { com.swordfish.libretrodroid.LibretroDroid.setAudioTapEnabled(false) }
        audioOn = false
    }

    fun release() {
        pause()
        if (audioOn) runCatching { com.swordfish.libretrodroid.LibretroDroid.setAudioTapEnabled(false) }
        audioOn = false
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { input?.release() }
        codec = null
        input = null
        worker.quitSafely()
        synchronized(lock) { samples.clear() }
    }

    /** Retângulo gravado: o do jogo, sem as bordas pretas confirmadas. */
    private fun source(): Rect {
        val r = gameRect(view.width, view.height, aspect())
        // Outro formato ou tamanho de tela: as bordas são procuradas de novo.
        if (r != lastGame) { lastGame = r; borders = Borders.NONE; candidateSeen = 0 }
        val b = if (findBorders()) borders else Borders.NONE
        if (b == Borders.NONE || r.isEmpty) return r
        return Rect(
            r.left + Math.round(r.width() * b.left), r.top + Math.round(r.height() * b.top),
            r.right - Math.round(r.width() * b.right), r.bottom - Math.round(r.height() * b.bottom),
        )
    }

    /**
     * A cada 2 s olha a imagem copiada; faixas pretas iguais em 3 olhadas seguidas passam a ficar
     * de fora. Cenas escuras não enganam: precisa ser faixa dos dois lados, do mesmo tamanho.
     */
    private fun probe(bmp: Bitmap) {
        if (!findBorders()) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now < probeAt) return
        probeAt = now + 2000L
        val n = bmp.width * bmp.height
        if (probePixels.size != n) probePixels = IntArray(n)
        if (runCatching { bmp.getPixels(probePixels, 0, bmp.width, 0, 0, bmp.width, bmp.height) }.isFailure) return
        // Medido dentro do que já fica de fora: soma às bordas confirmadas.
        val inner = blackBorders(probePixels, bmp.width, bmp.height)
        if (inner == null) { candidateSeen = 0; return }
        val found = borders.plus(inner)
        if (maxOf(found.left, found.top, found.right, found.bottom) > 0.3f) { candidateSeen = 0; return }
        if (candidateSeen > 0 && found.near(candidate)) candidateSeen++ else { candidate = found; candidateSeen = 1 }
        if (candidateSeen >= 3) { borders = candidate; candidateSeen = 0 }
    }

    private fun setUp(): Boolean {
        if (view.width <= 0 || view.height <= 0) return false
        val src = source()
        val rectAspect = src.width().toFloat() / src.height()
        // Altura escolhida (sem passar da altura real do jogo na tela), largura no formato do jogo.
        // Se o codificador recusar o tamanho (formato muito largo), tenta alturas menores.
        val first = minOf(height, src.height()).coerceAtLeast(HEIGHT)
        for (h0 in listOf(first, HEIGHT_SHARP, HEIGHT).distinct().filter { it <= first }) {
            val (w, h) = outputSize(rectAspect, h0)
            val ok = runCatching {
                val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrateFor(w, h))
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                try {
                    c.setCallback(callback, workerHandler)
                    c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    input = c.createInputSurface()
                    // Antes do start: as respostas do codificador conferem se vêm do atual.
                    codec = c
                    c.start()
                } catch (e: Exception) {
                    codec = null
                    runCatching { input?.release() }
                    input = null
                    runCatching { c.release() }
                    throw e
                }
                frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                recordedAspect = rectAspect
            }.isSuccess
            if (ok) return true
        }
        // Aparelho sem codificador compatível: os highlights ficam desligados nesta sessão.
        failed = true
        return false
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            capture()
            main.postDelayed(this, 1000L / FPS)
        }
    }

    private fun capture() {
        if (copying || !view.holder.surface.isValid) return
        val src = source()
        if (src.isEmpty) return
        // O jogo mudou de formato (proporção trocada no menu, outra resolução do núcleo): recomeça
        // a gravação no formato novo (um vídeo não pode trocar de tamanho no meio).
        if (codec != null && kotlin.math.abs(src.width().toFloat() / src.height() - recordedAspect) > recordedAspect * 0.02f) {
            restart()
            return
        }
        val out = frame ?: return
        val surface = input ?: return
        // Jogo de pixel: copia sem reduzir (a cópia reduzida mistura cores e borra) e reduz depois
        // pegando o pixel mais próximo. Os filtros já estão na imagem; os botões da tela não.
        val bmp = if (pixel) {
            full?.takeIf { it.width == src.width() && it.height == src.height() }
                ?: runCatching { Bitmap.createBitmap(src.width(), src.height(), Bitmap.Config.ARGB_8888) }.getOrNull()
                    ?.also { full?.recycle(); full = it }
                ?: out
        } else out
        copying = true
        try {
            PixelCopy.request(view, src, bmp, { result ->
                copying = false
                if (result == PixelCopy.SUCCESS && running) {
                    probe(bmp)
                    runCatching {
                        val canvas = surface.lockHardwareCanvas()
                        canvas.drawBitmap(bmp, null, Rect(0, 0, out.width, out.height), noBlur)
                        surface.unlockCanvasAndPost(canvas)
                    }
                }
            }, main)
        } catch (e: IllegalArgumentException) {
            copying = false
        }
    }

    private fun restart() {
        val old = codec
        codec = null
        runCatching { old?.stop() }
        runCatching { old?.release() }
        runCatching { input?.release() }
        input = null
        format = null
        synchronized(lock) { samples.clear() }
        if (!setUp()) pause()
    }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            // Saída atrasada de um codificador já trocado (o jogo mudou de formato): ignora.
            if (codec !== this@HighlightRecorder.codec) return
            runCatching {
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                    val buf = codec.getOutputBuffer(index)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size).also { buf.get(it) }
                    synchronized(lock) {
                        samples.addLast(Sample(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0))
                        trim()
                    }
                }
            }
            runCatching { codec.releaseOutputBuffer(index, false) }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            if (codec !== this@HighlightRecorder.codec) return
            failed = true
            pause()
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            if (codec !== this@HighlightRecorder.codec) return
            this@HighlightRecorder.format = format
        }
    }

    /** Mantém só os últimos [KEEP_SECONDS] (de jogo) e começa sempre num quadro-chave. */
    private fun trim() {
        while (samples.size > 1 && activeUs(samples) > KEEP_SECONDS * 1_000_000L) samples.removeFirst()
        while (samples.isNotEmpty() && !samples.first().key) samples.removeFirst()
    }

    /**
     * Grava os últimos [seconds] segundos em [fd] (MP4). Retorna a duração gravada (ms) ou null
     * se ainda não há o que salvar.
     */
    fun save(seconds: Int, fd: FileDescriptor): Long? {
        val fmt = format ?: return null
        val clip = synchronized(lock) { pick(samples.toList(), seconds * 1_000_000L) }
        if (clip.isEmpty()) return null
        val times = retime(clip)
        val durationUs = times.last() + 1_000_000L / FPS
        // Som do mesmo trecho: do 1º quadro do vídeo em diante, com a mesma duração.
        val encodedAudio = runCatching { encodeAudio(clip.first().ptsUs * 1000, durationUs) }.getOrNull()
        val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = muxer.addTrack(fmt)
            val audioTrack = encodedAudio?.let { muxer.addTrack(it.format) }
            muxer.start()
            val info = MediaCodec.BufferInfo()
            clip.forEachIndexed { i, s ->
                info.set(0, s.data.size, times[i], if (s.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, java.nio.ByteBuffer.wrap(s.data), info)
            }
            if (encodedAudio != null && audioTrack != null) {
                encodedAudio.samples.forEach { a ->
                    info.set(0, a.data.size, a.ptsUs, 0)
                    muxer.writeSampleData(audioTrack, java.nio.ByteBuffer.wrap(a.data), info)
                }
            }
            muxer.stop()
        } finally {
            runCatching { muxer.release() }
        }
        return durationUs / 1000
    }

    private class EncodedAudio(val format: MediaFormat, val samples: List<Sample>)

    /** Junta o som a partir de [fromNs] (mesmo relógio do vídeo), reamostra e codifica em AAC. */
    private fun encodeAudio(fromNs: Long, durationUs: Long): EncodedAudio? {
        // Pega o que ainda estava no grampo (o menu acabou de abrir).
        if (audioOn) runCatching { pullAudio() }
        val (chunks, rate) = synchronized(audioLock) { audio.map { it.startNs to it.pcm } to audioRate }
        if (rate <= 0 || chunks.isEmpty()) return null
        val pcm = sliceAudio(chunks, rate, fromNs, durationUs)
        if (pcm.size < 2 * rate / 10) return null // menos de 0,1 s de som
        val out = resampleStereo(pcm, rate, AAC_RATE)
        return encodeAac(out)
    }

    private fun encodeAac(pcm: ShortArray): EncodedAudio? {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AAC_RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val info = MediaCodec.BufferInfo()
            val samples = ArrayList<Sample>()
            var outFormat: MediaFormat? = null
            var pos = 0 // em amostras (L+R)
            var inputDone = false
            var outputDone = false
            var guard = 0
            while (!outputDone && guard++ < 100_000) {
                if (!inputDone) {
                    val i = enc.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val buf = enc.getInputBuffer(i)!!
                        buf.clear()
                        val n = minOf((buf.capacity() / 2) and 1.inv(), 2048, pcm.size - pos)
                        val ptsUs = (pos / 2).toLong() * 1_000_000L / AAC_RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(i, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcm, pos, n)
                            enc.queueInputBuffer(i, 0, n * 2, ptsUs, 0)
                            pos += n
                        }
                    }
                }
                val o = enc.dequeueOutputBuffer(info, 5_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = enc.outputFormat
                    o >= 0 -> {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val b = enc.getOutputBuffer(o)!!
                            b.position(info.offset); b.limit(info.offset + info.size)
                            samples += Sample(ByteArray(info.size).also { b.get(it) }, info.presentationTimeUs, false)
                        }
                        enc.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            val f = outFormat ?: return null
            return if (samples.isEmpty()) null else EncodedAudio(f, samples)
        } finally {
            runCatching { enc.stop() }
            runCatching { enc.release() }
        }
    }

    companion object {
        /** Taxa do AAC (os núcleos usam taxas como 32040 Hz, que o codificador não aceita). */
        const val AAC_RATE = 44_100

        /**
         * Som do trecho: a partir de [fromNs], [durationUs] de duração (estéreo intercalado).
         * Trechos em que o jogo estava pausado não geram som, então juntar em ordem já acompanha
         * o vídeo (que também encolhe as pausas).
         */
        internal fun sliceAudio(chunks: List<Pair<Long, ShortArray>>, rate: Int, fromNs: Long, durationUs: Long): ShortArray {
            val wantFrames = (durationUs * rate / 1_000_000L).toInt()
            val out = ShortArray(wantFrames * 2)
            var w = 0
            for ((startNs, pcm) in chunks) {
                val frames = pcm.size / 2
                val endNs = startNs + frames * 1_000_000_000L / rate
                if (endNs <= fromNs) continue
                val skip = if (startNs < fromNs) ((fromNs - startNs) * rate / 1_000_000_000L).toInt().coerceIn(0, frames) else 0
                val n = minOf((frames - skip) * 2, out.size - w)
                if (n <= 0) break
                System.arraycopy(pcm, skip * 2, out, w, n)
                w += n
                if (w >= out.size) break
            }
            return if (w == out.size) out else out.copyOf(w)
        }

        /** Reamostragem linear (estéreo) de [from] Hz para [to] Hz. */
        internal fun resampleStereo(pcm: ShortArray, from: Int, to: Int): ShortArray {
            if (from == to) return pcm
            val inFrames = pcm.size / 2
            val outFrames = (inFrames.toLong() * to / from).toInt()
            val out = ShortArray(outFrames * 2)
            val step = from.toDouble() / to
            for (i in 0 until outFrames) {
                val x = i * step
                val a = x.toInt().coerceAtMost(inFrames - 1)
                val b = (a + 1).coerceAtMost(inFrames - 1)
                val t = x - a
                for (c in 0..1) {
                    out[i * 2 + c] = (pcm[a * 2 + c] * (1 - t) + pcm[b * 2 + c] * t).toInt().toShort()
                }
            }
            return out
        }

        const val FPS = 24
        /** Altura mínima (aparelhos fracos) e as alturas do destaque. */
        const val HEIGHT = 360
        const val HEIGHT_SHARP = 480
        const val HEIGHT_HD = 720
        const val KEEP_SECONDS = 16

        /** 720p em aparelhos com 4 GB de RAM ou mais (e codificador que aceite); senão 480p. */
        fun heightFor(context: android.content.Context): Int {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            val mem = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
            val strong = am?.isLowRamDevice == false && mem.totalMem >= 3_500L * 1024 * 1024
            if (!strong) return HEIGHT_SHARP
            val hd = runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
                    .filter { it.isEncoder && MediaFormat.MIMETYPE_VIDEO_AVC in it.supportedTypes }
                    .any { it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities?.isSizeSupported(1280, HEIGHT_HD) == true }
            }.getOrDefault(false)
            return if (hd) HEIGHT_HD else HEIGHT_SHARP
        }

        /** ~0,4 bit por pixel a 24 quadros (480p ≈ 3 Mbit/s, 720p = 6 Mbit/s), entre 2 e 6 Mbit/s. */
        internal fun bitrateFor(w: Int, h: Int): Int = (w.toLong() * h * FPS * 2 / 5).toInt().coerceIn(2_000_000, 6_000_000)

        /**
         * Onde o jogo aparece na tela: a proporção dele encaixada e centralizada (o LibretroDroid
         * desenha assim). Proporção <= 0 = tela toda. As barras pretas ficam de fora.
         */
        internal fun gameRect(viewW: Int, viewH: Int, aspect: Float): Rect {
            if (viewW <= 0 || viewH <= 0 || aspect <= 0f || aspect.isNaN()) return Rect(0, 0, viewW.coerceAtLeast(0), viewH.coerceAtLeast(0))
            val screen = viewW.toFloat() / viewH
            return if (aspect > screen) {
                val h = Math.round(viewW / aspect).coerceIn(1, viewH)
                val top = (viewH - h) / 2
                Rect(0, top, viewW, top + h)
            } else {
                val w = Math.round(viewH * aspect).coerceIn(1, viewW)
                val left = (viewW - w) / 2
                Rect(left, 0, left + w, viewH)
            }
        }

        /** Bordas pretas, em fração de cada lado do retângulo do jogo. */
        internal data class Borders(val left: Float, val top: Float, val right: Float, val bottom: Float) {
            fun near(o: Borders) = kotlin.math.abs(left - o.left) < 0.01f && kotlin.math.abs(top - o.top) < 0.01f &&
                kotlin.math.abs(right - o.right) < 0.01f && kotlin.math.abs(bottom - o.bottom) < 0.01f

            /** [inner] medido dentro do retângulo já sem estas bordas. */
            fun plus(inner: Borders): Borders {
                val w = 1f - left - right
                val h = 1f - top - bottom
                return Borders(left + inner.left * w, top + inner.top * h, right + inner.right * w, bottom + inner.bottom * h)
            }

            companion object { val NONE = Borders(0f, 0f, 0f, 0f) }
        }

        /** Cor quase preta (o vídeo comprimido e os filtros deixam o preto um pouco acinzentado). */
        private fun dark(c: Int): Boolean {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            return r < 20 && g < 20 && b < 20
        }

        /**
         * Faixas pretas nas beiradas da imagem ([px] em ARGB, [w]×[h]). Só conta faixa dos dois
         * lados com tamanho parecido (como as barras de um vídeo), de 2% a 25% de cada lado.
         * Imagem toda escura (tela de carregamento) ou sem faixas: null.
         */
        internal fun blackBorders(px: IntArray, w: Int, h: Int): Borders? {
            if (w < 16 || h < 16 || px.size < w * h) return null
            val sx = maxOf(1, w / 160)
            val sy = maxOf(1, h / 120)
            fun rowDark(y: Int): Boolean { var x = 0; while (x < w) { if (!dark(px[y * w + x])) return false; x += sx }; return true }
            fun colDark(x: Int): Boolean { var y = 0; while (y < h) { if (!dark(px[y * w + x])) return false; y += sy }; return true }
            var top = 0; while (top < h / 2 && rowDark(top)) top++
            if (top >= h / 2) return null
            var bottom = 0; while (bottom < h / 2 && rowDark(h - 1 - bottom)) bottom++
            var left = 0; while (left < w / 2 && colDark(left)) left++
            var right = 0; while (right < w / 2 && colDark(w - 1 - right)) right++
            fun pair(a: Int, b: Int, size: Int): Pair<Float, Float> {
                val fa = a.toFloat() / size
                val fb = b.toFloat() / size
                val ok = fa >= 0.02f && fb >= 0.02f && fa <= 0.25f && fb <= 0.25f && kotlin.math.abs(fa - fb) <= 0.02f
                return if (ok) fa to fb else 0f to 0f
            }
            val (t, bo) = pair(top, bottom, h)
            val (l, r) = pair(left, right, w)
            if (t == 0f && l == 0f) return null
            return Borders(l, t, r, bo)
        }

        /** Tamanho do vídeo: [height] linhas (par) e largura no formato do jogo, múltipla de 16. */
        internal fun outputSize(aspect: Float, height: Int): Pair<Int, Int> {
            val h = height and 1.inv()
            val w = (Math.round(h * aspect / 16f)).coerceAtLeast(1) * 16
            return w to h
        }

        /** Intervalo máximo entre quadros contado como "jogo": lacunas maiores são pausas. */
        private const val MAX_GAP_US = 250_000L

        private fun gap(a: Long, b: Long) = (b - a).coerceIn(0L, MAX_GAP_US)

        private fun activeUs(list: Collection<Sample>): Long {
            var total = 0L
            var prev: Long? = null
            for (s in list) {
                prev?.let { total += gap(it, s.ptsUs) }
                prev = s.ptsUs
            }
            return total
        }

        /** Os últimos [windowUs] de jogo, começando no quadro-chave anterior mais próximo. */
        private fun pick(all: List<Sample>, windowUs: Long): List<Sample> {
            if (all.isEmpty()) return emptyList()
            var i = all.lastIndex
            var acc = 0L
            while (i > 0 && acc < windowUs) {
                acc += gap(all[i - 1].ptsUs, all[i].ptsUs)
                i--
            }
            while (i > 0 && !all[i].key) i--
            return if (all[i].key) all.subList(i, all.size) else emptyList()
        }

        /** Tempos contínuos a partir de 0 (pausas encolhidas para no máximo [MAX_GAP_US]). */
        private fun retime(clip: List<Sample>): LongArray {
            val out = LongArray(clip.size)
            for (i in 1 until clip.size) out[i] = out[i - 1] + gap(clip[i - 1].ptsUs, clip[i].ptsUs).coerceAtLeast(1)
            return out
        }

        /** Para testes: escolhe o trecho a salvar a partir de (pts, quadro-chave). */
        internal fun pickForTest(pts: List<Pair<Long, Boolean>>, windowUs: Long): List<Long> =
            pick(pts.map { Sample(ByteArray(0), it.first, it.second) }, windowUs).map { it.ptsUs }

        internal fun activeForTest(pts: List<Long>): Long = activeUs(pts.map { Sample(ByteArray(0), it, true) })
    }
}
