package com.retroplay.feature.store

import com.retroplay.domain.settings.Ps2Class
import com.retroplay.domain.settings.Ps2Profile
import com.retroplay.domain.system.SystemRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Ps2ProfilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir get() = folder.root
    private val valid = """{"v":1,"modo":"leve","alvo":"limitados"}"""
    private fun catalog(profile: String = valid, console: String = "ps2"): ParsedStore {
        val raw = """{"versaoCatalogo":3,"jogos":[{"console":"$console","titulo":"Teste","arquivo":"Teste.iso",
            "url":"https://example.org/test.iso","sha256":"${"a".repeat(64)}","bytes":100,"fonte":"https://example.org/",
            "autor":"Equipe","licenca":"Teste","perfilPs2":$profile}]}"""
        return StoreCatalog.parse(raw, "https://example.org/data/jogos.json", SystemRegistry.withExperimental)!!
    }

    @Test fun cachedUntilRemoved() {
        assertNull(Ps2Profiles.lookup(dir,"Teste.iso",null))
        val c = catalog()
        Ps2Profiles.publish(dir,c)
        val profile = Ps2Profiles.lookup(dir,"/Jogos/TESTE.iso",null)!!
        assertEquals("leve",profile.mode)
        assertNull(Ps2Profiles.lookup(dir,"Teste 2.iso",null))
        Ps2Profiles.publish(dir,c.copy(revision = 4, entries = emptyList()))
        Ps2Profiles.publish(dir,c)
        assertNull(Ps2Profiles.lookup(dir,"Teste.iso",null))
    }

    @Test fun malformedProfileDoesNotHideGame() {
        listOf("[]","null","1",valid.replace("leve","livre"),valid.replace("limitados","teste"),
            valid.replace("1","2"),valid.replace("1","1,\"extra\":1")).forEach {
            assertNull(catalog(it).entries.single().ps2Profile)
        }
        assertNull(catalog(valid,"nes").entries.single().ps2Profile)
        File(dir,"ps2-perfis-v1.json").writeText("{")
        assertNull(Ps2Profiles.lookup(dir,"Teste.iso",null))
    }

    @Test fun discOverridesNameAndRequiresExactSerial() {
        val p = Ps2Profile("nativo","SLUS-12345")
        val row = "Teste.iso" to p
        val file = "Teste.iso" to Ps2Profile("leve")
        assertNull(Ps2Profile.match(listOf(row),"Teste.iso",null))
        assertNull(Ps2Profile.match(listOf(row),"Teste.iso","SLUS-12346"))
        assertEquals(p,Ps2Profile.match(listOf(row),"copia.iso",p.serial))
        assertEquals(p,Ps2Profile.match(listOf(file,row),"Teste.iso",p.serial))
        assertNull(Ps2Profile.match(listOf(row,row),"Teste.iso",p.serial))
        assertNull(Ps2Profile.match(listOf(file,file),"Teste.iso",null))
    }

    @Test fun honorsScopeAndOverrides() {
        val p = catalog().entries.single().ps2Profile!!
        assertTrue(p.accepts(Ps2Class.OK,true,false,false))
        assertFalse(p.accepts(Ps2Class.STRONG,true,false,false))
        assertFalse(p.accepts(Ps2Class.OK,false,false,false))
        assertFalse(p.accepts(Ps2Class.OK,true,true,false))
        assertFalse(p.accepts(Ps2Class.OK,true,false,true))
        assertEquals(Ps2Class.WEAK,p.limit(Ps2Class.OK))
        assertTrue(p.copy(target="fortes").accepts(Ps2Class.STRONG,true,false,false))
        assertFalse(p.copy(target="fortes").accepts(Ps2Class.WEAK,true,false,false))
    }

    @Test fun onlyWhitelistedSettings() {
        val p = Ps2Profile("compatibilidade")
        assertEquals("opengl",p.renderer("auto"))
        assertEquals("vulkan",p.renderer("vulkan"))
        val m = mutableMapOf<String,String>()
        p.tune("outro",m)
        assertTrue(m.isEmpty())
        p.tune("play",m)
        assertEquals(mapOf("play_res_multi" to "1x"),m)
        m.clear()
        Ps2Profile("nativo").tune("armsx2",m)
        assertEquals(mapOf("armsx2_upscale" to "1x"),m)
        p.tune("armsx2",m)
        assertEquals("off",m["armsx2_vu1_thread"])
        assertEquals("Accurate",m["armsx2_hw_download_mode"])
        assertEquals("100%",m["armsx2_ee_cycle_rate"])
    }
}
