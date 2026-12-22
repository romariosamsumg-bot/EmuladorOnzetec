package com.retroplay.domain.magazine

import com.retroplay.domain.library.Game
import com.retroplay.domain.library.SearchMatcher
import com.retroplay.domain.system.SystemId

/** Seções da Revista Onzetec, na ordem em que aparecem. */
enum class MagazineSection(val key: String) {
    REPORTAGEM("reportagem"),
    CURIOSIDADE("curiosidade"),
    NUMEROS("numeros"),
    NOTICIA("noticia");

    companion object {
        fun of(key: String): MagazineSection? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/** Um jogo citado na matéria (para o "Jogar agora" quando o jogador tem o jogo). */
data class GameRef(val system: SystemId, val title: String)

/** Trecho do texto: parágrafo, subtítulo ou destaque (frase em letra grande). */
sealed interface ArticleBlock {
    val text: String
    data class Paragraph(override val text: String) : ArticleBlock
    data class Heading(override val text: String) : ArticleBlock
    data class Quote(override val text: String) : ArticleBlock
    /** Lista com marcadores (linhas começando com "- "). */
    data class Bullets(val items: List<String>) : ArticleBlock {
        override val text: String get() = items.joinToString(" ")
    }
}

data class Article(
    val id: String,
    val section: MagazineSection,
    val title: String,
    /** Linha fina: a frase curta abaixo do título. */
    val dek: String,
    val year: Int?,
    val systems: List<SystemId>,
    val games: List<GameRef>,
    val body: List<ArticleBlock>,
    val sources: List<String>,
    /** Minutos de leitura (do arquivo, ou contados pelas palavras). */
    val minutes: Int,
)

data class Edition(
    val number: Int,
    /** Ex.: "Dezembro de 2026". */
    val month: String,
    /** Matéria de capa (a primeira, se não indicada). */
    val headline: String?,
    val articles: List<Article>,
) {
    fun article(id: String): Article? = articles.firstOrNull { it.id == id }
    val cover: Article? get() = headline?.let { article(it) } ?: articles.firstOrNull()
    val sections: List<MagazineSection> get() = MagazineSection.entries.filter { s -> articles.any { it.section == s } }

    companion object {
        val EMPTY = Edition(0, "", null, emptyList())
    }
}

/**
 * Lê a edição no formato de texto da Revista (fácil de escrever e revisar):
 *
 * ```
 * edicao: 1
 * mes: Dezembro de 2026
 * manchete: guerra-16-bits
 *
 * === guerra-16-bits
 * secao: reportagem
 * titulo: A guerra dos 16 bits
 * linha: Mega Drive contra Super Nintendo
 * ano: 1991
 * consoles: megadrive, snes
 * jogos: snes|Super Mario World; megadrive|Sonic the Hedgehog
 * fontes: Nintendo; Wikipédia
 *
 * Parágrafo (linhas seguidas viram um só; linha em branco separa).
 *
 * ## Subtítulo
 *
 * > Destaque
 *
 * - item de lista
 * - outro item
 * ```
 *
 * Linhas com `#` sozinho no começo (sem `##`) são comentários. Matéria sem seção, título
 * ou texto é ignorada.
 */
object MagazineParser {
    private const val WORDS_PER_MINUTE = 200

    fun parse(text: String): Edition {
        val lines = text.replace("\r", "").lines()
        val header = mutableMapOf<String, String>()
        val chunks = mutableListOf<Pair<String, MutableList<String>>>()
        for (line in lines) {
            if (line.startsWith("#") && !line.startsWith("##")) continue
            if (line.startsWith("===")) {
                chunks += line.removePrefix("===").trim() to mutableListOf()
                continue
            }
            val current = chunks.lastOrNull()
            if (current == null) {
                keyValue(line)?.let { (k, v) -> header[k] = v }
            } else {
                current.second += line
            }
        }
        val articles = chunks.mapNotNull { (id, body) -> article(id, body) }
        return Edition(
            number = header["edicao"]?.toIntOrNull() ?: 0,
            month = header["mes"].orEmpty(),
            headline = header["manchete"]?.takeIf { h -> articles.any { it.id == h } },
            articles = articles,
        )
    }

    private fun keyValue(line: String): Pair<String, String>? {
        val i = line.indexOf(':')
        if (i <= 0) return null
        val key = line.substring(0, i).trim().lowercase()
        if (key.isEmpty() || key.contains(' ')) return null
        return key to line.substring(i + 1).trim()
    }

    private fun article(id: String, lines: List<String>): Article? {
        if (id.isEmpty()) return null
        val meta = mutableMapOf<String, String>()
        var i = 0
        while (i < lines.size && lines[i].isNotBlank()) {
            keyValue(lines[i])?.let { (k, v) -> meta[k] = v }
            i++
        }
        val blocks = mutableListOf<ArticleBlock>()
        val buffer = mutableListOf<String>()
        fun flush() {
            if (buffer.isEmpty()) return
            if (buffer.all { it.trim().startsWith("- ") }) {
                blocks += ArticleBlock.Bullets(buffer.map { it.trim().removePrefix("- ").trim() })
                buffer.clear()
                return
            }
            val joined = buffer.joinToString(" ") { it.trim() }.trim()
            buffer.clear()
            if (joined.isEmpty()) return
            blocks += when {
                joined.startsWith("## ") -> ArticleBlock.Heading(joined.removePrefix("## ").trim())
                joined.startsWith("> ") -> ArticleBlock.Quote(joined.removePrefix("> ").trim())
                else -> ArticleBlock.Paragraph(joined)
            }
        }
        for (line in lines.drop(i)) {
            if (line.isBlank()) flush() else buffer += line
        }
        flush()
        val section = meta["secao"]?.let { MagazineSection.of(it) } ?: return null
        val title = meta["titulo"]?.takeIf { it.isNotBlank() } ?: return null
        if (blocks.isEmpty()) return null
        val words = blocks.sumOf { b -> b.text.split(Regex("\\s+")).count { it.isNotEmpty() } }
        return Article(
            id = id,
            section = section,
            title = title,
            dek = meta["linha"].orEmpty(),
            year = meta["ano"]?.toIntOrNull(),
            systems = list(meta["consoles"], ',').map { SystemId(it) },
            games = list(meta["jogos"], ';').mapNotNull { ref ->
                val p = ref.split('|', limit = 2)
                if (p.size == 2 && p[0].isNotBlank() && p[1].isNotBlank()) GameRef(SystemId(p[0].trim()), p[1].trim()) else null
            },
            body = blocks,
            sources = list(meta["fontes"], ';'),
            minutes = meta["minutos"]?.toIntOrNull() ?: maxOf(1, (words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE),
        )
    }

    private fun list(value: String?, sep: Char): List<String> =
        value.orEmpty().split(sep).map { it.trim() }.filter { it.isNotEmpty() }
}

/** Liga as matérias à biblioteca do jogador. */
object MagazineLibrary {
    private val TAGS = Regex("[(\\[][^)\\]]*[)\\]]")

    /**
     * Nome comparável: sem região/versão entre parênteses ou colchetes, sem acentos e maiúsculas,
     * e sem o artigo "the" (o banco escreve "Legend of Zelda, The").
     */
    fun key(name: String): String =
        SearchMatcher.normalize(name.replace(TAGS, " "))
            .split(' ').filter { it.isNotEmpty() && it != "the" }.joinToString(" ")

    /** Os jogos da matéria que o jogador tem (um por jogo citado, na ordem da matéria). */
    fun owned(article: Article, games: List<Game>): List<Game> {
        if (article.games.isEmpty() || games.isEmpty()) return emptyList()
        return article.games.mapNotNull { ref ->
            val want = key(ref.title)
            games.filter { it.systemId == ref.system }
                .firstOrNull { g -> key(g.datName ?: g.title) == want || key(g.title) == want }
        }.distinctBy { it.id }
    }

    /** Matérias com jogos que o jogador tem primeiro; dentro de cada grupo, a ordem da edição. */
    fun ownedFirst(articles: List<Article>, owned: Map<String, List<Game>>): List<Article> =
        articles.sortedBy { if (owned[it.id].isNullOrEmpty()) 1 else 0 }
}

/** Um fato da linha do tempo "Por ano". */
data class TimelineEvent(val year: Int, val text: String)

/** Um ano da linha do tempo: os fatos e as matérias daquele ano. */
data class TimelineYear(val year: Int, val events: List<String>, val articles: List<Article>)

object MagazineTimeline {
    /** Linhas "ano|texto" (# = comentário). */
    fun parse(text: String): List<TimelineEvent> = text.lines().mapNotNull { line ->
        if (line.isBlank() || line.trimStart().startsWith("#")) return@mapNotNull null
        val p = line.split('|', limit = 2)
        val year = p.getOrNull(0)?.trim()?.toIntOrNull() ?: return@mapNotNull null
        val body = p.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        TimelineEvent(year, body)
    }

    /** Anos em ordem, juntando os fatos e as matérias de cada um. */
    fun years(events: List<TimelineEvent>, articles: List<Article>): List<TimelineYear> {
        val years = (events.map { it.year } + articles.mapNotNull { it.year }).distinct().sorted()
        return years.map { y -> TimelineYear(y, events.filter { it.year == y }.map { it.text }, articles.filter { it.year == y }) }
    }
}

/** "Você sabia?": curiosidade curta presa a um jogo, com a matéria que conta mais (opcional). */
data class Trivia(val game: GameRef, val text: String, val articleId: String?)

object MagazineTrivia {
    /** Linhas "console|jogo|texto|id-da-matéria?" (# = comentário). */
    fun parse(text: String): List<Trivia> = text.lines().mapNotNull { line ->
        if (line.isBlank() || line.trimStart().startsWith("#")) return@mapNotNull null
        val p = line.split('|').map { it.trim() }
        if (p.size < 3 || p[0].isEmpty() || p[1].isEmpty() || p[2].isEmpty()) return@mapNotNull null
        Trivia(GameRef(SystemId(p[0]), p[1]), p[2], p.getOrNull(3)?.takeIf { it.isNotEmpty() })
    }

    /** Curiosidades do jogo; com mais de uma, troca a cada dia ([day] = dia desde 1970). */
    fun forGame(all: List<Trivia>, game: Game, day: Long): Trivia? {
        val names = listOfNotNull(game.datName, game.title).map { MagazineLibrary.key(it) }
        val mine = all.filter { it.game.system == game.systemId && MagazineLibrary.key(it.game.title) in names }
        if (mine.isEmpty()) return null
        return mine[(day % mine.size).toInt().let { if (it < 0) it + mine.size else it }]
    }
}
