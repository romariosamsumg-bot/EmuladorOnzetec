package com.retroplay.feature.game.input

import android.view.KeyEvent.*
import com.retroplay.domain.settings.*
import com.retroplay.domain.system.*
import java.security.MessageDigest
import kotlin.math.abs

/** A gamepad profile is a snapshot. Missing entries inherit the previous scope. */
data class PadPrefs(
    val keys: Map<Int,RetroPadButton>,
    val dead: Int = 0,
    val gain: Int = 100,
    val invert: Boolean = false,
    val trigger: Int = 45,
    val vibration: Boolean = true,
    val combo: String = "inherit",
    val shortcuts: String = "inherit",
    val stickDpad: String = "inherit",
    val swapSticks: Boolean = false,
) {
    fun axis(raw:Float):Float {
        if (dead==0 && gain==100) return raw
        val limit=dead/100f
        if (abs(raw)<=limit) return 0f
        return ((raw - Math.copySign(limit,raw))/(1f-limit)*gain/100f).coerceIn(-1f,1f)
    }
    fun encode() = listOf(MappingCodec.encode(keys),dead,gain,invert,trigger,vibration,combo,shortcuts,stickDpad,swapSticks).joinToString("|")

    fun bind(code:Int, button:RetroPadButton):PadPrefs {
        require(allowed(code))
        val previous=keys.entries.firstOrNull { it.value==button }?.key
        val displaced=keys[code]
        if (displaced==button) return this
        require(previous!=null || displaced==null) { "Use uma tecla livre para não perder outra ação." }
        val next=keys.filterValues { it!=button }.toMutableMap()
        if(previous!=null && displaced!=null) next[previous]=displaced
        next[code]=button
        return copy(keys=next)
    }
    companion object {
        fun allowed(k:Int)=k in KEYCODE_BUTTON_A..KEYCODE_BUTTON_SELECT ||
            k in KEYCODE_BUTTON_1..KEYCODE_BUTTON_16 ||
            k in KEYCODE_DPAD_UP..KEYCODE_DPAD_RIGHT ||
            k==KEYCODE_DPAD_CENTER || k==KEYCODE_ENTER
        fun decode(raw:String):PadPrefs? {
            val p=raw.split('|')
            if(p.size!=10)return null
            val keys=MappingCodec.decode(p[0])
            if(keys.isEmpty() || !keys.keys.all(::allowed)) return null
            return PadPrefs(keys,p[1].toIntOrNull()?.coerceIn(0,40)?:0,
                p[2].toIntOrNull()?.coerceIn(50,200)?:100,p[3]=="true",
                p[4].toIntOrNull()?.coerceIn(20,90)?:45,p[5]!="false",
                p[6].takeIf { it in MenuCombo.OPTIONS }?:"inherit",
                p[7].takeIf { it=="on" || it=="off" }?:"inherit",
                p[8].takeIf { it=="on" || it=="off" }?:"inherit",p[9]=="true")
        }
    }
}

object PadProfiles {
    fun token(vendor:Int, product:Int, descriptor:String):String? {
        if(descriptor.isBlank())return null
        return MessageDigest.getInstance("SHA-256").digest("$vendor:$product:$descriptor".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun key(token:String)=SettingDef.Text("controls.pad.v2.$token","",scoped=true)
    fun legacy(s:SettingsSnapshot,sys:SystemId?,g:String?)=PadPrefs(MappingCodec.gamepadMap(
        MappingCodec.decode(s.value(AppSettings.MAPPING,sys,g)),s.value(AppSettings.NINTENDO_LAYOUT)))
    fun resolve(s:SettingsSnapshot,token:String?,sys:SystemId?,g:String?):PadPrefs =
        token?.let { PadPrefs.decode(s.value(key(it),sys,g)) } ?: legacy(s,sys,g)
    fun family(name:String, vendor:Int):String {
        val n=name.lowercase()
        return when {
            "8bitdo" in n || vendor==0x2dc8 -> "8BitDo"
            "snes" in n || "super nintendo" in n || "super famicom" in n -> "Super Nintendo"
            "mega drive" in n || "megadrive" in n || "genesis" in n -> "Mega Drive"
            "arcade" in n || "fightstick" in n -> "Arcade"
            "switch pro" in n || vendor==0x057e -> "Nintendo"
            "xbox" in n -> "Xbox"
            "playstation" in n || "dualshock" in n || "dualsense" in n || "ps2" in n -> "PlayStation"
            else -> GamepadProfile.fromVendor(vendor).label
        }
    }
}

/** One instance for each runtime device. Keys here are already logical Android keys. */
class PadSession(val profile:PadPrefs,s:SettingsSnapshot) {
    val router=InputRouter(profile.keys)
    val customDpad=(KEYCODE_DPAD_UP..KEYCODE_DPAD_RIGHT).any { profile.keys[it]!=InputRouter.DEFAULT_GAMEPAD[it] }
    val combo=MenuCombo.forSetting(profile.combo.takeUnless { it=="inherit" } ?: s.value(AppSettings.MENU_COMBO))
    val modifier=if(s.value(AppSettings.HOTKEY_MODIFIER)=="l3") KEYCODE_BUTTON_THUMBL else KEYCODE_BUTTON_SELECT
    val shortcuts=HotkeyDetector(modifier,HotkeyDetector.DEFAULT - KEYCODE_BUTTON_START)
    val enabled=if(profile.shortcuts=="inherit") s.value(AppSettings.HOTKEYS) else profile.shortcuts=="on"
    val down=mutableSetOf<Int>()
    var hatX=0f
    var hatY=0f
    private val digital=mutableSetOf<Int>()
    private val held=mutableSetOf<Int>()
    fun axisTrigger(code:Int, value:Float):Boolean? {
        if(code in digital)return null
        val threshold=profile.trigger/100f
        val pressed=if(code in held) value>(threshold-0.20f).coerceAtLeast(0.05f) else value>=threshold
        return transition(code,pressed)
    }
    fun buttonTrigger(code:Int,pressed:Boolean):Boolean {
        digital+=code
        return transition(code,pressed)!=null
    }
    private fun transition(code:Int,pressed:Boolean):Boolean? {
        if(pressed==held.contains(code))return null
        if(pressed)held+=code else held-=code
        return pressed
    }
    fun reset() {
        combo.reset()
        shortcuts.reset()
        held.clear()
        down.clear()
        hatX=0f
        hatY=0f
    }
}
