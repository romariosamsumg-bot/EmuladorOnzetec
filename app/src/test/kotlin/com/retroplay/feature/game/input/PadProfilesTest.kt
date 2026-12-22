package com.retroplay.feature.game.input

import android.view.KeyEvent.*
import com.retroplay.domain.settings.*
import com.retroplay.domain.system.*
import org.junit.Assert.*
import org.junit.Test

class PadProfilesTest {
    private val a=PadProfiles.token(1,1,"a")!!
    private val b=PadProfiles.token(1,1,"b")!!
    private val system=SystemRegistry.Ids.SNES
    private val game=GameKey.of(system,"Test.sfc")
    private val base=PadPrefs(InputRouter.DEFAULT_GAMEPAD)
    private val custom=base.bind(190,RetroPadButton.B).bind(191,RetroPadButton.Y)
    private val def=PadProfiles.key(a)
    private fun pad(p:PadPrefs=base)=PadSession(p,SettingsSnapshot())
    @Test fun isolate(){
        val s=SettingsSnapshot(mapOf(ScopeRef.Global.prefix+def.key to custom.encode()))
        assertEquals(custom,PadProfiles.resolve(s,a,system,game))
        assertEquals(base,PadProfiles.resolve(s,b,system,game))
        assertEquals(base,PadProfiles.resolve(s,null,system,game))
    }
    @Test fun inherit(){
        val s=SettingsSnapshot(mapOf(ScopeRef.Global.prefix+def.key to custom.encode(),
            ScopeRef.system(system).prefix+def.key to base.copy(dead=20).encode(),
            ScopeRef.game(game).prefix+def.key to base.copy(gain=125).encode()))
        assertEquals(125,PadProfiles.resolve(s,a,system,game).gain)
        assertEquals(20,PadProfiles.resolve(s,a,system,"other").dead)
        assertEquals(custom,PadProfiles.resolve(s,a,SystemRegistry.Ids.PSP,null))
    }
    @Test fun oldMapping(){
        val old=SettingsSnapshot(mapOf(ScopeRef.Global.prefix+AppSettings.MAPPING.key to "190=B,191=Y"))
        assertEquals(custom,PadProfiles.resolve(old,a,system,game))
        assertNull(PadPrefs.decode("1"))
    }
    @Test fun swapKeepsAllActions(){
        val m=base.bind(KEYCODE_BUTTON_A,RetroPadButton.A)
        assertEquals(RetroPadButton.B,m.keys[KEYCODE_BUTTON_B])
        assertEquals(base.keys.values.toSet(),m.keys.values.toSet())
        assertEquals(m,PadPrefs.decode(m.encode()))
    }
    @Test fun scopeAndTriggerOptions(){
        val p=custom.copy(dead=10,gain=150,invert=true,trigger=60,vibration=false,combo="off",shortcuts="off",stickDpad="on",swapSticks=true)
        assertEquals(p,PadPrefs.decode(p.encode()))
        assertEquals(0f,p.axis(-0.09f),0.001f)
        assertEquals(1f,p.axis(1f),0.001f)
        assertEquals(-1f,p.axis(-1f),0.001f)
        assertFalse(pad(p).enabled)
    }
    @Test fun ports(){
        val m=PortAssigner()
        assertEquals(0,m.claim(1,0));assertEquals(1,m.claim(2,0))
        assertEquals(2,m.claim(-1));assertEquals(3,m.claim(4));assertNull(m.claim(5))
        m.release(1)
        assertEquals(0,m.claim(6))
        assertEquals(1,m.existing(2))
    }
    @Test fun identity(){
        assertNotEquals(a,b);assertEquals(a,PadProfiles.token(1,1,"a"))
        assertNull(PadProfiles.token(1,2," "))
        assertEquals("Mega Drive",PadProfiles.family("USB Genesis",0))
        assertEquals("PlayStation",PadProfiles.family("PS2 USB",0))
    }
    @Test fun mixedTriggers(){
        val s=pad()
        assertTrue(s.buttonTrigger(KEYCODE_BUTTON_L2,true))
        assertNull(s.axisTrigger(KEYCODE_BUTTON_L2,1f))
        assertEquals(true,s.axisTrigger(KEYCODE_BUTTON_R2,0.8f))
        assertEquals(false,s.axisTrigger(KEYCODE_BUTTON_R2,0f))
    }
    @Test fun axisBeforeButton(){
        val s=pad()
        assertEquals(true,s.axisTrigger(KEYCODE_BUTTON_R2,0.9f))
        assertFalse(s.buttonTrigger(KEYCODE_BUTTON_R2,true))
        assertTrue(s.buttonTrigger(KEYCODE_BUTTON_R2,false))
        assertNull(s.axisTrigger(KEYCODE_BUTTON_R2,0.9f))
    }
    @Test fun separate(){
        val first=pad();val second=pad()
        first.combo.onKey(KEYCODE_BUTTON_SELECT,true)
        first.shortcuts.onKey(KEYCODE_BUTTON_SELECT,true)
        assertEquals(MenuCombo.Result.NONE,second.combo.onKey(KEYCODE_BUTTON_START,true))
        assertNull(second.shortcuts.onKey(KEYCODE_BUTTON_L2,true))
        assertEquals(MenuCombo.Result.OPEN_MENU,first.combo.onKey(KEYCODE_BUTTON_START,true))
    }
    @Test fun disabled(){
        val s=pad(base.copy(combo="off"))
        for(k in listOf(KEYCODE_BUTTON_SELECT,KEYCODE_BUTTON_START)) {
            assertEquals(MenuCombo.Result.NONE,s.combo.onKey(k,true));assertNull(s.shortcuts.onKey(k,true))
        }
    }
    @Test fun reset(){
        val s=pad()
        s.combo.onKey(KEYCODE_BUTTON_SELECT,true)
        s.down.add(96)
        s.reset()
        assertTrue(s.down.isEmpty())
        assertEquals(MenuCombo.Result.NONE,s.combo.onKey(KEYCODE_BUTTON_START,true))
    }
    @Test fun allSupportedButtonsAndLayouts(){
        val systems=listOf(SystemRegistry.SNES,SystemRegistry.MEGA_DRIVE,SystemRegistry.PLAYSTATION_2)
        for (console in systems) for (button in console.controllerLayout.buttons) {
            for (code in (0..300).filter { PadPrefs.allowed(it) }) {
                val next=base.bind(code,button.retroPad)
                assertEquals(next,PadPrefs.decode(next.encode()))
                assertEquals(base.keys.values.toSet(),next.keys.values.toSet())
                assertEquals(InputAction.Forward(RetroPadKeys.keyCodeFor(button.retroPad)),pad(next).router.route(code,true))
            }
        }
    }
    @Test fun customDirections(){
        assertFalse(pad().customDpad)
        assertTrue(pad(base.bind(KEYCODE_BUTTON_4,RetroPadButton.LEFT)).customDpad)
    }
    @Test fun mixedSources(){
        val s=pad(base.copy(trigger=75))
        assertNull(s.axisTrigger(KEYCODE_BUTTON_R2,0.60f))
        assertEquals(true,s.axisTrigger(KEYCODE_BUTTON_R2,0.75f))
        assertNull(s.axisTrigger(KEYCODE_BUTTON_R2,0.65f))
        assertEquals(false,s.axisTrigger(KEYCODE_BUTTON_R2,0.45f))
    }
    @Test fun codes(){
        assertEquals(RetroPadButton.B,custom.keys[190])
        assertEquals(RetroPadButton.Y,custom.keys[191])
        assertEquals(base.keys.values.toSet(),custom.keys.values.toSet())
        assertEquals(custom,PadPrefs.decode(custom.encode()))
    }
    @Test(expected=IllegalArgumentException::class) fun keepSystemKeys(){base.bind(KEYCODE_HOME,RetroPadButton.B)}
}
