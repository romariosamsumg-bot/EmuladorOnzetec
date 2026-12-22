package com.retroplay.feature.game.input

import android.view.InputDevice
import android.view.MotionEvent
import com.retroplay.domain.settings.*
import com.retroplay.domain.system.SystemId

data class PadDevice(val id:Int,val name:String,val family:String,val token:String?,val descriptor:String)

object PadDevices {
    fun isPad(d:InputDevice)=!d.isVirtual &&
        (d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK))
    fun list():List<PadDevice> {
        val pads=InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter(::isPad)
        val unique=pads.groupingBy { it.descriptor }.eachCount()
        return pads.map { d ->
            PadDevice(d.id,d.name,PadProfiles.family(d.name,d.vendorId),
                if(unique[d.descriptor]==1) PadProfiles.token(d.vendorId,d.productId,d.descriptor) else null,d.descriptor)
        }
    }
    fun rightZ(event:MotionEvent)=event.device?.getMotionRange(MotionEvent.AXIS_Z)!=null
    fun leftTrigger(e:MotionEvent)=maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER),e.getAxisValue(MotionEvent.AXIS_BRAKE))
    fun rightTrigger(e:MotionEvent)=maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),e.getAxisValue(MotionEvent.AXIS_GAS))
}
