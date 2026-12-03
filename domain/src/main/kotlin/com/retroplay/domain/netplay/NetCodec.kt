package com.retroplay.domain.netplay

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Pacotes UDP dos quadros (binário, pequenos: até [Netplay.MAX_FRAMES_PER_PACKET] quadros). */
object PacketCodec {
    private const val MAGIC: Short = 0x4F4E // "ON"
    private const val KIND_GUEST: Byte = 1
    private const val KIND_HOST: Byte = 2
    const val MAX_SIZE = 1400

    fun encodeGuest(session: Int, p: GuestInputs): ByteArray {
        val rows = p.rows.take(Netplay.MAX_FRAMES_PER_PACKET)
        val buf = ByteBuffer.allocate(4 + 4 + 1 + 4 + 4 + 1 + rows.size * Netplay.INTS * 4)
        buf.putShort(MAGIC).put(Netplay.PROTOCOL.toByte()).put(KIND_GUEST)
        buf.putInt(session).put(p.player.toByte()).putInt(p.ackConfirmed).putInt(p.first).put(rows.size.toByte())
        rows.forEach { r -> for (i in 0 until Netplay.INTS) buf.putInt(r[i]) }
        return buf.array()
    }

    fun encodeHost(session: Int, p: HostFrames): ByteArray {
        val rows = p.rows.take(Netplay.MAX_FRAMES_PER_PACKET)
        val buf = ByteBuffer.allocate(4 + 4 + 4 + 4 + 1 + rows.size * Netplay.FRAME_INTS * 4)
        buf.putShort(MAGIC).put(Netplay.PROTOCOL.toByte()).put(KIND_HOST)
        buf.putInt(session).putInt(p.ackInputs).putInt(p.first).put(rows.size.toByte())
        rows.forEach { r -> for (i in 0 until Netplay.FRAME_INTS) buf.putInt(r[i]) }
        return buf.array()
    }

    sealed interface Decoded {
        val session: Int
        data class Guest(override val session: Int, val inputs: GuestInputs) : Decoded
        data class Host(override val session: Int, val frames: HostFrames) : Decoded
    }

    /** null = pacote estranho (outro app, versão diferente ou cortado). */
    fun decode(data: ByteArray, length: Int = data.size): Decoded? = runCatching {
        val buf = ByteBuffer.wrap(data, 0, length)
        if (buf.short != MAGIC || buf.get() != Netplay.PROTOCOL.toByte()) return null
        when (buf.get()) {
            KIND_GUEST -> {
                val session = buf.int
                val player = buf.get().toInt()
                val ack = buf.int
                val first = buf.int
                val n = buf.get().toInt() and 0xff
                val rows = List(n) { IntArray(Netplay.INTS) { buf.int } }
                Decoded.Guest(session, GuestInputs(player, ack, first, rows))
            }
            KIND_HOST -> {
                val session = buf.int
                val ack = buf.int
                val first = buf.int
                val n = buf.get().toInt() and 0xff
                val rows = List(n) { IntArray(Netplay.FRAME_INTS) { buf.int } }
                Decoded.Host(session, HostFrames(ack, first, rows))
            }
            else -> null
        }
    }.getOrNull()
}

/** Mensagem de controle: um tipo e campos texto (sala, início, pausa, saída…). */
data class ControlMessage(val type: String, val fields: Map<String, String> = emptyMap()) {
    operator fun get(key: String): String? = fields[key]
    fun int(key: String, default: Int = 0): Int = fields[key]?.toIntOrNull() ?: default
    fun long(key: String, default: Long = 0): Long = fields[key]?.toLongOrNull() ?: default

    fun encode(): String = buildString {
        append(escape(type))
        fields.forEach { (k, v) -> append('\t').append(escape(k)).append('=').append(escape(v)) }
    }

