package com.retroplay.domain.settings

import org.junit.Assert.*
import org.junit.Test

class Ps2OutputTest {
    @Test fun proporcao_e_protecao_de_telas_menores() {
        assertEquals(1560 to 720, Ps2Output.size(2340,1080,true))
        assertEquals(720 to 1560, Ps2Output.size(1080,2340,true))
        assertEquals(1280 to 720, Ps2Output.size(3840,2160,true))
        assertNull(Ps2Output.size(1920,1080,false))
        assertNull(Ps2Output.size(1280,720,true))
        assertNull(Ps2Output.size(0,0,true))
        for (w in 740..3840 step 19) {
            val (x,y) = Ps2Output.size(w,1080,true)!!
            assertTrue(kotlin.math.abs(x*1080 - w*y) <= 540)
        }
    }

    @Test fun opcoes_manuais_recuperacao_e_multijogador() {
        for (q in Ps2Tuning.modes) for (g in listOf("auto","sharp","hd","original","retro"))
        for (s in listOf("auto","smooth","none","tv")) for (flags in 0..15) {
            assertEquals(q == "auto" && g == "auto" && s == "auto" && flags == 0,
                Ps2Output.automatic(q,g,s,flags and 1 != 0,flags and 2 != 0,flags and 4 != 0,flags and 8 != 0))
        }
    }

    @Test fun sem_leitura_falsa_em_transicao_ou_carregamento() {
        assertEquals(1.0, Ps2Output.speed(30,1000,30.0,30.0),0.0)
        assertEquals(1.0, Ps2Output.speed(50,1000,50.0,50.0),0.0)
        assertEquals(1.0, Ps2Output.speed(60,1001,59.94,59.94),0.001)
        for ((n,t,hz) in listOf(Triple(1L,1000L,60.0),Triple(0L,1000L,60.0),
            Triple(50L,1000L,50.0),Triple(60L,1900L,60.0),Triple(60L,1000L,Double.NaN),
            Triple(90L,1000L,60.0))) assertEquals(0.0,Ps2Output.speed(n,t,hz,60.0),0.0)
    }

    @Test fun partida_simulada_pal_e_ntsc() {
        for (hz in listOf(50.0,59.94,60.0)) for (first in listOf(true,false)) {
            val a = Ps2Adaptation(first)
            fun sample(speed:Double) = a.sample(Ps2Output.speed((hz*speed+0.5).toLong(),
                Ps2Adaptation.SAMPLE_MS,hz,hz),true)
            repeat(if (first) 15 else 11) { assertEquals(Ps2Adaptation.Action.WAIT,sample(.8)) }
            assertEquals(Ps2Adaptation.Action.REDUCE,sample(.8))
            a.reduced()
            repeat(22) { sample(1.0) }
            a.interrupt()
            repeat(29) { assertEquals(Ps2Adaptation.Action.WAIT,sample(1.0)) }
            assertEquals(Ps2Adaptation.Action.REMEMBER,sample(1.0))
        }
    }
}
