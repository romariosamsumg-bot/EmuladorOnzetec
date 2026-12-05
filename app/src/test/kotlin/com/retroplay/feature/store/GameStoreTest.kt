package com.retroplay.feature.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.retroplay.data.dat.DatDatabase
import com.retroplay.data.scan.FileAccess
import com.retroplay.data.transfer.TransferDestination
import com.retroplay.domain.library.RomIdentifier
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.fakes.FakeLibraryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class GameStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var root: File
    private var free = Long.MAX_VALUE

    // Um "jogo" de teste qualquer (cabeçalho iNES + zeros), criado aqui: nenhum jogo real.
    private val rom = byteArrayOf(0x4E, 0x45, 0x53, 0x1A, 1, 1) + ByteArray(16 * 1024 + 8 * 1024)
    private val sha = MessageDigest.getInstance("SHA-256").digest(rom).joinToString("") { "%02x".format(it) }

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        root = tmp.newFolder("Jogos")
    }

    @After
    fun tearDown() = server.close()

    private fun store(): HttpGameStore {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val destination = TransferDestination(
            root = { root },
            folderFor = { SystemRegistry.byId(it)!!.displayName },
            biosFolder = "BIOS",
            identifier = RomIdentifier(SystemRegistry, DatDatabase(context)),
            files = FileAccess(context.contentResolver),
            catalog = SystemRegistry,
            freeSpace = { free },
        )
        return HttpGameStore(OkHttpClient(), StoreConfig(server.url("/data/jogos.json").toString()), destination, FakeLibraryRepository(), SystemRegistry, context, com.retroplay.fakes.InMemorySettings())
    }

    private fun entry(sha256: String = sha, size: Long = rom.size.toLong()) = StoreEntry(
        id = "nes/Teste.nes", title = "Teste", system = SystemId("nes"), year = null, author = "Teste", license = "Teste",
        source = "https://exemplo.test", description = null, coverUrl = null, fileUrl = server.url("/jogos/Teste.nes").toString(),
        fileName = "Teste.nes", sizeBytes = size, sha256 = sha256,
    )

    private fun finished(store: GameStore, id: String): DownloadState = runBlocking {
        withTimeout(10_000) {
            store.downloads.first { val s = it[id]; s is DownloadState.Done || s is DownloadState.Failed }[id]!!
        }
    }

    @Test
    fun baixa_confere_e_coloca_na_pasta_do_console() {
        server.enqueue(MockResponse.Builder().body(Buffer().write(rom)).build())
        val store = store()
        store.download(entry())
        assertEquals(DownloadState.Done, finished(store, "nes/Teste.nes"))
        val saved = File(root, "Nintendinho/Teste.nes")
        assertTrue(saved.isFile)
        assertEquals(rom.size.toLong(), saved.length())
        // Nada de arquivo temporário sobrando.
        assertTrue(File(root, TransferDestination.TEMP_DIR).listFiles().orEmpty().isEmpty())
    }

    @Test
    fun arquivo_diferente_do_catalogo_e_apagado() {
        server.enqueue(MockResponse.Builder().body(Buffer().write(rom)).build())
        val store = store()
        store.download(entry(sha256 = "0".repeat(64)))
        assertEquals(DownloadState.Failed(DownloadState.Reason.CORRUPT), finished(store, "nes/Teste.nes"))
        assertFalse(File(root, "Nintendinho/Teste.nes").exists())
        assertTrue(File(root, TransferDestination.TEMP_DIR).listFiles().orEmpty().isEmpty())
    }

    @Test
    fun sem_espaco_nem_comeca() {
        free = 1024
        val store = store()
        store.download(entry())
        assertEquals(DownloadState.Failed(DownloadState.Reason.NO_SPACE), finished(store, "nes/Teste.nes"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun erro_no_servidor_avisa_falha_de_rede() {
        server.enqueue(MockResponse.Builder().code(404).build())
        val store = store()
        store.download(entry())
        assertEquals(DownloadState.Failed(DownloadState.Reason.NETWORK), finished(store, "nes/Teste.nes"))
    }

    @Test
    fun catalogo_vazio_e_catalogo_fora_do_ar() {
        server.enqueue(MockResponse.Builder().body("""{"jogos":[]}""").build())
        val store = store()
        store.refresh()
        val ready = runBlocking { withTimeout(10_000) { store.catalog.first { it !is StoreCatalogState.Loading } } }
        assertEquals(StoreCatalogState.Ready(emptyList()), ready)

        server.enqueue(MockResponse.Builder().code(500).build())
        val other = store()
        other.refresh()
        val error = runBlocking { withTimeout(10_000) { other.catalog.first { it !is StoreCatalogState.Loading } } }
        assertEquals(StoreCatalogState.Error, error)
    }
}
