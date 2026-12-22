package com.retroplay.domain.library

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32
import java.util.zip.Deflater

/** Identificação de jogos de PSP (ISO, CSO, PBP) e de Nintendo 64 (três ordens de bytes). */
class PspN64Test {
    private val psx = SystemRegistry.Ids.PLAYSTATION
    private val psp = SystemRegistry.Ids.PSP
    private val n64 = SystemRegistry.Ids.NINTENDO_64

    private val gta = DatGame(1, psp, "Grand Theft Auto - Liberty City Stories (USA)", "Grand Theft Auto - Liberty City Stories", "USA", null, null, null, null, 1, null)
    private val mario = DatGame(2, n64, "Super Mario 64 (USA)", "Super Mario 64", "USA", "1996", null, null, null, 1, null)
    private var marioCrc = -1L

    private val dat = object : DatLookup {
        override fun byCrc(crc: Long, systems: Collection<SystemId>) =
            if (crc == marioCrc && n64 in systems) listOf(mario to DatRom("Super Mario 64 (USA).z64", 4096, crc, false)) else emptyList()
        override fun romset(system: SystemId, setName: String): Pair<DatGame, List<DatRom>>? = null
        override fun byTitle(system: SystemId, normalizedTitle: String): DatGame? = when {
            system == psp && normalizedTitle == "grandtheftautolibertycitystories" -> gta
            system == psp && normalizedTitle == "ridgeracer" -> DatGame(3, psp, "Ridge Racer (USA)", "Ridge Racer", "USA", null, null, null, null, 1, null)
            system == psx && normalizedTitle == "ridgeracer" -> DatGame(4, psx, "Ridge Racer (USA)", "Ridge Racer", "USA", null, null, null, null, 1, null)
            else -> null
        }
        override fun bySerial(system: SystemId, serial: String) = if (system == psp && serial == "ULUS-10041") listOf(gta) else emptyList()
    }
    private val identifier = RomIdentifier(SystemRegistry, dat)

    private fun target(name: String, bytes: ByteArray, parent: String = "Jogos") = object : ScanTarget {
        override val fileName = name
        override val size = bytes.size.toLong()
        override val parentNames = listOf(parent)
        override val siblingNames = emptySet<String>()
        override fun archiveEntries() = emptyList<ArchiveEntry>()
        override fun crc32(skipBytes: Long) = CRC32().also { it.update(bytes) }.value
        override fun md5(skipBytes: Long) = ByteArray(0)
        override fun read(offset: Long, length: Int): ByteArray =
            bytes.copyOfRange(offset.toInt().coerceAtMost(bytes.size), (offset + length).toInt().coerceAtMost(bytes.size))
    }

    /** .zip/.7z em memória: só a lista do que tem dentro (o app não descompacta para identificar). */
    private fun archive(name: String, entries: List<String>, parent: String = "Outros") = object : ScanTarget {
        override val fileName = name
        override val size = 1000L
        override val parentNames = listOf(parent)
        override val siblingNames = emptySet<String>()
        override fun archiveEntries() = entries.map { ArchiveEntry(it, 500_000_000L, null) }
        override fun crc32(skipBytes: Long) = 0L
        override fun md5(skipBytes: Long) = ByteArray(0)
        override fun read(offset: Long, length: Int) = ByteArray(0)
    }

    private fun result(o: IdentifyOutcome) = (o as IdentifyOutcome.GameResult).identification

    // ------------------------------------------------------------------ montagem das imagens

