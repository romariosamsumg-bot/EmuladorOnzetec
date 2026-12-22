package com.retroplay.feature.game.cheats

import com.retroplay.domain.cheats.Cheat
import okhttp3.OkHttpClient
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.URLDecoder

class CheatStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val files = mutableMapOf<String, String>()
    private var down = false

    @After
    fun stop() = server.close()

    private fun store(): CheatStore {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (down) return MockResponse.Builder().code(503).build()
                val path = URLDecoder.decode(request.url.encodedPath.removePrefix("/"), "UTF-8")
                return files[path]?.let { MockResponse.Builder().body(it).build() } ?: MockResponse.Builder().code(404).build()
            }
        }
        server.start()
        val base = server.url("/").toString()
        return CheatStore(
            OkHttpClient(), tmp.root,
            fileUrl = { folder, name -> base + java.net.URLEncoder.encode("raw/$folder/$name.cht", "UTF-8") },
            listUrl = { folder -> base + java.net.URLEncoder.encode("list/$folder", "UTF-8") },
        )
    }

    private val cht = "cheats = 1\ncheat0_desc = \"Vidas infinitas\"\ncheat0_code = \"7E0DBE:63\"\ncheat0_enable = false\n"

    @Test
    fun baixa_pelo_nome_oficial_e_guarda_no_aparelho() {
        files["raw/SNES/Super Mario World (USA).cht"] = cht
        val s = store()
        assertNull(s.local("snes", "smw"))
        val list = s.download("snes", "SNES", "smw", "Super Mario World (USA)", "Super Mario World", "smw.sfc")
        assertEquals(listOf(Cheat("Vidas infinitas", "7E0DBE:63")), list)
        assertEquals(list, s.local("snes", "smw"))
        s.save("snes", "smw", list.map { it.copy(enabled = true) })
        assertTrue(s.local("snes", "smw")!!.single().enabled)
    }

    @Test
    fun sem_o_nome_exato_procura_na_lista_da_pasta() {
        files["list/PS1"] = """[{"name":"Crash Bandicoot (USA) (Rev 1).cht"},{"name":"Spyro (USA).cht"}]"""
        files["raw/PS1/Crash Bandicoot (USA) (Rev 1).cht"] = cht
        val list = store().download("psx", "PS1", "crash", "Crash Bandicoot (USA)", "Crash Bandicoot", "crash.cue")
        assertEquals(1, list.size)
    }

    @Test
    fun jogo_sem_codigos_fica_com_lista_vazia_e_sem_internet_avisa() {
        val s = store()
        assertEquals(emptyList<Cheat>(), s.download("nes", "NES", "x", null, "Jogo Caseiro", "x.nes"))
        assertEquals(emptyList<Cheat>(), s.local("nes", "x")) // já procurado: não é "não baixado"
        down = true
        val error = runCatching { s.download("nes", "NES", "y", null, "Outro", "y.nes") }.exceptionOrNull()
        assertTrue(error is IOException)
        assertNull(s.local("nes", "y"))
    }
}
