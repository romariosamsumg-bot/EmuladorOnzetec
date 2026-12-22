package com.retroplay.domain.remotepad

import com.retroplay.domain.netplay.ControlMessage
import com.retroplay.domain.system.RetroPadButton
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Celular como controle da TV (mesmo Wi-Fi).
 *
 * A TV anuncia que está ali (UDP, a cada segundo) e aceita até 4 celulares por TCP (entrada,
 * qual jogo está aberto, qual jogador é cada um, ping). Os botões vão por UDP: cada pacote leva o
 * estado inteiro do controle (não só o que mudou), então um pacote perdido não deixa botão preso;
 * o celular repete o estado de tempos em tempos e, se a TV parar de ouvir, solta tudo.
 */
object RemotePad {
    /** Versão do protocolo: celular e TV com versões diferentes não conectam (o app pede para atualizar). */
    const val PROTOCOL = 1

    const val CONTROL_PORT = 45720
    const val INPUT_PORT = 45721
    const val DISCOVERY_PORT = 45722

    const val MAX_PHONES = 4

    /** O celular reenvia o estado a cada 100 ms mesmo sem mudança. */
    const val KEEPALIVE_MS = 100L

    /** Sem pacote por este tempo, a TV solta os botões daquele celular. */
    const val STALE_MS = 1_500L

    /** Qualidade do sinal pelo tempo de ida e volta (ms): 2 = bom, 1 = médio, 0 = ruim. */
    fun signal(rttMs: Int?): Int = when {
        rttMs == null -> 2
        rttMs <= 40 -> 2
        rttMs <= 90 -> 1
        else -> 0
    }

    /** Link do QR da TV: a câmera do celular abre o Onzetec já conectando nesta TV. */
    fun link(address: String, port: Int, name: String): String =
        "onzetec://tv?a=" + enc(address) + "&p=" + port + "&n=" + enc(name)

