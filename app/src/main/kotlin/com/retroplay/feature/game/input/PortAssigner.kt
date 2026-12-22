package com.retroplay.feature.game.input

/**
 * Atribui portas (jogador 1–4) aos controles na ordem em que são usados.
 * O controle remoto/teclado sempre é o jogador 1.
 */
class PortAssigner(private val maxPorts: Int = 4) {
    private val ports = LinkedHashMap<Int, Int>()

    /** No free port means the fifth device must not control player four. */
    fun claim(deviceId:Int, preferred:Int?=null):Int? {
        ports[deviceId]?.let { return it }
        val free=preferred?.takeIf { it in 0 until maxPorts && it !in ports.values }
            ?: (0 until maxPorts).firstOrNull { it !in ports.values } ?: return null
        ports[deviceId]=free
        return free
    }

    fun existing(id:Int):Int? = ports[id]

    fun portFor(deviceId: Int, isGamepad: Boolean): Int {
        if (!isGamepad) return 0
        ports[deviceId]?.let { return it }
        val free = (0 until maxPorts).firstOrNull { it !in ports.values } ?: return maxPorts - 1
        ports[deviceId] = free
        return free
    }

    /** Porta fixa escolhida nas Configurações (Controles → Multijogador). */
    fun assign(deviceId: Int, port: Int) {
        if (port in 0 until maxPorts && ports.none { it.value==port && it.key!=deviceId }) ports[deviceId]=port
    }

    fun has(deviceId: Int) = deviceId in ports

    /** Controles na porta [port] (para mandar a vibração do jogo ao controle certo). */
    fun devicesAt(port: Int): List<Int> = ports.filterValues { it == port }.keys.toList()

    /** Libera a porta quando o controle é desconectado. */
    fun release(deviceId: Int) {
        ports.remove(deviceId)
    }
}

/** Combina direcional digital (HAT) com o analógico esquerdo para jogos que só leem o D-pad. */
object StickToDpad {
    fun combine(hat: Float, stick: Float, threshold: Float = 0.5f, enabled: Boolean = true): Float = when {
        hat != 0f -> hat
        !enabled -> 0f
        hat != 0f -> hat
        stick >= threshold -> 1f
        stick <= -threshold -> -1f
        else -> 0f
    }
}
