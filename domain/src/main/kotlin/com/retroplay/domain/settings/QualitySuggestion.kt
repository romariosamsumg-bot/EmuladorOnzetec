package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry.Ids

/** Sugestão local, sem gravar modo, filtro ou resolução. */
class QualitySuggestion {
    private var good = 0
    private var slow = 0

    fun struggling(ratio: Double, playing: Boolean): Boolean {
        slow = if (playing && ratio in 0.15..0.89) slow + 1 else 0
        return slow >= 12
    }

    fun ready(ratio: Double, playing: Boolean): Boolean {
        good = if (playing && ratio in 0.97..1.05) good + 1 else 0
        return good >= 20
    }

    companion object {
        fun target(snap: SettingsSnapshot, system: SystemId, game: String, tier: DeviceTier,
                   chip: Ps2Class?, previousSlowdown: Boolean): String? {
            if (snap.value(AppSettings.LOW_POWER) ||
                snap.value(AppSettings.SHADER, system, game) != "auto" ||
                !snap.resolve(AppSettings.GRAPHICS, system, game).isDefault ||
                snap.value(AppSettings.GRAPHICS, system, game) != "original") return null
            ConsoleSettings.quality(system)?.let {
                val mode = snap.resolve(it, system, game)
                if (!mode.isDefault || mode.value != "original") return null
            }
            if (ConsoleSettings.quality(system) != null &&
                (previousSlowdown || if (system == Ids.PLAYSTATION_2) chip == Ps2Class.WEAK else tier == DeviceTier.LOW))
                return "light"
            return when {
                system == Ids.PLAYSTATION_2 -> if (chip == Ps2Class.STRONG) "enhanced" else null
                tier != DeviceTier.HIGH -> null
                system == Ids.PSP -> "enhanced"
                system == Ids.PLAYSTATION -> "maximum"
                else -> "sharp"
            }
        }
    }
}
