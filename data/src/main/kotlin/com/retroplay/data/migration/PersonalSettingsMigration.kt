package com.retroplay.data.migration

import com.retroplay.domain.settings.PersonalSettings
import com.retroplay.domain.settings.SettingsRepository

/**
 * Beta 1.2.66: as preferências pessoais (controles, toque, animações, sons, música, tamanho,
 * tema) passaram a ser de cada perfil. As que estavam no global são copiadas para todos os
 * perfis existentes (ninguém perde o que tinha) e saem do global. Roda uma vez.
 */
class PersonalSettingsMigration(private val settings: SettingsRepository) {

    /** @return quantas preferências foram copiadas (0 = já migrado ou nada a copiar). */
    suspend fun run(profileIds: List<Long>): Int {
        val raw = settings.current().raw
        if (raw[DONE] != null) return 0
        val (next, copied) = migrate(raw, profileIds)
        settings.importRaw(next, replace = true)
        return copied
    }

    companion object {
        const val DONE = "g|settings.personal_v1"

        fun migrate(raw: Map<String, String>, profileIds: List<Long>): Pair<Map<String, String>, Int> {
            val personal = raw.filterKeys { it.startsWith("g|") && PersonalSettings.isPersonal(it.removePrefix("g|")) }
            val out = raw.toMutableMap()
            var copied = 0
            personal.forEach { (k, v) ->
                val key = k.removePrefix("g|")
                profileIds.forEach { id ->
                    // Um valor já do perfil (ex.: backup novo) vale mais que o global antigo.
                    if (out.putIfAbsent("p|$id|$key", v) == null) copied++
                }
                out.remove(k)
            }
            out[DONE] = "1"
            return out to copied
        }
    }
}
