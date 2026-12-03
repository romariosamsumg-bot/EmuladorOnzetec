package com.retroplay.domain.netplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Netplay simulado: vários "celulares" com um emulador de brinquedo (o estado é um resumo de todas
 * as entradas aplicadas) e uma rede que perde, atrasa, duplica e embaralha pacotes.
 * Se o lockstep estiver certo, todos passam exatamente pelos mesmos estados.
 */
class LockstepEngineTest {

    private class Peer(val engine: LockstepEngine, val rng: Random, val speed: Double) {
        var state = 17L
        val history = HashMap<Int, Long>()
        val out = IntArray(Netplay.FRAME_INTS)
        var stalls = 0

        fun tick(): Boolean {
            if (rng.nextDouble() > speed) return false
            val local = intArrayOf(rng.nextInt(0, 1 shl 16), rng.nextInt(), rng.nextInt())
            val frame = engine.nextFrame()
            if (!engine.localFrame(local, out)) { stalls++; return false }
            state = step(state, out)
            history[frame + 1] = state
            return true
        }

        companion object {
            fun step(state: Long, inputs: IntArray): Long {
                var h = state * 1_099_511_628_211L
                inputs.forEach { h = (h xor it.toLong()) * 1_099_511_628_211L }
                return h
            }
        }
    }

    private class Net(val rng: Random, val loss: Double, val maxDelay: Int) {
        private data class Pending(val at: Int, val deliver: () -> Unit)
        private val queue = mutableListOf<Pending>()
        var now = 0

        fun send(deliver: () -> Unit) {
            if (rng.nextDouble() < loss) return
            queue += Pending(now + rng.nextInt(0, maxDelay + 1), deliver)
            if (rng.nextDouble() < 0.05) queue += Pending(now + rng.nextInt(0, maxDelay + 1), deliver)
        }

        fun deliverDue() {
            val due = queue.filter { it.at <= now }.shuffled(rng)
            queue.removeAll(due.toSet())
            due.forEach { it.deliver() }
        }
    }

    private fun simulate(players: Int, delay: Int, loss: Double, maxDelay: Int, ticks: Int, seed: Int): List<Peer> {
        val rng = Random(seed)
        val ids = (0 until players).toList()
        val peers = ids.map { p ->
            Peer(LockstepEngine(isHost = p == 0, localPlayer = p, players = ids, delay = delay), Random(seed * 31 + p), speed = if (p == 0) 1.0 else 0.97)
        }
        val net = Net(rng, loss, maxDelay)
        val host = peers[0].engine
        fun hostSendTo(p: Int) {
            val frames = host.hostFramesFor(p)
            val bytes = PacketCodec.encodeHost(7, frames)
            net.send { (PacketCodec.decode(bytes) as PacketCodec.Decoded.Host).let { peers[p].engine.onHostFrames(it.frames) } }
        }
        repeat(ticks) {
            net.now++
            net.deliverDue()
            peers.forEach { it.tick() }
            peers.drop(1).forEach { g ->
                val bytes = PacketCodec.encodeGuest(7, g.engine.guestInputs())
                net.send {
                    val d = PacketCodec.decode(bytes) as PacketCodec.Decoded.Guest
                    host.onGuestInputs(d.inputs)
                    hostSendTo(d.inputs.player)
                }
            }
            (1 until players).forEach { hostSendTo(it) }
        }
        return peers
    }

    private fun assertSameHistory(peers: List<Peer>, minFrames: Int) {
        val common = peers.minOf { it.history.keys.maxOrNull() ?: 0 }
        assertTrue("só chegou ao quadro $common", common >= minFrames)
        for (f in 1..common) {
            val expected = peers[0].history[f]
            peers.forEach { assertEquals("quadro $f", expected, it.history[f]) }
        }
    }

    @Test
    fun twoPlayersPerfectNetwork() {
        val peers = simulate(players = 2, delay = 3, loss = 0.0, maxDelay = 1, ticks = 2_000, seed = 1)
        assertSameHistory(peers, minFrames = 1_800)
    }

    @Test
    fun fourPlayersLossyJitteryNetworkStayInSync() {
        val peers = simulate(players = 4, delay = 4, loss = 0.25, maxDelay = 3, ticks = 3_000, seed = 2)
        assertSameHistory(peers, minFrames = 1_000)
    }

    @Test
    fun manySeedsStayInSync() {
        for (seed in 10..30) {
            val peers = simulate(players = 3, delay = 3, loss = 0.15, maxDelay = 2, ticks = 800, seed = seed)
            assertSameHistory(peers, minFrames = 200)
        }
    }

