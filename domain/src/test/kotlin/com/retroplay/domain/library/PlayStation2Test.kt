package com.retroplay.domain.library

import com.retroplay.domain.settings.ConsoleCoreOptions
import com.retroplay.domain.settings.Ps2Class
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.Deflater

class PlayStation2Test {
    private val psx = SystemRegistry.Ids.PLAYSTATION
    private val ps2 = SystemRegistry.Ids.PLAYSTATION_2
    private val psp = SystemRegistry.Ids.PSP

    private val dat = object : DatLookup {
        override fun byCrc(crc: Long, systems: Collection<SystemId>) = emptyList<Pair<DatGame, DatRom>>()
        override fun romset(system: SystemId, setName: String): Pair<DatGame, List<DatRom>>? = null
        override fun byTitle(system: SystemId, normalizedTitle: String): DatGame? = null
        override fun bySerial(system: SystemId, serial: String) = emptyList<DatGame>()
    }
    private val withPs2 = RomIdentifier(SystemRegistry.withExperimental, dat)
    private val tvOnly = RomIdentifier(SystemRegistry, dat)

    /** Arquivo em memória; [fakeSize] simula discos grandes sem gastar memória. */
    private fun target(name: String, bytes: ByteArray, parent: String = "Jogos", fakeSize: Long? = null) = object : ScanTarget {
        override val fileName = name
        override val size = fakeSize ?: bytes.size.toLong()
        override val parentNames = listOf(parent)
        override val siblingNames = emptySet<String>()
        override fun archiveEntries() = emptyList<ArchiveEntry>()
        override fun crc32(skipBytes: Long) = 0L
        override fun md5(skipBytes: Long) = ByteArray(0)
        override fun read(offset: Long, length: Int): ByteArray =
            bytes.copyOfRange(offset.toInt().coerceAtMost(bytes.size), (offset + length).toInt().coerceAtMost(bytes.size))
    }

    private fun systemOf(o: IdentifyOutcome) = (o as IdentifyOutcome.GameResult).identification.system

