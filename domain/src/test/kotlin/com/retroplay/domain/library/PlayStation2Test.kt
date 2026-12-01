package com.retroplay.domain.library

import com.retroplay.domain.settings.ConsoleCoreOptions
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayStation2Test {
    private val psx = SystemRegistry.Ids.PLAYSTATION
    private val ps2 = SystemRegistry.Ids.PLAYSTATION_2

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

    @Test
    fun iso_de_ps2_pelo_system_cnf_e_iso_de_ps1_continua_ps1() {
        val ps2Iso = TestDiscs.iso("cdrom0:\\SLUS_203.12;1", key = "BOOT2")
        val ps1Iso = TestDiscs.iso("cdrom:\\SLUS_005.94;1")
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo de PS2.iso", ps2Iso))))
        assertEquals(psx, systemOf(withPs2.identify(target("Jogo de PS1.iso", ps1Iso))))
        assertTrue(DiscImages.isPs2SystemCnf("BOOT2 = cdrom0:\\SLUS_203.12;1\nVER = 1.00"))
        assertFalse(DiscImages.isPs2SystemCnf("BOOT = cdrom:\\SLUS_005.94;1"))
    }

    @Test
    fun pasta_cso_e_chd_grande_viram_ps2() {
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo.chd", ByteArray(10), parent = "PlayStation 2"))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Jogo.cso", ByteArray(10)))))
        assertEquals(ps2, systemOf(withPs2.identify(target("Grande.chd", ByteArray(10), fakeSize = 2_000_000_000L))))
        // .chd pequeno (cabe num CD) sem pasta: PS1. Na pasta do PS1: PS1 mesmo se grande.
        assertEquals(psx, systemOf(withPs2.identify(target("Pequeno.chd", ByteArray(10)))))
        assertEquals(psx, systemOf(withPs2.identify(target("Grande.chd", ByteArray(10), parent = "PlayStation", fakeSize = 2_000_000_000L))))
        // Escolha do usuário vale mais que tudo.
        assertEquals(ps2, systemOf(withPs2.identify(target("Pequeno.chd", ByteArray(10)), userSystem = ps2)))
    }

    @Test
    fun sem_ps2_no_catalogo_tudo_segue_como_antes() {
        val ps2Iso = TestDiscs.iso("cdrom0:\\SLUS_203.12;1", key = "BOOT2")
        assertEquals(psx, systemOf(tvOnly.identify(target("Jogo de PS2.iso", ps2Iso))))
        assertEquals(IdentifyOutcome.NotAGame, tvOnly.identify(target("Jogo.cso", ByteArray(10))))
        assertNull(SystemRegistry.all.firstOrNull { it.id == ps2 })
        // Mas o nome e a capa de um jogo de PS2 já na biblioteca continuam achando o console.
        assertEquals("PlayStation 2", SystemRegistry.byId(ps2)?.displayName)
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
    fun armsx2_usa_opengl_e_play_ajusta_a_resolucao() {
        val snap = SettingsSnapshot(emptyMap())
        assertEquals("OpenGL", ConsoleCoreOptions.setup(ps2, "armsx2", snap, null).variables["armsx2_renderer"])
        assertEquals("2x", ConsoleCoreOptions.setup(ps2, "play", snap, null).variables["play_res_multi"])
    }
}
