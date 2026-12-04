package com.retroplay.domain.netplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket

/** Busca direta da sala (quando o anúncio por broadcast não chega no outro celular). */
class RoomScannerTest {
    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun sala_responde_a_pergunta_e_aparece_na_busca() {
        val port = freePort()
        val host = LobbyHost("4321", "Super Jogo", "fp-9", "snes", LobbyPlayer(0, "Ana"), port)
        try {
            val room = RoomScanner.probe("127.0.0.1", port)
            assertNotNull(room)
            assertEquals("4321", room!!.code)
            assertEquals("127.0.0.1", room.address)
            assertEquals("fp-9", room.fingerprint)
            assertEquals("Ana", room.hostName)
            // A busca em paralelo acha a sala e devolve o endereço de onde ela respondeu.
            val found = RoomScanner.scan(listOf("127.0.0.1"), port, connectTimeoutMs = 200, readTimeoutMs = 500)
            assertEquals(listOf("127.0.0.1" to "4321"), found.map { it.address to it.code })
            // A pergunta não ocupa vaga: a sala continua só com o anfitrião.
            assertEquals(1, host.players.value.size)
        } finally {
            host.close()
        }
    }

    @Test
    fun endereco_sem_sala_nao_trava() {
        assertNull(RoomScanner.probe("127.0.0.1", freePort(), connectTimeoutMs = 200))
    }

    @Test
    fun vizinhos_da_rede_sem_o_proprio_aparelho() {
        val me = InetAddress.getByName("192.168.0.23") as Inet4Address
        val list = RoomScanner.candidates(listOf(me to 24))
        assertEquals(253, list.size)
        assertEquals("192.168.0.1", list.first())
        assertTrue("192.168.0.23" !in list)
        assertTrue("192.168.0.254" in list)
    }

    @Test
    fun wifi_vem_antes_e_dados_moveis_ficam_de_fora() {
        assertTrue(BeaconSender.lanPriority("wlan0") < BeaconSender.lanPriority("ap0"))
        assertTrue(BeaconSender.lanPriority("swlan0") < BeaconSender.lanPriority("eth0"))
        listOf("rmnet_data0", "ccmni1", "tun0", "dummy0", "v4-rmnet").forEach { assertEquals(it, 9, BeaconSender.lanPriority(it)) }
    }
}
