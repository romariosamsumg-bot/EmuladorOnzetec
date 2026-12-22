package com.retroplay.feature.game.perf

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class VulkanGateTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("vulkan_gate_test", Context.MODE_PRIVATE)
        .also { it.edit().clear().commit() }

    @Test
    fun funcionou_fica_lembrado_e_tentativa_sem_fim_vira_falha() {
        val gate = VulkanGate(prefs, "celular", 355)
        assertFalse(gate.settleUnfinished())
        gate.begin()
        gate.worked()
        assertFalse(gate.settleUnfinished())
        assertFalse(gate.failedBefore())
        // O app fechou no meio (travou): a próxima abertura conta como falha.
        gate.begin()
        assertTrue(VulkanGate(prefs, "celular", 355).settleUnfinished())
        assertTrue(gate.failedBefore())
        // Funcionou depois (ex.: "Vulkan" escolhido à mão): apaga a falha.
        gate.begin()
        gate.worked()
        assertFalse(gate.failedBefore())
    }

    @Test
    fun sair_antes_de_saber_nao_e_falha_e_versao_nova_tenta_de_novo() {
        val gate = VulkanGate(prefs, "celular", 355)
        gate.begin()
        gate.abandon()
        assertFalse(gate.settleUnfinished())
        assertFalse(gate.failedBefore())
        gate.begin()
        gate.failed()
        assertTrue(gate.failedBefore())
        assertFalse(VulkanGate(prefs, "celular", 356).failedBefore())
        assertFalse(VulkanGate(prefs, "outro", 355).failedBefore())
    }
}
