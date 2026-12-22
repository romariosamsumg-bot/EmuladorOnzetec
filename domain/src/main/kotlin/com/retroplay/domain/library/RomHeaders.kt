package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry

/**
 * Nome gravado dentro do cartucho. Hacks e traduções quase sempre mantêm o cabeçalho do jogo
 * original: quando o arquivo não está no banco (o CRC mudou), o nome interno ainda diz de qual
 * jogo ele veio. Só lê bytes já carregados; nunca altera o arquivo.
 */
object RomHeaders {
    private val SPACES = Regex("\\s+")


    data class Header(val title: String, val code: String? = null)

    /** Quantos bytes do começo da ROM bastam (SNES HiROM: cabeçalho em 0xFFC0, mais a cópia de 512 bytes). */
    const val HEAD_BYTES = 0x10000 + 512

    /** Consoles com nome no cabeçalho. */
    val supported: Set<SystemId> = setOf(
        SystemRegistry.Ids.NINTENDO_64, SystemRegistry.Ids.SNES, SystemRegistry.Ids.GBA, SystemRegistry.Ids.MEGA_DRIVE,
    )

    /**
     * @param head começo do arquivo (até [HEAD_BYTES]).
     * @param size tamanho total do arquivo (SNES: detecta o cabeçalho de copiadora de 512 bytes).
     */
    fun read(system: SystemId, head: ByteArray, size: Long = head.size.toLong()): Header? = runCatching {
        when (system) {
            SystemRegistry.Ids.NINTENDO_64 -> n64(head)
            SystemRegistry.Ids.SNES -> snes(head, size)
            SystemRegistry.Ids.GBA -> gba(head)
            SystemRegistry.Ids.MEGA_DRIVE -> megaDrive(head)
            else -> null
        }
    }.getOrNull()?.takeIf { usable(it.title) }

    private fun n64(raw: ByteArray): Header? {
        if (raw.size < 0x40) return null
        val order = N64Roms.orderOf(raw) ?: return null
        val h = raw.copyOf(0x40)
        N64Roms.toBig(h, 0x40, order)
        val code = ascii(h, 0x3B, 4).takeIf { it.length == 4 }
        return Header(ascii(h, 0x20, 20), code)
    }

    private fun snes(raw: ByteArray, size: Long): Header? {
        val skip = if (size % 1024 == 512L) 512 else 0
        // LoROM (0x7FC0), HiROM (0xFFC0): vale o que tiver o par checksum/complemento coerente.
        for (base in intArrayOf(0x7FC0, 0xFFC0)) {
            val at = skip + base
            if (raw.size < at + 0x20) continue
            val complement = u16(raw, at + 0x1C)
            val checksum = u16(raw, at + 0x1E)
            if ((complement xor checksum) != 0xFFFF) continue
            val title = ascii(raw, at, 21)
            if (title.isNotBlank()) return Header(title)
        }
        return null
    }

    private fun gba(raw: ByteArray): Header? {
        if (raw.size < 0xB0 || (raw[0xB2].toInt() and 0xFF) != 0x96) return null
        return Header(ascii(raw, 0xA0, 12), ascii(raw, 0xAC, 4).takeIf { it.length == 4 })
    }

    private fun megaDrive(raw: ByteArray): Header? {
        if (raw.size < 0x190) return null
        val system = ascii(raw, 0x100, 16)
        if (!system.startsWith("SEGA")) return null
        // Nome "internacional" (0x150) e, se vazio, o japonês (0x120).
        val overseas = ascii(raw, 0x150, 48)
        val title = overseas.ifBlank { ascii(raw, 0x120, 48) }
        return Header(title, ascii(raw, 0x180, 14).ifBlank { null })
    }

    /** Texto ASCII imprimível, sem espaços repetidos (bytes de outras codificações são descartados). */
    private fun ascii(b: ByteArray, from: Int, len: Int): String {
        val sb = StringBuilder()
        for (i in from until minOf(b.size, from + len)) {
            val c = b[i].toInt() and 0xFF
            if (c == 0) break
            sb.append(if (c in 0x20..0x7E) c.toChar() else ' ')
        }
        return sb.toString().replace(SPACES, " ").trim()
    }

    private fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    /** Descarta nomes genéricos ou curtos demais para identificar um jogo. */
    private fun usable(title: String): Boolean {
        val compact = title.lowercase().filter { it.isLetterOrDigit() }
        return compact.length >= 4 && compact.any { it.isLetter() } && compact !in GENERIC
    }

    private val GENERIC = setOf("test", "demo", "sample", "nintendo", "sega", "segagenesis", "segamegadrive", "untitled", "noname", "rom", "game", "homebrew", "yourgamename", "gametitle")
}
