package com.retroplay.feature.game

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import com.retroplay.domain.settings.TubeTv
import kotlin.random.Random

/**
 * A tela acendendo como uma TV de tubo, por cima do jogo que já começou: ponto de luz, linha,
 * imagem abrindo com chiado. [progress] fixo (0..1) desenha um quadro só (testes); senão anima
 * em [TubeTv.POWER_ON_MS] e chama [onDone].
 */
@Composable
fun TubePowerOn(onDone: () -> Unit, modifier: Modifier = Modifier, progress: Float? = null) {
    val anim = remember { Animatable(progress ?: 0f) }
    if (progress == null) {
        LaunchedEffect(Unit) {
            anim.animateTo(1f, tween(TubeTv.POWER_ON_MS.toInt(), easing = LinearEasing))
            onDone()
        }
    }
    val seed = remember { Random(7) }
    Canvas(modifier.fillMaxSize().testTag("tube_power_on")) {
        drawTube(TubeTv.frame(progress ?: anim.value), seed)
    }
}

private fun DrawScope.drawTube(f: TubeTv.Frame, random: Random) {
    val w = size.width
    val h = size.height
    val cx = w / 2
    val cy = h / 2
    val lineH = maxOf(3f * density, h * f.openH)
    val bandW = if (f.openH > 0f) w else w * f.lineW
    val top = cy - lineH / 2
    val left = cx - bandW / 2
    val black = Color.Black
    if (f.lineW <= 0f) {
        // Ponto de luz no meio da tela apagada.
        drawRect(black)
        val r = 14f * density * f.dot
        if (r > 0f) drawCircle(Brush.radialGradient(listOf(Color.White, Color(0x88BFE6FF), Color.Transparent), Offset(cx, cy), r * 2.2f), r * 2.2f, Offset(cx, cy))
        return
    }
    // Tudo apagado em volta da faixa acesa.
    drawRect(black, Offset.Zero, Size(w, top.coerceAtLeast(0f)))
    drawRect(black, Offset(0f, top + lineH), Size(w, (h - top - lineH).coerceAtLeast(0f)))
    if (left > 0f) {
        drawRect(black, Offset(0f, top), Size(left, lineH))
        drawRect(black, Offset(left + bandW, top), Size(left, lineH))
    }
    // Brilho do tubo sobre a faixa (a linha fina é toda branca).
    if (f.flash > 0f) drawRect(Color(0xFFEFF7FF).copy(alpha = f.flash.coerceIn(0f, 1f)), Offset(left, top), Size(bandW, lineH))
    // Chiado: pontinhos claros e escuros espalhados na imagem.
    if (f.noise > 0f) {
        val n = 900
        val s = 2.5f * density
        repeat(n) {
            val x = left + random.nextFloat() * bandW
            val y = top + random.nextFloat() * lineH
            val g = random.nextFloat()
            drawRect(Color(g, g, g, f.noise * (0.4f + 0.6f * random.nextFloat())), Offset(x, y), Size(s, s))
        }
    }
}

/** Chiado curto da TV ligando (ruído branco que some), bem baixinho. */
object TubeStatic {
    fun play(volume: Float = 0.22f) {
        Thread {
            runCatching {
                val rate = 22_050
                val n = rate * 26 / 100
                val pcm = ShortArray(n)
                val r = Random(11)
                for (i in 0 until n) {
                    val fade = 1f - i.toFloat() / n
                    pcm[i] = ((r.nextFloat() * 2f - 1f) * fade * fade * volume * Short.MAX_VALUE).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(n * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, n)
                track.play()
                Thread.sleep(400)
                track.release()
            }
        }.apply { isDaemon = true }.start()
    }
}
