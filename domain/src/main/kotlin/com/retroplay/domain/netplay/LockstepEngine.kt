package com.retroplay.domain.netplay

import com.retroplay.domain.netplay.Netplay.FRAME_INTS
import com.retroplay.domain.netplay.Netplay.HISTORY
import com.retroplay.domain.netplay.Netplay.INTS
import com.retroplay.domain.netplay.Netplay.MAX_FRAMES_PER_PACKET
import com.retroplay.domain.netplay.Netplay.PORTS

/** Botões de um convidado para o anfitrião (com os que ainda não foram confirmados). */
data class GuestInputs(
    val player: Int,
    /** Último quadro confirmado que o convidado já tem (o anfitrião manda a partir do seguinte). */
    val ackConfirmed: Int,
    val first: Int,
    val rows: List<IntArray>,
)

/** Quadros confirmados do anfitrião para um convidado. */
data class HostFrames(
    /** Último quadro de botões deste convidado que o anfitrião já recebeu. */
    val ackInputs: Int,
    val first: Int,
    val rows: List<IntArray>,
)

/**
 * O "relógio" do netplay (sem rede, sem emulador: testável).
 *
 * A cada quadro [localFrame] guarda o botão local para `quadro + atraso` e entrega as entradas das
 * 4 portas do quadro atual — ou `false` se ainda faltam as de alguém (o jogo espera). O anfitrião
 * junta tudo e confirma em ordem; o convidado só roda o que o anfitrião confirmou.
 * Seguro entre threads (rede e jogo).
 */
