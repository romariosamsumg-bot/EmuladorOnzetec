package com.retroplay.feature.home

import android.content.Context
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Cor ambiente do fundo (como Apple TV e HBO): o tom que domina a capa do jogo, escurecido para
 * o texto continuar legível. Calculada uma vez por capa, fora da tela (numa miniatura de 24 px),
 * e guardada na memória: navegar não decodifica nada de novo.
 */
internal object AmbientColors {
    /** 0 = a capa não tem cor dominante (cinza/preto e branco): usa a cor do console. */
    private const val NONE = 0
    private val cache = android.util.LruCache<String, Int>(400)

    /** A cor já calculada (0 = sem cor), ou null se ainda não foi calculada. */
    fun cached(url: String): Int? = cache.get(url)

    suspend fun load(context: Context, url: String): Int {
        cache.get(url)?.let { return it }
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val req = coil3.request.ImageRequest.Builder(context).data(url).size(24).allowHardware(false).build()
                val bitmap = ((coil3.SingletonImageLoader.get(context).execute(req) as? coil3.request.SuccessResult)?.image as? coil3.BitmapImage)?.bitmap
                bitmap?.let {
                    val px = IntArray(it.width * it.height)
                    it.getPixels(px, 0, it.width, 0, 0, it.width, it.height)
                    ambientColor(px)
                }
            }.getOrNull()
        } ?: NONE
        cache.put(url, color)
        return color
    }
}

private const val HueBins = 12
/** Brilho fixo da cor ambiente: forte o bastante para tingir o fundo, sem ofuscar o texto. */
private const val AmbientValue = 0.62f
private const val MaxSaturation = 0.8f

/**
 * Cor dominante (ARGB) de uma imagem pequena, ou null se ela não tem cor viva (cinza, preto,
 * branco). Agrupa os pixels por matiz (12 faixas), pesando os mais vivos, e tira a média da faixa
 * mais forte; misturar faixas diferentes daria um marrom. Puro, para testar sem Android.
 */
internal fun ambientColor(pixels: IntArray): Int? {
    val weight = DoubleArray(HueBins)
    val r = DoubleArray(HueBins)
    val g = DoubleArray(HueBins)
    val b = DoubleArray(HueBins)
    var total = 0.0
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        val pr = (p shr 16) and 255
        val pg = (p shr 8) and 255
        val pb = p and 255
        val max = maxOf(pr, pg, pb)
        val min = minOf(pr, pg, pb)
        val v = max / 255f
        if (v < 0.15f) continue
        val s = (max - min) / max.toFloat()
        total += 1.0
        if (s < 0.2f) continue
        val bin = (hue(pr, pg, pb, max, min) / 360f * HueBins).toInt().coerceIn(0, HueBins - 1)
        val w = (s * s * v).toDouble()
        weight[bin] += w
        r[bin] += pr * w
        g[bin] += pg * w
        b[bin] += pb * w
    }
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    // Poucos pixels coloridos (capa quase toda cinza): fica a cor do console.
    if (total == 0.0 || weight[best] < total * 0.04) return null
    val ar = (r[best] / weight[best]).toInt()
    val ag = (g[best] / weight[best]).toInt()
    val ab = (b[best] / weight[best]).toInt()
    val max = maxOf(ar, ag, ab)
    val min = minOf(ar, ag, ab)
    if (max == 0) return null
    val s = ((max - min) / max.toFloat()).coerceAtMost(MaxSaturation)
    return hsv(hue(ar, ag, ab, max, min), s, AmbientValue)
}

private fun hue(r: Int, g: Int, b: Int, max: Int, min: Int): Float {
    val d = (max - min).toFloat()
    if (d == 0f) return 0f
    val h = when (max) {
        r -> ((g - b) / d) % 6f
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    return if (h < 0f) h + 360f else h
}

private fun hsv(h: Float, s: Float, v: Float): Int {
    val c = v * s
    val x = c * (1 - kotlin.math.abs((h / 60f) % 2f - 1))
    val m = v - c
    val (r, g, b) = when ((h / 60f).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(f: Float) = ((f + m) * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}
