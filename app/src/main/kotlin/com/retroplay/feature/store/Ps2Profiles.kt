package com.retroplay.feature.store

import com.retroplay.domain.settings.Ps2Profile
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Processo da loja escreve, processo do jogo só lê. Não há rede nem leitura do catálogo completo ao jogar. */
internal object Ps2Profiles {
    private const val FILE = "ps2-perfis-v1.json"

    fun parse(raw: JsonElement?): Ps2Profile? {
        val o = raw as? JsonObject ?: return null
        if (o.keys.any { it !in setOf("v","modo","serial","alvo") } || o["v"] != JsonPrimitive(1)) return null
        fun text(k: String, fallback: String): String? = if (k !in o) fallback
            else (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return Ps2Profile(text("modo","") ?: return null, text("serial","") ?: return null,
            text("alvo","todos") ?: return null).takeIf { it.valid }
    }

    private fun read(file: File): JsonObject? = runCatching {
        if (file.length() !in 1..8_388_608) return null
        Json.parseToJsonElement(file.readText()).jsonObject
    }.getOrNull()

    @Synchronized fun publish(dir: File, catalog: ParsedStore) {
        val file = File(dir, FILE)
        val prior = read(file)
        val old = (prior?.get("rev") as? JsonPrimitive)?.longOrNull ?: -1
        if (catalog.revision < old || catalog.revision < 1) return
        val rows = buildJsonArray {
            for (e in catalog.entries) {
                val p = e.ps2Profile ?: continue
                if (e.system.value != "ps2" || !p.valid) continue
                add(buildJsonObject {
                    put("arquivo", e.fileName)
                    put("perfil", buildJsonObject {
                        put("v",1); put("modo",p.mode); put("serial",p.serial); put("alvo",p.target)
                    })
                })
            }
        }
        val next = buildJsonObject { put("rev",catalog.revision); put("jogos",rows) }
        if (next == prior) return
        val tmp = File.createTempFile("ps2-perfis-", ".tmp", dir)
        try {
            tmp.writeText(next.toString())
            require(tmp.length() <= 8_388_608)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun lookup(dir: File, fileName: String, serial: String?): Ps2Profile? {
        val list = read(File(dir,FILE))?.get("jogos") as? JsonArray ?: return null
        val rows = list.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val file = (o["arquivo"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            file to (parse(o["perfil"]) ?: return@mapNotNull null)
        }
        return Ps2Profile.match(rows,fileName,serial)
    }
}