class LockstepEngine(
    val isHost: Boolean,
    val localPlayer: Int,
    players: Collection<Int>,
    val delay: Int,
) {
    private val lock = Object()
    private val active = BooleanArray(PORTS).also { a -> players.forEach { if (it in 0 until PORTS) a[it] = true } }
    private val inputs = Array(PORTS) { HashMap<Int, IntArray>() }
    private val received = IntArray(PORTS) { delay - 1 }
    private val guestAck = IntArray(PORTS) { delay - 1 }
    private val confirmed = HashMap<Int, IntArray>()
    private var confirmedUpTo = delay - 1
    private var nextFrame = 0
    private var localUpTo = delay - 1
    private var hostAckOfMine = delay - 1
    private var lastSweep = 0

    init {
        require(delay >= 1)
        require(localPlayer in 0 until PORTS)
        active[localPlayer] = true
    }

    /** Próximo quadro a rodar. */
    fun nextFrame(): Int = synchronized(lock) { nextFrame }

    fun confirmedUpTo(): Int = synchronized(lock) { confirmedUpTo }

    fun activePlayers(): Set<Int> = synchronized(lock) { (0 until PORTS).filter { active[it] }.toSet() }

    /**
     * Antes de rodar um quadro: registra [local] (3 ints) e, se possível, escreve em [out] (12 ints)
     * as entradas confirmadas do quadro e avança. Se faltar alguém, espera até [waitMs] pela rede.
     */
    fun localFrame(local: IntArray, out: IntArray, waitMs: Long = 0): Boolean = synchronized(lock) {
        val target = nextFrame + delay
        while (localUpTo < target) {
            localUpTo++
            inputs[localPlayer][localUpTo] = local.copyOf(INTS)
        }
        if (isHost) {
            received[localPlayer] = maxOf(received[localPlayer], localUpTo)
            confirmLoop()
        }
        var row = rowFor(nextFrame)
        if (row == null && waitMs > 0) {
            val until = System.nanoTime() + waitMs * 1_000_000
            while (row == null) {
                val left = (until - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                lock.wait(left)
                row = rowFor(nextFrame)
            }
        }
        if (row == null) return false
        row.copyInto(out, 0, 0, FRAME_INTS)
        nextFrame++
        sweep()
        true
    }

    /** Quem está faltando para o próximo quadro (para "Esperando Fulano…"). */
    fun waitingFor(): Set<Int> = synchronized(lock) {
        if (rowFor(nextFrame) != null) return emptySet()
        if (!isHost) return setOf(0)
        (0 until PORTS).filter { active[it] && received[it] < nextFrame }.toSet()
    }

    // ------------------------------------------------------------------ anfitrião

    fun onGuestInputs(packet: GuestInputs) = synchronized(lock) {
        check(isHost)
        val p = packet.player
        if (p !in 0 until PORTS || !active[p] || p == localPlayer) return
        guestAck[p] = maxOf(guestAck[p], packet.ackConfirmed)
        packet.rows.forEachIndexed { i, row ->
            val f = packet.first + i
            if (f == received[p] + 1 && row.size >= INTS) {
                inputs[p][f] = row.copyOf(INTS)
                received[p] = f
            }
        }
        confirmLoop()
        lock.notifyAll()
    }

    /** O que mandar agora a um convidado: os quadros confirmados que ele ainda não tem. */
    fun hostFramesFor(player: Int): HostFrames = synchronized(lock) {
        check(isHost)
        val first = guestAck[player] + 1
        val last = minOf(confirmedUpTo, first + MAX_FRAMES_PER_PACKET - 1)
        val rows = if (last >= first) (first..last).asSequence().map { rowFor(it) }.takeWhile { it != null }.map { it!! }.toList() else emptyList()
        HostFrames(received[player], first, rows)
    }

    /** Um convidado saiu: a porta dele passa a ficar parada e o jogo segue. */
    fun removePlayer(player: Int) = synchronized(lock) {
        if (player == localPlayer || player !in 0 until PORTS) return
        active[player] = false
        confirmLoop()
        lock.notifyAll()
    }

    // ------------------------------------------------------------------ convidado

    fun guestInputs(): GuestInputs = synchronized(lock) {
        check(!isHost)
        val first = hostAckOfMine + 1
        val last = minOf(localUpTo, first + MAX_FRAMES_PER_PACKET - 1)
        val rows = if (last >= first) (first..last).asSequence().map { inputs[localPlayer][it] }.takeWhile { it != null }.map { it!! }.toList() else emptyList()
        GuestInputs(localPlayer, confirmedUpTo, first, rows)
    }

    fun onHostFrames(packet: HostFrames) = synchronized(lock) {
        check(!isHost)
        hostAckOfMine = maxOf(hostAckOfMine, packet.ackInputs)
        packet.rows.forEachIndexed { i, row ->
            val f = packet.first + i
            if (f == confirmedUpTo + 1 && row.size >= FRAME_INTS) {
                confirmed[f] = row.copyOf(FRAME_INTS)
                confirmedUpTo = f
            }
        }
        lock.notifyAll()
    }

    /**
     * O convidado carregou o estado do anfitrião tirado antes do quadro [frame]: continua dali.
     * Os quadros confirmados que já tinha continuam valendo; os anteriores não são mais pedidos.
     */
    fun applyState(frame: Int) = synchronized(lock) {
        nextFrame = frame
        if (confirmedUpTo < frame - 1) confirmedUpTo = frame - 1
        lock.notifyAll()
    }

    // ------------------------------------------------------------------ interno

    private fun rowFor(frame: Int): IntArray? = if (frame < delay) ZERO else confirmed[frame]

    private fun confirmLoop() {
        while (true) {
            val f = confirmedUpTo + 1
            for (p in 0 until PORTS) if (active[p] && received[p] < f) return
            val row = IntArray(FRAME_INTS)
            for (p in 0 until PORTS) {
                if (active[p]) inputs[p][f]?.copyInto(row, p * INTS)
            }
            confirmed[f] = row
            confirmedUpTo = f
        }
    }

    /** Limpa o que não serve mais (de tempos em tempos, para não varrer a cada quadro). */
    private fun sweep() {
        if (nextFrame - lastSweep < 300) return
        lastSweep = nextFrame
        val oldest = nextFrame - HISTORY
        confirmed.keys.removeAll { it < oldest }
        val usedUpTo = if (isHost) confirmedUpTo else hostAckOfMine
        inputs.forEach { m -> m.keys.removeAll { it <= usedUpTo } }
    }

    private companion object {
        val ZERO = IntArray(FRAME_INTS)
    }
}

/**
 * Compara, de tempos em tempos, um resumo da memória do jogo de cada celular com o do anfitrião.
 * Diferente = os jogos se separaram: o convidado pede o estado do anfitrião.
 */
class DesyncMonitor(private val interval: Int = Netplay.CHECK_INTERVAL) {
    private val mine = HashMap<Int, Long>()
    private val host = HashMap<Int, Long>()

    fun isCheckFrame(frame: Int): Boolean = frame > 0 && frame % interval == 0

    /** @return true se o resumo deste quadro diverge do do anfitrião. */
    @Synchronized
    fun onLocal(frame: Int, sum: Long): Boolean {
        mine[frame] = sum
        return compare(frame)
    }

    @Synchronized
    fun onHost(frame: Int, sum: Long): Boolean {
        host[frame] = sum
        return compare(frame)
    }

    private fun compare(frame: Int): Boolean {
        val a = mine[frame] ?: return false
        val b = host[frame] ?: return false
        mine.remove(frame)
        host.remove(frame)
        mine.keys.removeAll { it < frame }
        host.keys.removeAll { it < frame }
        return a != b
    }
}