    private fun le32(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v shr (8 * i)).toByte() }

    private fun dirRecord(name: String, lba: Int, size: Int, dir: Boolean = false): ByteArray {
        val n = name.toByteArray(Charsets.ISO_8859_1)
        val len = 33 + n.size + (if (n.size % 2 == 0) 1 else 0)
        return ByteArray(len).also { r ->
            r[0] = len.toByte(); le32(r, 2, lba); le32(r, 10, size); if (dir) r[25] = 2; r[32] = n.size.toByte(); n.copyInto(r, 33)
        }
    }

    /** UMD mínimo (raiz com UMD_DATA.BIN e a pasta PSP_GAME). */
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

    /** ISO compactada em CSO (blocos de 2048 com deflate cru). */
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

    @Test
    fun iso_de_ps2_pelo_system_cnf_e_iso_de_ps1_continua_ps1() {
        val ps2Iso = TestDiscs.iso("cdrom0:\\SLUS_203.12;1", key = "BOOT2")
        val ps1Iso = TestDiscs.iso("cdrom:\\SLUS_005.94;1")
        val found = (withPs2.identify(target("Jogo de PS2.iso", ps2Iso)) as IdentifyOutcome.GameResult).identification
        assertEquals(ps2, found.system)
        assertEquals(psx, systemOf(withPs2.identify(target("Jogo de PS1.iso", ps1Iso))))
        assertTrue(DiscImages.isPs2SystemCnf("BOOT2 = cdrom0:\\SLUS_203.12;1\nVER = 1.00"))
        assertFalse(DiscImages.isPs2SystemCnf("BOOT = cdrom:\\SLUS_005.94;1"))
        assertEquals("SLUS-20312", DiscImages.ps2BootSerial("BOOT2 = cdrom0:\\SLUS_203.12;1\r\nVER = 1.00"))
        assertNull(DiscImages.ps2BootSerial("BOOT = cdrom:\\SLUS_005.94;1"))
    }

    @Test
    fun pasta_cso_e_chd_grande_viram_ps2() {
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo.chd", ByteArray(10), parent = "PlayStation 2"))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo.cso", ByteArray(10)))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo.zso", ByteArray(10)))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Grande.chd", ByteArray(10), fakeSize = 2_000_000_000L))))
        // .chd pequeno (cabe num CD) sem pasta: PS1. Na pasta do PS1: PS1 mesmo se grande.
        assertEquals(psx, systemOf(withPs2.identify(target("Pequeno.chd", ByteArray(10)))))
        assertEquals(psx, systemOf(withPs2.identify(target("Grande.chd", ByteArray(10), parent = "PlayStation", fakeSize = 2_000_000_000L))))
        // Escolha do usuário vale mais que tudo.
        assertEquals(ps2, systemOf(withPs2.identify(target("Pequeno.chd", ByteArray(10)), userSystem = ps2)))
    }

    @Test
    fun cso_de_psp_continua_psp_e_cso_de_ps2_vira_ps2() {
        assertEquals(psp, systemOf(withPs2.identify(target("Jogo de PSP.cso", cso(pspIso())))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo de PS2.cso", cso(TestDiscs.iso("cdrom0:\\SLUS_203.12;1", key = "BOOT2"))))))
        // Sem PS2 no catálogo, todo .cso é de PSP (como antes).
        assertEquals(psp, systemOf(tvOnly.identify(target("Jogo de PSP.cso", cso(pspIso())))))
    }

    @Test
    fun sem_ps2_no_catalogo_tudo_segue_como_antes() {
        val ps2Iso = TestDiscs.iso("cdrom0:\\SLUS_203.12;1", key = "BOOT2")
        assertEquals(psx, systemOf(tvOnly.identify(target("Jogo de PS2.iso", ps2Iso))))
        assertNull(SystemRegistry.all.firstOrNull { it.id == ps2 })
        // Mas o nome e a capa de um jogo de PS2 já na biblioteca continuam achando o console.
        assertEquals("PlayStation 2", SystemRegistry.byId(ps2)?.displayName)
        assertEquals(ps2, SystemRegistry.withExperimental.all.firstOrNull { it.id == ps2 }?.id)
    }

    @Test
    fun bios_do_ps2_pelo_nome_e_tamanho() {
        val bios = withPs2.identify(target("SCPH-70012_BIOS_V12_USA_200.BIN", ByteArray(0), fakeSize = SystemRegistry.PS2_BIOS_SIZE))
        assertTrue(bios is IdentifyOutcome.Bios)
        assertEquals(ps2, (bios as IdentifyOutcome.Bios).bios.system)
        // Sem PS2 no catálogo (TV), o arquivo não vira BIOS de PS2.
        assertFalse(tvOnly.identify(target("scph39001.bin", ByteArray(0), fakeSize = SystemRegistry.PS2_BIOS_SIZE)).let { it is IdentifyOutcome.Bios && it.bios.system == ps2 })
    }

    @Test
    fun opcoes_do_armsx2_e_do_play_seguem_o_aparelho() {
        val snap = SettingsSnapshot(mapOf("g|console.ps2_quality" to "auto"))
        // Sem saber o chip (aparelho médio): tudo no leve.
        val weak = ConsoleCoreOptions.setup(ps2, "armsx2", snap, null).variables
        assertEquals("OpenGL", weak["armsx2_renderer"])
        assertEquals("1x", weak["armsx2_upscale"])
        // A redução de ciclos fica disponível apenas quando o jogador escolhe "Mais leve".
        assertEquals("100%", weak["armsx2_ee_cycle_rate"])
        assertEquals("disabled", weak["armsx2_ee_cycle_skip"])
        assertEquals("1x", ConsoleCoreOptions.setup(ps2, "play", snap, null).variables["play_res_multi"])
        // Celular forte: nitidez em dobro e leituras exatas.
        val strong = ConsoleCoreOptions.setup(ps2, "armsx2", snap, null, ps2 = Ps2Class.STRONG).variables
        assertEquals("2x", strong["armsx2_upscale"])
        assertEquals("Accurate", strong["armsx2_hw_download_mode"])
        assertEquals("disabled", strong["armsx2_ee_cycle_skip"])
        // Esquentou: um degrau abaixo.
        assertEquals("1x", ConsoleCoreOptions.setup(ps2, "armsx2", snap, null, ps2 = Ps2Class.STRONG, hot = true).variables["armsx2_upscale"])
        // "Mais leve" escolhido pelo jogador vale mais que o chip.
        val light = SettingsSnapshot(mapOf("s|ps2|console.ps2_quality" to "light"))
        assertEquals("100%", ConsoleCoreOptions.setup(ps2, "armsx2", light, null, ps2 = Ps2Class.STRONG).variables["armsx2_ee_cycle_rate"])
        assertEquals("disabled", ConsoleCoreOptions.setup(ps2, "armsx2", light, null, ps2 = Ps2Class.STRONG).variables["armsx2_ee_cycle_skip"])
        // O perfil aprendido não muda o relógio de um chip intermediário no meio da partida.
        val limited = ConsoleCoreOptions.setup(ps2, "armsx2", snap, null, ps2 = Ps2Class.WEAK, ps2Hardware = Ps2Class.OK)
        assertEquals("100%", limited.variables["armsx2_ee_cycle_rate"])
        // Vulkan quando o app decidiu (aparelho aguenta).
        assertEquals("Vulkan", ConsoleCoreOptions.setup(ps2, "armsx2", snap, null, vulkan = true).variables["armsx2_renderer"])
        // Widescreen real só quando pedido.
        assertEquals("enabled", ConsoleCoreOptions.setup(ps2, "armsx2", snap, null, wide = true).variables["armsx2_widescreen_patches"])
    }
}
