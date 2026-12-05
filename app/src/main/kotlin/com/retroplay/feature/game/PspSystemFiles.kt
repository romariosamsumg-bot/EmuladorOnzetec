package com.retroplay.feature.game

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Arquivos de sistema do PPSSPP (fontes e atlas da interface do PSP, livres, do próprio PPSSPP):
 * o núcleo procura em `<system>/PPSSPP`. Baixados do buildbot do libretro uma vez (~10 MB).
 * Não são BIOS: o PSP não precisa de BIOS.
 */
object PspSystemFiles {
    const val URL = "https://buildbot.libretro.com/assets/system/PPSSPP.zip"
    private const val MARKER = "ppge_atlas.zim"

    fun present(systemDir: File) = File(systemDir, "PPSSPP/$MARKER").isFile

    /** Baixa e extrai em `<system>/PPSSPP`. true = prontos. */
    suspend fun ensure(systemDir: File, client: OkHttpClient): Boolean = withContext(Dispatchers.IO) {
        if (present(systemDir)) return@withContext true
        val tmp = File(systemDir, ".PPSSPP.tmp").apply { deleteRecursively(); mkdirs() }
        runCatching {
            client.newCall(Request.Builder().url(URL).build()).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                extract(ZipInputStream(resp.body.byteStream()), tmp)
            }
            val src = File(tmp, "PPSSPP")
            check(File(src, MARKER).isFile) { "pacote sem $MARKER" }
            val dst = File(systemDir, "PPSSPP")
            dst.deleteRecursively()
            check(src.renameTo(dst)) { "não deu para mover" }
        }.also { tmp.deleteRecursively() }.isSuccess && present(systemDir)
    }

    /** Extrai sem deixar nomes saírem da pasta de destino. */
    internal fun extract(zip: ZipInputStream, dest: File) {
        val root = dest.canonicalFile
        zip.use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val out = File(root, e.name).canonicalFile
                require(out.path.startsWith(root.path + File.separator)) { "caminho inválido: ${e.name}" }
                if (e.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { z.copyTo(it) }
                }
            }
        }
    }
}
