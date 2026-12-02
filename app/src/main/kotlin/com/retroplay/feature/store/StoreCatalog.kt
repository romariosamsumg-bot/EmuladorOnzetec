package com.retroplay.feature.store

import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URLDecoder

/** Um jogo da loja "Baixar jogos" (vem do catálogo do site, `data/jogos.json`). */
data class StoreEntry(
    val id: String,
    val title: String,
    val system: SystemId,
    val year: String?,
    val author: String,
    val license: String,
    /** Página oficial do autor / de onde o jogo vem. */
    val source: String,
    val description: String?,
    val coverUrl: String?,
    val fileUrl: String,
    /** Nome do arquivo salvo na pasta do console. */
    val fileName: String,
    val sizeBytes: Long,
    /** SHA-256 do arquivo (64 hexadecimais): o download só é aceito se bater. */
    val sha256: String,
)

data class ParsedStore(val entries: List<StoreEntry>, val skipped: Int)

/**
 * Lê o catálogo da loja. É o mesmo arquivo da página "Baixar jogos" do site (`data/jogos.json`),
 * na lista `jogos`. Cada jogo precisa de: titulo, console, autor, licenca, fonte, url (https),
 * bytes e sha256. Entradas incompletas são ignoradas (contadas em [ParsedStore.skipped]) — sem
 * licença e fonte, um jogo nunca aparece. Endereços relativos valem a partir do catálogo.
 */
object StoreCatalog {
    private val SHA = Regex("^[0-9a-fA-F]{64}$")

    fun parse(json: String, baseUrl: String, systems: SystemCatalog): ParsedStore? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val list = runCatching { root["jogos"]?.jsonArray }.getOrNull() ?: return ParsedStore(emptyList(), 0)
        var skipped = 0
        val seen = HashSet<String>()
        val entries = list.mapNotNull { el ->
            val e = runCatching { entry(el.jsonObject, baseUrl, systems) }.getOrNull()
            if (e == null || !seen.add(e.id)) { skipped++; null } else e
        }
        return ParsedStore(entries, skipped)
    }

    private fun entry(o: JsonObject, baseUrl: String, systems: SystemCatalog): StoreEntry? {
        fun s(key: String) = o[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val title = s("titulo") ?: return null
        val system = s("console")?.let { SystemId(it) }?.takeIf { id -> systems.all.any { it.id == id } } ?: return null // só consoles deste aparelho
        val author = s("autor") ?: return null
        val license = s("licenca") ?: return null
        val source = s("fonte")?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return null
        val url = s("url")?.let { resolve(baseUrl, it) }?.takeIf { it.startsWith("https://") } ?: return null
        val bytes = o["bytes"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0 } ?: return null
        val sha = s("sha256")?.takeIf { SHA.matches(it) }?.lowercase() ?: return null
        val fileName = s("arquivo") ?: URLDecoder.decode(url.substringAfterLast('/').substringBefore('?'), "UTF-8")
        if (fileName.isBlank() || fileName.contains('/') || fileName.startsWith(".")) return null
        return StoreEntry(
            id = s("id") ?: "${system.value}/$fileName",
            title = title,
            system = system,
            year = s("ano"),
            author = author,
            license = license,
            source = source,
            description = s("descricao"),
            coverUrl = s("capa")?.let { resolve(baseUrl, it) }?.takeIf { it.startsWith("https://") },
            fileUrl = url,
            fileName = fileName,
            sizeBytes = bytes,
            sha256 = sha,
        )
    }

    private fun resolve(base: String, ref: String): String? = runCatching { URI(base).resolve(ref.replace(" ", "%20")).toString() }.getOrNull()
}
