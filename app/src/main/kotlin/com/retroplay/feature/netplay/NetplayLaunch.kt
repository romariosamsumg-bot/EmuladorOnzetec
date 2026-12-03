package com.retroplay.feature.netplay

import android.content.Context
import android.net.Uri
import com.retroplay.domain.netplay.ControlMessage
import com.retroplay.domain.netplay.LobbyPlayer
import com.retroplay.domain.netplay.playersFrom
import com.retroplay.domain.netplay.playersMessage
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/**
 * Combinado da partida em grupo, passado à tela de jogo (outro processo) como texto.
 * O anfitrião é sempre o jogador 1 (índice 0).
 */
data class NetplayLaunch(
    val isHost: Boolean,
    /** IP do anfitrião (vazio no próprio anfitrião). */
    val hostAddress: String,
    val session: Int,
    val delay: Int,
    /** Índice deste celular (0 = anfitrião; 1–3 = convidados). */
    val player: Int,
    val players: List<LobbyPlayer>,
) {
    fun nameOf(index: Int): String = players.firstOrNull { it.index == index }?.name?.takeIf { it.isNotBlank() } ?: "Jogador ${index + 1}"

    fun encode(): String {
        val base = playersMessage("NETPLAY", players)
        return ControlMessage(
            base.type,
            base.fields + mapOf(
                "host" to (if (isHost) "1" else "0"),
                "addr" to hostAddress,
                "session" to session.toString(),
                "delay" to delay.toString(),
                "me" to player.toString(),
            ),
        ).encode()
    }

    companion object {
        const val EXTRA = "netplay"

        fun decode(text: String?): NetplayLaunch? {
            val m = text?.let { ControlMessage.decode(it) } ?: return null
            if (m.type != "NETPLAY") return null
            return NetplayLaunch(
                isHost = m["host"] == "1",
                hostAddress = m["addr"].orEmpty(),
                session = m.int("session"),
                delay = m.int("delay", 3),
                player = m.int("me"),
                players = playersFrom(m),
            )
        }
    }
}

/**
 * Impressão digital do arquivo do jogo: tamanho + CRC32 dos primeiros 4 MB. Rápida até em discos
 * de PS1 e igual em qualquer celular que tenha o mesmo arquivo.
 */
object RomFingerprint {
    private const val SAMPLE = 4 * 1024 * 1024

    fun of(context: Context, uri: String, sizeBytes: Long): String? = runCatching {
        open(context, uri)?.use { input -> "$sizeBytes-" + crc(input).toString(16) }
    }.getOrNull()

    private fun open(context: Context, uri: String): InputStream? =
        if (uri.startsWith("content://")) context.contentResolver.openInputStream(Uri.parse(uri))
        else File(uri.removePrefix("file://")).takeIf { it.isFile }?.inputStream()

    fun crc(input: InputStream): Long {
        val crc = CRC32()
        val buf = ByteArray(64 * 1024)
        var left = SAMPLE
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size, left))
            if (n <= 0) break
            crc.update(buf, 0, n)
            left -= n
        }
        return crc.value
    }
}
