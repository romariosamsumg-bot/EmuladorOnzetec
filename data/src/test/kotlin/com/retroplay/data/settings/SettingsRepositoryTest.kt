package com.retroplay.data.settings

import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.CoreOption
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.settings.Scope
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.system.SystemRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val snes = SystemRegistry.Ids.SNES
    private val game = GameKey.of(snes, "Super Mario World (USA).sfc")

    @Test
    fun `grava resolve e remove personalizacoes`() = runTest {
        val repo = DataStoreSettingsRepository(File(tmp.root, "s.preferences_pb"), backgroundScope)
        repo.set(AppSettings.SHADER, ScopeRef.Global, "crt")
        repo.set(AppSettings.SHADER, ScopeRef.system(snes), "lcd")
        repo.set(AppSettings.SHADER, ScopeRef.game(game), "sharp")
        var s = repo.current()
        assertEquals("sharp", s.value(AppSettings.SHADER, snes, game))
        repo.set(AppSettings.SHADER, ScopeRef.game(game), null)
        s = repo.current()
        assertEquals(Scope.SYSTEM, s.resolve(AppSettings.SHADER, snes, game).source)
        repo.setRaw(AppSettings.coreOptionKey("snes9x2010", "a"), ScopeRef.system(snes), "1")
        repo.setRaw(AppSettings.coreOptionKey("snes9x2010", "b"), ScopeRef.system(snes), "2")
        repo.clear(ScopeRef.system(snes), AppSettings.coreOptionPrefix("snes9x2010"))
        s = repo.current()
        assertTrue(s.keysIn(ScopeRef.system(snes), "coreopt.").isEmpty())
        assertEquals("lcd", s.value(AppSettings.SHADER, snes))
    }

    @Test
    fun `importacao do backup substitui tudo de uma vez`() = runTest {
        val repo = DataStoreSettingsRepository(File(tmp.root, "i.preferences_pb"), backgroundScope)
        repo.set(AppSettings.THEME, ScopeRef.Global, "oled")
        repo.importRaw(mapOf("g|video.shader" to "crt", "j|$game|emu.rewind" to "true", "lixo" to "x"))
        assertEquals(mapOf("g|video.shader" to "crt", "j|$game|emu.rewind" to "true"), repo.current().raw)
        repo.importRaw(mapOf("g|ui.theme" to "oled"), replace = false)
        assertEquals(3, repo.current().raw.size)
    }

    @Test
    fun `preferencias pessoais ficam no perfil ativo`() = runTest {
        val repo = DataStoreSettingsRepository(File(tmp.root, "p.preferences_pb"), backgroundScope)
        repo.set(AppSettings.THEME, ScopeRef.Global, "oled")
        repo.set(AppSettings.SHADER, ScopeRef.Global, "crt")
        assertEquals(mapOf("p|1|ui.theme" to "oled", "g|video.shader" to "crt"), repo.current().raw)
        repo.set(AppSettings.ACTIVE_PROFILE, ScopeRef.Global, "2")
        assertEquals("dark", repo.current().value(AppSettings.THEME))
        assertEquals("crt", repo.current().value(AppSettings.SHADER))
        repo.set(AppSettings.MUSIC, ScopeRef.Global, false)
        assertEquals("false", repo.current().raw["p|2|ui.music"])
        // Restaurar o padrão das pessoais limpa só o perfil ativo.
        repo.clear(ScopeRef.Global, "ui.")
        assertEquals(null, repo.current().raw["p|2|ui.music"])
        assertEquals("oled", repo.current().raw["p|1|ui.theme"])
        repo.set(AppSettings.ACTIVE_PROFILE, ScopeRef.Global, "1")
        assertEquals("oled", repo.current().value(AppSettings.THEME))
        repo.clear(ScopeRef.profile(1))
        assertEquals("dark", repo.current().value(AppSettings.THEME))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `configuracao global nao aceita nivel de console`() = runTest {
        DataStoreSettingsRepository(File(tmp.root, "x.preferences_pb"), backgroundScope).set(AppSettings.THEME, ScopeRef.system(snes), "oled")
    }

    @Test
    fun `cache de opcoes de nucleo`() {
        val cache = CoreOptionsCache(tmp.newFolder("co"))
        cache.save("snes9x2010", listOf(CoreOption.parse("snes9x_2010_aspect", "Aspect; 4:3|uncorrected", null)))
        val loaded = cache.load("snes9x2010").single()
        assertEquals(listOf("4:3", "uncorrected"), loaded.values)
        assertTrue(cache.load("fbneo").isEmpty())
    }

    @Test
    fun `uso de armazenamento`() {
        val files = tmp.newFolder("files")
        File(files, "states/snes/x").mkdirs()
        File(files, "states/snes/x/slot_1.state").writeBytes(ByteArray(100))
        File(files, "cores/arm64-v8a").mkdirs()
        File(files, "cores/arm64-v8a/a.so").writeBytes(ByteArray(50))
        val r = StorageUsage.report(files, tmp.newFolder("cache"), gamesBytes = 7)
        assertEquals(100L, r.saves)
        assertEquals(50L, r.cores)
        assertEquals(7L, r.games)
    }
}
