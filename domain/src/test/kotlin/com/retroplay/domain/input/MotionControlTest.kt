package com.retroplay.domain.input

import org.junit.Assert.*
import org.junit.Test

class MotionControlTest {
    private val ms = 1_000_000L
    private fun drive(sens: SteerSensitivity = SteerSensitivity.MEDIUM, zone: MotionZone = MotionZone.MEDIUM) =
        WheelMotion(zone, sens).apply { repeat(16) { update(it * 10 * ms, 0f) } }

    @Test fun centersAtStartAndOnReset() {
        val w = WheelMotion(MotionZone.MEDIUM, SteerSensitivity.MEDIUM)
        repeat(60) { assertEquals(0f, w.update(it * 10 * ms, 1.8f + (it % 2) * 0.2f), 0f) }
        repeat(250) { assertTrue(w.update((it+60)*10*ms, 7f) > 0f) }
        w.reset()
        repeat(40) { assertEquals(0f, w.update((it+340)*10*ms, -2.6f), 0f) }
    }

    @Test fun sensitivityAndZones() {
        val values = SteerSensitivity.entries.map { drive(it).update(220*ms, 2.6f) }
        assertTrue(values[0] < values[1] && values[1] < values[2])
        assertEquals(0f, drive(zone = MotionZone.HIGH).update(220*ms, 0.9f), 0f)
        assertTrue(drive(zone = MotionZone.LOW).update(220*ms, 0.9f) > 0f)
        assertEquals(MotionZone.MEDIUM, MotionZone.of("invalid"))
    }

    @Test fun steeringOrientation() {
        assertEquals(listOf(-2f,3f,2f,-3f), (0..3).map { WheelMotion.screenX(2f,3f,it) })
        assertEquals(-1f,drive().update(180*ms,-9f),0f)
        assertEquals(1f,drive().update(180*ms,9f),0f)
    }

    @Test fun motionFilterIsTimeBased() {
        fun move(step: Long): Float {
            val w = drive()
            w.update(200*ms,0f)
            var result = 0f
            for (t in 200L+step..300L step step) result = w.update(t*ms,3f)
            return result
        }
        assertEquals(move(5),move(20),0.021f)
        assertTrue(move(10) in 0.4f..0.59f)
    }

    @Test fun aimBiasAndReturnToCenter() {
        val a = MotionAim(MotionZone.MEDIUM,GyroSensitivity.MEDIUM)
        repeat(30) { assertEquals(0f to 0f, a.update(it*10*ms, 0.045f,-0.04f,0)) }
        repeat(20) { assertTrue(a.update((it+30)*10*ms,0.045f,-1.4f,0).first>0f) }
        repeat(30) { a.update((it+50)*10*ms,0.045f,-0.04f,0) }
        assertEquals(0f to 0f,a.update(810*ms,0.045f,-0.04f,0))
    }

    @Test fun aimingOrientationsAndClipping() {
        assertEquals(listOf(-1f to -1f,-1f to 1f,1f to 1f,1f to -1f),
            (0..3).map { MotionAim(MotionZone.HIGH,GyroSensitivity.HIGH).update(ms,9f,8f,it) })
        assertEquals(0f to 0f,MotionAim(MotionZone.MEDIUM,GyroSensitivity.LOW).update(ms,Float.NaN,0f,0))
    }

    @Test fun detectGamesWithoutGenreAndAvoidFalseMatches() {
        for (name in listOf("F1 2009 PSP","Need for Speed - Underground 2","Diddy Kong Racing","Super Mario Kart","Gran Turismo 4"))
            assertEquals(name, TouchPreset.RACING,TouchPreset.suggest(null,name))
        for (name in listOf("BLACK","Medal of Honor","GoldenEye 007","Call of Duty 2"))
            assertEquals(name,TouchPreset.SHOOTER,TouchPreset.suggest(null,name))
        assertNull(TouchPreset.suggest("Light Gun","TimeSplitters"))
        assertNull(TouchPreset.suggest(null,"Black Panther"))
        assertNull(TouchPreset.suggest(null,"Grand Theft Auto"))
    }
    @Test fun heldAimAndSteering() {
        val flat = floatArrayOf(1f,0f,0f, 0f,1f,0f, 0f,0f,1f)
        val tilted = floatArrayOf(.995f,0f,.1f, 0f,1f,0f, -.1f,0f,.995f)
        val values = GyroSensitivity.entries.map { sens ->
            val aim = HeldAim(MotionZone.MEDIUM,sens)
            assertEquals(0f to 0f,aim.orientation(flat,0))
            val value = aim.orientation(tilted,0)
            repeat(200) { assertEquals(value,aim.orientation(tilted,0)) }
            assertEquals(0f to 0f,aim.orientation(flat,0))
            assertEquals(0f to 0f,aim.orientation(tilted,1))
            -value.first
        }
        assertEquals(7,values.size)
        assertTrue(values.zipWithNext().all { it.second >= it.first })
        assertEquals(1f, values.last(),0f)
        val w = drive(SteerSensitivity.MAX)
        repeat(100) { assertEquals(1f,w.update((it+20)*10*ms,1.4f),0f) }
        repeat(100) { w.update((it+120)*10*ms,0f) }
        assertEquals(0f,w.update(2300*ms,0f),0f)
    }
    @Test fun fallbackReturnsToCenter() {
        val aim = HeldAim(MotionZone.LOW,GyroSensitivity.MAX)
        aim.rate(0L,0f,0f,0)
        repeat(10) { aim.rate((it+1)*10*ms,0f,1f,0) }
        assertEquals(-1f to 0f,aim.rate(120*ms,0f,0f,0))
        repeat(10) { aim.rate((it+13)*10*ms,0f,-1f,0) }
        assertEquals(0f to 0f,aim.rate(230*ms,0f,0f,0))
    }
}