    @Test
    fun firstFramesRunWithoutTheNetwork() {
        val e = LockstepEngine(isHost = false, localPlayer = 1, players = listOf(0, 1), delay = 3)
        val out = IntArray(Netplay.FRAME_INTS) { 9 }
        repeat(3) { assertTrue(e.localFrame(intArrayOf(1, 0, 0), out)) }
        assertArrayEquals(IntArray(Netplay.FRAME_INTS), out)
        assertFalse(e.localFrame(intArrayOf(1, 0, 0), out))
        assertEquals(setOf(0), e.waitingFor())
    }

    @Test
    fun localInputLandsOnItsPortAfterTheDelay() {
        val host = LockstepEngine(isHost = true, localPlayer = 0, players = listOf(0, 1), delay = 2)
        val guest = LockstepEngine(isHost = false, localPlayer = 1, players = listOf(0, 1), delay = 2)
        val out = IntArray(Netplay.FRAME_INTS)
        val hostOut = IntArray(Netplay.FRAME_INTS)
        // Quadro 0: o anfitrião aperta 0x10 e o convidado 0x20; valem no quadro 2.
        host.localFrame(intArrayOf(0x10, 0, 0), hostOut)
        guest.localFrame(intArrayOf(0x20, 5, 6), out)
        host.onGuestInputs(guest.guestInputs())
        guest.onHostFrames(host.hostFramesFor(1))
        host.localFrame(intArrayOf(0, 0, 0), hostOut)
        guest.localFrame(intArrayOf(0, 0, 0), out)
        host.onGuestInputs(guest.guestInputs())
        guest.onHostFrames(host.hostFramesFor(1))
        assertTrue(host.localFrame(intArrayOf(0, 0, 0), hostOut))
        assertTrue(guest.localFrame(intArrayOf(0, 0, 0), out))
        assertArrayEquals(hostOut, out)
        assertEquals(0x10, out[0])
        assertEquals(0x20, out[Netplay.INTS])
        assertEquals(5, out[Netplay.INTS + 1])
        assertEquals(6, out[Netplay.INTS + 2])
    }

    @Test
    fun hostKeepsGoingWhenAGuestLeaves() {
        val host = LockstepEngine(isHost = true, localPlayer = 0, players = listOf(0, 1), delay = 2)
        val out = IntArray(Netplay.FRAME_INTS)
        repeat(2) { assertTrue(host.localFrame(intArrayOf(0, 0, 0), out)) }
        assertFalse(host.localFrame(intArrayOf(0, 0, 0), out))
        assertEquals(setOf(1), host.waitingFor())
        host.removePlayer(1)
        assertTrue(host.localFrame(intArrayOf(0, 0, 0), out))
        assertEquals(setOf(0), host.activePlayers())
    }

    @Test
    fun guestResyncsFromHostState() {
        // Os dois jogam; o convidado "se separa" (estado corrompido), detecta no resumo e carrega o do anfitrião.
        val ids = listOf(0, 1)
        val host = Peer(LockstepEngine(true, 0, ids, 3), Random(5), 1.0)
        val guest = Peer(LockstepEngine(false, 1, ids, 3), Random(6), 1.0)
        val monitor = DesyncMonitor(interval = 60)
        var hostSnapshot: Pair<Int, Long>? = null
        var resynced = false
        repeat(1_000) { tick ->
            if (tick == 100) guest.state = guest.state xor 0x5555
            val hf = host.engine.nextFrame()
            val hostRan = host.tick()
            if (hostRan && monitor.isCheckFrame(hf)) {
                monitor.onHost(hf, host.history[hf] ?: 0)
                hostSnapshot = hf to (host.history[hf] ?: 0)
            }
            val gf = guest.engine.nextFrame()
            val guestRan = guest.tick()
            if (guestRan && monitor.isCheckFrame(gf)) {
                if (monitor.onLocal(gf, guest.history[gf] ?: 0) && !resynced) {
                    // "Estado do anfitrião": volta ao quadro dele e segue.
                    val (f, s) = hostSnapshot!!
                    guest.state = s
                    guest.engine.applyState(f)
                    resynced = true
                }
            }
            host.engine.onGuestInputs(guest.engine.guestInputs())
            guest.engine.onHostFrames(host.engine.hostFramesFor(1))
        }
        assertTrue("ressincronizou", resynced)
        val last = minOf(host.history.keys.max(), guest.history.keys.max())
        assertTrue("chegou a $last", last > 600)
        assertEquals("estado no quadro $last", host.history[last], guest.history[last])
    }

    @Test
    fun inputDelayGrowsWithLatency() {
        assertEquals(Netplay.MIN_DELAY, Netplay.inputDelayFor(5))
        assertTrue(Netplay.inputDelayFor(60) > Netplay.inputDelayFor(10))
        assertEquals(Netplay.MAX_DELAY, Netplay.inputDelayFor(1_000))
    }
}
