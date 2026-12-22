package com.retroplay.feature.game

import com.retroplay.domain.settings.DeviceTier
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceStrengthTest {
    private val gb = 1024L * 1024 * 1024

    @Test
    fun forca_pela_memoria_e_nucleos() {
        assertEquals(DeviceTier.HIGH, DeviceStrength.of(8 * gb, 8, false))
        assertEquals(DeviceTier.MID, DeviceStrength.of(8 * gb, 4, false))
        assertEquals(DeviceTier.MID, DeviceStrength.of(4 * gb, 8, false))
        assertEquals(DeviceTier.LOW, DeviceStrength.of(2 * gb, 4, false)) // TV box simples
        assertEquals(DeviceTier.LOW, DeviceStrength.of(8 * gb, 8, true))
    }
}
