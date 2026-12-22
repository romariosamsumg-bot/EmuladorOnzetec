package com.retroplay.data.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomPreparerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val snesExt = setOf("sfc", "smc", "fig", "swc", "zip", "7z")

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>): File {
        val f = File(tmp.root, name)
        ZipOutputStream(f.outputStream()).use { z ->
            entries.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
        }
        return f
    }

    private fun expect(reason: RomPrepareException.Reason, block: () -> Unit) {
        try {
            block(); fail("esperava $reason")
        } catch (e: RomPrepareException) {
            assertEquals(reason, e.reason)
        }
    }

    @Test
    fun `arquivo comum e usado como esta`() {
        val rom = tmp.newFile("jogo.sfc")
        assertEquals(rom, RomPreparer(tmp.newFolder("cache")).prepare(rom, snesExt))
    }

    @Test
    fun `zip extrai a primeira rom compativel`() {
        val rom = zip("jogo.zip", "leiame.txt" to "oi".toByteArray(), "pasta/Jogo (BR).sfc" to byteArrayOf(1, 2, 3))
        val out = RomPreparer(tmp.newFolder("cache")).prepare(rom, snesExt)
        assertEquals("Jogo (BR).sfc", out.name)
        assertTrue(out.readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `zip slip nao escapa do cache`() {
        val cache = tmp.newFolder("cache")
        val rom = zip("mau.zip", "../../../etc/x.sfc" to byteArrayOf(9))
        val out = RomPreparer(cache).prepare(rom, snesExt)
        assertTrue(out.canonicalPath.startsWith(cache.canonicalPath))
    }

    @Test
    fun `zip sem rom compativel`() {
        val rom = zip("x.zip", "foto.jpg" to byteArrayOf(1))
        expect(RomPrepareException.Reason.NO_ROM_INSIDE) { RomPreparer(tmp.newFolder("c")).prepare(rom, snesExt) }
    }

    @Test
    fun `zip corrompido`() {
        val rom = File(tmp.root, "ruim.zip").apply { writeBytes(ByteArray(100) { 7 }) }
        expect(RomPrepareException.Reason.CORRUPTED) { RomPreparer(tmp.newFolder("c")).prepare(rom, snesExt) }
    }

    @Test
    fun `arquivo inexistente`() {
        expect(RomPrepareException.Reason.NOT_FOUND) {
            RomPreparer(tmp.newFolder("c")).prepare(File(tmp.root, "nada.sfc"), snesExt)
        }
    }

    @Test
    fun `sem espaco para extrair`() {
        val rom = zip("g.zip", "g.sfc" to ByteArray(4096))
        expect(RomPrepareException.Reason.NO_SPACE) {
            RomPreparer(tmp.newFolder("c"), freeSpace = { 10 }).prepare(rom, snesExt)
        }
    }

    @Test
    fun `romset com o pai na mesma pasta fica onde esta e nao e extraido`() {
        val dir = tmp.newFolder("neo")
        val clone = File(dir, "kof98a.zip").apply { writeBytes(byteArrayOf(1)) }
        val parent = File(dir, "kof98.zip").apply { writeBytes(byteArrayOf(2)) }
        val out = RomPreparer(tmp.newFolder("cache")).prepareArcade(clone.path, clone.name, listOf(RomCompanion(parent.path, parent.name)))
        assertEquals(clone, out)
    }

    @Test
    fun `romset com o pai em outra pasta ganha links lado a lado no cache`() {
        val clone = File(tmp.newFolder("a"), "kof98a.zip").apply { writeBytes(byteArrayOf(1, 2)) }
        val parent = File(tmp.newFolder("b"), "kof98.zip").apply { writeBytes(byteArrayOf(3, 4, 5)) }
        val cache = tmp.newFolder("cache")
        val out = RomPreparer(cache).prepareArcade(clone.path, clone.name, listOf(RomCompanion(parent.path, parent.name)))
        assertEquals(File(cache, "rom-run/kof98a.zip"), out)
        assertTrue(java.nio.file.Files.isSymbolicLink(out.toPath()))
        assertEquals(3, File(cache, "rom-run/kof98.zip").readBytes().size)
        // Nada foi alterado na origem.
        assertEquals(2, clone.readBytes().size)
    }

    @Test
    fun `bios vai para system fbneo e e atualizada se a origem mudar`() {
        val sys = tmp.newFolder("system")
        val bios1 = File(tmp.newFolder("bios1"), "neogeo.zip").apply { writeBytes(ByteArray(10)) }
        val p = RomPreparer(tmp.newFolder("cache"))
        val dest = p.stageBios(bios1.path, sys)
        assertEquals(File(sys, "fbneo/neogeo.zip"), dest)
        assertEquals(10, dest.readBytes().size)
        assertEquals(dest, p.stageBios(bios1.path, sys)) // idempotente
        val bios2 = File(tmp.newFolder("bios2"), "neogeo.zip").apply { writeBytes(ByteArray(20)) }
        assertEquals(20, p.stageBios(bios2.path, sys).readBytes().size)
    }

    @Test
    fun `tamanho descompactado do romset`() {
        val z = zip("mslug.zip", "a.p1" to ByteArray(1000), "b.c1" to ByteArray(3000))
        assertEquals(4000L, RomPreparer(tmp.newFolder("c")).uncompressedBytes(listOf(z)))
    }

    @Test
    fun `romset inexistente`() {
        expect(RomPrepareException.Reason.NOT_FOUND) { RomPreparer(tmp.newFolder("c")).prepareArcade(File(tmp.root, "x.zip").path, "x.zip") }
    }

    // ------------------------------------------------------------ PlayStation em .zip/.7z

    @Test
    fun disco_em_zip_com_trilha_renomeada_aponta_para_o_bin_extraido() {
        val archive = zip("jogo.zip", "jogo.cue" to "FILE \"jogo (dublado).bin\" BINARY\n".toByteArray(),
            "jogo.bin" to byteArrayOf(1, 2))
        val cue = RomPreparer(tmp.newFolder("disc-cache")).prepareDiscArchive(archive.absolutePath, archive.name, archive.length())
        assertEquals("FILE \"jogo.bin\" BINARY\n", cue.readText())
    }

    @Test
    fun disco_em_zip_extrai_uma_vez_e_reaproveita() {
        val z = zip("Crash Bandicoot (USA).zip", "Crash Bandicoot (USA).cue" to "FILE \"Crash Bandicoot (USA).bin\" BINARY\n".toByteArray(),
            "Crash Bandicoot (USA).bin" to ByteArray(300_000) { (it % 251).toByte() })
        val cache = tmp.newFolder("cache")
        val prep = RomPreparer(cache)
        val progress = mutableListOf<Float>()
        val cue = prep.prepareDiscArchive(z.absolutePath, z.name, z.length()) { progress += it }
        assertEquals("Crash Bandicoot (USA).cue", cue.name)
        assertTrue(File(cue.parentFile, "Crash Bandicoot (USA).bin").length() == 300_000L)
        assertEquals(1f, progress.last(), 0.001f)
        // Segunda vez: não extrai de novo (o arquivo é o mesmo).
        val bin = File(cue.parentFile, "Crash Bandicoot (USA).bin")
        bin.setLastModified(1_000L)
        val again = prep.prepareDiscArchive(z.absolutePath, z.name, z.length())
        assertEquals(cue, again)
        assertEquals(1_000L, bin.lastModified())
    }

    @Test
    fun varios_discos_no_zip_ganham_m3u_e_so_ficam_os_recentes() {
        val ff7 = zip("FF7.zip",
            "FF7 (Disc 2).chd" to ByteArray(10), "FF7 (Disc 1).chd" to ByteArray(10), "FF7 (Disc 3).chd" to ByteArray(10))
        val cache = tmp.newFolder("c2")
        val prep = RomPreparer(cache)
        val m3u = prep.prepareDiscArchive(ff7.absolutePath, ff7.name, ff7.length())
        assertEquals("discos.m3u", m3u.name)
        assertEquals(listOf("FF7 (Disc 1).chd", "FF7 (Disc 2).chd", "FF7 (Disc 3).chd"), m3u.readLines().filter { it.isNotBlank() })
        // Guarda só os 2 mais recentes: o terceiro jogo apaga o mais antigo.
        val a = zip("A.zip", "A.iso" to ByteArray(10))
        val b = zip("B.zip", "B.pbp" to ByteArray(10))
        prep.prepareDiscArchive(a.absolutePath, a.name, a.length())
        Thread.sleep(20)
        prep.prepareDiscArchive(b.absolutePath, b.name, b.length())
        val kept = File(cache, RomPreparer.DISC_CACHE).listFiles()!!.map { it.name }.toSet()
        assertEquals(setOf("A", "B"), kept)
    }

    @Test
    fun disco_em_7z_e_zip_sem_disco() {
        val f = File(tmp.root, "Jogo.7z")
        org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(f).use { out ->
            val data = ByteArray(5_000) { 7 }
            val e = out.createArchiveEntry(File(tmp.root, "x"), "Jogo.iso")
            e.size = data.size.toLong()
            out.putArchiveEntry(e); out.write(data); out.closeArchiveEntry()
        }
        val iso = RomPreparer(tmp.newFolder("c3")).prepareDiscArchive(f.absolutePath, f.name, f.length())
        assertEquals("Jogo.iso", iso.name)
        assertEquals(5_000L, iso.length())
        val docs = zip("Leia.zip", "leia-me.txt" to "oi".toByteArray())
        expect(RomPrepareException.Reason.NO_ROM_INSIDE) { RomPreparer(tmp.newFolder("c4")).prepareDiscArchive(docs.absolutePath, docs.name, docs.length()) }
    }

    @Test
    fun arquivo_com_duas_imagens_cruas_do_ps1_gera_lista_de_discos() {
        val track = ByteArray(17 * 1024 * 1024)
        val archive = zip("Chrono.zip", "Chrono CD2.img" to track, "Chrono CD1.img" to track)
        val playlist = RomPreparer(tmp.newFolder("raw")).prepareDiscArchive(archive.path, archive.name, archive.length())
        assertEquals(listOf("Chrono CD1.img", "Chrono CD2.img"), playlist.readLines())
    }

    private fun res(name: String) = javaClass.getResourceAsStream("/patch/$name")!!.use { it.readBytes() }

    @Test
    fun `patch ao lado do jogo e aplicado numa copia e o original fica igual`() {
        val games = tmp.newFolder("Jogos")
        val rom = File(games, "Jogo (USA).sfc").apply { writeBytes(res("source.bin")) }
        // Padrão do xdelta3: partes compactadas em LZMA.
        File(games, "Jogo (USA).xdelta").writeBytes(res("game-default.xdelta"))
        val preparer = RomPreparer(tmp.newFolder("cache"))
        val patch = preparer.findPatch(rom.absolutePath, rom.name)!!
        assertEquals("Jogo (USA).xdelta", patch.fileName)
        val out = preparer.applyPatch(preparer.prepare(rom, snesExt), patch)
        assertEquals("Jogo (USA).sfc", out.name)
        assertTrue(out.readBytes().contentEquals(res("target.bin")))
        assertTrue(rom.readBytes().contentEquals(res("source.bin")))
        // .bps tem preferência; sem patch, nada.
        File(games, "Jogo (USA).BPS").writeBytes(res("game.bps"))
        assertEquals("Jogo (USA).BPS", preparer.findPatch(rom.absolutePath, rom.name)!!.fileName)
        assertEquals(null, preparer.findPatch(File(games, "Outro.sfc").absolutePath, "Outro.sfc"))
    }

    @Test
    fun `patch de outra versao do jogo e recusado`() {
        val games = tmp.newFolder("Jogos")
        val rom = File(games, "Jogo.sfc").apply { writeBytes(res("other.bin")) }
        File(games, "Jogo.bps").writeBytes(res("game.bps"))
        val preparer = RomPreparer(tmp.newFolder("cache"))
        val e = runCatching { preparer.applyPatch(rom, preparer.findPatch(rom.absolutePath, rom.name)!!) }.exceptionOrNull()
        assertEquals(com.retroplay.domain.patch.PatchException.Reason.WRONG_GAME, (e as com.retroplay.domain.patch.PatchException).reason)
    }

    @Test
    fun `texturas em zip sao extraidas uma vez sem a pasta do topo e sem escapar`() {
        val games = tmp.newFolder("N64")
        val rom = File(games, "Zelda.z64").apply { writeBytes(byteArrayOf(1)) }
        val zipFile = zip("Zelda.texturas.zip",
            "THE LEGEND OF ZELDA/a.png" to byteArrayOf(1, 2),
            "THE LEGEND OF ZELDA/sub/b.png" to byteArrayOf(3),
            "../../fora.png" to byteArrayOf(9))
        zipFile.renameTo(File(games, zipFile.name))
        val preparer = RomPreparer(tmp.newFolder("cache"))
        val pack = preparer.findTexturePack(rom.absolutePath, rom.name, com.retroplay.domain.system.SystemRegistry.Ids.NINTENDO_64)!!
        assertEquals("Zelda.texturas.zip", pack.fileName)
        val dest = File(tmp.root, "hires/THE LEGEND OF ZELDA")
        val size = File(pack.uri).length()
        var progress = 0f
        preparer.stageTexturePack(pack, size, dest) { progress = it }
        assertTrue(File(dest, "a.png").readBytes().contentEquals(byteArrayOf(1, 2)))
        assertTrue(File(dest, "sub/b.png").isFile)
        assertTrue(!File(tmp.root, "fora.png").exists() && !File(tmp.root, "hires/fora.png").exists())
        assertTrue(progress > 0f)
        // Mesmo pacote: não extrai de novo.
        File(dest, "a.png").delete()
        preparer.stageTexturePack(pack, size, dest)
        assertTrue(!File(dest, "a.png").exists())
        assertEquals(null, preparer.findTexturePack(rom.absolutePath, rom.name, com.retroplay.domain.system.SystemRegistry.Ids.SNES))
    }

    @Test
    fun `pasta do topo com algo de mesmo nome dentro e cache hts do n64`() {
        val preparer = RomPreparer(tmp.newFolder("cache"))
        val z = zip("p.zip", "ULUS10041/ULUS10041/x.png" to byteArrayOf(5), "ULUS10041/textures.ini" to byteArrayOf(6))
        val dest = File(tmp.root, "PSP/TEXTURES/ULUS10041")
        preparer.stageTexturePack(RomCompanion(z.absolutePath, z.name), z.length(), dest)
        assertTrue(File(dest, "ULUS10041/x.png").isFile && File(dest, "textures.ini").isFile)
        assertEquals("ULUS10041", preparer.texturePackRoot(RomCompanion(z.absolutePath, z.name)))

        val hts = File(tmp.root, "Mario.hts").apply { writeBytes(byteArrayOf(7, 7)) }
        val out = File(tmp.root, "Mupen64plus/cache/SUPER MARIO 64_HIRESTEXTURES.hts")
        preparer.stageTexturePack(RomCompanion(hts.absolutePath, hts.name), hts.length(), out)
        assertTrue(out.readBytes().contentEquals(byteArrayOf(7, 7)))
    }

    @Test
    fun cache_recupera_trilha_faltando_ou_truncada() {
        val zip = zip("PS1.zip", "a.cue" to "FILE \"a.bin\" BINARY".toByteArray(), "a.bin" to ByteArray(64))
        val prep = RomPreparer(tmp.newFolder("tracks"))
        fun openDisc() = prep.prepareDiscArchive(zip.path,zip.name,zip.length())
        val bin = File(openDisc().parentFile,"a.bin")
        bin.delete()
        openDisc()
        assertEquals(64L,bin.length())
        bin.writeBytes(byteArrayOf(1))
        openDisc()
        assertEquals(64L,bin.length())
        bin.writeBytes(ByteArray(64){9})
        prep.prepareDiscArchive(zip.path,zip.name,zip.length(), refresh = true)
        assertEquals(0,bin.readBytes().first().toInt())
    }

    @Test
    fun arquivos_de_mesmo_nome_nao_sobrescrevem_discos() {
        val z = zip("2CD.zip","1/disco.iso" to byteArrayOf(1),"2/disco.iso" to byteArrayOf(2))
        expect(RomPrepareException.Reason.CORRUPTED) {
            RomPreparer(tmp.newFolder("dups")).prepareDiscArchive(z.path,z.name,z.length())
        }
    }

    @Test
    fun normaliza_pastas_e_maiusculas_sem_perder_trilhas() {
        val cue = "FILE \"folder/DATA.BIN\" BINARY\nFILE \"sound.bin\" BINARY\n"
        val z = zip("tracks.zip", "disc.cue" to cue.toByteArray(),"folder/data.bin" to byteArrayOf(1),"Sound.bin" to byteArrayOf(2))
        val out = RomPreparer(tmp.newFolder("cue")).prepareDiscArchive(z.path,z.name,z.length())
        assertEquals("FILE \"data.bin\" BINARY\nFILE \"Sound.bin\" BINARY\n", out.readText())
    }

    @Test
    fun trilha_ausente_recusa_o_disco() {
        val cue = "FILE \"data.bin\" BINARY\nFILE \"sound.bin\" BINARY\n"
        val z = zip("missing.zip", "disc.cue" to cue.toByteArray(),"data.bin" to byteArrayOf(1))
        expect(RomPrepareException.Reason.CORRUPTED) {
            RomPreparer(tmp.newFolder("cue")).prepareDiscArchive(z.path,z.name,z.length())
        }
    }
}
