package com.retroplay.domain.settings

/** Somente predefinições fechadas. O catálogo nunca fornece opções nativas livres. */
data class Ps2Profile(val mode: String, val serial: String = "", val target: String = "todos") : java.io.Serializable {
    val valid: Boolean get() = mode in setOf("nativo", "leve", "compatibilidade") &&
        target in setOf("todos", "limitados", "fortes") &&
        (serial.isEmpty() || SERIAL.matches(serial))

    fun accepts(chip: Ps2Class, automatic: Boolean, recovery: Boolean, multiplayer: Boolean): Boolean =
        valid && automatic && !recovery && !multiplayer && when (target) {
            "limitados" -> chip != Ps2Class.STRONG
            "fortes" -> chip == Ps2Class.STRONG
            else -> true
        }

    fun renderer(choice: String): String =
        if (mode == "compatibilidade" && choice == "auto") "opengl" else choice

    /** Só reduz. O limite térmico, o modo econômico e os valores manuais continuam valendo. */
    fun limit(chip: Ps2Class): Ps2Class = if (mode == "leve") Ps2Class.WEAK else chip

    fun tune(core: String, vars: MutableMap<String,String>) {
        if (!valid) return
        when (core) {
            "play" -> vars["play_res_multi"] = "1x"
            "armsx2" -> {
                vars["armsx2_upscale"] = "1x"
                if (mode == "compatibilidade") {
                    vars["armsx2_hw_download_mode"] = "Accurate"
                    vars["armsx2_vu1_thread"] = "off"
                    vars["armsx2_instant_vu1"] = "disabled"
                    vars["armsx2_ee_cycle_rate"] = "100%"
                    vars["armsx2_ee_cycle_skip"] = "disabled"
                }
            }
        }
    }

    companion object {
        private val SERIAL = Regex("[A-Z]{4}-[0-9]{5}")
        fun match(rows: List<Pair<String,Ps2Profile>>, file: String, disc: String?): Ps2Profile? {
            // Um serial informado exige confirmação pelo disco, mesmo se o nome coincidir.
            if (!disc.isNullOrBlank()) {
                val hits = rows.filter { it.second.serial == disc && it.second.valid }
                if (hits.isNotEmpty()) return hits.singleOrNull()?.second
            }
            val name = file.substringAfterLast('/').trim()
            if (name.isEmpty()) return null
            return rows.singleOrNull { (key,p) -> p.serial.isEmpty() && p.valid && key.equals(name,true) }?.second
        }
    }
}
