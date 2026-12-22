package com.retroplay.domain.patch

import java.util.zip.CRC32

/** Formatos de patch, na ordem em que o app procura ao lado do jogo. */
enum class PatchFormat(val extensions: List<String>) {
    BPS(listOf("bps")),
    UPS(listOf("ups")),
    IPS(listOf("ips")),
    XDELTA(listOf("xdelta", "vcdiff"));

    companion object {
        /** Extensões procuradas, na ordem de preferência. */
        val ALL_EXTENSIONS: List<String> = entries.flatMap { it.extensions }

        fun of(fileName: String): PatchFormat? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

/**
 * Descompactador das partes do xdelta. O xdelta3 comprime cada tipo de parte (dados, instruções,
 * endereços) como um fluxo só, que continua de uma janela para a outra: cada chamada recebe o
 * pedaço desta janela e devolve [size] bytes.
 */
fun interface SecondaryDecoder {
    fun decode(chunk: ByteArray, size: Int): ByteArray
}

class PatchException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason {
        /** O patch foi feito para outra versão (região/revisão) do jogo. */
        WRONG_GAME,
        /** Arquivo de patch quebrado ou incompleto. */
        CORRUPTED,
        /** Variação do formato que o app não abre (ex.: .xdelta com compressão extra). */
        UNSUPPORTED,
    }
}

/**
 * Aplica patches de tradução e de correção (IPS, UPS, BPS e xdelta/VCDIFF) na memória.
 * O jogo original nunca é alterado: quem chama grava o resultado numa cópia.
 */
object RomPatcher {

    /**
     * @param lzma cria um descompactador LZMA (um por tipo de parte) para patches xdelta feitos com o padrão do
     *   xdelta3, que comprime as partes do patch. Sem ele, esses patches dão [PatchException.Reason.UNSUPPORTED].
     */
    fun apply(format: PatchFormat, source: ByteArray, patch: ByteArray, lzma: (() -> SecondaryDecoder)? = null): ByteArray = try {
        when (format) {
            PatchFormat.IPS -> ips(source, patch)
            PatchFormat.UPS -> ups(source, patch)
            PatchFormat.BPS -> bps(source, patch)
            PatchFormat.XDELTA -> vcdiff(source, patch, lzma)
        }
    } catch (e: PatchException) {
        throw e
    } catch (e: IndexOutOfBoundsException) {
        throw PatchException(PatchException.Reason.CORRUPTED, "Patch incompleto")
    } catch (e: NegativeArraySizeException) {
        throw PatchException(PatchException.Reason.CORRUPTED, "Patch inválido")
    }

    private fun corrupted(msg: String): Nothing = throw PatchException(PatchException.Reason.CORRUPTED, msg)

    private fun crc(data: ByteArray, len: Int = data.size): Long = CRC32().apply { update(data, 0, len) }.value