    /** Lê o link do QR (ou null se não for um link de TV do Onzetec). */
    fun parseLink(link: String): TvInfo? {
        val rest = link.trim().removePrefix("onzetec://tv?").takeIf { it != link.trim() } ?: return null
        val q = rest.split('&').mapNotNull { kv ->
            val i = kv.indexOf('=')
            if (i <= 0) null else kv.substring(0, i) to runCatching { java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        val address = q["a"].orEmpty()
        if (!validAddress(address)) return null
        val port = q["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: CONTROL_PORT
        return TvInfo(address, q["n"].orEmpty().take(60), "", "", 0, PROTOCOL, port)
    }

    /** Endereço digitado à mão (IPv4 da rede local, ex.: 192.168.0.20). */
    fun validAddress(address: String): Boolean {
        val parts = address.trim().split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() in 0..255 }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}

/**
 * Estado completo do controle do celular num instante.
 * @param buttons botões apertados (sem o direcional, que vai em [dx]/[dy])
 * @param lx analógicos de -1 a 1 (esquerdo e direito)
 * @param menu o botão de menu do controle (abre o menu do jogo na TV)
 */
data class RemoteInput(
    val buttons: Set<RetroPadButton> = emptySet(),
    val dx: Int = 0,
    val dy: Int = 0,
    val lx: Float = 0f,
    val ly: Float = 0f,
    val rx: Float = 0f,
    val ry: Float = 0f,
    val menu: Boolean = false,
) {
    val idle: Boolean get() = buttons.isEmpty() && dx == 0 && dy == 0 && lx == 0f && ly == 0f && rx == 0f && ry == 0f && !menu
}

/** Um pacote de entrada: de quem ([token]), a ordem ([seq]) e o estado. */
data class InputPacket(val token: Int, val seq: Int, val input: RemoteInput)

/** Pacote UDP de entrada (24 bytes). */
object RemoteInputCodec {
    private const val MAGIC_0: Byte = 'O'.code.toByte()
    private const val MAGIC_1: Byte = 'Z'.code.toByte()
    const val SIZE = 24

    fun encode(token: Int, seq: Int, input: RemoteInput): ByteArray {
        val b = ByteBuffer.allocate(SIZE)
        b.put(MAGIC_0).put(MAGIC_1).put(RemotePad.PROTOCOL.toByte()).put(if (input.menu) 1 else 0)
        b.putInt(token).putInt(seq)
        var bits = 0
        input.buttons.forEach { bits = bits or (1 shl it.ordinal) }
        b.putShort(bits.toShort())
        b.put(input.dx.coerceIn(-1, 1).toByte()).put(input.dy.coerceIn(-1, 1).toByte())
        listOf(input.lx, input.ly, input.rx, input.ry).forEach { b.putShort(axis(it)) }
        return b.array()
    }

    fun decode(data: ByteArray, length: Int = data.size): InputPacket? {
        if (length < SIZE || data[0] != MAGIC_0 || data[1] != MAGIC_1 || data[2].toInt() != RemotePad.PROTOCOL) return null
        val b = ByteBuffer.wrap(data, 0, length)
        b.position(3)
        val flags = b.get().toInt()
        val token = b.int
        val seq = b.int
        val bits = b.short.toInt() and 0xFFFF
        val buttons = RetroPadButton.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet()
        val dx = b.get().toInt().coerceIn(-1, 1)
        val dy = b.get().toInt().coerceIn(-1, 1)
        val axes = FloatArray(4) { b.short / 32767f }
        return InputPacket(token, seq, RemoteInput(buttons, dx, dy, axes[0], axes[1], axes[2], axes[3], menu = flags and 1 != 0))
    }

    private fun axis(v: Float): Short = (v.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
}

/** Mensagens de controle (TCP), no mesmo formato do Jogar com amigos. */
object RemoteMsg {
    /** TV → rede (anúncio) e resposta a [INFO]: nome, jogo aberto, quantos celulares. */
    const val TV = "TV"
    const val INFO = "INFO"
    /** Celular → TV: protocolo, identificação (fixa por celular) e nome do aparelho. */
    const val HELLO = "HELLO"
    /** TV → celular: aceito; vem o token da entrada, o jogador e o jogo aberto. */
    const val WELCOME = "WELCOME"
    const val REJECT = "REJECT"
    /** TV → celular: o jogo mudou (sistema vazio = nenhum jogo aberto). */
    const val GAME = "GAME"
    /** TV → celular: número do jogador (1 a 4). */
    const val PLAYER = "PLAYER"
    /** Celular → TV: tecla do controle remoto (navegar no Início da TV): k = [MenuKey]. */
    const val KEY = "KEY"
    /** Celular → TV: texto digitado no teclado do celular (vai para o campo com foco na TV). */
    const val TEXT = "TEXT"
    /** TV → celular: vibração do jogo (s = força de 0 a 1; 0 = parar). */
    const val RUMBLE = "RUMBLE"
    const val PING = "PING"
    const val PONG = "PONG"
    const val BYE = "BYE"
}

enum class RemoteReject { FULL, VERSION }

/** Uma TV achada na rede. */
data class TvInfo(
    val address: String,
    val name: String,
    /** Console do jogo aberto (vazio = nenhum). */
    val system: String,
    val title: String,
    val phones: Int,
    val protocol: Int,
    val port: Int = RemotePad.CONTROL_PORT,
    /** PS1 com DualShock (controle com analógicos). */
    val dualShock: Boolean = false,
) {
    fun toMessage() = ControlMessage.of(
        RemoteMsg.TV, "name" to name, "sys" to system, "title" to title, "n" to phones, "proto" to protocol, "port" to port,
        "ds" to if (dualShock) 1 else 0,
    )

    val game: TvGame get() = TvGame(system, title, dualShock)

    companion object {
        fun from(address: String, m: ControlMessage): TvInfo? {
            if (m.type != RemoteMsg.TV) return null
            return TvInfo(
                address = address,
                name = m["name"].orEmpty(),
                system = m["sys"].orEmpty(),
                title = m["title"].orEmpty(),
                phones = m.int("n"),
                protocol = m.int("proto"),
                port = m.int("port", RemotePad.CONTROL_PORT),
                dualShock = m.int("ds") == 1,
            )
        }
    }
}

/**
 * Jogo aberto na TV (sistema vazio = nenhum). [dualShock]: o PS1 está com o controle DualShock
 * (com os dois analógicos); desligado, o celular mostra o controle comum.
 */
data class TvGame(val system: String = "", val title: String = "", val dualShock: Boolean = false) {
    val open: Boolean get() = system.isNotEmpty()

    /** Campos da mensagem (GAME e WELCOME). */
    fun fields(): Array<Pair<String, Any?>> = arrayOf("sys" to system, "title" to title, "ds" to if (dualShock) 1 else 0)

    companion object {
        fun from(m: ControlMessage) = TvGame(m["sys"].orEmpty(), m["title"].orEmpty(), m.int("ds") == 1)
    }
}

/** Um evento para o núcleo: botão (apertou/soltou) ou posição de um eixo. */
sealed interface PadEvent {
    data class Key(val button: RetroPadButton, val down: Boolean) : PadEvent
    data class Axis(val stick: Stick, val x: Float, val y: Float) : PadEvent
}

enum class Stick { DPAD, LEFT, RIGHT }

/** Teclas do menu na TV (menu do jogo ou o Início), vindas do celular. [DELETE] apaga uma letra. */
enum class MenuKey { UP, DOWN, LEFT, RIGHT, OK, BACK, DELETE }

/**
 * Do estado do controle do celular para o que a TV faz: só o que mudou vai ao núcleo; com o menu
 * aberto, o direcional navega, B/Start confirmam e A volta (como no controle físico, onde o botão
 * de baixo confirma).
 */
object RemoteInputDiff {
    fun events(prev: RemoteInput, next: RemoteInput): List<PadEvent> = buildList {
        (next.buttons - prev.buttons).sortedBy { it.ordinal }.forEach { add(PadEvent.Key(it, true)) }
        (prev.buttons - next.buttons).sortedBy { it.ordinal }.forEach { add(PadEvent.Key(it, false)) }
        if (next.dx != prev.dx || next.dy != prev.dy) add(PadEvent.Axis(Stick.DPAD, next.dx.toFloat(), next.dy.toFloat()))
        if (next.lx != prev.lx || next.ly != prev.ly) add(PadEvent.Axis(Stick.LEFT, next.lx, next.ly))
        if (next.rx != prev.rx || next.ry != prev.ry) add(PadEvent.Axis(Stick.RIGHT, next.rx, next.ry))
    }

    /** Abrir o menu do jogo: o botão de menu do celular, ou Start + Select juntos (acabou de juntar). */
    fun opensMenu(prev: RemoteInput, next: RemoteInput): Boolean {
        fun both(i: RemoteInput) = RetroPadButton.START in i.buttons && RetroPadButton.SELECT in i.buttons
        return (next.menu && !prev.menu) || (both(next) && !both(prev))
    }

    /** Teclas do menu que acabaram de ser apertadas (true) ou soltas (false). */
    fun menuKeys(prev: RemoteInput, next: RemoteInput): List<Pair<MenuKey, Boolean>> = buildList {
        fun edge(key: MenuKey, was: Boolean, now: Boolean) { if (was != now) add(key to now) }
        edge(MenuKey.UP, prev.dy < 0, next.dy < 0)
        edge(MenuKey.DOWN, prev.dy > 0, next.dy > 0)
        edge(MenuKey.LEFT, prev.dx < 0, next.dx < 0)
        edge(MenuKey.RIGHT, prev.dx > 0, next.dx > 0)
        fun ok(i: RemoteInput) = RetroPadButton.B in i.buttons || RetroPadButton.START in i.buttons
        fun back(i: RemoteInput) = RetroPadButton.A in i.buttons || i.menu
        edge(MenuKey.OK, ok(prev), ok(next))
        edge(MenuKey.BACK, back(prev), back(next))
    }
}

/** Teclado do celular escrevendo na TV: do texto antigo para o novo, quantas letras apagar e o que digitar. */
object TypingDiff {
    fun of(old: String, new: String): Pair<Int, String> {
        val common = old.commonPrefixWith(new).length
        return (old.length - common) to new.substring(common)
    }
}
