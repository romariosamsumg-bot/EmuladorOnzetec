package com.retroplay.domain.netplay

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** Sala e partida com conexões de verdade (no próprio computador: 127.0.0.1). */
class NetplayNetworkTest {

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun controlMessagesSurviveSpecialCharacters() {
        val m = ControlMessage.of("JOIN", "name" to "Ana\tMaria=1%\n", "n" to 3)
        val back = ControlMessage.decode(m.encode())!!
        assertEquals(m, back)
        assertEquals(3, back.int("n"))
    }

    @Test
    fun packetsRoundTripAndRejectGarbage() {
        val g = GuestInputs(2, 40, 41, listOf(intArrayOf(1, -2, 3), intArrayOf(4, 5, Int.MIN_VALUE)))
        val dg = PacketCodec.decode(PacketCodec.encodeGuest(9, g)) as PacketCodec.Decoded.Guest
        assertEquals(9, dg.session)
        assertEquals(g.first, dg.inputs.first)
        assertArrayEquals(g.rows[1], dg.inputs.rows[1])
        val h = HostFrames(7, 8, listOf(IntArray(Netplay.FRAME_INTS) { it * 3 }))
        val dh = PacketCodec.decode(PacketCodec.encodeHost(9, h)) as PacketCodec.Decoded.Host
        assertArrayEquals(h.rows[0], dh.frames.rows[0])
        assertNull(PacketCodec.decode(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun lobbyJoinRejectAndStart() = runBlocking {
        val port = freePort()
        val host = LobbyHost("1234", "Super Jogo", "fp-1", "snes", LobbyPlayer(0, "Ana", "laranja", "a1"), port)
        val bob = LobbyClient("127.0.0.1", LobbyPlayer(-1, "Bia", "azul", "a2"), "fp-1", port)
        val wrong = LobbyClient("127.0.0.1", LobbyPlayer(-1, "Caio"), "outro-jogo", port)
        withTimeout(5_000) {
            assertEquals(LobbyClientState.Joined(1), bob.state.first { it is LobbyClientState.Joined })
            assertEquals(LobbyClientState.Rejected(RejectReason.DIFFERENT_GAME, "Super Jogo", "snes", "fp-1"), wrong.state.first { it is LobbyClientState.Rejected })
            bob.players.first { list -> list.map { it.name } == listOf("Ana", "Bia") }
            host.players.first { list -> list.any { it.index == 1 && it.rttMs != null } }
        }
        val start = host.start(Random(3))!!
        val started = withTimeout(5_000) { bob.state.first { it is LobbyClientState.Started } } as LobbyClientState.Started
        assertEquals(1, started.index)
        assertEquals(start.session, started.start.session)
        assertEquals(start.delay, started.start.delay)
        assertTrue(start.delay >= Netplay.MIN_DELAY)
        bob.close(); wrong.close(); host.close()
    }

    @Test
    fun twoPlayersOverRealSocketsStayInSync() {
        val port = freePort()
        val ids = listOf(0, 1)
        val delay = 3
        val hostEngine = LockstepEngine(true, 0, ids, delay)
        val guestEngine = LockstepEngine(false, 1, ids, delay)
        val connected = CountDownLatch(1)
        val host = HostLink(55, hostEngine, setOf(1), object : NetplayEvents {
            override fun onPlayerConnected(player: Int) = connected.countDown()
        }, port)
        val guestState = ConcurrentHashMap<Int, ByteArray>()
        val checks = ConcurrentHashMap<Int, Long>()
        val guest = GuestLink(55, guestEngine, "127.0.0.1", object : NetplayEvents {
            override fun onState(frame: Int, data: ByteArray) { guestState[frame] = data }
            override fun onHostChecksum(frame: Int, sum: Long) { checks[frame] = sum }
        }, port)
        assertTrue(connected.await(10, TimeUnit.SECONDS))
        host.sendState(listOf(1), 1, ByteArray(300_000) { (it % 251).toByte() })
        host.sendChecksum(120, 42L)

        val frames = 600
        fun run(engine: LockstepEngine, link: NetplayLink, seed: Int): LongArray {
            val rng = Random(seed)
            val states = LongArray(frames)
            var s = 1L
            val out = IntArray(Netplay.FRAME_INTS)
            var f = 0
            val deadline = System.currentTimeMillis() + 20_000
            while (f < frames && System.currentTimeMillis() < deadline) {
                val local = intArrayOf(rng.nextInt(), rng.nextInt(), rng.nextInt())
                if (engine.localFrame(local, out, waitMs = 4)) {
                    out.forEach { s = (s xor it.toLong()) * 1_099_511_628_211L }
                    states[f++] = s
                }
                link.pump()
            }
            return states
        }
        var guestStates = LongArray(0)
        val t = thread { guestStates = run(guestEngine, guest, 2) }
        val hostStates = run(hostEngine, host, 1)
        t.join(25_000)
        assertEquals(frames, hostEngine.nextFrame())
        assertEquals(frames, guestEngine.nextFrame())
        assertArrayEquals(hostStates, guestStates)
        assertEquals(300_000, guestState[1]?.size)
        assertEquals(42L, checks[120])
        guest.close(); host.close()
    }
}
