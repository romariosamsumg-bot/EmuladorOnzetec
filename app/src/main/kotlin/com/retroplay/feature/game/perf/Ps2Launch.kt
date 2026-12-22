package com.retroplay.feature.game.perf

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.retroplay.domain.library.DiscImages
import com.retroplay.domain.library.Ps2Discs
import com.retroplay.domain.system.SystemRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files

/**
 * PS2: preparo do jogo antes de abrir o núcleo (ARMSX2).
 * - BIOS da mesma região do disco;
 * - cartões de memória dentro da pasta de saves do perfil (entram no backup e não se misturam);
 * - jogo de vários discos em pasta comum: um .m3u com os discos (o menu ganha "Trocar disco");
 * - jogo de pasta escolhida pelo seletor (SAF): o núcleo lê direto do arquivo, sem copiar gigabytes.
 */
object Ps2Launch {

    /**
     * Ajustes por jogo do PCSX2 (tela larga real etc.), que vêm dentro do APK do celular: copia
     * para `<system>/pcsx2/resources/patches.zip`, onde o núcleo procura. Copia de novo só quando
     * o app é atualizado. Devolve se o arquivo está no lugar.
     */
    fun installPatches(context: android.content.Context, systemDir: File, appVersion: Int): Boolean {
        val dir = File(systemDir, "pcsx2/resources").apply { mkdirs() }
        val dest = File(dir, "patches.zip")
        val stamp = File(dir, "patches.version")
        val version = appVersion.toString()
        if (dest.isFile && stamp.isFile && stamp.readText() == version) return true
        val copied = runCatching {
            val tmp = File(dir, "patches.zip.tmp")
            context.assets.open("pcsx2/patches.zip").use { input -> tmp.outputStream().use { input.copyTo(it, 256 * 1024) } }
            if (!tmp.renameTo(dest)) { dest.delete(); check(tmp.renameTo(dest)) }
            stamp.writeText(version)
        }.isSuccess
        return copied || dest.isFile
    }

    /** Formatos que o núcleo lê de um arquivo só (sem trilhas ao lado). */
    private val SINGLE_FILE = setOf("iso", "chd", "cso", "zso")

    /** Código do disco (SLUS-20312) lido do SYSTEM.CNF; .chd não dá para ler assim (null). */
    fun serial(channel: SeekableByteChannel, fileName: String): String? = runCatching {
        channel.use { ch ->
            val plain = DiscImages.Reader { offset, length ->
                val buffer = ByteBuffer.allocate(length)
                ch.position(offset)
                while (buffer.hasRemaining() && ch.read(buffer) > 0) Unit
                buffer.array().copyOf(buffer.position())
            }
            val cnf = when (fileName.substringAfterLast('.').lowercase()) {
                "iso" -> DiscImages.isoSystemCnf(plain, ch.size())
                "cso" -> DiscImages.cso(plain)?.let { r -> DiscImages.isoSystemCnf(r, DiscImages.csoSize(plain) ?: 0L) }
                else -> null
            }
            cnf?.let(DiscImages::ps2BootSerial)
        }
    }.getOrNull()

    /** Nome do arquivo de BIOS (em [biosDir]) da região do jogo, ou null (o núcleo escolhe). */
    fun chooseBios(biosDir: File, serial: String?): String? {
        val game = Ps2Discs.regionOfSerial(serial) ?: return null
        val bioses = biosDir.listFiles { f -> f.name.endsWith(".bin", true) && f.length() == SystemRegistry.PS2_BIOS_SIZE }
            .orEmpty()
            .associate { f -> f.name to runCatching { Ps2Discs.regionOfBios(f.readBytes()) }.getOrNull() }
        return Ps2Discs.pickBios(bioses, game)
    }

    /**
     * `<system>/pcsx2/memcards` vira um link para `<saves do perfil>/memcards`. Cartões que já
     * estavam na pasta antiga vão para o perfil que abrir o PS2 primeiro (nada se perde).
     */
    fun linkMemcards(systemDir: File, savesDir: File) {
        val target = File(savesDir, "memcards").apply { mkdirs() }
        val link = File(systemDir, "pcsx2/memcards")
        link.parentFile?.mkdirs()
        val path = link.toPath()
        if (Files.isSymbolicLink(path)) {
            val current = runCatching { Files.readSymbolicLink(path).toFile().canonicalPath }.getOrNull()
            if (current == target.canonicalPath) return
            Files.delete(path)
        } else if (link.isDirectory) {
            link.listFiles()?.forEach { old ->
                val dest = File(target, old.name)
                if (!dest.exists()) old.copyRecursively(dest)
            }
            link.deleteRecursively()
        } else if (link.exists()) {
            link.delete()
        }
        Files.createSymbolicLink(path, target.toPath())
    }

    /**
     * Disco 1 de um jogo de vários discos numa pasta comum: grava um .m3u (caminhos completos) e
     * devolve-o para abrir no lugar do disco. null = disco único (abre como está).
     */
    fun discSetPlaylist(rom: File, cacheDir: File): File? {
        val folder = rom.parentFile?.list()?.toList() ?: return null
        val discs = Ps2Discs.discSet(rom.name, folder) ?: return null
        val dir = File(cacheDir, "ps2-m3u").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val m3u = File(dir, rom.nameWithoutExtension.replace(Regex("\\s*\\(Dis[ck]o?\\s*1[^)]*\\)", RegexOption.IGNORE_CASE), "") + ".m3u")
        m3u.writeText(Ps2Discs.m3u(discs.map { File(rom.parentFile, it).absolutePath }))
        return m3u
    }

    /** Jogo aberto direto do seletor (SAF): caminho de mentira que o núcleo pede e o descritor real. */
    class Direct(val path: File, val descriptor: ParcelFileDescriptor, val size: Long)

    /**
     * Abre o jogo do seletor para leitura direta, se for um arquivo comum de formato de arquivo
     * único. null = segue o caminho antigo (cópia para o cache).
     */
    fun openDirect(resolver: ContentResolver, uri: String, fileName: String, cacheDir: File): Direct? {
        if (!uri.startsWith("content://")) return null
        if (fileName.substringAfterLast('.').lowercase() !in SINGLE_FILE) return null
        val pfd = runCatching { resolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull() ?: return null
        val stat = runCatching { Os.fstat(pfd.fileDescriptor) }.getOrNull()
        if (stat == null || !OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0) {
            runCatching { pfd.close() }
            return null
        }
        val dir = File(cacheDir, "rom-vfs").apply { mkdirs() }
        val safe = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "disco.iso" }
        return Direct(File(dir, safe), pfd, stat.st_size)
    }
}
