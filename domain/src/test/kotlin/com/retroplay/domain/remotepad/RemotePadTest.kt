package com.retroplay.domain.remotepad

import com.retroplay.domain.system.RetroPadButton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class RemotePadTest {

    private val closing = ArrayList<AutoCloseable>()

    @After
    fun tearDown() = closing.reversed().forEach { runCatching { it.close() } }

    private fun <T : AutoCloseable> T.closeLater(): T = also { closing += it }

    private fun waitFor(timeoutMs: Long = 5_000, what: String = "", check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("tempo esgotado: $what")
            Thread.sleep(10)
        }
    }

    private class Recorder : RemotePadServer.Listener {
        val connected = CopyOnWriteArrayList<RemotePhone>()
        val disconnected = CopyOnWriteArrayList<RemotePhone>()
        val inputs = CopyOnWriteArrayList<Pair<Int, RemoteInput>>()
        override fun onConnected(phone: RemotePhone) { connected += phone }
        override fun onDisconnected(phone: RemotePhone) { disconnected += phone }
        override fun onInput(phone: RemotePhone, input: RemoteInput) { inputs += phone.slot to input }
        val keys = CopyOnWriteArrayList<MenuKey>()
        val texts = CopyOnWriteArrayList<String>()
        override fun onKey(phone: RemotePhone, key: MenuKey) { keys += key }
        override fun onText(phone: RemotePhone, text: String) { texts += text }
        fun last(slot: Int) = inputs.lastOrNull { it.first == slot }?.second
    }

    private fun server(rec: Recorder, game: TvGame = TvGame()) =
        RemotePadServer("TV da Sala", game, rec, controlPort = 0, inputPort = 0, beacon = false).closeLater().also { s ->
            waitFor(what = "portas") { s.localControlPort > 0 && s.localInputPort > 0 }
        }

    private fun client(s: RemotePadServer, id: String, name: String = id) =
        RemotePadClient("127.0.0.1", s.localControlPort, id, name).closeLater()

    @Test
    fun `pacote de entrada vai e volta igual e recusa lixo`() {
        val input = RemoteInput(setOf(RetroPadButton.A, RetroPadButton.START, RetroPadButton.R3), dx = -1, dy = 1, lx = 0.5f, ly = -1f, rx = 0.25f, ry = 0f, menu = true)
        val bytes = RemoteInputCodec.encode(77, 9, input)
        assertEquals(RemoteInputCodec.SIZE, bytes.size)
        val back = RemoteInputCodec.decode(bytes)!!
        assertEquals(77, back.token)
        assertEquals(9, back.seq)
        assertEquals(input.buttons, back.input.buttons)
        assertEquals(-1, back.input.dx)
        assertEquals(1, back.input.dy)
        assertEquals(0.5f, back.input.lx, 0.001f)
        assertEquals(-1f, back.input.ly, 0.001f)
        assertTrue(back.input.menu)
        assertNull(RemoteInputCodec.decode(ByteArray(24)))
        assertNull(RemoteInputCodec.decode(bytes, 10))
        assertEquals(2, RemotePad.signal(20))
        assertEquals(1, RemotePad.signal(60))
        assertEquals(0, RemotePad.signal(200))
    }

    @Test
    fun `celular conecta, manda botoes e acompanha o jogo e o jogador`() {
        val rec = Recorder()
        val s = server(rec, TvGame("snes", "Jogo"))
        val c = client(s, "cel-1", "Moto G")
        waitFor(what = "conectar") { c.state.value is RemoteClientState.Connected }
        val st = c.state.value as RemoteClientState.Connected
        assertEquals("TV da Sala", st.tvName)
        assertEquals(1, st.player)
        assertEquals(TvGame("snes", "Jogo"), st.game)
        assertEquals("Moto G", rec.connected.single().name)

        c.send(RemoteInput(setOf(RetroPadButton.B), dx = 1))
        waitFor(what = "entrada") { rec.last(0)?.buttons == setOf(RetroPadButton.B) }
        assertEquals(1, rec.last(0)!!.dx)

        s.setGame(TvGame("n64", "Outro"))
        s.setPlayer(0, 3)
        waitFor(what = "jogo e jogador") {
            (c.state.value as? RemoteClientState.Connected)?.let { it.game.system == "n64" && it.player == 3 } == true
        }
        waitFor(what = "ping") { (c.state.value as? RemoteClientState.Connected)?.rttMs != null }

        // O anúncio responde a quem pergunta direto (busca na rede).
        val info = TvFinder.probe("127.0.0.1", s.localControlPort)
        assertNotNull(info)
        assertEquals("TV da Sala", info!!.name)
        assertEquals("n64", info.system)
        assertEquals(1, info.phones)
    }

    @Test
    fun `quinto celular e recusado e quem volta fica com a mesma vaga`() {
        val rec = Recorder()
        val s = server(rec)
        val phones = (1..4).map { client(s, "cel-$it") }
        waitFor(what = "4 conectados") { phones.all { it.state.value is RemoteClientState.Connected } }
        assertEquals(listOf(0, 1, 2, 3), s.phones.map { it.slot })
        val fifth = client(s, "cel-5")
        waitFor(what = "recusa") { fifth.state.value == RemoteClientState.Rejected(RemoteReject.FULL) }
        fifth.close() // senão ele tenta de novo e pode pegar a vaga que vai abrir

        // O segundo celular cai e volta: mesma vaga (mesmo jogador).
        val before = (phones[1].state.value as RemoteClientState.Connected).player
        phones[1].close()
        waitFor(what = "saiu") { rec.disconnected.any { it.id == "cel-2" } }
        val back = client(s, "cel-2")
        waitFor(what = "voltou") { back.state.value is RemoteClientState.Connected }
        assertEquals(before, (back.state.value as RemoteClientState.Connected).player)
    }

    @Test
    fun `sair ou ficar calado solta os botoes`() {
        val rec = Recorder()
        val s = server(rec)
        val c = client(s, "cel-1")
        waitFor(what = "conectar") { c.state.value is RemoteClientState.Connected }
        c.send(RemoteInput(setOf(RetroPadButton.A)))
        waitFor(what = "apertou") { rec.last(0)?.buttons == setOf(RetroPadButton.A) }
        c.close()
        waitFor(what = "soltou") { rec.last(0)?.idle == true }
        waitFor(what = "desconectou") { rec.disconnected.isNotEmpty() }
    }

    @Test
    fun `so o que mudou vai ao jogo e o menu navega pelas bordas`() {
        val a = RemoteInput(setOf(RetroPadButton.B), dx = 1)
        val b = RemoteInput(setOf(RetroPadButton.A), dx = 1, lx = 0.5f)
        assertEquals(
            listOf(PadEvent.Key(RetroPadButton.A, true), PadEvent.Key(RetroPadButton.B, false), PadEvent.Axis(Stick.LEFT, 0.5f, 0f)),
            RemoteInputDiff.events(a, b),
        )
        assertEquals(emptyList<PadEvent>(), RemoteInputDiff.events(b, b))
        assertEquals(listOf(PadEvent.Axis(Stick.DPAD, 0f, 0f), PadEvent.Axis(Stick.LEFT, 0f, 0f)), RemoteInputDiff.events(b.copy(buttons = emptySet()), RemoteInput()))

        val start = RemoteInput(setOf(RetroPadButton.START))
        val both = RemoteInput(setOf(RetroPadButton.START, RetroPadButton.SELECT))
        assertTrue(RemoteInputDiff.opensMenu(start, both))
        assertTrue(!RemoteInputDiff.opensMenu(both, both))
        assertTrue(RemoteInputDiff.opensMenu(RemoteInput(), RemoteInput(menu = true)))

        assertEquals(listOf(MenuKey.RIGHT to true, MenuKey.OK to true), RemoteInputDiff.menuKeys(RemoteInput(), a))
        assertEquals(listOf(MenuKey.OK to false, MenuKey.BACK to true), RemoteInputDiff.menuKeys(a, b))
    }

    @Test
    fun `controle remoto, teclado, vibracao e DualShock passam pela conexao`() {
        val rec = Recorder()
        val s = server(rec, TvGame("psx", "Gran Turismo", dualShock = true))
        assertTrue(s.info().dualShock)
        val c = client(s, "cel-1")
        waitFor(what = "conectar") { c.state.value is RemoteClientState.Connected }
        assertTrue((c.state.value as RemoteClientState.Connected).game.dualShock)

        c.sendKey(MenuKey.DOWN)
        c.sendKey(MenuKey.OK)
        c.sendText("mario\tkart")
        c.sendKey(MenuKey.DELETE)
        waitFor(what = "teclas") { rec.keys.size == 3 && rec.texts.size == 1 }
        assertEquals(listOf(MenuKey.DOWN, MenuKey.OK, MenuKey.DELETE), rec.keys.toList())
        assertEquals("mario\tkart", rec.texts.single())

        s.rumble(0, 0.8f)
        waitFor(what = "vibrar") { c.rumble.value > 0.7f }
        s.rumble(0, 0f)
        waitFor(what = "parar") { c.rumble.value == 0f }

        // Desligou o DualShock no menu do jogo: o celular fica sabendo.
        s.setGame(TvGame("psx", "Gran Turismo", dualShock = false))
        waitFor(what = "comum") { (c.state.value as? RemoteClientState.Connected)?.game?.dualShock == false }
    }

    @Test
    fun `TV que trocou de endereco - o celular vai para o novo`() {
        val rec = Recorder()
        val old = server(rec)
        val c = RemotePadClient("127.0.0.1", old.localControlPort, "cel-1", "cel-1").closeLater()
        waitFor(what = "conectar") { c.state.value is RemoteClientState.Connected }
        val moved = server(rec, TvGame("snes", "Zelda"))
        old.close()
        c.retarget("127.0.0.1", moved.localControlPort)
        waitFor(what = "novo endereço") { (c.state.value as? RemoteClientState.Connected)?.game?.system == "snes" }
    }

    @Test
    fun `link do QR, endereco digitado e teclado letra por letra`() {
        val link = RemotePad.link("192.168.0.20", 45720, "TV da Sala & Cia")
        val tv = RemotePad.parseLink(link)!!
        assertEquals("192.168.0.20", tv.address)
        assertEquals(45720, tv.port)
        assertEquals("TV da Sala & Cia", tv.name)
        assertNull(RemotePad.parseLink("https://exemplo.com/?a=1.2.3.4"))
        assertNull(RemotePad.parseLink("onzetec://tv?a=999.1.1.1"))

        assertTrue(RemotePad.validAddress("10.0.0.5"))
        assertTrue(!RemotePad.validAddress("10.0.0"))
        assertTrue(!RemotePad.validAddress("10.0.0.256"))
        assertTrue(!RemotePad.validAddress("a.b.c.d"))

        assertEquals(0 to "mar", TypingDiff.of("", "mar"))
        assertEquals(0 to "io", TypingDiff.of("mar", "mario"))
        assertEquals(2 to "", TypingDiff.of("mario", "mar"))
        assertEquals(1 to "a", TypingDiff.of("mario", "maria"))

        val info = TvInfo("1.2.3.4", "TV", "psx", "GT", 1, RemotePad.PROTOCOL, 45720, dualShock = true)
        assertEquals(info, TvInfo.from("1.2.3.4", info.toMessage()))
    }
}
