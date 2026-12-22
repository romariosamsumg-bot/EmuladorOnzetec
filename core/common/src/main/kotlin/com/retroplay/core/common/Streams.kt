package com.retroplay.core.common

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Lê até [limit] bytes, ou menos se o fluxo acabar antes; faz o mesmo que
 * InputStream.readNBytes(int). Essa função só existe a partir do Android 13: num aparelho mais
 * antigo a chamada falha e derruba o recurso. Esta versão funciona em qualquer Android.
 */
fun InputStream.readUpTo(limit: Int): ByteArray {
    require(limit >= 0) { "limit < 0: $limit" }
    if (limit <= CHUNK) {
        val buf = ByteArray(limit)
        var n = 0
        while (n < limit) {
            val r = read(buf, n, limit - n)
            if (r < 0) break
            n += r
        }
        return if (n == limit) buf else buf.copyOf(n)
    }
    // Limite grande (ex.: 128 MB): lê em pedaços, sem reservar o limite inteiro de uma vez.
    val out = ByteArrayOutputStream(CHUNK)
    val chunk = ByteArray(CHUNK)
    var left = limit
    while (left > 0) {
        val r = read(chunk, 0, minOf(CHUNK, left))
        if (r < 0) break
        out.write(chunk, 0, r)
        left -= r
    }
    return out.toByteArray()
}

private const val CHUNK = 64 * 1024
