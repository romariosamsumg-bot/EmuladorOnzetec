package com.retroplay.domain.library

/**
 * PlayStation 2: o que o app decide antes de abrir o jogo.
 * - qual BIOS combina com a região do disco (jogo europeu com BIOS europeia: 50 Hz e idioma certos);
 * - quais discos formam um jogo de vários discos ("(Disc 1)", "(Disc 2)"), para trocar no menu.
 */
object Ps2Discs {
    private val DISC_TAG = Regex("\\(Dis[ck]o?\\s*\\d+[^)]*\\)", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")


    enum class Region(val code: Char) { USA('A'), EUROPE('E'), JAPAN('J'), ASIA('H'), CHINA('C') }

    /** Região pelo código do disco (SLUS-20312 → EUA). null = desconhecida. */
    fun regionOfSerial(serial: String?): Region? {
        val prefix = serial?.uppercase()?.filter(Char::isLetter)?.take(4) ?: return null
        return when (prefix) {
            "SLUS", "SCUS", "PBPX" -> Region.USA
            "SLES", "SCES", "SCED" -> Region.EUROPE
            "SLPS", "SLPM", "SCPS", "SCPM", "SLAJ", "PAPX" -> Region.JAPAN
            "SLKA", "SCKA", "SCAJ" -> Region.ASIA
            "SCCS", "SLCS" -> Region.CHINA
            else -> null
        }
    }

    /**
     * Região da BIOS pelo arquivo ROMVER (ex.: "0160EC20040812" = versão 1.60, Europa, console).
     * Lê o índice ROMDIR; se não achar, procura o padrão nos primeiros bytes.
     */
    fun regionOfBios(bios: ByteArray): Region? {
        val romver = romverOf(bios) ?: return null
        return Region.entries.firstOrNull { it.code == romver[4] }
    }

    /** O texto do ROMVER, ou null. */
    fun romverOf(bios: ByteArray): String? {
        romdirFile(bios, "ROMVER")?.let { (offset, size) ->
            val text = String(bios, offset, minOf(size, 14), Charsets.ISO_8859_1)
            if (ROMVER.matches(text)) return text
        }
        val head = String(bios, 0, minOf(bios.size, SCAN_LIMIT), Charsets.ISO_8859_1)
        return ROMVER_ANYWHERE.find(head)?.value
    }

    /** Posição e tamanho de um arquivo no ROMDIR da BIOS (entradas de 16 bytes a partir de "RESET"). */
    private fun romdirFile(bios: ByteArray, name: String): Pair<Int, Int>? {
        val reset = "RESET".toByteArray()
        val start = (0 until minOf(bios.size - 16, SCAN_LIMIT)).firstOrNull { i ->
            reset.indices.all { bios[i + it] == reset[it] } && bios[i + 5] == 0.toByte()
        } ?: return null
        var offset = 0L
        var entry = start
        while (entry + 16 <= bios.size) {
            val entryName = String(bios, entry, 10, Charsets.ISO_8859_1).substringBefore('\u0000')
            if (entryName.isEmpty()) return null
            val size = le32(bios, entry + 12)
            if (size < 0) return null
            if (entryName == name) {
                return if (offset + size <= bios.size) offset.toInt() to size.toInt() else null
            }
            offset += (size + 15) and 15L.inv()
            entry += 16
        }
        return null
    }

    /**
     * A BIOS para o jogo: a da mesma região; sem região do jogo, ou nenhuma da região, null
     * (o núcleo escolhe sozinho). [bioses] = nome do arquivo → região (null = não deu para ler).
     */
    fun pickBios(bioses: Map<String, Region?>, game: Region?): String? {
        game ?: return null
        val wanted = listOf(game) + if (game == Region.ASIA) listOf(Region.JAPAN) else emptyList()
        for (region in wanted) {
            bioses.filterValues { it == region }.keys.minOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Discos irmãos de um jogo de vários discos, na ordem: só quando [fileName] é o disco 1 e há
     * pelo menos mais um disco com o mesmo título e extensão em [folder]. null = disco único.
     */
    fun discSet(fileName: String, folder: List<String>): List<String>? {
        if (DiscImages.discNumber(fileName) != 1) return null
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val key = titleKey(fileName)
        val discs = folder.filter { name ->
            name.substringAfterLast('.', "").lowercase() == ext &&
                DiscImages.discNumber(name) != null && titleKey(name) == key
        }.distinctBy { it.lowercase() }
            .groupBy { DiscImages.discNumber(it)!! }
            .mapValues { (_, same) -> same.minByOrNull { if (it == fileName) "" else it }!! }
            .toSortedMap()
            .values.toList()
        return discs.takeIf { it.size >= 2 && it.first() == fileName }
    }

    /** Título sem a parte "(Disc N)" e sem extensão, para comparar discos do mesmo jogo. */
    private fun titleKey(name: String): String =
        name.substringBeforeLast('.')
            .replace(DISC_TAG, "")
            .replace(SPACES, " ").trim().lowercase()

    /** Linhas do .m3u (caminhos completos, um disco por linha). */
    fun m3u(paths: List<String>): String = paths.joinToString("\n", postfix = "\n")

    private fun le32(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)

    private const val SCAN_LIMIT = 4 * 1024 * 1024 + 1024
    private val ROMVER = Regex("\\d{4}[JAEHCRTX][CD]\\d{8}")
    private val ROMVER_ANYWHERE = Regex("\\d{4}[JAEHC][CD](?:19|20)\\d{6}")
}
