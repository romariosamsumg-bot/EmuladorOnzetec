package com.retroplay.data.info

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer

/** Artigo da Wikipédia: título, começo do texto, endereço e (se pedido) o título no idioma do app. */
internal data class WikiArticle(val title: String, val text: String, val url: String?, val index: Int, val otherLanguage: String?) {

    companion object {
        /** Artigos da resposta, na ordem da busca; sem desambiguações nem páginas sem texto. */
        fun parse(json: String): List<WikiArticle> {
            val pages = Json.parseToJsonElement(json).jsonObject["query"]?.jsonObject?.get("pages") as? JsonArray ?: return emptyList()
            return pages.map { it.jsonObject }.mapNotNull { p ->
                fun str(k: String) = p[k]?.jsonPrimitive?.contentOrNull
                if ((p["pageprops"] as? JsonObject)?.containsKey("disambiguation") == true) return@mapNotNull null
                val text = intro(str("extract").orEmpty())
                if (text.length < 40) return@mapNotNull null
                val other = (p["langlinks"] as? JsonArray)?.firstOrNull()?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull
                WikiArticle(str("title").orEmpty(), text, str("fullurl"), p["index"]?.jsonPrimitive?.intOrNull ?: 99, other)
            }.sortedBy { it.index }
        }

        /**
         * O artigo deste jogo, ou null. Nunca a série, a franquia, o personagem ou outro número da
         * série: é melhor não mostrar nada do que mostrar o texto de outro jogo.
         */
        fun pick(articles: List<WikiArticle>, title: String, systemName: String): WikiArticle? {
            val console = CONSOLES[systemName].orEmpty() + systemName.lowercase()
            return articles.filter { it.isGame }
                .mapNotNull { a -> closeness(a.title, title)?.let { a to it } }
                .minWithOrNull(compareBy({ it.second }, { (a, _) -> if (console.any { it in a.text.lowercase() }) 0 else 1 }, { it.first.index }))
                ?.first
        }

        /** 0 = mesmo nome; 1 = mesmo nome sem o subtítulo; 2 = artigo de duas versões; null = outro jogo. */
        fun closeness(article: String, title: String): Int? {
            val paren = PAREN.find(article)?.groupValues?.get(1)?.lowercase()
            if (paren != null && GAME.none { it in paren } && !YEAR.containsMatchIn(paren) && "arcade" !in paren) return null
            val name = article.replace(PAREN, "")
            val have = words(name)
            val want = words(title)
            if (want.isEmpty() || have.isEmpty()) return null
            if (have == want || have.joinToString("") == want.joinToString("")) return 0
            // "Donkey Kong Country 3" = "Donkey Kong Country 3: Dixie Kong's…"; só com número, para
            // "Castlevania" nunca virar "Castlevania: Symphony of the Night" (nem o contrário).
            val haveMain = words(main(name))
            val wantMain = words(main(title))
            if (haveMain == wantMain && wantMain.any { w -> w.any(Char::isDigit) } && (haveMain == have || wantMain == want)) return 1
            // "Pokémon FireRed and LeafGreen": um artigo para as duas versões.
            if (want.size >= 2 && PAIR.containsMatchIn(name) && have.containsAll(want)) return 2
            return null
        }

        private fun main(s: String) = s.split(": ", " - ", " – ").first()

        private fun words(s: String): List<String> = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            .replace("&", " and ").replace(APOSTROPHE, "")
            .split(NON_ALNUM).filter { it.isNotEmpty() && it !in SKIP }.map { ROMAN[it] ?: it }

        /** Primeiro parágrafo (com o seguinte, se for curto), sem os nomes em japonês entre parênteses. */
        fun intro(extract: String): String {
            val parts = extract.replace(JAPANESE, "").split('\n').map { it.replace(SPACES, " ").trim() }.filter { it.isNotEmpty() }
            var text = parts.firstOrNull().orEmpty()
            for (next in parts.drop(1)) if (text.length < 200) text += " $next"
            if (text.length <= MAX_TEXT) return text
            val cut = text.take(MAX_TEXT)
            val end = cut.lastIndexOf(". ")
            return if (end > 200) cut.take(end + 1) else cut.substringBeforeLast(' ') + "…"
        }

        private const val MAX_TEXT = 900
        private val GAME = listOf("jogo", "game", "juego")
        private val YEAR = Regex("\\b(19|20)\\d\\d\\b")
        private val PAREN = Regex("\\s*\\(([^)]*)\\)\\s*$")
        private val PAIR = Regex("\\s(and|e|y|&)\\s", RegexOption.IGNORE_CASE)
        private val APOSTROPHE = Regex("['’`]")
        private val MARKS = Regex("\\p{Mn}+")
        private val NON_ALNUM = Regex("[^a-z0-9]+")
        private val SPACES = Regex("[\\s\u00a0]+")
        private val JAPANESE = Regex("\\s*\\([^()]*[\\u3040-\\u30ff\\u4e00-\\u9fff][^()]*\\)")
        private val SKIP = setOf("the", "a", "an", "o", "os", "as", "version", "disneys")
        private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9")

        /** "é uma franquia de jogos", "is a video game series" (mas não "é um jogo da série…"). */
        private val SERIES = Regex(
            "(?:^|\\s)(é|são|foi|is|are|was|es|son|fue) (?:(?!da |do |na |no |in |of |de |from |by )\\S+ ){0,5}?" +
                "(séries?|franquia|saga|series|franchise|serie|franquicia|coletânea|personagem|character|personaje|filme|film|película)\\b",
        )

        /** Nomes do console nos artigos (desempate entre versões diferentes do mesmo jogo). */
        private val CONSOLES = mapOf(
            "Mega Drive" to listOf("genesis"),
            "Super Nintendo" to listOf("super nes", "snes", "super famicom"),
            "Nintendinho" to listOf("nintendo entertainment system", "famicom"),
        )
    }

    /** O texto apresenta um jogo (e não a série, a franquia, o personagem ou o filme). */
    val isGame: Boolean get() {
        val start = text.take(320).lowercase()
        return GAME.any { it in start } && !SERIES.containsMatchIn(start.substringBefore(". "))
    }
}
