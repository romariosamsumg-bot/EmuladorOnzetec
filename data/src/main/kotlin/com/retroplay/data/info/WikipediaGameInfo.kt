package com.retroplay.data.info

import com.retroplay.domain.library.GameInfoSource
import com.retroplay.domain.library.GameSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.security.MessageDigest

/**
 * Resumo do jogo pela Wikipédia (gratuita, sem chave), no idioma do app. Se a busca nesse idioma
 * não acha o artigo do jogo, procura na Wikipédia em inglês e, por ela, a versão traduzida; só sem
 * tradução o texto fica em inglês. Quem decide se o artigo é mesmo deste jogo é [WikiArticle.pick].
 *
 * Guarda o resultado em disco: cada jogo é buscado uma vez (sem resultado, tenta de novo em 7 dias).
 * Só o título do jogo e o nome do console são enviados.
 */
class WikipediaGameInfo(
    private val gate: WikiGate,
    private val cacheDir: File,
    private val languages: () -> List<String>,
    private val baseUrl: (lang: String) -> String = { "https://$it.wikipedia.org" },
    private val clock: () -> Long = System::currentTimeMillis,
) : GameInfoSource {

    override suspend fun summary(title: String, systemName: String): GameSummary? = withContext(Dispatchers.IO) {
        val clean = cleanTitle(title)
        if (clean.isBlank()) return@withContext null
        val langs = languages().distinct()
        val file = File(cacheDir, key(CACHE_VERSION + "|" + langs.joinToString(",") + "|" + systemName + "|" + clean) + ".json")
        readCache(file)?.let { return@withContext it.getOrNull() }
        val found = try {
            lookup(langs, clean, systemName)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext null // sem internet: não grava (tenta de novo depois)
        }
        writeCache(file, found) // sem artigo: grava "nada" por 7 dias
        found
    }

    private suspend fun lookup(langs: List<String>, title: String, systemName: String): GameSummary? {
        val first = langs.first()
        for (lang in langs) {
            val url = api(lang).addQueryParameter("generator", "search")
                .addQueryParameter("gsrsearch", "$title $systemName").addQueryParameter("gsrlimit", "8")
                .addQueryParameter("exlimit", "8")
            // Pelo artigo em inglês chega-se ao mesmo jogo no idioma do app.
            if (lang != first) url.addQueryParameter("lllang", first).addQueryParameter("lllimit", "8")
            val article = WikiArticle.pick(WikiArticle.parse(gate.get(url.build()) ?: continue), title, systemName) ?: continue
            val translated = article.otherLanguage?.takeIf { lang != first }?.let { name ->
                gate.get(api(first).addQueryParameter("titles", name).addQueryParameter("redirects", "1").build())
                    ?.let(WikiArticle::parse)?.firstOrNull { it.isGame }
            }
            return if (translated != null) translated.toSummary(first) else article.toSummary(lang)
        }
        return null
    }

    private fun WikiArticle.toSummary(lang: String) = GameSummary(text, if (lang == "pt") "Wikipédia" else "Wikipedia ($lang)", url)

    /** Começo do artigo, endereço e tradução numa consulta só (o limite é por consulta). */
    private fun api(lang: String) = "${baseUrl(lang).trimEnd('/')}/w/api.php".toHttpUrl().newBuilder()
        .addQueryParameter("action", "query").addQueryParameter("format", "json").addQueryParameter("formatversion", "2")
        .addQueryParameter("prop", "extracts|info|pageprops|langlinks").addQueryParameter("exintro", "1")
        .addQueryParameter("explaintext", "1").addQueryParameter("inprop", "url").addQueryParameter("ppprop", "disambiguation")

    private fun readCache(file: File): Result<GameSummary?>? {
        if (!file.isFile) return null
        return runCatching {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            val text = o["text"]?.jsonPrimitive?.contentOrNull
            if (text == null) {
                val at = o["at"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                if (clock() - at > RETRY_MS) return null
                null
            } else GameSummary(text, o["source"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["url"]?.jsonPrimitive?.contentOrNull)
        }.let { if (it.isFailure) null else it }
    }

    private fun writeCache(file: File, s: GameSummary?) {
        runCatching {
            file.parentFile?.mkdirs()
            val o = buildMap {
                put("at", kotlinx.serialization.json.JsonPrimitive(clock().toString()))
                if (s != null) {
                    put("text", kotlinx.serialization.json.JsonPrimitive(s.text))
                    put("source", kotlinx.serialization.json.JsonPrimitive(s.source))
                    s.url?.let { put("url", kotlinx.serialization.json.JsonPrimitive(it)) }
                }
            }
            file.writeText(JsonObject(o).toString())
        }
    }

    companion object {
        private const val RETRY_MS = 7L * 24 * 60 * 60 * 1000
        /** Muda quando muda a escolha do artigo: textos trocados de versões antigas não voltam. */
        private const val CACHE_VERSION = "v2"

        /** "Final Fantasy VII (Disco 2)" → "Final Fantasy VII"; "Jogo (USA) [!]" → "Jogo". */
        fun cleanTitle(title: String) = title.replace(TAGS, "").replace(SPACES, " ").trim().ifEmpty { title.trim() }
        private val TAGS = Regex("\\([^)]*\\)|\\[[^\\]]*]")
        private val SPACES = Regex("\\s+")

        private fun key(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
