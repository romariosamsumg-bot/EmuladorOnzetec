package com.retroplay.domain.library

import java.util.zip.CRC32

/**
 * ROMs de Nintendo 64 circulam em três ordens de bytes: .z64 (a original, "big-endian"),
 * .v64 (pares de bytes trocados) e .n64 (palavras de 4 bytes invertidas). O banco No-Intro
 * usa a original: para identificar, o app calcula o CRC como se o arquivo estivesse nela.
 * O núcleo aceita as três; o arquivo nunca é alterado.
 */
object N64Roms {
    enum class Order { BIG, BYTE_SWAPPED, LITTLE }

    /** Ordem pelos 4 primeiros bytes (cabeçalho 80 37 12 40 na ordem original). null = não é N64. */
    fun orderOf(head: ByteArray): Order? {
        if (head.size < 4) return null
        val h = head.take(4).map { it.toInt() and 0xFF }
        return when (h) {
            listOf(0x80, 0x37, 0x12, 0x40) -> Order.BIG
            listOf(0x37, 0x80, 0x40, 0x12) -> Order.BYTE_SWAPPED
            listOf(0x40, 0x12, 0x37, 0x80) -> Order.LITTLE
            else -> null
        }
    }

    /** Converte um trecho (tamanho múltiplo de 4) para a ordem original, no próprio array. */
    fun toBig(data: ByteArray, length: Int, order: Order) {
        when (order) {
            Order.BIG -> Unit
            Order.BYTE_SWAPPED -> {
                var i = 0
                while (i + 1 < length) { val t = data[i]; data[i] = data[i + 1]; data[i + 1] = t; i += 2 }
            }
            Order.LITTLE -> {
                var i = 0
                while (i + 3 < length) {
                    val a = data[i]; val b = data[i + 1]
                    data[i] = data[i + 3]; data[i + 1] = data[i + 2]; data[i + 2] = b; data[i + 3] = a
                    i += 4
                }
            }
        }
    }

    /**
     * CRC32 da ROM na ordem original, lendo em blocos (ROMs têm até 64 MB). null = não é uma ROM
     * de N64 em ordem trocada (já está na original ou não é N64): use o CRC normal.
     */
    fun bigEndianCrc(target: ScanTarget): Long? {
        val order = orderOf(runCatching { target.read(0, 4) }.getOrNull() ?: return null) ?: return null
        if (order == Order.BIG) return null
        val crc = CRC32()
        val chunk = 1 shl 20
        var offset = 0L
        while (offset < target.size) {
            val data = target.read(offset, minOf(chunk.toLong(), target.size - offset).toInt())
            if (data.isEmpty()) return null
            toBig(data, data.size, order)
            crc.update(data, 0, data.size)
            offset += data.size
        }
        return crc.value
    }
}
