package com.retroplay.data.core

import com.retroplay.data.core.ApprovedCores.Verdict
import com.retroplay.domain.core.CoreError
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreTrustTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var storage: CoreStorage

    private val v1 = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()) + ByteArray(3000) { it.toByte() }
    private val v2 = v1 + byteArrayOf(1, 2, 3)
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun list(vararg approved: ByteArray, blocked: List<ByteArray> = emptyList()) = """
        {"formato": 1, "atualizado": "2026-12-13",
         "nucleos": {"snes9x2010": {"armeabi-v7a": [${approved.joinToString { """{"sha256": "${sha(it).uppercase()}", "versao": "x"}""" }}]}},
         "bloqueados": [${blocked.joinToString { "\"${sha(it)}\"" }}], "campo_novo": true}
    """.trimIndent()

    @Before
    fun setUp() {
        server.start()
        storage = CoreStorage(tmp.newFolder("cores"))
    }

    @After
    fun tearDown() = server.close()

    private fun installer(trust: ApprovedCores) = CoreInstaller(
        client = OkHttpClient(),
        storage = storage,
        urlFor = { core, abi -> server.url("/$abi/${core}_libretro_android.so.zip").toString() },
        clock = { 1L },
        trust = { trust },
    )

    private fun enqueueCore(so: ByteArray, etag: String) {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { it.putNextEntry(ZipEntry("snes9x2010_libretro_android.so")); it.write(so); it.closeEntry() }
        server.enqueue(MockResponse.Builder().body(Buffer().write(bos.toByteArray())).addHeader("ETag", "\"$etag\"").build())
    }

    @Test
    fun `decisao da lista aprovada`() {
        val a = ApprovedCores.parse(list(v1, blocked = listOf(v2)))!!
        assertEquals(Verdict.VERIFIED, a.verdict("snes9x2010", "armeabi-v7a", sha(v1), updating = true))
        assertEquals(Verdict.REJECTED, a.verdict("snes9x2010", "armeabi-v7a", sha(v2), updating = false))
        val b = ApprovedCores.parse(list(v1))!!
        // Versão nova fora da lista: atualização recusada, primeira instalação aceita sem verificação.
        assertEquals(Verdict.REJECTED, b.verdict("snes9x2010", "armeabi-v7a", sha(v2), updating = true))
        assertEquals(Verdict.UNVERIFIED, b.verdict("snes9x2010", "armeabi-v7a", sha(v2), updating = false))
        // Núcleo/ABI que a lista não conhece: nunca bloqueia.
        assertEquals(Verdict.UNVERIFIED, b.verdict("snes9x2010", "x86_64", sha(v2), updating = true))
        assertEquals(Verdict.UNVERIFIED, b.verdict("mgba", "armeabi-v7a", sha(v2), updating = true))
        // Arquivo inválido ou de formato futuro: sem lista.
        assertNull(ApprovedCores.parse("não é json"))
        assertNull(ApprovedCores.parse("""{"formato": 2}"""))
    }

    @Test
    fun `atualizacao nao aprovada mantem o nucleo atual e nao e oferecida de novo`() = runTest {
        val approved = ApprovedCores.parse(list(v1))!!
        enqueueCore(v1, "v1")
        val first = installer(approved).install("snes9x2010", "armeabi-v7a")
        assertTrue(first.verified)
        assertTrue(storage.read("snes9x2010", "armeabi-v7a")!!.verified)
        enqueueCore(v2, "v2")
        try {
            installer(approved).install("snes9x2010", "armeabi-v7a")
            fail("deveria recusar")
        } catch (e: CoreInstallException) {
            assertEquals(CoreError.UNTRUSTED, e.error)
        }
        val kept = storage.read("snes9x2010", "armeabi-v7a")!!
        assertEquals("v1", kept.version)
        assertEquals(sha(v1), kept.sha256)
        assertFalse(storage.hasPrevious("snes9x2010", "armeabi-v7a"))
        assertEquals("v2", storage.rejectedVersion("snes9x2010", "armeabi-v7a"))
        // Quando a versão entra na lista, a atualização passa.
        enqueueCore(v2, "v2")
        assertTrue(installer(ApprovedCores.parse(list(v2, v1))!!).install("snes9x2010", "armeabi-v7a").verified)
    }

    @Test
    fun `primeira instalacao fora da lista funciona sem verificacao`() = runTest {
        enqueueCore(v2, "v2")
        val c = installer(ApprovedCores.parse(list(v1))!!).install("snes9x2010", "armeabi-v7a")
        assertFalse(c.verified)
        assertNotNull(storage.read("snes9x2010", "armeabi-v7a"))
    }

    @Test
    fun `busca a lista no site com cache e sem lista quando falha`() {
        server.enqueue(MockResponse.Builder().code(404).build())
        server.enqueue(MockResponse.Builder().body(list(v1)).build())
        var now = 0L
        val trust = CoreTrust(OkHttpClient(), server.url("/nucleos.json").toString()) { now }
        assertTrue(trust.load().approved.isEmpty())
        assertEquals(setOf(sha(v1)), trust.load().approved["snes9x2010"]!!["armeabi-v7a"])
        now += 30 * 60_000L
        assertEquals(setOf(sha(v1)), trust.load().approved["snes9x2010"]!!["armeabi-v7a"])
        assertEquals(2, server.requestCount)
        assertTrue(CoreTrust(OkHttpClient(), null).load().approved.isEmpty())
    }

    private fun pinnedList(pinned: ByteArray, url: String, others: List<ByteArray> = emptyList(), blocked: List<ByteArray> = emptyList()) = """
        {"formato": 1,
         "nucleos": {"snes9x2010": {"armeabi-v7a": [{"sha256": "${sha(pinned)}", "url": "$url"}${others.joinToString("") { """, {"sha256": "${sha(it)}"}""" }}]}},
         "bloqueados": [${blocked.joinToString { "\"${sha(it)}\"" }}]}
    """.trimIndent()

    @Test
    fun `versao fixa com endereco relativo ao lado da lista e so https`() {
        val a = ApprovedCores.parse(pinnedList(v1, "nucleos/snes-v1.zip"), "https://site.exemplo/nucleos.json")!!
        assertEquals(ApprovedCores.Pin("https://site.exemplo/nucleos/snes-v1.zip", sha(v1)), a.pinned("snes9x2010", "armeabi-v7a"))
        assertNull(a.pinned("snes9x2010", "arm64-v8a"))
        // Endereço absoluto só em https; http e relativo sem base são ignorados.
        assertNull(ApprovedCores.parse(pinnedList(v1, "http://site.exemplo/x.zip"), "https://site.exemplo/nucleos.json")!!.pinned("snes9x2010", "armeabi-v7a"))
        assertNull(ApprovedCores.parse(pinnedList(v1, "nucleos/x.zip"))!!.pinned("snes9x2010", "armeabi-v7a"))
        assertEquals("https://outro.exemplo/a.zip", ApprovedCores.parse(pinnedList(v1, "https://outro.exemplo/a.zip"))!!.pinned("snes9x2010", "armeabi-v7a")!!.url)
        // Versão fixa bloqueada depois: deixa de valer.
        assertNull(ApprovedCores.parse(pinnedList(v1, "nucleos/x.zip", blocked = listOf(v1)), "https://s/n.json")!!.pinned("snes9x2010", "armeabi-v7a"))
        // A versão fixa também conta como aprovada.
        assertEquals(Verdict.VERIFIED, a.verdict("snes9x2010", "armeabi-v7a", sha(v1), updating = true))
    }

    @Test
    fun `instala a versao fixa do site e nao o buildbot`() = runTest {
        val a = ApprovedCores.parse(pinnedList(v1, "nucleos/snes-v1.zip"), server.url("/site/nucleos.json").toString())!!
        enqueueCore(v1, "ignorado")
        val c = installer(a).install("snes9x2010", "armeabi-v7a")
        assertEquals("/site/nucleos/snes-v1.zip", server.takeRequest().url.encodedPath)
        assertEquals(1, server.requestCount)
        assertTrue(c.verified)
        assertEquals(sha(v1), c.sha256)
        assertEquals("fixa-" + sha(v1).take(12), c.version)
        // Versão disponível sem ir à rede.
        assertEquals("fixa-" + sha(v1).take(12), installer(a).remoteVersion("snes9x2010", "armeabi-v7a"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `versao fixa fora do ar ou diferente cai para o buildbot`() = runTest {
        val a = ApprovedCores.parse(pinnedList(v1, "nucleos/snes-v1.zip", others = listOf(v2)), server.url("/site/nucleos.json").toString())!!
        server.enqueue(MockResponse.Builder().code(404).build())
        enqueueCore(v2, "v2")
        val c = installer(a).install("snes9x2010", "armeabi-v7a")
        assertEquals("/site/nucleos/snes-v1.zip", server.takeRequest().url.encodedPath)
        assertEquals("/armeabi-v7a/snes9x2010_libretro_android.so.zip", server.takeRequest().url.encodedPath)
        assertEquals("v2", c.version)
        assertTrue(c.verified)
        // Arquivo do site com outra impressão digital: não usa; vai ao buildbot.
        enqueueCore(v2, "trocado")
        enqueueCore(v1, "v1")
        val d = installer(a).install("snes9x2010", "armeabi-v7a")
        assertEquals(sha(v1), d.sha256)
        assertEquals("v1", d.version)
    }

    @Test
    fun `a lista publicada no site e valida`() {
        val f = listOf("../site/nucleos.json", "../../site/nucleos.json").map(::File).firstOrNull { it.isFile } ?: return
        val a = ApprovedCores.parse(f.readText())!!
        assertTrue(a.approved.getValue("snes9x2010").getValue("arm64-v8a").isNotEmpty())
    }
}
