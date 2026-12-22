package com.retroplay.domain.settings

import com.retroplay.domain.settings.Ps2Adaptation.Action.*
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.*
import org.junit.Test

class Ps2AdaptationTest {
    @Test fun minuto_sem_quadros_nao_pode_parecer_fluido() {
        val m = Ps2SpeedMeter()
        repeat(149) { m.add(1.0) }
        repeat(30) { m.add(0.0) }
        m.add(1.0)
        assertFalse(m.smooth)
        assertFalse(m.tooSlow)
    }

    @Test fun invalidas_interrompem_a_sequencia() {
        for (v in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 1.5)) {
            val m = Ps2SpeedMeter()
            repeat(7) { m.add(.80) }
            m.add(v)
            m.add(.80)
            assertFalse(m.tooSlow)
        }
    }

    @Test fun resposta_a_lentidao_persistente() {
        for (first in listOf(false, true)) for (speed in listOf(.8, .93)) {
            val a = Ps2Adaptation(first)
            val warm = if (first) 8 else 4
            val samples = if (speed < .9) 8 else 15
            repeat(warm + samples - 1) { assertEquals(WAIT, a.sample(speed, true)) }
            assertEquals(REDUCE, a.sample(speed, true))
        }
    }

    @Test fun engasgos_breves_ou_pausas_nao_reduzem() {
        val a = Ps2Adaptation(false)
        repeat(600) { assertEquals(WAIT, a.sample(if (it % 3 == 0) .5 else 1.0, true)) }
        repeat(5) { a.sample(.6, true) }
        a.interrupt()
        repeat(5) { assertEquals(WAIT, a.sample(.6, true)) }
        repeat(100) { assertEquals(WAIT, a.sample(0.0, true)) }
    }

    @Test fun persistencia_so_apos_confirmacao() {
        val a = Ps2Adaptation(false)
        repeat(400) { assertEquals(WAIT, a.sample(1.0, true)) }
        a.reduced()
        repeat(33) { assertEquals(WAIT, a.sample(1.0, true)) }
        a.interrupt()
        repeat(29) { assertEquals(WAIT, a.sample(1.0, true)) }
        assertEquals(WAIT, a.sample(0.0, true))
        repeat(29) { assertEquals(WAIT, a.sample(1.0, true)) }
        assertEquals(REMEMBER, a.sample(1.0, true))
        repeat(200) { assertEquals(WAIT, a.sample(1.0, true)) }
    }

    @Test fun limite_sem_gravacoes_repetidas() {
        val a = Ps2Adaptation(true)
        repeat(500) { assertEquals(WAIT, a.sample(.65, false)) }
    }

    @Test fun disco_motor_e_versao_isolados() {
        fun id(uri: String = "a/Disco 1.chd", motor: String = "armsx2", v: String = "1",
               serial: String? = null, bytes: Long = 7_000_000_000L) =
            Ps2Learning.identity(motor, v, serial, uri, bytes)
        assertEquals(id(), id())
        assertEquals(6, setOf(id(), id("b/Disco 1.chd"), id(motor="play"), id(v="2"),
            id(serial="SLUS-20312"), id(bytes=22)).size)
        assertFalse(id().contains("Disco"))
    }

    @Test fun captura_durante_calor_ou_reducao() {
        assertTrue(Ps2Learning.captureAllowed(true, false, false))
        assertFalse(Ps2Learning.captureAllowed(true, true, false))
        assertFalse(Ps2Learning.captureAllowed(true, false, true))
        assertFalse(Ps2Learning.captureAllowed(false, false, false))
    }

    @Test fun matriz_de_720_pares() {
        val sys = SystemRegistry.Ids.PLAYSTATION_2
        var total = 0
        for (core in listOf("armsx2","play")) for (tier in DeviceTier.entries)
        for (base in Ps2Class.entries) for (g in listOf("auto","original","retro","sharp","hd"))
        for (q in listOf("auto","light","balanced","beautiful")) for (eco in listOf(false,true)) {
            val pre = ScopeRef.Global.prefix
            val snap = SettingsSnapshot(mapOf(pre + AppSettings.GRAPHICS.key to g,
                pre + ConsoleSettings.PS2_QUALITY.key to q, pre + AppSettings.LOW_POWER.key to eco.toString()))
            fun props(hot: Boolean) = ConsoleCoreOptions.setup(sys, core, snap, "j",
                tier=tier, ps2=base, hot=hot).variables
            val key = if (core == "armsx2") "armsx2_upscale" else "play_res_multi"
            val normal = props(false)
            val hot = props(true)
            assertEquals("1x", hot[key])
            if (eco || q == "light" || (q == "auto" && base != Ps2Class.STRONG) ||
                g == "original" || g == "retro") assertEquals("1x", normal[key])
            if (core == "armsx2") {
                assertEquals(normal["armsx2_ee_cycle_rate"], hot["armsx2_ee_cycle_rate"])
                if (q == "auto") assertEquals("disabled", hot["armsx2_ee_cycle_skip"])
            }
            total++
        }
        assertEquals(720,total)
    }
}
