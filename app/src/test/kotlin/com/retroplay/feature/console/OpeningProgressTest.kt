package com.retroplay.feature.console

import org.junit.Test
import org.junit.Assert.*
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

class OpeningProgressTest {
    @get:Rule val tmp = TemporaryFolder()
    @Test fun avoidsMisleadingPercentages() {
        val p = OpeningProgress(OpeningStep.COPY,"teste.iso",3_000_000_000L,4_000_000_000L)
        assertEquals(75,p.percent)
        assertEquals(99,p.copy(bytes=p.total-1).percent)
        assertEquals(100,p.copy(bytes=p.total).percent)
        assertNull(p.copy(total=0).percent)
        assertNull(p.copy(total=-1).fraction)
        assertNull(p.copy(bytes=p.total+1).fraction)
    }
    @Test fun reportsCopyAndExtractionSeparately() {
        val size = 3*1024*1024+17
        val data = ByteArrayOutputStream()
        ZipOutputStream(data).use {
            it.putNextEntry(ZipEntry("jogo.iso"))
            it.write(ByteArray(size))
            it.closeEntry()
        }
        val events = mutableListOf<OpeningProgress>()
        val files = runBlocking {
            GamePackages(setOf("iso","zip")).install(tmp.newFolder("roms"),"pacote.zip",
                {data.toByteArray().inputStream()},{},knownSize=data.size().toLong(),progress={events.add(it)})
        }
        assertEquals(size.toLong(),files.single().length())
        assertTrue(events.any { it.name=="pacote.zip" && it.step==OpeningStep.COPY && it.percent==100 })
        val values=events.filter{it.name=="jogo.iso" && it.step==OpeningStep.EXTRACT}.mapNotNull { it.percent }
        assertEquals(0,values.first())
        assertEquals(100,values.last())
        assertTrue(values.any { it in 1..99 })
        assertEquals(values.sorted(),values)
    }
}
