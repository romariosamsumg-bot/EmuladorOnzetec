package com.retroplay.core.common

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class StreamsTest {

    private val data = ByteArray(300_000) { (it * 31 + 7).toByte() }

    /** Entrega poucos bytes por vez, como um arquivo da rede ou um descompactador. */
    private class Trickle(private val src: ByteArray, private val step: Int) : InputStream() {
        private var pos = 0
        override fun read(): Int = if (pos < src.size) src[pos++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= src.size) return -1
            val n = minOf(len, step, src.size - pos)
            System.arraycopy(src, pos, b, off, n)
            pos += n
            return n
        }
    }

    @Test
    fun le_igual_ao_readNBytes_em_todos_os_tamanhos() {
        for (limit in listOf(0, 1, 0x40, 65_535, 65_536, 65_537, 200_000, 300_000, 300_001, 128 * 1024 * 1024 + 1)) {
            for (step in listOf(1, 7, 4096, Int.MAX_VALUE)) {
                val expected = ByteArrayInputStream(data).readNBytes(limit)
                assertArrayEquals("limit=$limit step=$step", expected, Trickle(data, step).readUpTo(limit))
            }
        }
    }

    @Test
    fun continua_de_onde_parou() {
        val input = Trickle(data, 1000)
        val first = input.readUpTo(100_000)
        val rest = input.readUpTo(Int.MAX_VALUE)
        assertArrayEquals(data, first + rest)
    }
}