    private fun le32(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    private fun startsWith(b: ByteArray, magic: String) =
        b.size >= magic.length && magic.indices.all { b[it] == magic[it].code.toByte() }

    /** Limite do tamanho do jogo resultante (nenhum console do app passa disso em cartucho). */
    private const val MAX_TARGET = 256L * 1024 * 1024

    private fun checkSize(n: Long): Int {
        if (n < 0 || n > MAX_TARGET) corrupted("Tamanho inválido")
        return n.toInt()
    }

    // ------------------------------------------------------------------ IPS

    private fun ips(source: ByteArray, p: ByteArray): ByteArray {
        if (!startsWith(p, "PATCH")) corrupted("Não é um IPS")
        var out = source.copyOf()
        var size = source.size
        fun ensure(n: Int) {
            if (n > MAX_TARGET) corrupted("Tamanho inválido")
            if (n > out.size) out = out.copyOf(maxOf(n, out.size * 2))
            if (n > size) size = n
        }
        var i = 5
        while (true) {
            if (i + 3 > p.size) corrupted("IPS sem fim")
            val offset = ((p[i].toInt() and 0xFF) shl 16) or ((p[i + 1].toInt() and 0xFF) shl 8) or (p[i + 2].toInt() and 0xFF)
            i += 3
            if (offset == 0x454F46) { // "EOF"
                // Extensão comum: 3 bytes depois do EOF dizem o tamanho final (corta o jogo).
                if (i + 3 <= p.size) {
                    val trunc = ((p[i].toInt() and 0xFF) shl 16) or ((p[i + 1].toInt() and 0xFF) shl 8) or (p[i + 2].toInt() and 0xFF)
                    if (trunc in 1 until size) size = trunc
                }
                break
            }
            val len = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
            i += 2
            if (len == 0) {
                val run = ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
                val value = p[i + 2]
                i += 3
                ensure(offset + run)
                java.util.Arrays.fill(out, offset, offset + run, value)
            } else {
                if (i + len > p.size) corrupted("IPS incompleto")
                ensure(offset + len)
                System.arraycopy(p, i, out, offset, len)
                i += len
            }
        }
        return if (size == out.size) out else out.copyOf(size)
    }

    // ------------------------------------------------------------------ UPS / BPS

    /** Número de tamanho variável do byuu (UPS e BPS). */
    private class Reader(val b: ByteArray, var pos: Int, val end: Int) {
        fun byte(): Int { if (pos >= end) corrupted("Patch incompleto"); return b[pos++].toInt() and 0xFF }
        fun number(): Long {
            var data = 0L
            var shift = 1L
            while (true) {
                val x = byte()
                data += (x and 0x7F) * shift
                if (x and 0x80 != 0) break
                shift = shift shl 7
                data += shift
                if (shift > (1L shl 56)) corrupted("Número inválido")
            }
            return data
        }
    }

    private fun checkSource(source: ByteArray, expected: Long) {
        if (crc(source) != expected) throw PatchException(PatchException.Reason.WRONG_GAME, "Patch de outra versão do jogo")
    }

    private fun checkPatchCrc(p: ByteArray) {
        if (crc(p, p.size - 4) != le32(p, p.size - 4)) corrupted("Patch corrompido")
    }

    private fun ups(source: ByteArray, p: ByteArray): ByteArray {
        if (!startsWith(p, "UPS1") || p.size < 16) corrupted("Não é um UPS")
        checkPatchCrc(p)
        val r = Reader(p, 4, p.size - 12)
        val inSize = r.number()
        val outSize = r.number()
        val inCrc = le32(p, p.size - 12)
        val outCrc = le32(p, p.size - 8)
        // UPS vale nos dois sentidos; aqui só do original para o modificado.
        if (source.size.toLong() != inSize) throw PatchException(PatchException.Reason.WRONG_GAME, "Tamanho diferente do esperado")
        checkSource(source, inCrc)
        val out = source.copyOf(checkSize(outSize))
        var pos = 0
        while (r.pos < r.end) {
            pos += checkSize(r.number())
            while (true) {
                val x = r.byte()
                if (x == 0) { pos++; break }
                if (pos < out.size) out[pos] = (out[pos].toInt() xor x).toByte()
                pos++
            }
        }
        if (crc(out) != outCrc) corrupted("Resultado diferente do esperado")
        return out
    }

    private fun bps(source: ByteArray, p: ByteArray): ByteArray {
        if (!startsWith(p, "BPS1") || p.size < 16) corrupted("Não é um BPS")
        checkPatchCrc(p)
        val r = Reader(p, 4, p.size - 12)
        val sourceSize = r.number()
        val targetSize = checkSize(r.number())
        val metadata = checkSize(r.number())
        r.pos += metadata
        val sourceCrc = le32(p, p.size - 12)
        val targetCrc = le32(p, p.size - 8)
        if (source.size.toLong() != sourceSize) throw PatchException(PatchException.Reason.WRONG_GAME, "Tamanho diferente do esperado")
        checkSource(source, sourceCrc)
        val out = ByteArray(targetSize)
        var o = 0
        var sourceRel = 0
        var targetRel = 0
        while (r.pos < r.end) {
            val data = r.number()
            val command = (data and 3).toInt()
            val length = checkSize((data shr 2) + 1)
            if (o + length > targetSize) corrupted("Passou do tamanho")
            when (command) {
                0 -> { System.arraycopy(source, o, out, o, length); o += length }
                1 -> { repeat(length) { out[o++] = r.byte().toByte() } }
                2 -> {
                    val d = r.number()
                    sourceRel += ((if (d and 1L != 0L) -1 else 1) * (d shr 1)).toInt()
                    System.arraycopy(source, sourceRel, out, o, length)
                    sourceRel += length; o += length
                }
                else -> {
                    val d = r.number()
                    targetRel += ((if (d and 1L != 0L) -1 else 1) * (d shr 1)).toInt()
                    // Byte a byte: a cópia pode se sobrepor ao que está sendo escrito.
                    repeat(length) { out[o++] = out[targetRel++] }
                }
            }
        }
        if (crc(out) != targetCrc) corrupted("Resultado diferente do esperado")
        return out
    }

    // ------------------------------------------------------------------ xdelta (VCDIFF, RFC 3284)

    private const val NOOP = 0
    private const val ADD = 1
    private const val RUN = 2
    private const val COPY = 3

    /** Tabela padrão de instruções do VCDIFF: (tipo1, tamanho1, modo1, tipo2, tamanho2, modo2). */
    private val CODE_TABLE: Array<IntArray> by lazy {
        val t = ArrayList<IntArray>(256)
        t += intArrayOf(RUN, 0, 0, NOOP, 0, 0)
        for (s in 0..17) t += intArrayOf(ADD, s, 0, NOOP, 0, 0)
        for (m in 0..8) {
            t += intArrayOf(COPY, 0, m, NOOP, 0, 0)
            for (s in 4..18) t += intArrayOf(COPY, s, m, NOOP, 0, 0)
        }
        for (m in 0..5) for (a in 1..4) for (c in 4..6) t += intArrayOf(ADD, a, 0, COPY, c, m)
        for (m in 6..8) for (a in 1..4) t += intArrayOf(ADD, a, 0, COPY, 4, m)
        for (m in 0..8) t += intArrayOf(COPY, 4, m, ADD, 1, 0)
        check(t.size == 256)
        t.toTypedArray()
    }

    private class VReader(val b: ByteArray, var pos: Int, val end: Int) {
        fun byte(): Int { if (pos >= end) corrupted("xdelta incompleto"); return b[pos++].toInt() and 0xFF }
        fun int(): Long {
            var v = 0L
            repeat(9) {
                val x = byte()
                v = (v shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) return v
            }
            corrupted("Número inválido")
        }
    }

    /** Compactador das partes do patch no xdelta3: 2 = LZMA (o padrão). DJW e FGK não são abertos. */
    private const val SECONDARY_LZMA = 2

    private fun vcdiff(source: ByteArray, p: ByteArray, lzma: (() -> SecondaryDecoder)?): ByteArray {
        if (p.size < 5 || (p[0].toInt() and 0xFF) != 0xD6 || (p[1].toInt() and 0xFF) != 0xC3 || (p[2].toInt() and 0xFF) != 0xC4) {
            corrupted("Não é um xdelta")
        }
        val r = VReader(p, 4, p.size)
        val hdr = r.byte()
        if (hdr and 0x02 != 0) throw PatchException(PatchException.Reason.UNSUPPORTED, "xdelta com tabela própria")
        val secondary = if (hdr and 0x01 != 0) r.byte() else -1
        if (secondary != -1 && (secondary != SECONDARY_LZMA || lzma == null)) {
            throw PatchException(PatchException.Reason.UNSUPPORTED, "xdelta com compressão extra")
        }
        if (hdr and 0x04 != 0) {
            val appHeader = checkSize(r.int()) // cabeçalho do programa (nomes dos arquivos)
            r.pos += appHeader
        }
        val decoders = arrayOfNulls<SecondaryDecoder>(3)
        val out = java.io.ByteArrayOutputStream(source.size)
        var produced = ByteArray(0) // saída já pronta (para janelas que copiam do próprio resultado)
        while (r.pos < p.size) {
            val win = r.byte()
            var seg: ByteArray = ByteArray(0)
            if (win and 0x03 != 0) {
                val segLen = checkSize(r.int())
                val segPos = checkSize(r.int())
                if (win and 0x01 != 0) {
                    if (segPos + segLen > source.size) throw PatchException(PatchException.Reason.WRONG_GAME, "Patch de outra versão do jogo")
                    seg = source.copyOfRange(segPos, segPos + segLen)
                } else {
                    if (out.size() != produced.size) produced = out.toByteArray()
                    if (segPos + segLen > produced.size) corrupted("Janela inválida")
                    seg = produced.copyOfRange(segPos, segPos + segLen)
                }
            }
            r.int() // tamanho desta janela codificada
            val targetLen = checkSize(r.int())
            if (out.size().toLong() + targetLen > MAX_TARGET) corrupted("Tamanho inválido")
            val delta = r.byte()
            if (delta != 0 && secondary == -1) corrupted("xdelta inválido")
            val dataLen = checkSize(r.int())
            val instLen = checkSize(r.int())
            val addrLen = checkSize(r.int())
            if (win and 0x04 != 0) r.pos += 4 // soma Adler-32 do xdelta3 (não conferida)
            if (r.pos.toLong() + dataLen + instLen + addrLen > p.size) corrupted("xdelta incompleto")
            /** Uma parte da janela; compactada: tamanho original + dados em LZMA. */
            fun section(kind: Int, start: Int, len: Int, compressed: Boolean): VReader {
                if (!compressed) return VReader(p, start, start + len)
                val s = VReader(p, start, start + len)
                val size = checkSize(s.int())
                val decoder = decoders[kind] ?: lzma!!().also { decoders[kind] = it }
                val raw = try { decoder.decode(p.copyOfRange(s.pos, start + len), size) } catch (e: Exception) { corrupted("xdelta corrompido") }
                if (raw.size != size) corrupted("xdelta corrompido")
                return VReader(raw, 0, raw.size)
            }
            val data = section(0, r.pos, dataLen, delta and 0x01 != 0)
            val inst = section(1, r.pos + dataLen, instLen, delta and 0x02 != 0)
            val addr = section(2, r.pos + dataLen + instLen, addrLen, delta and 0x04 != 0)
            r.pos += dataLen + instLen + addrLen

            val t = ByteArray(targetLen)
            var tp = 0
            val near = LongArray(4)
            var nextNear = 0
            val same = LongArray(3 * 256)
            fun run(type: Int, sizeIn: Int, mode: Int) {
                if (type == NOOP) return
                val size = if (sizeIn == 0) checkSize(inst.int()) else sizeIn
                if (tp + size > targetLen) corrupted("Janela passou do tamanho")
                when (type) {
                    ADD -> repeat(size) { t[tp++] = data.byte().toByte() }
                    RUN -> { val v = data.byte().toByte(); repeat(size) { t[tp++] = v } }
                    COPY -> {
                        val here = seg.size.toLong() + tp
                        val a: Long = when {
                            mode == 0 -> addr.int()
                            mode == 1 -> here - addr.int()
                            mode in 2..5 -> near[mode - 2] + addr.int()
                            else -> same[(mode - 6) * 256 + addr.byte()]
                        }
                        if (a < 0 || a >= here) corrupted("Endereço inválido")
                        near[nextNear] = a; nextNear = (nextNear + 1) % 4
                        same[(a % (3 * 256)).toInt()] = a
                        var s = a
                        repeat(size) {
                            t[tp++] = if (s < seg.size) seg[s.toInt()] else t[(s - seg.size).toInt()]
                            s++
                        }
                    }
                }
            }
            while (inst.pos < inst.end) {
                val e = CODE_TABLE[inst.byte()]
                run(e[0], e[1], e[2])
                run(e[3], e[4], e[5])
            }
            if (tp != targetLen) corrupted("Janela incompleta")
            out.write(t)
        }
        return out.toByteArray()
    }
}
