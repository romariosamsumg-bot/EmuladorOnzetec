package com.retroplay.data.rom

import com.retroplay.core.common.readUpTo
import com.retroplay.data.scan.FileAccess
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Arquivo que precisa ficar na mesma pasta do jogo (ex.: romset "pai" de um clone de Neo Geo). */
data class RomCompanion(val uri: String, val fileName: String)

/** Erros ao preparar um arquivo de jogo para o núcleo. */
class RomPrepareException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { NOT_FOUND, CORRUPTED, NO_ROM_INSIDE, NO_SPACE }
}

/**
 * Entrega ao núcleo um caminho de arquivo que ele consiga abrir:
 * - arquivo comum no armazenamento: usado como está;
 * - .zip/.7z de console doméstico: extrai a ROM para um cache temporário (snes9x e
 *   genesis_plus_gx não leem compactados);
 * - romsets de arcade (Neo Geo): NUNCA são extraídos nem alterados; só copiados para o
 *   cache se vierem de um pendrive/SAF (o núcleo precisa de um caminho de arquivo);
 * - arquivos do seletor do sistema (content://) são copiados para o cache.
 */
class RomPreparer(
    private val cacheDir: File,
    private val files: FileAccess? = null,
    private val freeSpace: (File) -> Long = { it.usableSpace },
) {

    fun prepare(rom: File, acceptedExtensions: Set<String>, extractArchives: Boolean = true): File =
        prepare(rom.absolutePath, rom.name, acceptedExtensions, extractArchives)

    fun prepare(uri: String, fileName: String, acceptedExtensions: Set<String>, extractArchives: Boolean = true): File {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val outDir = File(cacheDir, "rom-run").apply { mkdirs() }
        val local: File = if (FileAccess.needsCopy(uri)) {
            // Copia do pendrive/SAF para o cache (o núcleo precisa de um caminho de arquivo).
            outDir.listFiles()?.forEach { it.delete() }
            val dest = File(outDir, safeName(fileName))
            copy(open(uri), dest)
            dest
        } else {
            File(uri).also { if (!it.isFile) throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado: $fileName") }
        }
        if (!extractArchives || ext !in setOf("zip", "7z")) return local
        val romExts = acceptedExtensions - setOf("zip", "7z")
        return try {
            if (ext == "zip") extractZip(local, romExts, outDir) else extract7z(local, romExts, outDir)
        } catch (e: RomPrepareException) {
            throw e
        } catch (e: ZipException) {
            throw RomPrepareException(RomPrepareException.Reason.CORRUPTED, "Arquivo $fileName corrompido", e)
        } catch (e: IOException) {
            throw RomPrepareException(RomPrepareException.Reason.CORRUPTED, "Falha ao ler $fileName", e)
        }
    }

    private fun extractZip(zipFile: File, romExts: Set<String>, outDir: File): File = ZipFile(zipFile).use { zip ->
        val entry = zip.entries().asSequence().filter { !it.isDirectory }
            .filter { it.name.substringAfterLast('.', "").lowercase() in romExts }
            .maxByOrNull { it.size }
            ?: throw RomPrepareException(RomPrepareException.Reason.NO_ROM_INSIDE, "Nenhuma ROM compatível dentro de ${zipFile.name}")
        checkSpace(outDir, entry.size)
        val out = File(outDir, safeName(entry.name))
        clean(outDir, keep = zipFile)
        zip.getInputStream(entry).use { copy(it, out) }
        out
    }

    private fun extract7z(file: File, romExts: Set<String>, outDir: File): File =
        @Suppress("DEPRECATION")
        SevenZFile(file).use { sz ->
            val entry = sz.entries.filter { !it.isDirectory }
                .filter { it.name.substringAfterLast('.', "").lowercase() in romExts }
                .maxByOrNull { it.size }
                ?: throw RomPrepareException(RomPrepareException.Reason.NO_ROM_INSIDE, "Nenhuma ROM compatível dentro de ${file.name}")
            checkSpace(outDir, entry.size)
            val out = File(outDir, safeName(entry.name))
            clean(outDir, keep = file)
            sz.getInputStream(entry).use { copy(it, out) }
            out
        }

    private fun open(uri: String): InputStream = try {
        (files ?: error("FileAccess necessário para content://")).openStream(uri)
    } catch (e: FileNotFoundException) {
        throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado", e)
    } catch (e: SecurityException) {
        throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Sem permissão para ler o arquivo", e)
    }

    private fun copy(input: InputStream, dest: File) {
        try {
            input.use { i -> dest.outputStream().use { i.copyTo(it, 256 * 1024) } }
        } catch (e: IOException) {
            dest.delete()
            if (e.message?.contains("ENOSPC") == true) throw RomPrepareException(RomPrepareException.Reason.NO_SPACE, "Sem espaço", e)
            throw RomPrepareException(RomPrepareException.Reason.CORRUPTED, "Falha ao copiar", e)
        }
    }

    private fun checkSpace(dir: File, size: Long) {
        if (size > 0 && freeSpace(dir) < size * 2) {
            throw RomPrepareException(RomPrepareException.Reason.NO_SPACE, "Sem espaço para extrair")
        }
    }

    /** Só um jogo roda por vez: limpa extrações anteriores (menos o próprio arquivo de origem). */
    private fun clean(dir: File, keep: File) {
        dir.listFiles()?.filter { it.canonicalPath != keep.canonicalPath }?.forEach { it.delete() }
    }

    /**
     * Romset de arcade: o FBNeo procura os romsets "pai" na mesma pasta do jogo. Se o jogo e
     * os companheiros já estão juntos numa pasta comum, nada muda. Senão, monta uma pasta no
     * cache com links simbólicos (arquivos comuns, sem cópia) ou cópias (pendrive/SAF).
     * Nunca extrai nem altera os .zip.
     */
    fun prepareArcade(uri: String, fileName: String, companions: List<RomCompanion> = emptyList()): File {
        val all = listOf(RomCompanion(uri, fileName)) + companions
        if (all.none { FileAccess.needsCopy(it.uri) }) {
            val main = File(uri)
            if (!main.isFile) throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado: $fileName")
            if (companions.all { File(it.uri).parentFile?.canonicalPath == main.parentFile?.canonicalPath }) return main
        }
        val outDir = File(cacheDir, "rom-run").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        all.forEach { stage(it.uri, File(outDir, safeName(it.fileName))) }
        return File(outDir, safeName(fileName))
    }

    /**
     * Deixa a BIOS onde o FBNeo procura: <system>/fbneo/neogeo.zip (o romset pode estar em
     * outra pasta, ou ter sido copiado do pendrive).
     */
    fun stageBios(uri: String, systemDir: File, fileName: String = "neogeo.zip"): File {
        val dest = File(systemDir, "fbneo/" + safeName(fileName))
        dest.parentFile?.mkdirs()
        val src = File(uri)
        val upToDate = !FileAccess.needsCopy(uri) && java.nio.file.Files.isSymbolicLink(dest.toPath()) &&
            runCatching { java.nio.file.Files.readSymbolicLink(dest.toPath()).toFile().canonicalPath == src.canonicalPath }.getOrDefault(false)
        if (!upToDate) {
            java.nio.file.Files.deleteIfExists(dest.toPath())
            stage(uri, dest)
        }
        return dest
    }

    /**
     * Disco (.cue/.m3u/.chd/.pbp/.iso): no armazenamento da TV, o núcleo abre direto (e acha as
     * trilhas .bin e os outros discos ao lado). De pendrive/SAF/rede, copia para o cache o
     * arquivo e tudo que ele cita (trilhas do .cue, discos do .m3u e as trilhas deles).
     */
    fun prepareDisc(uri: String, fileName: String): File {
        if (!FileAccess.needsCopy(uri)) {
            return File(uri).also { if (!it.isFile) throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado: $fileName") }
        }
        val access = files ?: error("FileAccess necessário para content://")
        val outDir = File(cacheDir, "rom-run").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        val pending = ArrayDeque(listOf(uri to fileName))
        val done = HashSet<String>()
        while (pending.isNotEmpty()) {
            val (u, name) = pending.removeFirst()
            if (!done.add(name.lowercase())) continue
            val dest = File(outDir, safeName(name))
            copy(open(u), dest)
            val refs = when (name.substringAfterLast('.').lowercase()) {
                "m3u" -> com.retroplay.domain.library.DiscImages.m3uEntries(dest.readText())
                "cue" -> com.retroplay.domain.library.DiscImages.cueFiles(dest.readText())
                else -> emptyList()
            }
            refs.forEach { pending += access.sibling(uri, it) to it }
        }
        return File(outDir, safeName(fileName))
    }

    /**
     * Disco dentro de .zip/.7z: extrai uma vez para uma pasta do app e reaproveita nas próximas
     * vezes (enquanto o compactado não mudar). Guarda só os [keep] discos mais recentes, para não
     * encher a TV. Vários discos sem .m3u: cria o .m3u (o menu ganha "Trocar disco").
     * @param onProgress fração extraída (0..1)
     */
    fun prepareDiscArchive(uri: String, fileName: String, sourceSize: Long, keep: Int = 2, refresh: Boolean = false, onProgress: (Float) -> Unit = {}): File {
        val root = File(cacheDir, DISC_CACHE).apply { mkdirs() }
        val stem = safeName(fileName.substringBeforeLast('.'))
        val dir = File(root, stem.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "disco")
        val stamp = File(dir, STAMP)
        // Um novo download pode ter o mesmo tamanho. Confira também a origem e as trilhas extraídas.
        val modified = if (FileAccess.needsCopy(uri)) 0L else File(uri).lastModified()
        fun signature(): String = buildString {
            append("2|$uri|$sourceSize|$modified")
            dir.listFiles().orEmpty().filter { it.isFile && it.name != STAMP }.sortedBy { it.name }
                .forEach { append("\n${it.name.length}:${it.name}|${it.length()}") }
        }
        if (!refresh && stamp.isFile && runCatching { stamp.readText() == signature() }.getOrDefault(false)) {
            runCatching { mainDisc(dir) }.getOrNull()?.let { stamp.setLastModified(System.currentTimeMillis()); return it }
        }
        // Abre espaço: apaga as extrações mais antigas (fica com keep-1 além desta).
        root.listFiles()?.filter { it.isDirectory && it != dir }?.sortedByDescending { File(it, STAMP).lastModified() }
            ?.drop(keep - 1)?.forEach { it.deleteRecursively() }
        dir.deleteRecursively()
        dir.mkdirs()
        val ext = fileName.substringAfterLast('.').lowercase()
        try {
            if (ext == "7z") extractAll7z(uri, dir, onProgress) else extractAllZip(uri, dir, onProgress)
            val main = mainDisc(dir) ?: throw RomPrepareException(RomPrepareException.Reason.NO_ROM_INSIDE, "Nenhum disco dentro de $fileName")
            stamp.writeText(signature())
            return main
        } catch (e: RomPrepareException) {
            dir.deleteRecursively(); throw e
        } catch (e: IOException) {
            dir.deleteRecursively()
            if (e.message?.contains("ENOSPC") == true) throw RomPrepareException(RomPrepareException.Reason.NO_SPACE, "Sem espaço", e)
            throw RomPrepareException(RomPrepareException.Reason.CORRUPTED, "Falha ao extrair $fileName", e)
        }
    }

    private fun discTarget(dir: File, path: String): File {
        val name = safeName(path)
        val out = File(dir, name)
        if (name in setOf(".", "..", STAMP) || (out.exists() && out.extension.lowercase() in
                setOf("bin","cue","iso","chd","m3u","img","cso","zso","pbp","wav","sub","sbi"))) {
            throw IOException("Arquivo de disco ambíguo: $name")
        }
        return out
    }

    /** O arquivo a abrir na pasta extraída; vários discos sem .m3u: cria um. */
    private fun mainDisc(dir: File): File? {
        val names = dir.listFiles()?.filter { it.isFile && it.name != STAMP }?.map { it.name }.orEmpty()
        names.filter { it.endsWith(".cue", true) }.forEach { CueTracks.repair(File(dir, it)) }
        val rawTracks = names.filter { com.retroplay.domain.library.DiscImages.isRawTrack(it, File(dir, it).length()) }
        val main = com.retroplay.domain.library.DiscImages.mainDiscEntry(names, rawTracks) ?: return null
        if (!main.lowercase().endsWith(".m3u")) {
            val ext = main.substringAfterLast('.').lowercase()
            val discs = names.filter { it.lowercase().endsWith(".$ext") }
                .sortedWith(compareBy({ com.retroplay.domain.library.DiscImages.discNumber(it) ?: 0 }, { it.lowercase() }))
            if (discs.size > 1) {
                val m3u = File(dir, "discos.m3u")
                m3u.writeText(discs.joinToString("\n", postfix = "\n"))
                return m3u
            }
        }
        return File(dir, main)
    }

    private fun extractAllZip(uri: String, dir: File, onProgress: (Float) -> Unit) {
        val total = if (!FileAccess.needsCopy(uri)) runCatching { ZipFile(File(uri), java.nio.charset.Charset.forName("CP437")).use { z -> z.entries().asSequence().sumOf { maxOf(it.size, 0L) } } }.getOrDefault(0L) else 0L
        if (total > 0) checkSpace(dir, total / 2 + 1)
        var done = 0L
        val input = if (FileAccess.needsCopy(uri)) open(uri) else File(uri).also { if (!it.isFile) throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado") }.inputStream()
        java.util.zip.ZipInputStream(input.buffered(256 * 1024), java.nio.charset.Charset.forName("CP437")).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.isDirectory) continue
                val out = discTarget(dir, e.name)
                out.outputStream().use { o ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = zin.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        }
    }

    private fun extractAll7z(uri: String, dir: File, onProgress: (Float) -> Unit) {
        val access = files
        val channel = if (!FileAccess.needsCopy(uri)) java.nio.file.Files.newByteChannel(File(uri).toPath())
        else (access ?: error("FileAccess necessário para content://")).openChannel(uri)
        @Suppress("DEPRECATION")
        SevenZFile(channel).use { sz ->
            val entries = sz.entries.filter { !it.isDirectory }
            val total = entries.sumOf { maxOf(it.size, 0L) }
            if (total > 0) checkSpace(dir, total / 2 + 1)
            var done = 0L
            for (e in entries) {
                val out = discTarget(dir, e.name)
                sz.getInputStream(e).use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                        }
                    }
                }
                if (e.size >= 0 && out.length() != e.size) throw IOException("Disco incompleto")
            }
        }
    }

    /**
     * BIOS do PlayStation: o PCSX ReARMed procura "scph5501.bin" (e outras) na pasta do sistema.
     * Link simbólico para arquivos comuns; cópia para pendrive/SAF.
     */
    fun stageSystemFile(uri: String, systemDir: File, fileName: String): File {
        val dest = File(systemDir, safeName(fileName))
        val src = File(uri)
        val upToDate = !FileAccess.needsCopy(uri) && java.nio.file.Files.isSymbolicLink(dest.toPath()) &&
            runCatching { java.nio.file.Files.readSymbolicLink(dest.toPath()).toFile().canonicalPath == src.canonicalPath }.getOrDefault(false)
        if (!upToDate) {
            java.nio.file.Files.deleteIfExists(dest.toPath())
            stage(uri, dest)
        }
        return dest
    }

    /** Tamanho descompactado dos romsets (o FBNeo carrega tudo na RAM). */
    fun uncompressedBytes(files: List<File>): Long = files.sumOf { f ->
        runCatching {
            when (f.extension.lowercase()) {
                "zip" -> ZipFile(f).use { z -> z.entries().asSequence().sumOf { maxOf(it.size, 0L) } }
                "7z" -> @Suppress("DEPRECATION") SevenZFile(f).use { z -> z.entries.sumOf { maxOf(it.size, 0L) } }
                else -> f.length()
            }
        }.getOrDefault(f.length())
    }

    /** Arquivo comum: link simbólico (sem gastar espaço); pendrive/SAF ou falha do link: cópia. */
    private fun stage(uri: String, dest: File) {
        if (!FileAccess.needsCopy(uri)) {
            val src = File(uri)
            if (!src.isFile) throw RomPrepareException(RomPrepareException.Reason.NOT_FOUND, "Arquivo não encontrado: ${src.name}")
            val linked = runCatching { java.nio.file.Files.createSymbolicLink(dest.toPath(), src.toPath()) }.isSuccess
            if (!linked) {
                checkSpace(dest.parentFile!!, src.length() / 2)
                copy(src.inputStream(), dest)
            }
        } else {
            copy(open(uri), dest)
        }
    }

    /**
     * Patch de tradução/correção colocado pelo jogador ao lado do jogo, com o mesmo nome
     * ("Jogo (USA).sfc" + "Jogo (USA).ips"). Ordem: .bps, .ups, .ips, .xdelta. Null = nenhum.
     */
    fun findPatch(uri: String, fileName: String): RomCompanion? {
        val base = fileName.substringBeforeLast('.')
        if (base.isBlank()) return null
        val names = com.retroplay.domain.patch.PatchFormat.ALL_EXTENSIONS.flatMap { listOf("$base.$it", "$base.${it.uppercase()}") }
        if (!FileAccess.needsCopy(uri)) {
            val dir = File(uri).parentFile ?: return null
            return names.firstOrNull { File(dir, it).isFile }?.let { RomCompanion(File(dir, it).absolutePath, it) }
        }
        val access = files ?: return null
        for (name in names) {
            val candidate = runCatching { access.sibling(uri, name) }.getOrNull() ?: continue
            val exists = runCatching { access.openStream(candidate).close() }.isSuccess
            if (exists) return RomCompanion(candidate, name)
        }
        return null
    }

    /**
     * Aplica o patch numa cópia (o jogo do jogador nunca é alterado) e devolve a cópia.
     * @throws com.retroplay.domain.patch.PatchException patch de outra versão, quebrado ou sem suporte.
     */
    fun applyPatch(rom: File, patch: RomCompanion): File {
        val format = com.retroplay.domain.patch.PatchFormat.of(patch.fileName)
            ?: throw com.retroplay.domain.patch.PatchException(com.retroplay.domain.patch.PatchException.Reason.UNSUPPORTED, "Formato desconhecido")
        if (rom.length() > MAX_PATCH_INPUT) throw com.retroplay.domain.patch.PatchException(com.retroplay.domain.patch.PatchException.Reason.UNSUPPORTED, "Jogo grande demais")
        val patchBytes = readLimited(if (FileAccess.needsCopy(patch.uri)) open(patch.uri) else File(patch.uri).inputStream())
        val out = com.retroplay.domain.patch.RomPatcher.apply(format, rom.readBytes(), patchBytes, lzma = { XdeltaLzma() })
        val dir = File(cacheDir, "rom-run/patched").apply { deleteRecursively(); mkdirs() }
        checkSpace(dir, out.size.toLong() / 2)
        val dest = File(dir, safeName(rom.name))
        try {
            dest.writeBytes(out)
        } catch (e: IOException) {
            dest.delete()
            if (e.message?.contains("ENOSPC") == true) throw RomPrepareException(RomPrepareException.Reason.NO_SPACE, "Sem espaço", e)
            throw e
        }
        return dest
    }

    /** Pacote de texturas HD ao lado do jogo (N64 e PSP), ou null. */
    fun findTexturePack(uri: String, fileName: String, system: com.retroplay.domain.system.SystemId): RomCompanion? =
        findSibling(uri, com.retroplay.domain.patch.TexturePacks.candidates(system, fileName))

    private fun findSibling(uri: String, names: List<String>): RomCompanion? {
        if (names.isEmpty()) return null
        if (!FileAccess.needsCopy(uri)) {
            val dir = File(uri).parentFile ?: return null
            return names.firstOrNull { File(dir, it).isFile }?.let { RomCompanion(File(dir, it).absolutePath, it) }
        }
        val access = files ?: return null
        for (name in names) {
            val candidate = runCatching { access.sibling(uri, name) }.getOrNull() ?: continue
            if (runCatching { access.openStream(candidate).close() }.isSuccess) return RomCompanion(candidate, name)
        }
        return null
    }

    /**
     * Deixa o pacote de texturas onde o núcleo procura. Um .zip vira a pasta [dest] (a pasta comum
     * do topo é tirada); um .hts/.htc (N64) é ligado/copiado como o arquivo [dest]. Só refaz quando
     * o pacote muda. @param onProgress fração extraída (0..1)
     */
    fun stageTexturePack(pack: RomCompanion, size: Long, dest: File, onProgress: (Float) -> Unit = {}) {
        val signature = "${pack.uri}|$size"
        if (com.retroplay.domain.patch.TexturePacks.isSingleFile(pack.fileName)) {
            val stamp = File(dest.path + STAMP)
            if (dest.isFile && stamp.isFile && stamp.readText() == signature) return
            dest.parentFile?.mkdirs()
            java.nio.file.Files.deleteIfExists(dest.toPath())
            stage(pack.uri, dest)
            stamp.writeText(signature)
            return
        }
        val stamp = File(dest, STAMP)
        if (stamp.isFile && stamp.readText() == signature) return
        dest.deleteRecursively()
        dest.mkdirs()
        try {
            val input = if (FileAccess.needsCopy(pack.uri)) open(pack.uri) else File(pack.uri).inputStream()
            // A pasta comum do topo só se sabe lendo a lista; para não ler o .zip duas vezes, extrai e acerta depois.
            val names = ArrayList<String>()
            var done = 0L
            java.util.zip.ZipInputStream(input.buffered(256 * 1024)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    val path = com.retroplay.domain.patch.TexturePacks.safePath(e.name, null) ?: continue
                    val out = File(dest, path)
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            val n = zin.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (size > 0) onProgress((done.toFloat() / size).coerceAtMost(1f))
                        }
                    }
                    names += path
                }
            }
            com.retroplay.domain.patch.TexturePacks.commonRoot(names)?.let { root ->
                // Renomeia antes, para o caso de haver lá dentro algo com o mesmo nome da pasta.
                val inner = File(dest, ".raiz").also { File(dest, root).renameTo(it) }
                inner.listFiles()?.forEach { f -> f.renameTo(File(dest, f.name)) }
                inner.delete()
            }
            stamp.writeText(signature)
        } catch (e: IOException) {
            dest.deleteRecursively()
            if (e.message?.contains("ENOSPC") == true) throw RomPrepareException(RomPrepareException.Reason.NO_SPACE, "Sem espaço", e)
            throw RomPrepareException(RomPrepareException.Reason.CORRUPTED, "Falha ao extrair ${pack.fileName}", e)
        }
    }

    /** Pasta comum do topo do .zip de texturas (para achar o código do jogo de PSP no nome dela). */
    fun texturePackRoot(pack: RomCompanion): String? = runCatching {
        val input = if (FileAccess.needsCopy(pack.uri)) open(pack.uri) else File(pack.uri).inputStream()
        java.util.zip.ZipInputStream(input.buffered()).use { zin ->
            val names = ArrayList<String>()
            while (true) { val e = zin.nextEntry ?: break; names += e.name; if (names.size > 2000) break }
            com.retroplay.domain.patch.TexturePacks.commonRoot(names)
        }
    }.getOrNull()

    private fun readLimited(input: InputStream): ByteArray = input.use {
        val bytes = it.readUpTo((MAX_PATCH_INPUT + 1).toInt())
        if (bytes.size > MAX_PATCH_INPUT) throw com.retroplay.domain.patch.PatchException(com.retroplay.domain.patch.PatchException.Reason.UNSUPPORTED, "Patch grande demais")
        bytes
    }

    /**
     * As partes compactadas dos .xdelta feitos com o padrão do xdelta3: um .xz com um bloco LZMA2
     * que segue de janela em janela, sem o rodapé. O primeiro pedaço traz os cabeçalhos.
     */
    private class XdeltaLzma : com.retroplay.domain.patch.SecondaryDecoder {
        private val pending = java.util.ArrayDeque<ByteArray>()
        private var current: ByteArray = ByteArray(0)
        private var pos = 0
        private var lzma: org.tukaani.xz.LZMA2InputStream? = null

        /** Entrada que só tem o que já chegou (o fim do pedaço não é o fim do fluxo). */
        private val feed = object : InputStream() {
            override fun read(): Int {
                while (pos >= current.size) { current = pending.pollFirst() ?: return -1; pos = 0 }
                return current[pos++].toInt() and 0xFF
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (pos >= current.size) { current = pending.pollFirst() ?: return -1; pos = 0 }
                val n = minOf(len, current.size - pos)
                System.arraycopy(current, pos, b, off, n)
                pos += n
                return n
            }
        }

        override fun decode(chunk: ByteArray, size: Int): ByteArray {
            pending.addLast(chunk)
            val input = lzma ?: open().also { lzma = it }
            val out = input.readUpTo(size)
            if (out.size != size) throw IOException("xz incompleto")
            return out
        }

        private fun open(): org.tukaani.xz.LZMA2InputStream {
            fun u() = feed.read().also { if (it < 0) throw IOException("xz incompleto") }
            val header = ByteArray(12) { u().toByte() }
            if (header[0] != 0xFD.toByte() || header[1] != '7'.code.toByte()) throw IOException("xz inválido")
            val blockHeader = (u() + 1) * 4
            var read = 1
            fun b() = u().also { read++ }
            fun varint(): Long {
                var v = 0L; var shift = 0
                while (true) { val x = b(); v = v or ((x and 0x7F).toLong() shl shift); if (x and 0x80 == 0) return v; shift += 7; if (shift > 63) throw IOException("xz inválido") }
            }
            val flags = b()
            if (flags and 0x40 != 0) varint()
            if (flags and 0x80 != 0) varint()
            var dict = -1
            repeat((flags and 0x03) + 1) {
                val id = varint()
                val propsSize = varint().toInt()
                if (id != 0x21L || propsSize != 1) throw IOException("filtro xz sem suporte")
                val prop = b()
                if (prop >= 40) throw IOException("xz inválido")
                dict = (2 or (prop and 1)) shl (prop / 2 + 11)
            }
            while (read < blockHeader) b() // resto do cabeçalho do bloco (enchimento e CRC)
            return org.tukaani.xz.LZMA2InputStream(feed, dict)
        }
    }

    companion object {
        /** Maior jogo/patch aceito para aplicar patch (cartuchos; o maior, de N64, tem 64 MB). */
        const val MAX_PATCH_INPUT = 128L * 1024 * 1024

        /** Pasta (no cache do app) dos discos extraídos de .zip/.7z. */
        const val DISC_CACHE = "discos"
        private const val STAMP = ".origem"
    }

    /** Só o nome do arquivo: evita "zip slip" (../../). */
    private fun safeName(name: String) = name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "rom" }
}
