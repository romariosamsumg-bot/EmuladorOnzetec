package com.retroplay.domain.whatsnew

/** Uma versão do "O que mudou": código (versionCode), nome ("Beta 1.2.47") e os itens. */
data class Release(val code: Int, val name: String, val items: List<String>, val summary: Boolean = false)

/**
 * "O que mudou" no primeiro acesso depois de atualizar.
 *
 * Arquivo (assets/novidades.txt):
 * - `## 360 | Beta 1.2.47` abre uma versão;
 * - `- texto` é um item; `- [celular] texto` ou `- [tv] texto` vale só para aquele app;
 * - linhas com um só `#` são comentários.
 */
object WhatsNew {
    const val MAX_RELEASES = 3
    const val MAX_ITEMS = 8

    fun parse(text: String, tv: Boolean, arm64: Boolean = false): List<Release> {
        val out = ArrayList<Release>()
        var code = -1
        var summary = false
        var name = ""
        var items = ArrayList<String>()
        fun flush() { if (code >= 0 && items.isNotEmpty()) out += Release(code, name, items, summary) }
        text.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("##") -> {
                    flush()
                    val parts = line.removePrefix("##").split('|', limit = 3).map { it.trim() }
                    summary = parts.getOrNull(2) == "resumo"
                    code = parts[0].toIntOrNull() ?: -1
                    name = parts.getOrElse(1) { "" }
                    items = ArrayList()
                }
                line.startsWith("#") -> Unit
                line.startsWith("- ") && code >= 0 -> {
                    var item = line.removePrefix("- ").trim()
                    if (item.startsWith("[arm64]")) {
                        if (tv || !arm64) return@forEach
                        item = item.removePrefix("[arm64]").trim()
                    }
                    val only = when {
                        item.startsWith("[celular]") -> false.also { item = item.removePrefix("[celular]").trim() }
                        item.startsWith("[tv]") -> true.also { item = item.removePrefix("[tv]").trim() }
                        else -> null
                    }
                    if (item.isNotEmpty() && (only == null || only == tv)) items += item
                }
            }
        }
        flush()
        return out.sortedByDescending { it.code }
    }

    /**
     * Desde qual versão mostrar (exclusive), ou null para não mostrar nada.
     * - Instalação nova: nada (não "mudou" nada para quem acabou de chegar).
     * - Atualização vinda de antes do "O que mudou" (sem registro): só a versão atual.
     */
    fun since(lastSeen: Int?, freshInstall: Boolean, current: Int): Int? = when {
        lastSeen == null -> if (freshInstall) null else current - 1
        lastSeen < current -> lastSeen
        else -> null
    }

    /** As versões novas para quem estava em [since], da mais nova; no máximo 3 versões e 8 itens. */
    fun pending(all: List<Release>, since: Int, current: Int): List<Release> {
        // Uma edição cumulativa substitui as notas anteriores no mesmo aviso.
        val summaryCode = all.filter { it.summary && it.code <= current }.maxOfOrNull { it.code }
        val start = maxOf(since, summaryCode?.minus(1) ?: since)
        var left = MAX_ITEMS
        return all.filter { it.code in (start + 1)..current }.sortedByDescending { it.code }.take(MAX_RELEASES).mapNotNull { r ->
            if (left <= 0) return@mapNotNull null
            r.copy(items = r.items.take(left)).also { left -= it.items.size }
        }
    }
}
