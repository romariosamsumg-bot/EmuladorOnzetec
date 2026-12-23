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
    fun notificationGroupsTwoDownloadsAndCancelsOnlyOne() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = org.robolectric.Robolectric.buildService(StoreDownloadService::class.java).get()
        val engine = store()
        service.engine = engine
        val manager = service.getSystemService(android.app.NotificationManager::class.java)
        manager.createNotificationChannel(android.app.NotificationChannel("store_downloads", "Downloads", android.app.NotificationManager.IMPORTANCE_LOW))
        val first = entry()
        val second = first.copy(id = "nes/Segundo.nes", title = "Segundo", fileName = "Segundo.nes")
        repeat(2) {
            server.enqueue(MockResponse.Builder().bodyDelay(1, java.util.concurrent.TimeUnit.SECONDS).body(Buffer().write(rom)).build())
        }
        fun add(e: StoreEntry) = service.onStartCommand(android.content.Intent(context, StoreDownloadService::class.java).putExtra("entry", e), 0, 1)
        add(first)
        add(second)
        val children = manager.activeNotifications.filter { it.id == 4201 }
        assertEquals(setOf(first.id, second.id), children.map { it.tag }.toSet())
        assertTrue(children.all { it.notification.extras.getInt(android.app.Notification.EXTRA_PROGRESS_MAX) == 100 })
        val cancel = children.first { it.tag == first.id }.notification.actions.single().actionIntent
        service.onStartCommand(org.robolectric.Shadows.shadowOf(cancel).savedIntent, 0, 2)
        assertFalse(engine.downloads.value.containsKey(first.id))
        assertEquals(DownloadState.Done, finished(engine, second.id))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        val completed = manager.activeNotifications.single { it.tag == second.id && it.id == 4202 }
        val tap = org.robolectric.Shadows.shadowOf(completed.notification.contentIntent).savedIntent
        assertTrue(tap.getStringExtra("installedPath")!!.endsWith("/Segundo.nes"))
        assertFalse(manager.activeNotifications.any { it.tag == first.id })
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
    fun pacote_guardado_com_outro_nome_e_lembrado() {
        val zip = java.io.ByteArrayOutputStream().also { bytes ->
            java.util.zip.ZipOutputStream(bytes).use { it.putNextEntry(java.util.zip.ZipEntry("Outro nome.nes")); it.write(rom); it.closeEntry() }
        }.toByteArray()
        server.enqueue(MockResponse.Builder().body(Buffer().write(zip)).build())
        val hash = MessageDigest.getInstance("SHA-256").digest(zip).joinToString("") { "%02x".format(it) }
        val e = entry(hash, zip.size.toLong()).copy(id = "nes/Teste.zip", fileName = "Teste.zip")
        val store = store()
        store.download(e)
        assertEquals(DownloadState.Done, finished(store, e.id))
        val place = File(store.installed.value.getValue(e.id))
        assertTrue(place.path, place.isFile)
        // Depois de reabrir o app a loja ainda sabe onde está.
        assertEquals(place.path, store().installed.value[e.id])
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
        // Exercita a falha sem catálogo em cache antes de criar um catálogo válido.
        val context = ApplicationProvider.getApplicationContext<Context>()
        android.util.AtomicFile(File(context.cacheDir, "store-catalog.json")).delete()
        server.enqueue(MockResponse.Builder().code(500).build())
        val other = store()
        other.refresh()
        val error = runBlocking { withTimeout(10_000) { other.catalog.first { it !is StoreCatalogState.Loading } } }
        assertEquals(StoreCatalogState.Error, error)

        server.enqueue(MockResponse.Builder().body("""{"jogos":[]}""").build())
        val store = store()
        store.refresh()
        val ready = runBlocking { withTimeout(10_000) { store.catalog.first { it !is StoreCatalogState.Loading } } }
        assertEquals(StoreCatalogState.Ready(emptyList()), ready)
    }
}
