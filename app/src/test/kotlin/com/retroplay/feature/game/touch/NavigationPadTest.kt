package com.retroplay.feature.game.touch

import com.retroplay.domain.input.*
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.domain.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class NavigationPadTest {
    @Test fun defaultIsClassic() {
        assertEquals("classic", AppSettings.TOUCH_PRESET.default)
        assertNull(AppSettings.TOUCH_PRESET.decode("auto"))
        assertEquals("touchpad", AppSettings.TOUCH_AIM_AREA.default)
    }

    @Test fun separateDirections() {
        for (system in SystemRegistry.all) for (scale in listOf(.8f, .9f, 1f, 1.15f, 1.3f)) for ((w,h) in listOf(800f to 360f, 640f to 360f, 1200f to 540f, 720f to 320f)) {
            val spec = VirtualPadSpecs.forSystem(system)
            val (gas, brake) = RacingControls.defaults(system.id)
            val b = SoccerControls.defaults(system.id)
            for (m in listOf(
                VirtualPadModel(spec,w,h,scale,racing=RacingSetup(gas,brake,false,SteerSensitivity.MEDIUM)),
                VirtualPadModel(spec,w,h,scale,shooter=ShooterSetup(ShooterControls.defaultFire(system.id),AimTarget.RIGHT_STICK)),
                VirtualPadModel(spec,w,h,scale,soccer=SoccerSetup(b.pass,b.shoot,b.lob,b.switch))
            )) {
                val n = requireNotNull(m.navPad)
                assertFalse(VirtualPadModel.canHide(n))
                for (e in m.elements.filter { it !== n })
                    assertTrue("${system.shortName} $scale $w $h ${m.dpad.id} $n $e", abs(n.x-e.x) >= (n.width+e.width)/2 || abs(n.y-e.y) >= (n.height+e.height)/2)
                for ((dx,dy) in listOf(0 to -1,1 to 0,0 to 1,-1 to 0)) {
                    val tap = Touch(n.x+n.width*.33f*dx,n.y+n.height*.33f*dy,id=1)
                    val out = m.state(listOf(tap))
                    assertEquals(dx to dy,out.dx to out.dy)
                    assertTrue(out.buttons.isEmpty() && out.steer == 0f && out.lx == 0f)
                    val move = Touch(m.dpad.x+50,m.dpad.y,m.dpad.x,m.dpad.y,2)
                    val together = m.state(listOf(move,tap))
                    assertEquals(dx to dy,together.nav)
                    assertTrue(together.lx > 0 || together.steer > 0)
                    assertEquals(PadState(),m.state(emptyList()))
                }
            }
        }
    }

    @Test fun swipeWithoutFiring() {
        val sys = SystemRegistry.PSP
        val m = VirtualPadModel(VirtualPadSpecs.forSystem(sys),800f,360f,
            shooter=ShooterSetup(ShooterControls.defaultFire(sys.id), AimTarget.RIGHT_STICK,
                area=AimArea.TOUCHPAD,gyro=GyroAimMode.ALWAYS))
        val t = Touch(480f,150f,id=1)
        m.state(listOf(t),timeMs=1)
        val n = m.navPad!!
        val s = m.state(listOf(t.copy(x=550f),Touch(n.x,n.y-n.height*.35f,id=2)), 0f to .5f, 33)
        assertTrue(s.rx>0 && s.ry>0 && s.buttons.isEmpty() && s.dy == -1)
        assertEquals(PadState(),m.state(emptyList()))
    }
}