    companion object {
        fun of(type: String, vararg fields: Pair<String, Any?>): ControlMessage =
            ControlMessage(type, fields.filter { it.second != null }.associate { it.first to it.second.toString() })

        fun decode(line: String): ControlMessage? {
            if (line.isEmpty()) return null
            val parts = line.split('\t')
            val fields = LinkedHashMap<String, String>()
            parts.drop(1).forEach { p ->
                val i = p.indexOf('=')
                if (i > 0) fields[unescape(p.substring(0, i))] = unescape(p.substring(i + 1))
            }
            return ControlMessage(unescape(parts[0]), fields)
        }

        private fun escape(s: String): String = buildString {
            s.forEach { c ->
                when (c) {
                    '%' -> append("%25")
                    '\t' -> append("%09")
                    '\n' -> append("%0A")
                    '\r' -> append("%0D")
                    '=' -> append("%3D")
                    else -> append(c)
                }
            }
        }

        private fun unescape(s: String): String {
            if ('%' !in s) return s
            val out = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%' && i + 2 < s.length) {
                    val code = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (code != null) { out.append(code.toChar()); i += 3; continue }
                }
                out.append(c)
                i++
            }
            return out.toString()
        }
    }
}

/** O que chega por um canal de controle. */
sealed interface ControlIncoming {
    data class Message(val message: ControlMessage) : ControlIncoming
    /** Estado do jogo (save) para continuar do quadro [frame]. */
    class State(val frame: Int, val data: ByteArray) : ControlIncoming
}

/**
 * Canal TCP de controle: mensagens e o estado do jogo (comprimido). Escritas de várias threads
 * são seguras; a leitura é de uma thread só.
 */
class ControlChannel(val socket: Socket) : Closeable {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream().buffered())

    init {
        socket.tcpNoDelay = true
    }

    val remoteAddress: String get() = socket.inetAddress?.hostAddress.orEmpty()

    @Synchronized
    fun send(message: ControlMessage) {
        val bytes = message.encode().toByteArray(Charsets.UTF_8)
        output.writeByte(KIND_MESSAGE)
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }

    @Synchronized
    fun sendState(frame: Int, state: ByteArray) {
        val packed = deflate(state)
        output.writeByte(KIND_STATE)
        output.writeInt(packed.size + 8)
        output.writeInt(frame)
        output.writeInt(state.size)
        output.write(packed)
        output.flush()
    }

    /** Bloqueia até chegar algo; lança [IOException] se a conexão cair. */
    fun read(): ControlIncoming {
        val kind = input.readByte().toInt()
        val size = input.readInt()
        if (size < 0 || size > MAX_FRAME) throw IOException("frame grande demais: $size")
        return when (kind) {
            KIND_MESSAGE -> {
                val bytes = ByteArray(size).also { input.readFully(it) }
                ControlIncoming.Message(ControlMessage.decode(String(bytes, Charsets.UTF_8)) ?: throw IOException("mensagem vazia"))
            }
            KIND_STATE -> {
                val frame = input.readInt()
                val raw = input.readInt()
                if (raw < 0 || raw > MAX_FRAME) throw IOException("estado grande demais: $raw")
                val packed = ByteArray(size - 8).also { input.readFully(it) }
                ControlIncoming.State(frame, inflate(packed, raw))
            }
            else -> throw IOException("tipo desconhecido: $kind")
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val KIND_MESSAGE = 1
        private const val KIND_STATE = 2
        private const val MAX_FRAME = 256 * 1024 * 1024

        fun deflate(data: ByteArray): ByteArray {
            val d = Deflater(Deflater.BEST_SPEED)
            d.setInput(data)
            d.finish()
            val out = ByteArrayOutputStream(data.size / 3 + 64)
            val buf = ByteArray(64 * 1024)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            d.end()
            return out.toByteArray()
        }

        fun inflate(data: ByteArray, size: Int): ByteArray {
            val inf = Inflater()
            inf.setInput(data)
            val out = ByteArray(size)
            var n = 0
            while (n < size) {
                val r = inf.inflate(out, n, size - n)
                if (r == 0 && (inf.finished() || inf.needsInput())) break
                n += r
            }
            inf.end()
            if (n != size) throw EOFException("estado incompleto")
            return out
        }
    }
}