    private fun le32(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v shr (8 * i)).toByte() }

    private fun dirRecord(name: String, lba: Int, size: Int, dir: Boolean = false): ByteArray {
        val n = name.toByteArray(Charsets.ISO_8859_1)
        val len = 33 + n.size + (if (n.size % 2 == 0) 1 else 0)
        return ByteArray(len).also { r ->
            r[0] = len.toByte(); le32(r, 2, lba); le32(r, 10, size); if (dir) r[25] = 2; r[32] = n.size.toByte(); n.copyInto(r, 33)
        }
    }

    /** UMD mínimo: raiz com UMD_DATA.BIN ("ULUS-10041|...") e a pasta PSP_GAME. */
    private fun pspIso(): ByteArray {
        val img = ByteArray(32 * 2048)
        val pvd = 16 * 2048
        img[pvd] = 1; "CD001".toByteArray().copyInto(img, pvd + 1)
        dirRecord("\u0000", 20, 2048, dir = true).copyInto(img, pvd + 156)
        val umd = "ULUS-10041|0123456789ABCDEF|0001|G".toByteArray()
        var pos = 20 * 2048
        for (r in listOf(dirRecord("\u0000", 20, 2048, true), dirRecord("\u0001", 20, 2048, true), dirRecord("PSP_GAME", 22, 2048, true), dirRecord("UMD_DATA.BIN;1", 21, umd.size))) {
            r.copyInto(img, pos); pos += r.size
        }
        umd.copyInto(img, 21 * 2048)
        return img
    }

    /** Compacta uma ISO no formato CSO (blocos de 2048 com deflate cru). */
    private fun cso(iso: ByteArray): ByteArray {
        val block = 2048
        val blocks = iso.size / block
        val head = ByteArray(24)
        "CISO".toByteArray().copyInto(head)
        le32(head, 4, 24); le32(head, 8, iso.size); le32(head, 16, block); head[20] = 1
        val index = ByteArray((blocks + 1) * 4)
        val data = java.io.ByteArrayOutputStream()
        var offset = 24 + index.size
        for (b in 0 until blocks) {
            le32(index, b * 4, offset)
            val d = Deflater(9, true)
            d.setInput(iso, b * block, block); d.finish()
            val buf = ByteArray(block * 2)
            val n = d.deflate(buf); d.end()
            data.write(buf, 0, n); offset += n
        }
        le32(index, blocks * 4, offset)
        return head + index + data.toByteArray()
    }

    /** .pbp com PARAM.SFO (DISC_ID e CATEGORY). */
    private fun pbp(discId: String, category: String): ByteArray {
        val keys = "CATEGORY\u0000DISC_ID\u0000".toByteArray()
        val values = (category + "\u0000").toByteArray().copyOf(4) + (discId + "\u0000").toByteArray().copyOf(16)
        val sfo = ByteArray(20 + 2 * 16 + keys.size + values.size)
        sfo[1] = 'P'.code.toByte(); sfo[2] = 'S'.code.toByte(); sfo[3] = 'F'.code.toByte()
        val keyTable = 20 + 32
        val dataTable = keyTable + keys.size
        le32(sfo, 8, keyTable); le32(sfo, 12, dataTable); le32(sfo, 16, 2)
        sfo[20] = 0; le32(sfo, 24, category.length + 1); le32(sfo, 32, 0)
        sfo[36] = 9; le32(sfo, 40, discId.length + 1); le32(sfo, 48, 4)
        keys.copyInto(sfo, keyTable); values.copyInto(sfo, dataTable)
        val head = ByteArray(40)
        head[1] = 'P'.code.toByte(); head[2] = 'B'.code.toByte(); head[3] = 'P'.code.toByte()
        le32(head, 8, 40); le32(head, 12, 40 + sfo.size)
        return head + sfo + ByteArray(64)
    }

    // ------------------------------------------------------------------ PSP

    @Test
    fun iso_de_psp_pelo_umd_data_e_iso_de_ps1_continua_ps1() {
        val id = result(identifier.identify(target("GTA LCS.iso", pspIso())))
        assertEquals(psp, id.system)
        assertEquals("Grand Theft Auto - Liberty City Stories", id.dat?.title)
        assertEquals(psx, result(identifier.identify(target("Jogo de PS1.iso", TestDiscs.iso()))).system)
    }

    @Test
    fun cso_e_lido_descompactando_so_os_blocos_pedidos() {
        val iso = pspIso()
        val c = cso(iso)
        val reader = DiscImages.cso(TestDiscs.reader(c))!!
        assertEquals(iso.size.toLong(), DiscImages.csoSize(TestDiscs.reader(c)))
        assertTrue(reader.read(16 * 2048L + 1, 5).contentEquals("CD001".toByteArray()))
        assertTrue(reader.read(21 * 2048L - 3, 10).contentEquals(iso.copyOfRange(21 * 2048 - 3, 21 * 2048 + 7)))
        assertNull(DiscImages.cso(TestDiscs.reader(iso)))
        val id = result(identifier.identify(target("GTA LCS.cso", c)))
        assertEquals(psp, id.system)
        assertEquals("Grand Theft Auto - Liberty City Stories", id.dat?.title)
    }

    @Test
    fun pbp_de_psp_e_de_ps1_pela_categoria() {
        assertEquals(psp, result(identifier.identify(target("EBOOT.PBP", pbp("ULUS10041", "EG")))).system)
        assertEquals(psx, result(identifier.identify(target("EBOOT.PBP", pbp("SLUS00594", "ME")))).system)
        assertEquals(psx, result(identifier.identify(target("Jogo.pbp", TestDiscs.pbp()))).system)
    }

    @Test
    fun chd_na_pasta_psp_vira_psp() {
        assertEquals(psp, result(identifier.identify(target("Jogo.chd", ByteArray(10), parent = "PSP"))).system)
        assertEquals(psx, result(identifier.identify(target("Jogo.chd", ByteArray(10), parent = "PlayStation"))).system)
    }

    // ------------------------------------------------------------------ Nintendo 64

    private fun z64(): ByteArray = ByteArray(4096) { (it * 7 + 3).toByte() }.also {
        it[0] = 0x80.toByte(); it[1] = 0x37; it[2] = 0x12; it[3] = 0x40
    }

    @Test
    fun n64_nas_tres_ordens_de_bytes_tem_o_mesmo_crc() {
        val big = z64()
        marioCrc = CRC32().also { it.update(big) }.value
        val v64 = big.copyOf().also { N64Roms.toBig(it, it.size, N64Roms.Order.BYTE_SWAPPED) } // trocar de novo = volta
        val n64File = big.copyOf().also { N64Roms.toBig(it, it.size, N64Roms.Order.LITTLE) }
        assertEquals(N64Roms.Order.BYTE_SWAPPED, N64Roms.orderOf(v64))
        assertEquals(N64Roms.Order.LITTLE, N64Roms.orderOf(n64File))
        assertNull(N64Roms.orderOf(ByteArray(4)))
        for ((name, bytes) in listOf("Mario.z64" to big, "Mario.v64" to v64, "Mario.n64" to n64File)) {
            val id = result(identifier.identify(target(name, bytes)))
            assertEquals(name, n64, id.system)
            assertEquals(name, "Super Mario 64", id.dat?.title)
        }
        assertNull(N64Roms.bigEndianCrc(target("Mario.z64", big)))
    }

    @Test
    fun netplay_no_n64_e_nao_no_psp() {
        assertTrue(com.retroplay.domain.netplay.Netplay.supports(n64))
        assertFalse(com.retroplay.domain.netplay.Netplay.supports(psp))
    }

    // ------------------------------------------------------------ PSP compactado

    @Test
    fun zip_com_iso_de_psp_baixado_vira_psp() {
        val id = result(identifier.identify(archive("GTA LCS.zip", listOf("Grand Theft Auto - Liberty City Stories (USA).iso"))))
        assertEquals(psp, id.system)
        assertEquals("Grand Theft Auto - Liberty City Stories", id.dat?.title)
        assertEquals(psp, result(identifier.identify(archive("Jogo.7z", listOf("Jogo.cso")))).system)
        assertEquals(psp, result(identifier.identify(archive("Jogo.zip", listOf("Jogo.iso"), parent = "PSP"))).system)
    }

    @Test
    fun zip_de_ps1_continua_ps1_e_na_duvida_tambem() {
        assertEquals(psx, result(identifier.identify(archive("FF7.zip", listOf("FF7.cue", "FF7.bin")))).system)
        assertEquals(psx, result(identifier.identify(archive("Desconhecido.zip", listOf("Desconhecido.iso")))).system)
        // Mesmo nome nos dois bancos: PS1 (o app corrige ao abrir, se o disco for de PSP).
        assertEquals(psx, result(identifier.identify(archive("Ridge Racer.zip", listOf("Ridge Racer (USA).iso")))).system)
    }

    @Test
    fun cso_e_o_disco_principal_depois_de_extrair() {
        assertEquals("Jogo.cso", DiscImages.mainDiscEntry(listOf("leia-me.txt", "Jogo.cso")))
        assertEquals("Jogo.iso", DiscImages.mainDiscEntry(listOf("Jogo.cso", "Jogo.iso")))
    }
}
