package com.retroplay.feature.family

import com.retroplay.domain.profile.PinCheck
import com.retroplay.domain.profile.PinHash
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.fakes.InMemorySettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyGateTest {
    private val settings = InMemorySettings()
    private var now = 1_000_000L
    private val gate = FamilyGate(settings) { now }

    private fun waitFor(check: () -> Boolean) {
        val end = System.currentTimeMillis() + 3_000
        while (!check()) { check(System.currentTimeMillis() < end); Thread.sleep(10) }
    }

    @Test
    fun cria_pin_protegido_e_codigo_que_recupera() = runBlocking {
        val code = gate.setPin("2468")
        val stored = settings.current().value(AppSettings.PARENTAL_PIN)
        assertFalse(stored.contains("2468"))
        assertEquals(PinCheck.Ok, gate.check("2468"))
        assertEquals(PinCheck.Wrong, gate.check("1111"))
        assertTrue(gate.hasRecovery)
        assertEquals(PinCheck.Ok, gate.checkRecovery(code.lowercase()))
        assertEquals(PinCheck.Wrong, gate.checkRecovery("AAAA-AAAA"))
        // Novo código: o antigo deixa de valer.
        val other = gate.newRecoveryCode()
        assertEquals(PinCheck.Wrong, gate.checkRecovery(code))
        assertEquals(PinCheck.Ok, gate.checkRecovery(other))
    }

    @Test
    fun cinco_erros_fazem_esperar_e_a_espera_e_gravada() = runBlocking {
        gate.setPin("2468")
        repeat(4) { assertEquals(PinCheck.Wrong, gate.check("0000")) }
        assertTrue(gate.check("0000") is PinCheck.Locked)
        // Nem o PIN certo passa durante a espera.
        assertTrue(gate.check("2468") is PinCheck.Locked)
        waitFor { settings.snapshots.value.value(AppSettings.PARENTAL_ATTEMPTS).startsWith("5:") }
        // Outro porteiro (app reaberto) lê a espera gravada.
        val reopened = FamilyGate(settings) { now }
        waitFor { reopened.lockedUntil() > 0 }
        now += 31_000
        assertEquals(PinCheck.Ok, gate.check("2468"))
        waitFor { settings.snapshots.value.value(AppSettings.PARENTAL_ATTEMPTS).isEmpty() }
    }

    @Test
    fun pin_antigo_puro_e_regravado_protegido_no_primeiro_acerto() = runBlocking {
        settings.set(AppSettings.PARENTAL_PIN, ScopeRef.Global, "1357")
        waitFor { gate.hasPin }
        assertFalse(gate.hasRecovery)
        assertEquals(PinCheck.Ok, gate.check("1357"))
        waitFor { !PinHash.isLegacy(settings.snapshots.value.value(AppSettings.PARENTAL_PIN)) }
        assertTrue(PinHash.verify(settings.current().value(AppSettings.PARENTAL_PIN), "1357"))
    }

    @Test
    fun perfil_abre_com_o_pin_dele_ou_o_do_responsavel() = runBlocking {
        gate.setPin("2468")
        val dad = Profile(2, "Pai", 0, pinHash = PinHash.create("9999"))
        assertEquals(PinCheck.Ok, gate.check("9999", dad))
        assertEquals(PinCheck.Ok, gate.check("2468", dad))
        assertEquals(PinCheck.Wrong, gate.check("1111", dad))
        // O PIN do perfil não abre a área do responsável.
        assertEquals(PinCheck.Wrong, gate.check("9999"))
    }

    @Test
    fun tirar_o_pin_desliga_as_protecoes() = runBlocking {
        gate.setPin("2468")
        settings.set(AppSettings.PARENTAL_SETTINGS, ScopeRef.Global, true)
        gate.removePin()
        val s = settings.current()
        assertFalse(gate.hasPin)
        assertEquals("", s.value(AppSettings.PARENTAL_PIN))
        assertEquals("", s.value(AppSettings.PARENTAL_RECOVERY))
        assertFalse(s.value(AppSettings.PARENTAL_SETTINGS))
    }
}
