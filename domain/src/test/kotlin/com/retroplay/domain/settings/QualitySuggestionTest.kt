package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemRegistry.Ids
import org.junit.Assert.*
import org.junit.Test

class QualitySuggestionTest {
    private val blank = SettingsSnapshot()
    private val ps2 = Ids.PLAYSTATION_2
    private val key = GameKey.of(ps2, "corrida.iso")

    @Test fun todosComecamOriginaisMesmoEmHardwareForte() {
        for (tier in DeviceTier.entries) {
            for (sys in listOf(Ids.NINTENDO_64, Ids.PSP, Ids.PLAYSTATION, ps2, Ids.SNES, Ids.GBA, Ids.ARCADE)) {
                assertEquals(GraphicsMode.ORIGINAL, Graphics.resolve(blank,sys,null,tier))
                assertEquals("none", Graphics.shader(blank,sys,null,tier))
                ConsoleSettings.quality(sys)?.let { assertEquals("original",blank.value(it,sys)) }
            }
            fun core(id: com.retroplay.domain.system.SystemId, name: String) =
                ConsoleCoreOptions.setup(id,name,blank,key,tier=tier,ps2=Ps2Class.STRONG).variables
            val ps = core(ps2,"armsx2")
            assertEquals("1x",ps["armsx2_upscale"])
            assertEquals("disabled",ps["armsx2_ee_cycle_skip"])
            assertEquals("100%",ps["armsx2_ee_cycle_rate"])
            assertEquals("1x",core(ps2,"play")["play_res_multi"])
            assertEquals("480x272",core(Ids.PSP,"ppsspp")["ppsspp_internal_resolution"])
            assertEquals("disabled",core(Ids.PLAYSTATION,"pcsx_rearmed")["pcsx_rearmed_frameskip_type"])
            assertEquals("320x240",core(Ids.NINTENDO_64,"mupen64plus_next_gles3")["mupen64plus-43screensize"])
        }
    }

    @Test fun sugereApenasSeHaPotenciaSemEscolhaAnterior() {
        fun tip(snap:SettingsSnapshot=blank, chip:Ps2Class?=Ps2Class.STRONG, slow:Boolean=false) =
            QualitySuggestion.target(snap,ps2,key,DeviceTier.HIGH,chip,slow)
        assertEquals("enhanced", tip())
        assertNull(tip(chip=null))
        assertNull(tip(chip=Ps2Class.OK))
        assertEquals("light",tip(chip=Ps2Class.WEAK))
        assertEquals("light",tip(slow=true))
        for ((k,v) in mapOf("g|video.low_power" to "true", "g|video.graphics" to "original",
            "g|video.shader" to "crt","s|ps2|console.ps2_quality" to "light",
            ScopeRef.game(key).prefix+ConsoleSettings.PS2_QUALITY.key to "auto"))
            assertNull(tip(SettingsSnapshot(mapOf(k to v))))
        for (id in listOf(Ids.PSP, Ids.PLAYSTATION, Ids.NINTENDO_64,Ids.SNES)) {
            assertNull(QualitySuggestion.target(blank,id,key,DeviceTier.MID,null,false))
            val target = QualitySuggestion.target(blank,id,key,DeviceTier.HIGH,null,false)
            assertTrue(target in (ConsoleSettings.quality(id) ?: AppSettings.GRAPHICS).options)
        }
    }

    @Test fun lentidaoExigeDozeAmostrasSemPausa() {
        val m = QualitySuggestion()
        repeat(11) { assertFalse(m.struggling(0.75,true)) }
        assertFalse(m.struggling(0.75,false))
        repeat(11) { assertFalse(m.struggling(0.75,true)) }
        assertTrue(m.struggling(0.75,true))
        assertFalse(m.struggling(1.0,true))
    }

    @Test fun estabilidadeContinuada() {
        for ((ratio,playing) in listOf(0.95 to true,1.0 to false,1.1 to true,0.0 to true, Double.NaN to true)) {
            val meter=QualitySuggestion()
            repeat(19){assertFalse(meter.ready(1.0,true))}
            assertFalse(meter.ready(ratio,playing))
            repeat(19){assertFalse(meter.ready(1.0,true))}
            assertTrue(meter.ready(0.99,true))
        }
    }

    @Test fun aceitaAumentoSoNoJogoEscolhido() {
        val mode=ConsoleSettings.PS2_QUALITY
        val snap=SettingsSnapshot(mapOf(ScopeRef.game(key).prefix+mode.key to "enhanced"))
        assertEquals("original",snap.value(mode,ps2,"outro"))
        assertEquals("2x", ConsoleCoreOptions.setup(ps2,"armsx2",snap,key,ps2=Ps2Class.STRONG).variables["armsx2_upscale"])
        assertEquals("1x", ConsoleCoreOptions.setup(ps2,"armsx2",snap,key,ps2=Ps2Class.STRONG,hot=true).variables["armsx2_upscale"])
        val hd=SettingsSnapshot(mapOf("s|ps2|video.graphics" to "hd"))
        assertEquals("auto",hd.value(mode,ps2,key))
        assertEquals(GraphicsMode.HD,Graphics.resolve(hd,ps2,key,DeviceTier.HIGH))
    }
}
