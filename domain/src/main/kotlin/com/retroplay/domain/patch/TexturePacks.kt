package com.retroplay.domain.patch

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry

/**
 * Pacotes de texturas HD colocados pelo jogador ao lado do jogo, com o mesmo nome:
 * "Jogo (USA).texturas.zip" (N64 e PSP) ou, no N64, o pacote único do GLideN64
 * "Jogo (USA).hts"/".htc". Só esses dois consoles aceitam texturas trocadas.
 */
object TexturePacks {

    fun supports(system: SystemId) = system == SystemRegistry.Ids.NINTENDO_64 || system == SystemRegistry.Ids.PSP

    /** Nomes procurados ao lado do jogo, na ordem. */
    fun candidates(system: SystemId, fileName: String): List<String> {
        if (!supports(system)) return emptyList()
        val base = fileName.substringBeforeLast('.')
        if (base.isBlank()) return emptyList()
        val zips = listOf("$base.texturas.zip", "$base.textures.zip", "$base.TEXTURAS.zip", "$base.texturas.ZIP")
        return if (system == SystemRegistry.Ids.NINTENDO_64) zips + listOf("$base.hts", "$base.htc", "$base.HTS", "$base.HTC") else zips
    }

    fun isSingleFile(packName: String) = packName.substringAfterLast('.').lowercase() in setOf("hts", "htc")

    /**
     * Nome interno do cartucho de N64 (bytes 0x20–0x33 do cabeçalho, sem os espaços do fim): é o
     * nome da pasta de texturas que o núcleo procura. Aceita .z64, .v64 (bytes trocados) e .n64.
     */
    fun n64RomName(header: ByteArray): String? {
        if (header.size < 0x34) return null
        val b = header.copyOf(0x40.coerceAtMost(header.size))
        val big = when {
            b.u(0) == 0x80 && b.u(1) == 0x37 -> b
            b.u(0) == 0x37 && b.u(1) == 0x80 -> ByteArray(b.size) { i -> b[i xor 1] }
            b.u(0) == 0x40 && b.u(1) == 0x12 -> ByteArray(b.size) { i -> b[(i and 3.inv()) or (3 - (i and 3))] }
            else -> return null
        }
        val name = String(big, 0x20, 20, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
        return name.takeIf { it.isNotBlank() && it.none { c -> c == '/' || c == '\\' || c < ' ' } }
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    /** Pasta das texturas de um jogo de PSP: o código do disco sem o traço ("ULUS-10041" → "ULUS10041"). */
    fun pspFolder(serial: String): String? =
        serial.replace("-", "").uppercase().takeIf { Regex("[A-Z]{4}\\d{5}").matches(it) }

    /** Código de PSP no nome de uma pasta do pacote ("ULUS10041", "ULUS-10041"). */
    fun pspFolderIn(name: String): String? = Regex("[A-Z]{4}-?\\d{5}").find(name.uppercase())?.value?.let(::pspFolder)

    /**
     * A pasta que todas as entradas do .zip têm em comum no topo (ex.: "SUPER MARIO 64/"),
     * que é tirada ao extrair. Null quando os arquivos estão soltos na raiz.
     */
    fun commonRoot(entries: List<String>): String? {
        val files = entries.map { it.replace('\\', '/').trimStart('/') }.filter { it.isNotEmpty() && !it.endsWith("/") }
        if (files.isEmpty()) return null
        val first = files.first().substringBefore('/', "")
        if (first.isEmpty()) return null
        return first.takeIf { root -> files.all { it.startsWith("$root/") } }
    }

    /** Caminho seguro de uma entrada dentro da pasta de destino (sem "..", sem caminho absoluto). Null = ignorar. */
    fun safePath(entry: String, root: String?): String? {
        var p = entry.replace('\\', '/').trimStart('/')
        if (root != null) p = p.removePrefix("$root/")
        if (p.isEmpty() || p.endsWith("/")) return null
        val parts = p.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it.contains(':') }) return null
        return p
    }
}
