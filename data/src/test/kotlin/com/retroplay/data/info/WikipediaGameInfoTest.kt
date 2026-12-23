package com.retroplay.data.info

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WikipediaGameInfoTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun page(i: Int, title: String, text: String, extra: String = "") =
        """{"index":$i,"title":"$title","extract":"$text","fullurl":"https://pt.wikipedia.org/wiki/$i"$extra}"""
    private fun pages(vararg p: String) = """{"query":{"pages":[${p.joinToString(",")}]}}"""
    private fun ok(body: String) = MockResponse.Builder().body(body).build()
    private fun busy(seconds: Int) = MockResponse.Builder().code(429).setHeader("Retry-After", "$seconds").build()
    private fun info(server: MockWebServer, langs: List<String> = listOf("pt"), gate: WikiGate = WikiGate(OkHttpClient())) =
        WikipediaGameInfo(gate, tmp.root, { langs }, { server.url("/$it").toString() })
    private fun article(title: String, text: String, i: Int = 1) = WikiArticle(title, text, null, i, null)

    private val mario = page(2, "Super Mario World", "Super Mario World é um jogo eletrônico de plataforma desenvolvido pela Nintendo para o Super Nintendo.")

    @Test
    fun acha_o_artigo_do_jogo_e_guarda_em_cache() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(ok(pages(mario, page(1, "Super Mario World (filme)", "Super Mario World é um filme de animação baseado no jogo de mesmo nome."))))
            val info = info(server)
            val s = info.summary("Super Mario World (USA)", "Super Nintendo")!!
            assertEquals("Wikipédia", s.source)
            assertTrue(s.text.startsWith("Super Mario World é um jogo"))
            assertEquals("https://pt.wikipedia.org/wiki/2", s.url)
            val sent = server.takeRequest()
            assertEquals("Super Mario World Super Nintendo", sent.url.queryParameter("gsrsearch"))
            // Identificado pelo site do app: sem contato, a Wikipédia só aceita 10 consultas por minuto.
            assertEquals("OnzetecGames/1.0 (https://onzetecgames.pages.dev/)", sent.headers["User-Agent"])
            // Uma consulta só; na segunda vez, nenhuma.
            assertEquals(s, info.summary("Super Mario World (USA)", "Super Nintendo"))
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun sem_artigo_de_jogo_ou_sem_internet_nao_inventa() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(ok(pages(page(1, "Outra Coisa", "Outra Coisa é um filme brasileiro de comédia lançado em 1990."))))
            assertNull(info(server).summary("Jogo Obscuro", "Arcade"))
        }
        // Servidor fora do ar: null e nada gravado (tenta de novo depois).
        val offline = WikipediaGameInfo(WikiGate(OkHttpClient()), tmp.newFolder("o"), { listOf("pt") }, { "http://127.0.0.1:1/" })
        assertNull(offline.summary("Sonic", "Mega Drive"))
        assertEquals(0, tmp.root.resolve("o").listFiles()!!.size)
        assertEquals("Final Fantasy VII", WikipediaGameInfo.cleanTitle("Final Fantasy VII (Disco 2)"))
    }

    @Test
    fun pelo_artigo_em_ingles_chega_a_versao_em_portugues() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(ok(pages(page(1, "Sonic the Hedgehog", "Sonic the Hedgehog é uma franquia de jogos eletrônicos de plataforma criada pela Sega."))))
            server.enqueue(ok(pages(page(1, "Sonic the Hedgehog (1991 video game)", "Sonic the Hedgehog is a 1991 platform game developed by Sonic Team for the Sega Genesis.",
                ""","langlinks":[{"lang":"pt","title":"Sonic the Hedgehog (jogo eletrônico de 1991)"}]"""))))
            server.enqueue(ok(pages(page(1, "Sonic the Hedgehog (jogo eletrônico de 1991)", "Sonic the Hedgehog é um jogo eletrônico de plataforma de 1991 desenvolvido pela Sonic Team."))))
            val s = info(server, listOf("pt", "en")).summary("Sonic The Hedgehog", "Mega Drive")!!
            assertEquals("Wikipédia", s.source)
            assertTrue(s.text, s.text.startsWith("Sonic the Hedgehog é um jogo eletrônico"))
            repeat(2) { server.takeRequest() }
            val last = server.takeRequest().url
            assertEquals("/pt/w/api.php", last.encodedPath)
            assertEquals("Sonic the Hedgehog (jogo eletrônico de 1991)", last.queryParameter("titles"))
        }
    }

    @Test
    fun nunca_pega_o_texto_da_serie_nem_de_outro_numero() {
        fun pick(title: String, console: String, vararg a: WikiArticle) = WikiArticle.pick(a.toList(), title, console)?.title
        // Respostas de verdade da Wikipédia (dez/2026).
        val serieDk = article("Donkey Kong", "Donkey Kong é uma série de jogos eletrônicos e franquia de mídia criada por Shigeru Miyamoto.")
        val dk1 = article("Donkey Kong Country", "Donkey Kong Country é um jogo eletrônico de plataforma de 1994 desenvolvido pela Rare.", 3)
        val dk3 = article("Donkey Kong Country 3: Dixie Kong's Double Trouble!", "Donkey Kong Country 3 é um jogo eletrônico de plataforma da Rare.", 2)
        val dk3en = article("Donkey Kong Country 3", "Donkey Kong Country 3: Dixie Kong's Double Trouble! is a 1996 platform game developed by Rare.", 2)
        val title = "Donkey Kong Country 3 - Dixie Kong's Double Trouble!"
        assertEquals(dk3.title, pick(title, "Super Nintendo", serieDk, dk3, dk1))
        assertEquals(dk3en.title, pick(title, "Super Nintendo", dk1, dk3en))
        assertNull(pick(title, "Super Nintendo", serieDk, dk1))
        assertNull(pick("Metal Slug 3", "Arcade", article("Metal Slug", "Metal Slug é uma série de jogos de tiro estilo plataforma desenvolvido pela SNK.")))
        assertNull(pick("Sonic The Hedgehog", "Mega Drive",
            article("Sonic the Hedgehog", "Sonic the Hedgehog is a video game series and media franchise created by Yuji Naka."),
            article("Sonic the Hedgehog (character)", "Sonic the Hedgehog is the title character of the video game franchise."),
            article("Sonic the Hedgehog 2", "Sonic the Hedgehog 2 is a 1992 platform game for the Sega Genesis.")))
        // Subtítulo sem número: "Castlevania" e "Castlevania: Symphony of the Night" são jogos diferentes.
        assertNull(pick("Castlevania - Symphony of the Night", "PlayStation", article("Castlevania (1986 video game)", "Castlevania is a 1986 platform game by Konami.")))
        // "é um jogo da série…" é um jogo.
        assertEquals("Final Fight 3", pick("Final Fight 3", "Super Nintendo", article("Final Fight 3", "Final Fight 3 é um jogo da série Final Fight, lançado para o Super Nintendo.")))
        assertEquals("Pokémon FireRed and LeafGreen", pick("Pokemon - FireRed Version", "Game Boy Advance",
            article("Pokémon FireRed and LeafGreen", "Pokémon FireRed and LeafGreen are 2004 role-playing video games for the Game Boy Advance.")))
        // Mesmo nome em dois consoles: o texto do console certo.
        assertEquals("Disney's Aladdin (Virgin Games video game)", pick("Aladdin", "Mega Drive",
            article("Disney's Aladdin (Capcom video game)", "Disney's Aladdin is a 1993 platform game developed by Capcom for the Super NES.", 1),
            article("Disney's Aladdin (Virgin Games video game)", "Disney's Aladdin is a 1993 platform game developed by Virgin Games for the Sega Genesis.", 2)))
    }

    @Test
    fun texto_limpo_e_curto() {
        assertEquals("Mega Man é um jogo da Capcom.", WikiArticle.intro("Mega Man (ロックマン, Rokkuman)  é um jogo da Capcom.\n"))
        val long = WikiArticle.intro("Uma frase qualquer sobre o jogo. ".repeat(60))
        assertTrue(long.length <= 900 && long.endsWith("."))
    }

    @Test
    fun quando_pedem_para_esperar_espera_e_consegue() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(busy(13))
            server.enqueue(ok(pages(mario)))
            var now = 0L
            val gate = WikiGate(OkHttpClient(), { now }, { now += it })
            assertTrue(info(server, gate = gate).summary("Super Mario World", "Super Nintendo") != null)
            assertEquals(13_000L, now)
            // Sem vaga nunca: desiste sem gravar "não tem".
            repeat(4) { server.enqueue(busy(1)) }
            assertNull(info(server, gate = gate).summary("Super Metroid", "Super Nintendo"))
            assertEquals(1, tmp.root.listFiles()!!.count { it.extension == "json" })
        }
    }

    @Test
    fun a_busca_de_segundo_plano_cede_a_vez_a_ficha_aberta() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("tela").headersDelay(400, java.util.concurrent.TimeUnit.MILLISECONDS).build())
            server.enqueue(ok("fundo"))
            val gate = WikiGate(OkHttpClient(), pause = { kotlinx.coroutines.delay(minOf(it, 50)) })
            val screen = async(kotlinx.coroutines.Dispatchers.IO) { gate.get(server.url("/tela").toString().toHttpUrl()) }
            val quiet = async(QuietLookup + kotlinx.coroutines.Dispatchers.IO) { gate.get(server.url("/fundo").toString().toHttpUrl()) }
            assertEquals("tela", screen.await())
            assertEquals("fundo", quiet.await())
            assertEquals("/tela", server.takeRequest().url.encodedPath)
            assertEquals("/fundo", server.takeRequest().url.encodedPath)
        }
    }
}
