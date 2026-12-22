package com.retroplay.domain.settings

import java.io.InputStream
import java.security.MessageDigest

/** Only used for an explicit cold start. Never save overrides to the user's profile. */
object DiscRecovery {
    fun setup(core: String): CoreSetup = when (core) {
        "pcsx_rearmed" -> CoreSetup(mapOf(
            "pcsx_rearmed_bios" to "auto",
            "pcsx_rearmed_show_bios_bootlogo" to "disabled",
            "pcsx_rearmed_drc" to "disabled",
            "pcsx_rearmed_icache_emulation" to "enabled",
            "pcsx_rearmed_nocompathacks" to "disabled",
            "pcsx_rearmed_frameskip_type" to "disabled",
            "pcsx_rearmed_neon_enhancement_enable" to "disabled",
            "pcsx_rearmed_vibration" to "disabled"
        ), PadType.PS1_STANDARD)
        "armsx2" -> CoreSetup(Ps2Tuning.armsx2(Ps2Class.OK, GraphicsMode.ORIGINAL, false, "OpenGL") + mapOf(
            "armsx2_hw_download_mode" to "Accurate",
            "armsx2_blending_accuracy" to "Basic",
            "armsx2_vu1_thread" to "off",
            "armsx2_instant_vu1" to "disabled"
        ))
        "play" -> CoreSetup(Ps2Tuning.play(Ps2Class.OK, GraphicsMode.ORIGINAL))
        else -> error("Unsupported disc core")
    }

    fun matches(input: InputStream, bytes: Long, hash: String, checkActive: () -> Unit = {}): Boolean {
        require(hash.length == 40 || hash.length == 64)
        val digest = MessageDigest.getInstance(if (hash.length == 40) "SHA-1" else "SHA-256")
        val buf = ByteArray(256 * 1024)
        var size = 0L
        while (true) {
            checkActive()
            val n = input.read(buf)
            if (n == -1) break
            size += n
            if (size > bytes) return false
            digest.update(buf, 0, n)
        }
        return size == bytes && digest.digest().joinToString("") { "%02x".format(it) }.equals(hash, true)
    }
}
