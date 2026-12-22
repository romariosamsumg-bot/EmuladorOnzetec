package com.retroplay.domain.input

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.sign

/** Margem de movimento físico, independente da zona morta do controle USB. */
enum class MotionZone(val key: String, val rate: Float, val gravity: Float) {
    LOW("low", 0.018f, 0.32f), MEDIUM("medium", 0.036f, 0.65f), HIGH("high", 0.075f, 1.05f);
    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: MEDIUM }
}

private fun quantize(x: Float) = round(x.coerceIn(-1f, 1f) * 50f) / 50f

/** Filtro exponencial por tempo, com a mesma resposta em sensores de taxas diferentes. */
private class MotionClock {
    private var last = 0L
    fun reset() { last = 0L }
    fun alpha(now: Long, seconds: Float): Float {
        val dt = now - last
        if (dt <= 0L && last != 0L) return 0f
        val first = last == 0L
        last = now
        return if (first) 1f else 1f - exp(-dt.coerceAtMost(100_000_000L) * 1e-9f / seconds)
    }
}

class WheelMotion(private val zone: MotionZone, sensitivity: SteerSensitivity) {
    private val clock = MotionClock()
    private val limit = when (sensitivity) {
        SteerSensitivity.LOW -> 6.3f
        SteerSensitivity.MEDIUM -> 4.6f
        SteerSensitivity.HIGH -> 3.25f
        SteerSensitivity.FAST -> 2.62f
        SteerSensitivity.EXTRA -> 2.10f
        SteerSensitivity.TURBO -> 1.68f
        SteerSensitivity.MAX -> 1.32f
    }
    private var start = -1L
    private var center = 0f
    private var filtered = 0f
    private var n = 0
    fun reset() { start = -1L; n = 0; filtered = 0f; clock.reset() }

    /** A média inicial define a posição neutra. Nunca recentraliza durante uma curva. */
    fun update(now: Long, horizontal: Float): Float {
        if (!horizontal.isFinite()) return 0f
        if (start < 0) { start = now; center = horizontal }
        if (now - start < 160_000_000L) {
            if (abs(horizontal - center) < 0.65f) center += (horizontal - center) / (++n)
            return 0f
        }
        filtered += (horizontal - center - filtered) * clock.alpha(now, 0.042f)
        return quantize(filtered.sign * ((abs(filtered) - zone.gravity) / (limit - zone.gravity)).coerceIn(0f, 1f))
    }

    companion object {
        fun screenX(x: Float, y: Float, rotation: Int) = when (rotation and 3) {
            1 -> y
            2 -> x
            3 -> -y
            else -> -x
        }
    }
}

class MotionAim(private val zone: MotionZone, private val sens: GyroSensitivity) {
    private val clock = MotionClock()
    private var start = -1L
    private var count = 0
    private var biasX = 0f
    private var biasY = 0f
    private var x = 0f
    private var y = 0f
    private fun axis(rate: Float): Float {
        if (abs(rate) <= zone.rate) return 0f
        // Entrada gradual, para não saltar até a antizona morta com um tremor pequeno.
        val excess = abs(rate) - zone.rate
        val floor = GyroAim.ANTI_DEADZONE
        return quantize(rate.sign * (floor * (excess / 0.1f).coerceAtMost(1f) +
            (1f - floor) * excess / (sens.range - zone.rate)))
    }
    fun update(now: Long, wx: Float, wy: Float, rotation: Int): Pair<Float, Float> {
        if (!wx.isFinite() || !wy.isFinite()) return 0f to 0f
        val (h,v) = GyroAim.screenRates(wx,wy,rotation)
        if (start < 0L) start = now
        // Compensa o pequeno desvio inicial apenas se o aparelho estiver praticamente parado.
        if (now - start < 180_000_000L && count >= 0) {
            if (abs(h) <= 0.05f && abs(v) <= 0.05f) {
                count++
                biasX += (h - biasX) / count
                biasY += (v - biasY) / count
                return 0f to 0f
            }
            if (count < 4) { biasX = 0f; biasY = 0f }
            count = -1
        }
        val alpha = clock.alpha(now, 0.024f)
        x += (h - biasX - x) * alpha
        y += (v - biasY - y) * alpha
        return axis(x) to axis(y)
    }
}

/** Somente títulos conhecidos quando o catálogo não descreve o gênero. */
internal object MotionTitles {
    private val racing = Regex("^(need for speed|nfs|gran turismo|burnout|midnight club|ridge racer|mario kart|super mario kart|diddy kong racing|crash team racing|formula one|f1 [0-9]{2,4}|outrun|out run|top gear|crazy taxi|sega rally|f zero|test drive|colin mcrae rally)( |$)")
    private val shooter = Regex("^(black( (ps2|br|pt|usa|europe|slus)|$)|medal of honor( |$)|call of duty( |$)|killzone( |$)|goldeneye( 007)?( |$)|perfect dark( |$)|quake( |$)|doom( |$)|timesplitters( |$)|socom( |$)|syphon filter( |$)|rainbow six( |$)|half life( |$))")
    fun detect(genre: String?, title: String?): TouchPreset? {
        val g = genre.orEmpty().lowercase()
        if (listOf("horse", "cavalo", "light gun", "lightgun", "pistola", "pinball").any { it in g }) return null
        val name = title?.lowercase()?.replace(Regex("[^a-z0-9]+")," ")?.trim() ?: return null
        return when {
            racing.containsMatchIn(name) -> TouchPreset.RACING
            shooter.containsMatchIn(name) -> TouchPreset.SHOOTER
            else -> null
        }
    }
}

/** A normal da tela atual expressa nas coordenadas da posição inicial.
 * Mantém o analógico defletido mesmo com velocidade angular zero. */
class HeldAim(zone: MotionZone, sens: GyroSensitivity) {
    private val dead = zone.rate * .55f
    private val full = floatArrayOf(.55f,.39f,.28f,.21f,.155f,.115f,.082f)[sens.ordinal]
    private var ref: FloatArray? = null
    private var rotation = -1
    private var previous = -1L
    private var h = 0f
    private var v = 0f
    fun reset() { ref = null; rotation = -1; previous = -1; h = 0f; v = 0f }
    private fun axis(a: Float): Float {
        if (!a.isFinite() || abs(a) <= dead) return 0f
        val t = ((abs(a)-dead)/(full-dead)).coerceIn(0f,1f)
        return quantize(a.sign * (.16f + .84f * t))
    }
    fun orientation(m: FloatArray, r: Int): Pair<Float,Float> {
        if (rotation != r || ref == null) { reset(); ref = m.copyOf(); rotation = r }
        val base = ref!!
        fun dot(i: Int) = base[i]*m[2] + base[i+3]*m[5] + base[i+6]*m[8]
        val (x,y) = GyroAim.screenRates(-dot(1),dot(0),r)
        return axis(x) to axis(y)
    }
    fun rate(now: Long, wx: Float, wy: Float, r: Int): Pair<Float,Float> {
        if (rotation != r || previous < 0 || now-previous > 250000000L) { reset(); rotation = r; previous = now }
        val dt = (now-previous).coerceIn(0L,80000000L)*1e-9f
        previous = now
        val (x,y) = GyroAim.screenRates(wx,wy,r)
        if (abs(x) > .014f) h = (h+x*dt).coerceIn(-1.6f,1.6f)
        if (abs(y) > .014f) v = (v+y*dt).coerceIn(-1.6f,1.6f)
        return axis(h) to axis(v)
    }
}
