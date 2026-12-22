package com.retroplay.data.info

import com.retroplay.domain.library.GameFacts
import com.retroplay.domain.library.TitleMatcher
import com.retroplay.domain.system.SystemId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Ano, desenvolvedora e gênero pelo Wikidata (gratuito, sem chave). Só aceita um item que seja
 * jogo eletrônico com o mesmo nome; com vários, prefere o do mesmo console. Guarda em disco:
 * cada jogo é buscado uma vez (sem resultado, tenta de novo em 7 dias; sem internet, na próxima).
 * Só o título do jogo é enviado.
 */
class WikidataGameFacts(
    private val client: OkHttpClient,
    private val cacheDir: File,
    private val languages: () -> List<String>,
    private val baseUrl: String = "https://www.wikidata.org",
    private val clock: () -> Long = System::currentTimeMillis,
) {

    suspend fun facts(title: String, system: SystemId): GameFacts? = withContext(Dispatchers.IO) {
        val clean = searchTitle(title)
        if (clean.isBlank()) return@withContext null
        val langs = (languages() + "en").distinct()
        val file = File(cacheDir, key(CACHE_VERSION + "|" + langs.joinToString(",") + "|" + system.value + "|" + clean) + ".json")
        readCache(file)?.let { return@withContext it.getOrNull() }
        val found = runCatching { lookup(clean, system, langs) }
        if (found.isFailure) return@withContext null // sem internet: tenta de novo depois
        val facts = found.getOrNull()?.takeIf { !it.isEmpty }
        writeCache(file, facts)
        facts
    }

    private fun lookup(title: String, system: SystemId, langs: List<String>): GameFacts? {
        val search = api().addQueryParameter("action", "wbsearchentities").addQueryParameter("search", title)
            .addQueryParameter("language", "en").addQueryParameter("type", "item").addQueryParameter("limit", "7").build()
        val ids = searchIds(get(search) ?: return null)
        if (ids.isEmpty()) return null
        val entities = api().addQueryParameter("action", "wbgetentities").addQueryParameter("ids", ids.joinToString("|"))
            .addQueryParameter("props", "claims|labels").addQueryParameter("languages", "en").build()
        val platform = PLATFORMS[system.value]
        val pick = pickGame(get(entities) ?: return null, title, platform) ?: return null
        val labelIds = listOfNotNull(pick.developer, pick.genre).distinct()
        val labels = if (labelIds.isEmpty()) emptyMap() else {
            val url = api().addQueryParameter("action", "wbgetentities").addQueryParameter("ids", labelIds.joinToString("|"))
                .addQueryParameter("props", "labels").addQueryParameter("languages", langs.joinToString("|")).build()
            parseLabels(get(url) ?: "{}", langs)
        }
        return GameFacts(
            year = pick.year,
            developer = pick.developer?.let(labels::get),
            genre = pick.genre?.let(labels::get)?.let(::cleanGenre),
            source = "Wikidata",
        )
    }

    private fun api() = "${baseUrl.trimEnd('/')}/w/api.php".toHttpUrl().newBuilder().addQueryParameter("format", "json")

    private fun get(url: HttpUrl): String? {
        val req = Request.Builder().url(url).header("User-Agent", "OnzetecGames/1.0 (Android TV app)").build()
        client.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body.string()
        }
    }

    private fun readCache(file: File): Result<GameFacts?>? {
        if (!file.isFile) return null
        return runCatching {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            fun str(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            if (o["found"]?.jsonPrimitive?.contentOrNull != "1") {
                val at = str("at")?.toLongOrNull() ?: 0L
                if (clock() - at > RETRY_MS) return null
                null
            } else GameFacts(
                str("year"), str("developer"), str("genre"), str("source") ?: "Wikidata",
            )
        }.let { if (it.isFailure) null else it }
    }

    private fun writeCache(file: File, f: GameFacts?) {
        runCatching {
            file.parentFile?.mkdirs()
            val o = buildMap<String, JsonElement> {
                put("at", JsonPrimitive(clock().toString()))
                if (f != null) {
                    put("found", JsonPrimitive("1"))
                    f.year?.let { put("year", JsonPrimitive(it)) }
                    f.developer?.let { put("developer", JsonPrimitive(it)) }
                    f.genre?.let { put("genre", JsonPrimitive(it)) }
                    put("source", JsonPrimitive(f.source))
                }
            }
            file.writeText(JsonObject(o).toString())
        }
    }

    /** Item escolhido: ano e os códigos (Q…) da desenvolvedora e do gênero. */
    data class Pick(val id: String, val year: String?, val developer: String?, val genre: String?)

    companion object {
        private const val RETRY_MS = 7L * 24 * 60 * 60 * 1000
        private const val VIDEO_GAME = "Q7889"
        private const val CACHE_VERSION = "v2"

        /** Console do app → item do Wikidata (propriedade "plataforma", P400). */
        val PLATFORMS = mapOf(
            "nes" to "Q172742", "snes" to "Q183259", "n64" to "Q184839", "gba" to "Q188642",
            "megadrive" to "Q10676", "mastersystem" to "Q209868", "atari2600" to "Q206261",
            "psx" to "Q10677", "ps2" to "Q10680", "psp" to "Q170323",
        )

        /** "The Legend of Zelda - Ocarina of Time (Disco 1)" → "The Legend of Zelda: Ocarina of Time". */
        fun searchTitle(title: String): String =
            WikipediaGameInfo.cleanTitle(title).replace(Regex("\\s*[\\(\\[].*$"), "").replace(" - ", ": ").trim()

        fun searchIds(json: String): List<String> {
            val arr = Json.parseToJsonElement(json).jsonObject["search"] as? JsonArray ?: return emptyList()
            return arr.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
        }

        /**
         * Entre os itens da busca, o jogo eletrônico com o mesmo nome; com vários, o que saiu no
         * console do jogo. Nome diferente nunca é aceito (evita a ficha de outro jogo).
         */
        fun pickGame(json: String, title: String, platform: String?): Pick? {
            val entities = Json.parseToJsonElement(json).jsonObject["entities"]?.jsonObject ?: return null
            val want = TitleMatcher.tokens(title).toSet()
            val wantCompact = TitleMatcher.compact(title)
            val games = entities.values.map { it.jsonObject }.filter { e ->
                VIDEO_GAME in claimIds(e, "P31")
            }.filter { e ->
                val label = e["labels"]?.jsonObject?.get("en")?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull ?: return@filter false
                val have = TitleMatcher.tokens(label).toSet()
                TitleMatcher.compact(label) == wantCompact || (have.isNotEmpty() && have == want)
            }
            if (games.isEmpty()) return null
            val best = games.maxBy { e -> if (platform != null && platform in claimIds(e, "P400")) 1 else 0 }
            val year = claims(best, "P577").mapNotNull { c ->
                c["mainsnak"]?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonObject?.get("time")?.jsonPrimitive?.contentOrNull
                    ?.let { Regex("^\\+?(\\d{4})").find(it)?.groupValues?.get(1) }
            }.minOrNull()
            return Pick(
                id = best["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                year = year,
                developer = claimIds(best, "P178").firstOrNull() ?: claimIds(best, "P123").firstOrNull(),
                genre = claimIds(best, "P136").firstOrNull(),
            )
        }

        /** Rótulos no primeiro idioma disponível da lista. */
        fun parseLabels(json: String, langs: List<String>): Map<String, String> {
            val entities = Json.parseToJsonElement(json).jsonObject["entities"]?.jsonObject ?: return emptyMap()
            return entities.mapNotNull { (id, e) ->
                val labels = e.jsonObject["labels"]?.jsonObject ?: return@mapNotNull null
                langs.firstNotNullOfOrNull { l -> labels[l]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull }?.let { id to it }
            }.toMap()
        }

        /** "jogo eletrônico de plataforma" → "Plataforma"; "platform game" → "Platform game". */
        fun cleanGenre(label: String): String {
            val short = label.replace(Regex("^(jogo eletrônico|jogo de vídeo|videojogo|videojuego|jogo)( de)? ", RegexOption.IGNORE_CASE), "").trim()
            return short.ifEmpty { label }.replaceFirstChar { it.titlecase() }
        }

        private fun claims(e: JsonObject, prop: String): List<JsonObject> =
            (e["claims"]?.jsonObject?.get(prop) as? JsonArray)?.map { it.jsonObject }.orEmpty()

        private fun claimIds(e: JsonObject, prop: String): List<String> = claims(e, prop).mapNotNull { c ->
            c["mainsnak"]?.jsonObject?.get("datavalue")?.jsonObject?.get("value")?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
        }

        private fun key(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
