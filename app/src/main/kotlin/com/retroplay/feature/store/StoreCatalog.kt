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

data class ZipMember(val url: String, val start: Long, val end: Long, val deflated: Boolean) : java.io.Serializable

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
    val browserLink: Boolean = false,
    val archiveSha1: String? = null,
    val member: ZipMember? = null,
    val developer: String? = null,
    val genre: String? = null,
    val referenceOnly: Boolean = false,
    val coverAliases: List<String> = emptyList(),
    val curiosity: String? = null,
    val curiositySource: String? = null,
    val ps2Profile: com.retroplay.domain.settings.Ps2Profile? = null,
) : java.io.Serializable

data class ParsedStore(val entries: List<StoreEntry>, val skipped: Int, val revision: Long = 0)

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
        val facts = (root["curiosidades"] as? kotlinx.serialization.json.JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .associateBy { it["console"]?.jsonPrimitive?.contentOrNull to it["titulo"]?.jsonPrimitive?.contentOrNull }
        val entries = list.mapNotNull { el ->
            val e = runCatching { entry(el.jsonObject, baseUrl, systems) }.getOrNull()
            if (e == null || !seen.add(e.id)) { skipped++; null } else {
                val fact = facts[e.system.value to e.title]
                e.copy(curiosity = fact?.get("texto")?.jsonPrimitive?.contentOrNull,
                    curiositySource = fact?.get("fonte")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") })
            }
        }
        val titles = entries.filter { it.system.value == "psx" }.map { it.title.lowercase() }.toSet()
        val refs = (root["fichas"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun field(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            val title = field("titulo") ?: return@mapNotNull null
            if (field("console") != "psx" || title.lowercase() in titles || systems.byId(SystemId("psx")) == null) return@mapNotNull null
            val dev = field("desenvolvedora") ?: return@mapNotNull null
            StoreEntry(id = "ficha/psx/$title", title = title, system = SystemId("psx"), year = field("ano"),
                author = dev, license = "", source = "", description = field("descricao"),
                coverUrl = field("capa")?.let { resolve(baseUrl,it) }?.takeIf { it.startsWith("https://") },
                fileUrl = "", fileName = "", sizeBytes = 0, sha256 = "", developer = dev, genre = field("estilo"), referenceOnly = true)
        }.distinctBy { it.id }
        return ParsedStore(entries + refs, skipped, root["versaoCatalogo"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    private fun entry(o: JsonObject, baseUrl: String, systems: SystemCatalog): StoreEntry? {
        fun s(key: String) = o[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val title = s("titulo") ?: return null
        val system = s("console")?.let { SystemId(it) }?.takeIf { id -> systems.all.any { it.id == id } } ?: return null // só consoles deste aparelho
        val author = s("autor") ?: return null
        val license = s("licenca") ?: return null
        val source = s("fonte")?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return null
        val url = s("url")?.let { resolve(baseUrl, it) }?.takeIf { it.startsWith("https://") } ?: return null
        val browser = system.value == "ps2" && s("modo") == "externo" &&
            URI(url).host in setOf("www.mediafire.com", "mediafire.com") && URI(url).path.startsWith("/file/")
        val archive = s("sha1Zip")?.lowercase()?.takeIf {
            (system.value in setOf("psx","psp") || (system.value == "ps2" && URI(url).path.endsWith(".zip", true))) && URI(url).host == "archive.org" && it.matches(Regex("[a-f0-9]{40}"))
        }
        val bytes = if (browser) 0L else o["bytes"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0 } ?: return null
        val sha = if (browser || archive != null) "" else s("sha256")?.takeIf { SHA.matches(it) }?.lowercase() ?: return null
        val fileName = s("arquivo") ?: URLDecoder.decode(url.substringAfterLast('/').substringBefore('?'), "UTF-8")
        if (fileName.isBlank() || fileName.contains('/') || fileName.startsWith(".")) return null
        val member = s("pacote")?.let { pack ->
            val uri = URI(pack)
            if (uri.scheme != "https" || uri.host != "archive.org" || !url.startsWith("$pack/")) return null
            val start = o["inicio"]?.jsonPrimitive?.longOrNull ?: return null
            val length = o["compactado"]?.jsonPrimitive?.longOrNull ?: return null
            val method = o["metodo"]?.jsonPrimitive?.longOrNull ?: return null
            if (start < 0 || length <= 0 || start > Long.MAX_VALUE - length || method !in listOf(0L, 8L)) return null
            ZipMember(pack, start, start + length - 1, method == 8L)
        }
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
            coverAliases = s("nomesCapa")?.split(";")?.take(20).orEmpty(),
            fileUrl = url,
            developer = s("desenvolvedora"), genre = s("estilo"),
            ps2Profile = if (system.value == "ps2") Ps2Profiles.parse(o["perfilPs2"]) else null,
            fileName = fileName,
            sizeBytes = bytes,
            sha256 = sha, browserLink = browser, archiveSha1 = archive, member = member,
        )
    }

    private fun resolve(base: String, ref: String): String? = runCatching { URI(base).resolve(ref.replace(" ", "%20")).toString() }.getOrNull()
}

/** As miniaturas desta edição acompanham o aplicativo, inclusive na primeira abertura offline. */
internal fun StoreEntry.storeCoverModel(): String? {
    val cover = coverUrl ?: return null
    val canonical = "https://onzetecgames.pages.dev/assets/img/capas318/"
    return if (cover.startsWith(canonical)) "file:///android_asset/capas318/" + cover.removePrefix(canonical) else cover
}
