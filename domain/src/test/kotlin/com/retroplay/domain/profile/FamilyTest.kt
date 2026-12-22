package com.retroplay.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyTest {
    @Test
    fun pin_fica_protegido_e_so_o_certo_confere() {
        val stored = PinHash.create("1234")
        assertFalse("1234" in stored)
        assertTrue(stored.startsWith("v1$"))
        assertTrue(PinHash.verify(stored, "1234"))
        assertFalse(PinHash.verify(stored, "1235"))
        assertFalse(PinHash.verify(stored, ""))
        // Sal diferente a cada vez: o mesmo PIN não gera o mesmo texto.
        assertNotEquals(stored, PinHash.create("1234"))
        assertFalse(PinHash.isLegacy(stored))
    }

    @Test
    fun pin_antigo_gravado_puro_ainda_vale() {
        assertTrue(PinHash.isLegacy("4321"))
        assertTrue(PinHash.verify("4321", "4321"))
        assertFalse(PinHash.verify("4321", "1234"))
        assertFalse(PinHash.verify("", "1234"))
        assertFalse(PinHash.verify("v1\$lixo", "1234"))
    }

    @Test
    fun codigo_de_recuperacao_aceita_digitacao_solta() {
        val code = RecoveryCode.generate()
        assertTrue(code, Regex("[2-9A-Z]{4}-[2-9A-Z]{4}").matches(code))
        assertFalse(code.any { it in "01OIL" })
        assertEquals(code, RecoveryCode.normalize(code.lowercase().replace("-", " ")))
        assertEquals("K7M2-Q9XP", RecoveryCode.normalize("k7m2q9xp"))
        val stored = PinHash.create(code)
        assertTrue(PinHash.verify(stored, RecoveryCode.normalize(" ${code.lowercase()} ")))
    }

    @Test
    fun espera_cresce_depois_de_cinco_erros() {
        var a = PinAttempts()
        repeat(4) { a = a.failed(1_000) }
        assertFalse(a.isLocked(1_000))
        a = a.failed(1_000) // 5º erro
        assertTrue(a.isLocked(1_000))
        assertEquals(31_000, a.lockedUntil())
        assertFalse(a.isLocked(31_000))
        a = a.failed(40_000) // 6º: 1 min
        assertEquals(100_000, a.lockedUntil())
        repeat(10) { a = a.failed(200_000) }
        assertEquals(200_000 + PinAttempts.MAX_WAIT_MS, a.lockedUntil())
        // Gravado e lido de volta (fechar e abrir o app não zera).
        assertEquals(a, PinAttempts.decode(a.encode()))
        assertEquals(PinAttempts(), PinAttempts.decode(""))
        assertEquals(PinAttempts(), PinAttempts.decode("lixo"))
    }

    @Test
    fun tipo_de_perfil_desconhecido_vira_adulto() {
        assertEquals(ProfileKind.CHILD, ProfileKind.of("CHILD"))
        assertEquals(ProfileKind.ADULT, ProfileKind.of(null))
        assertEquals(ProfileKind.ADULT, ProfileKind.of("?"))
        val p = Profile(2, "Ana", 0, kind = ProfileKind.CHILD)
        assertTrue(p.isChild)
        assertFalse(p.hasPin)
    }
}
