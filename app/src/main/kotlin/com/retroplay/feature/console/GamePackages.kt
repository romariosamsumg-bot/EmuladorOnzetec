package com.retroplay.feature.console

import java.io.*
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.zhanghai.android.libarchive.Archive as Arc
import me.zhanghai.android.libarchive.ArchiveEntry as Entry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/** Uma transação por pacote. O scanner só vê o diretório depois da extração completa. */
internal class GamePackages(private val allowed: Set<String>) {
    companion object {
        val types = setOf("zip","7z","rar","rar5","tar","tgz","gz")
        private val lock = Mutex()
        private const val MB = 1048576L
        private const val MAX = 48L * 1024 * MB
        private fun checkSpace(dir: File, bytes: Long) {
            if (dir.usableSpace < bytes + 96 * MB) throw IOException("ENOSPC")
        }
    }

    suspend fun install(root: File, name: String, source: () -> InputStream?, status: (String)->Unit,
                        hint: String? = null, knownSize: Long = 0, download: File? = null,
                        progress: (OpeningProgress)->Unit = {}): List<File> = withContext(Dispatchers.IO) {
        lock.withLock {
            require(name.isNotBlank() && !name.startsWith('.') && name.none { it == '/' || it == '\\' || it.isISOControl() })
            require(knownSize <= MAX)
            val parent = root.apply { mkdirs() }.parentFile!!
            if (download == null) checkSpace(parent,knownSize.coerceAtLeast(0))
            val tmp = Files.createTempDirectory(parent.toPath(),"import-").toFile()
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val src = File(tmp,name)
                val buf = ByteArray(256*1024)
                var bytes = 0L
                status("Lendo $name…")
                progress(OpeningProgress(OpeningStep.COPY,name,0,knownSize))
                // Só um arquivo temporário já verificado pela loja pode ser movido aqui.
                val moved = download?.renameTo(src) == true
                if (!moved) checkSpace(parent,knownSize.coerceAtLeast(0))
                DigestInputStream(if (moved) src.inputStream() else source() ?: throw IOException(),digest).use { input ->
                    (if (moved) null else src.outputStream()).use { out ->
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (bytes / (8*MB) != (bytes+n)/(8*MB)) {
                                checkSpace(parent,8*MB)
                                status("Lendo $name • "+((bytes+n)/MB)+" MB")
                            }
                            bytes += n
                            require(bytes <= MAX)
                            out?.write(buf,0,n)
                            if (bytes == knownSize || bytes / MB != (bytes-n) / MB)
                                progress(OpeningProgress(OpeningStep.COPY,name,bytes,knownSize))
                        }
                    }
                }
                require(bytes > 0)
                val key = digest.digest().joinToString("") { "%02x".format(it) }
                val target = File(root,"pack-$key")
                val previous = File(target,".index")
                if (previous.isFile) {
                    val records = previous.readLines()
                    val valid = records.mapNotNull {
                        val f = File(target,it.substringAfter('\t'))
                        f.takeIf { _ -> f.canonicalPath.startsWith(target.canonicalPath + "/") && f.isFile && f.length() == it.substringBefore('\t').toLongOrNull() }
                    }
                    if (valid.isNotEmpty() && valid.size == records.size) return@withLock valid
                }
                val output = File(tmp,".games").apply { mkdir() }
                val base = if (hint == null) output else File(output,hint).apply { mkdir() }
                val tx = Extraction(base,buf,status,currentCoroutineContext(),progress)
                tx.unpack(src,0)
                val paths = tx.games.sortedBy { when(it.extension.lowercase()) {
                    "m3u" -> 0; "cue" -> 1; "bin" -> 3; else -> 2
                } }.map { it.relativeTo(output).path }
                if (paths.isEmpty()) return@withLock emptyList()
                File(output,".index").printWriter().use { out ->
                    paths.forEach { out.println(File(output,it).length().toString()+"\t"+it) }
                    if (out.checkError()) throw IOException("ENOSPC")
                }
                ensureActive()
                // Uma instalação editada pelo usuário nunca é apagada.
                val dest = if (target.exists()) File(root,"pack-"+java.util.UUID.randomUUID()) else target
                if (!output.renameTo(dest)) throw IOException("Falha ao concluir pacote")
                paths.map { File(dest,it) }
            } finally { tmp.deleteRecursively() }
        }
    }

    private inner class Extraction(val base: File, val buffer: ByteArray, val status: (String)->Unit,
                                   val ctx: kotlin.coroutines.CoroutineContext, val progress: (OpeningProgress)->Unit) {
        val games = mutableListOf<File>()
        var total = 0L
        var entries = 0
        var sets = 0

        @Suppress("DEPRECATION")
        fun unpack(src: File, depth: Int) {
            require(depth <= 3 && ++sets <= 1024)
            val dir = File(base,"set-$sets").apply { check(mkdir()) }
            val files = mutableListOf<File>()
            var chip = false
            val type = src.extension.lowercase()
            status("Extraindo "+src.name+"…")
            progress(OpeningProgress(OpeningStep.EXTRACT,src.name))
            fun member(raw: String, size: Long, crc: Long = -1, read: (ByteArray)->Int) {
                ctx.ensureActive()
                require(++entries <= 12000 && raw.length <= 1024 && raw.none { it.isISOControl() })
                val parts = raw.replace('\\','/').split('/').filter { it != "." }
                require(parts.isNotEmpty() && parts.none { it.isBlank() || it == ".." || ':' in it })
                val ext = parts.last().substringAfterLast('.',"").lowercase()
                if (size != 0L && ext !in setOf("txt","pdf","jpg","png","nfo","html","xml","exe","apk","md","doc","ini","json","mp3","webp","url","gif","jpg","jpeg") && parts.none { it.startsWith(".") || it == "__MACOSX" }) chip = true
                if (parts.any { it.startsWith(".") || it == "__MACOSX" } ||
                    (ext !in types && ext !in allowed && ext !in setOf("wav","sub","sbi","ape","flac","img"))) return
                require(parts.size <= (if (base.name == ".games") 5 else 4))
                require(size <= MAX-total)
                checkSpace(base,size.coerceAtLeast(0))
                val f = File(dir,parts.joinToString("/"))
                f.parentFile!!.mkdirs()
                require(f.createNewFile())
                val checksum = CRC32()
                var written = 0L
                progress(OpeningProgress(OpeningStep.EXTRACT,f.name,0,size))
                f.outputStream().use { out ->
                    while (true) {
                        ctx.ensureActive()
                        val n = read(buffer)
                        if (n <= 0) break
                        require(n <= MAX-total)
                        if (total/(8*MB) != (total+n)/(8*MB)) {
                            checkSpace(base,8*MB)
                            status("Extraindo "+f.name+" • "+((written+n)/MB)+" MB"+
                                if (size > 0) " de "+(size/MB)+" MB" else "")
                        }
                        total += n
                        written += n
                        if (crc >= 0) checksum.update(buffer,0,n)
                        out.write(buffer,0,n)
                        if (written == size || written / MB != (written-n) / MB)
                            progress(OpeningProgress(OpeningStep.EXTRACT,f.name,written,size))
                    }
                }
                require((size < 0 || written == size) && (crc < 0 || checksum.value == crc))
                if (written > 0) files.add(f) else f.delete()
            }
            when (type) {
                "zip" -> (try { ZipFile(src) } catch (_: ZipException) {
                    ZipFile(src,charset("CP437"))
                }).use { zip ->
                    require(zip.size() <= 12000)
                    for (e in zip.entries()) if (!e.isDirectory)
                        zip.getInputStream(e).use { input -> member(e.name,e.size,e.crc) { input.read(it) } }
                }
                "7z" -> SevenZFile.builder().setFile(src).setMaxMemoryLimitKiB(128*1024).get().use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (!e.isDirectory) member(e.name,e.size) { zip.read(it,0,it.size) }
                    }
                }
                "rar","rar5" -> {
                    val arc = Arc.readNew()
                    try {
                        Arc.readSupportFormatRar(arc)
                        Arc.readSupportFormatRar5(arc)
                        Arc.readOpenFileName(arc,src.path.toByteArray(),131072L)
                        while (true) {
                            val e = Arc.readNextHeader(arc)
                            if (e == 0L) break
                            if (Entry.filetype(e) != Entry.AE_IFREG) continue
                            require(!Entry.isEncrypted(e))
                            val path = Entry.pathnameUtf8(e) ?: Entry.pathname(e)?.decodeToString() ?: continue
                            member(path,Entry.size(e)) { val b = ByteBuffer.wrap(it); Arc.readData(arc,b); b.position() }
                        }
                    } finally { Arc.readFree(arc) }
                }
                "tar","tgz","gz" -> src.inputStream().buffered().use { stream ->
                    (if (type == "tar") stream else GZIPInputStream(stream)).use { input ->
                        if (type == "gz" && !src.name.endsWith(".tar.gz",true)) {
                            member(src.nameWithoutExtension,-1) { input.read(it) }
                        } else TarArchiveInputStream(input).use { tar ->
                            while (true) {
                                val e = tar.nextTarEntry ?: break
                                if (e.isFile && !e.isLink && !e.isSymbolicLink) member(e.name,e.size) { tar.read(it) }
                            }
                        }
                    }
                }
            }
            // Conservar o nome e o conjunto de chips que o núcleo Arcade abre diretamente.
            if (type in setOf("zip","7z") && type in allowed && chip && files.none { it.extension.lowercase() in (allowed+types)-"bin" }) {
                dir.deleteRecursively()
                dir.mkdir()
                val intact = File(dir,src.name)
                check(src.renameTo(intact))
                games.add(intact)
                return
            }
            files.forEach { f ->
                when (f.extension.lowercase()) {
                    in types -> { unpack(f,depth+1); f.delete() }
                    in allowed -> games.add(f)
                }
            }
        }
    }
}
