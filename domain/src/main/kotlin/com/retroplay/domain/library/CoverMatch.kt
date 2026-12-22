package com.retroplay.domain.library

import java.text.Normalizer

object CoverMatch {
    private val SERIAL = Regex("[A-Z]{4}-[0-9]{5}")
    private val tags = Regex("""(?i)\s*(?:\((?:USA|Europe|Japan|Brazil|World|Brasil|PT[ ._-]?BR|U|E|J|BR|USA, Europe|USA, Japan|En,Fr,De|Rev [\w.]+|(?:Disc|Disk|CD|Disco) ?\d+|En(?:,\w+)+)\)|\[[^]]+]|(?:[-_ ]+)(?:PT[ _-]?BR|DUBLADO|TRADUZIDO|BRASIL|PS1|PSX|PS2|PSP|DUB|LEGENDADO|(?:CD|DISCO|DISC)[ _-]?\d+))\s*$""")
    private val clean = Regex("[^a-z0-9]")
    fun key(name: String): String {
        var value = name.trim()
        while (true) {
            val next = tags.replace(value,"")
            if (next == value) break
            value = next
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD).lowercase().replace(clean,"")
    }

    fun serialUrl(serial:String?):String? = serial?.uppercase()?.takeIf { it.matches(SERIAL) }
        ?.let { "https://raw.githubusercontent.com/xlenore/ps2-covers/main/covers/default/$it.jpg" }

    fun serialUrl(system:String,serial:String?):String? = when(system) {
        "ps2" -> serialUrl(serial)
        "psx" -> serialUrl(serial)?.replace("/ps2-covers/","/psx-covers/")
        else -> null
    }

    fun alternatives(urls:List<String?>):List<String> {
        val out=linkedSetOf<String>()
        for (u in urls.filterNotNull()) {
            if (u.isBlank() || "/consoles/" in u) continue
            out.add(u)
            if (u.startsWith("https://raw.githubusercontent.com/xlenore/") && "/main/covers/" in u)
                out.add(u.replace("raw.githubusercontent.com/","cdn.jsdelivr.net/gh/").replace("/main/covers/","@main/covers/"))
        }
        return out.toList()
    }
}
