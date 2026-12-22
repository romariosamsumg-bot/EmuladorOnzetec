package com.retroplay.domain.library

/**
 * Casa um arquivo fora do banco (hack, tradução, nome diferente) com um jogo do banco, sem
 * internet: pelo nome gravado no cartucho e pelas palavras do nome do arquivo. Prefere não
 * achar nada a achar o jogo errado: na dúvida, a ficha fica com o nome do arquivo e a pessoa
 * escolhe em "Não é esse jogo?".
 */
object TitleMatcher {
    // Padrões compilados uma vez só (esta busca roda para cada jogo da lista).
    private val BRACKETS = Regex("\\[[^\\]]*]")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val VERSION = Regex("v?\\d+(\\.\\d+)+")
    private val SPACES = Regex("\\s+")
    private val SEPARATORS = Regex("[-_.]+")
    private val SEARCH_STOP = setOf("the", "a", "an", "of", "de", "do", "da", "e")


    /** Palavras que não dizem qual é o jogo (tags de hack, tradução, versão, região). */
    private val NOISE = setOf(
        "the", "a", "an", "of", "and", "de", "do", "da", "dos", "das", "e", "o", "os", "el", "la", "le",
        "redux", "hack", "hacked", "romhack", "mod", "modded", "remix", "fix", "fixed", "patch", "patched", "patcher",
        "traducao", "traduzido", "traduzida", "translation", "translated", "tradu", "portugues", "ptbr", "pt", "br", "brasil", "brazil",
        "por", "eng", "en", "english", "usa", "us", "eur", "europe", "jap", "japan", "jp", "world", "rev", "beta", "proto", "demo",
        "final", "version", "ver", "edition", "v", "t", "b", "h", "f", "u", "j", "e", "rom", "full", "unl", "decrypted", "z64", "n64", "v64",
    )

    /** "Ocarina_of-time (PT-BR) [T-Por]" → ["ocarina", "time"]. */
    fun tokens(s: String): List<String> =
        Accents.strip(s).lowercase()
            .replace(BRACKETS, " ")
            .replace("'", "")
            .split(NON_ALNUM)
            .filter { it.isNotEmpty() && it !in NOISE && !VERSION.matches(it) }

    /** Tudo junto, só letras e números (para comparar com o nome do cartucho). */
    fun compact(s: String): String =
        Accents.strip(s).lowercase().filter { it.isLetterOrDigit() }

    /** Título legível a partir do nome do arquivo: "ocarina-redux.7z" → "Ocarina Redux". */
    fun prettyFileTitle(fileName: String): String {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.')
        // Só mexe em nomes todo em minúsculas ("ocarina-redux"); respeita "Zelda (PT-BR)".
        if (base != base.lowercase()) return base.replace('_', ' ').replace(SPACES, " ").trim().ifEmpty { base }
        return base.replace(SEPARATORS, " ").replace(SPACES, " ").trim()
            .split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }.ifEmpty { base }
    }

    /**
     * Pelo nome do cartucho: jogos do banco cujo título começa com ele. Com mais de um, desempata
     * pelas palavras do nome do arquivo e, depois, pelo mais conhecido e pelo título mais curto.
     * [popularRank] devolve a posição do título no ranking de populares (null = fora da lista).
     */
    fun byHeader(
        header: RomHeaders.Header,
        fileName: String,
        titles: List<DatGame>,
        popularRank: (DatGame) -> Int? = { null },
    ): DatGame? {
        val key = compact(header.title)
        if (key.length < 4) return null
        val candidates = titles.filter { compact(it.title).let { t -> t.startsWith(key) || (key.length >= 8 && key.startsWith(t) && t.length >= 6) } }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.single()
        val words = tokens(fileName).filter { it.length >= 3 }.toSet()
        val scored = candidates.map { g -> g to tokens(g.title).count { it in words } }
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }.map { it.first }
        // Sem nenhuma pista no nome do arquivo e muitos jogos com o mesmo começo: não arrisca.
        if (best == 0 && candidates.size > 3) return null
        return top.minWith(compareBy<DatGame>({ popularRank(it) ?: Int.MAX_VALUE }, { compact(it.title).length }, { it.name }))
    }

    /**
     * Pelas palavras do nome do arquivo (quando não há nome no cartucho): precisa cobrir quase
     * todas as palavras do arquivo e pelo menos metade das do título, sem empate.
     */
    fun byFileName(fileName: String, titles: List<DatGame>): DatGame? {
        val query = tokens(fileName.substringAfterLast('/').substringBeforeLast('.'))
        if (query.isEmpty() || query.none { it.length >= 4 }) return null
        val q = query.toSet()
        val scored = titles.mapNotNull { g ->
            val t = tokens(g.title).toSet()
            if (t.isEmpty()) return@mapNotNull null
            val common = q.count { it in t }
            val ofQuery = common.toDouble() / q.size
            val ofTitle = common.toDouble() / t.size
            if (ofQuery >= 0.8 && ofTitle >= 0.5) Triple(g, ofQuery + ofTitle, t.size) else null
        }
        if (scored.isEmpty()) return null
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }
        // Títulos diferentes empatados (ex.: "Mario" → vários jogos): não escolhe.
        if (top.map { compact(it.first.title) }.distinct().size > 1) return null
        return top.minBy { it.first.name.length }.first
    }

    /**
     * Busca para "Não é esse jogo?": os títulos que mais se parecem com [query], do melhor para
     * o pior (palavras em comum, começo igual, palavras que começam igual).
     */
    fun search(query: String, titles: List<DatGame>, limit: Int = 30): List<DatGame> {
        val q = Accents.strip(query).lowercase()
            .split(NON_ALNUM).filter { it.isNotEmpty() && it !in SEARCH_STOP }
        if (q.isEmpty()) return emptyList()
        val qc = compact(query)
        return titles.asSequence().mapNotNull { g ->
            val words = Accents.strip(g.title).lowercase().split(NON_ALNUM).filter { it.isNotEmpty() }
            var score = 0.0
            for (w in q) {
                score += when {
                    w in words -> 3.0
                    words.any { it.startsWith(w) } -> 2.0
                    w.length >= 4 && words.any { w in it } -> 1.0
                    else -> 0.0
                }
            }
            if (qc.length >= 3 && compact(g.title).let { it.startsWith(qc) || it.contains(qc) }) score += 2.0
            if (score <= 0) null else g to score
        }.sortedWith(compareByDescending<Pair<DatGame, Double>> { it.second }.thenBy { it.first.title.length }.thenBy { it.first.title })
            .map { it.first }.distinctBy { it.title.lowercase() }.take(limit).toList()
    }

    /** Usado pelos testes e pelo banco: o melhor jogo por título normalizado. */
    fun distinctTitles(games: List<DatGame>, regionRank: (String?) -> Int): List<DatGame> =
        games.sortedWith(compareBy({ regionRank(it.region) }, { it.name.length }, { it.name }))
            .distinctBy { it.system to compact(it.title) }
}
