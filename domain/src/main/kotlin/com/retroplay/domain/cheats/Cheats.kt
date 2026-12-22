package com.retroplay.domain.cheats

import com.retroplay.domain.magazine.MagazineLibrary
import java.net.URLEncoder

/** Um código de trapaça (ex.: "Vidas infinitas" → "7E0DBE:05"). */
data class Cheat(val description: String, val code: String, val enabled: Boolean = false)

/**
 * Arquivo de trapaças no formato do RetroArch (.cht), o mesmo do banco aberto do libretro:
 *
 * ```
 * cheats = 2
 * cheat0_desc = "Vidas infinitas"
 * cheat0_code = "7E0DBE05"
 * cheat0_enable = false
 * ```
 *
 * Também é o formato em que o app guarda a lista de cada jogo (com o que está ligado).
 */
object ChtFormat {
    private val line = Regex("""^\s*cheat(\d+)_(desc|code|enable)\s*=\s*(.*)$""")

    fun parse(text: String): List<Cheat> {
        val byIndex = sortedMapOf<Int, MutableMap<String, String>>()
        text.lineSequence().forEach { raw ->
            val m = line.find(raw) ?: return@forEach
            val (index, field, value) = m.destructured
            val i = index.toIntOrNull() ?: return@forEach
            byIndex.getOrPut(i) { mutableMapOf() }[field] = unquote(value)
        }
        return byIndex.values.mapNotNull { f ->
            // Trapaças "de memória" do RetroArch não têm código: o app não sabe aplicar.
            val code = f["code"]?.trim().orEmpty()
            if (code.isEmpty()) return@mapNotNull null
            val desc = f["desc"]?.trim().orEmpty().ifEmpty { code }
            Cheat(desc, code, f["enable"]?.trim()?.lowercase() == "true")
        }
    }

    fun write(cheats: List<Cheat>): String = buildString {
        append("cheats = ").append(cheats.size).append('\n')
        cheats.forEachIndexed { i, c ->
            append('\n')
            append("cheat").append(i).append("_desc = \"").append(escape(c.description)).append("\"\n")
            append("cheat").append(i).append("_code = \"").append(escape(c.code)).append("\"\n")
            append("cheat").append(i).append("_enable = ").append(c.enabled).append('\n')
        }
    }

    private fun unquote(v: String): String {
        val t = v.trim()
        if (t.length >= 2 && t.startsWith('"') && t.endsWith('"')) {
            return t.substring(1, t.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        }
        return t
    }

    private fun escape(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"").replace('\n', ' ')
}

/**
 * Onde ficam os códigos: o banco aberto do libretro (pasta `cht/<console>/<jogo>.cht`),
 * baixado só quando o jogador pede, um jogo por vez. O nome do arquivo é o nome oficial do
 * jogo (No-Intro), o mesmo que o app já conhece quando identifica a ROM.
 */
object CheatSource {
    const val RAW = "https://raw.githubusercontent.com/libretro/libretro-database/master/cht/"
    /** Lista da pasta do console (reserva quando o nome exato não existe). */
    const val LIST = "https://api.github.com/repos/libretro/libretro-database/contents/cht/"

    fun fileUrl(folder: String, name: String) = RAW + encode(folder) + "/" + encode("$name.cht")
    fun listUrl(folder: String) = LIST + encode(folder)

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Nomes a tentar direto, na ordem: nome oficial do jogo, depois o nome do arquivo. */
    fun candidates(datName: String?, fileName: String): List<String> =
        listOfNotNull(datName?.trim()?.takeIf { it.isNotEmpty() }, fileName.substringBeforeLast('.').trim().takeIf { it.isNotEmpty() })
            .distinct()

    /** Nomes dos arquivos .cht na resposta da lista de uma pasta (sem a extensão). */
    fun namesFromListing(json: String): List<String> =
        Regex(""""name"\s*:\s*"((?:[^"\\]|\\.)+)\.cht"""").findAll(json)
            .map { it.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\") }
            .toList()

    /**
     * O melhor arquivo da pasta para o jogo: o nome igual; senão o mesmo título (sem região e
     * versão) com a mesma região; senão o mesmo título. Null quando nenhum serve.
     */
    fun bestMatch(names: List<String>, datName: String?, title: String, fileName: String): String? {
        val wanted = candidates(datName, fileName)
        names.firstOrNull { n -> wanted.any { it.equals(n, ignoreCase = true) } }?.let { return it }
        val keys = (wanted + title).map(MagazineLibrary::key).filter { it.isNotEmpty() }.toSet()
        val same = names.filter { MagazineLibrary.key(it) in keys }
        if (same.isEmpty()) return null
        val regions = wanted.flatMap(::tags).toSet()
        return same.maxByOrNull { n -> tags(n).count { it in regions } * 10 - n.length / 100 }
    }

    /** Partes da região e versão: "(USA, Europe) (Rev 1)" → usa, europe, rev 1. */
    private fun tags(name: String): List<String> =
        Regex("""\(([^)]*)\)""").findAll(name).flatMap { it.groupValues[1].split(',') }
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toList()
}
