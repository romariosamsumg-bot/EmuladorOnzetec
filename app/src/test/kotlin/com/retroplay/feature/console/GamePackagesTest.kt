package com.retroplay.feature.console

import java.io.*
import java.util.zip.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.*
import org.apache.commons.compress.archivers.tar.*

class GamePackagesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val packs = GamePackages(setOf("zip","7z","bin","iso","cue","nes","gba","zso"))
    private val root get() = File(tmp.root,"roms")
    private fun zip(vararg entries: Pair<String,ByteArray>) = ByteArrayOutputStream().also { stream ->
        ZipOutputStream(stream).use { out -> entries.forEach { (name,data) ->
            out.putNextEntry(ZipEntry(name)); out.write(data); out.closeEntry()
        } }
    }.toByteArray()
    private val bytes = ByteArray(12456) { it.toByte() }
    private fun install(name:String, data:ByteArray) = runBlocking {
        packs.install(root,name,{ data.inputStream() },{})
    }
    @Test fun nestedAndReuse() {
        val input = zip("sub/1.ZIP" to zip("t.iso" to bytes),"2.gba" to bytes,"2.txt" to bytes)
        val items = install("discos.ZIP",input)
        assertEquals(setOf("t.iso","2.gba"),items.map { it.name }.toSet())
        assertArrayEquals(bytes,items.first().readBytes())
        assertEquals(items,install("discos.ZIP",input))
        assertEquals(1,root.listFiles()!!.size)
    }
    @Test fun arcade() {
        val input = zip("chip.bin" to bytes,"chip.p1" to bytes)
        val single = install("fliperama.zip",input).single()
        assertEquals("fliperama.zip",single.name)
        assertArrayEquals(input,single.readBytes())
    }
    @Test fun disc() {
        val result = install("ps.zip",zip("cd/test.bin" to bytes,"cd/test.cue" to "FILE \"test.bin\" BINARY".toByteArray()))
        assertEquals("test.cue",result.first().name)
        assertTrue(File(result.first().parentFile,"test.bin").isFile)
    }
    @Test fun noPartialFiles() {
        for (data in listOf(zip("ok.iso" to bytes,"../unsafe.iso" to bytes),bytes,zip("/abs.iso" to bytes))) {
            assertTrue(runCatching { install("bad.zip",data) }.isFailure)
            assertEquals(0,root.listFiles()!!.size)
            assertEquals(1,tmp.root.listFiles()!!.size)
        }
    }
    @Test fun space() {
        runBlocking {
            val err = runCatching { packs.install(root,"big.zip",{ bytes.inputStream() },{},knownSize=48L*1024*1024*1024) }.exceptionOrNull()
            if (tmp.root.usableSpace < 48L*1024*1024*1024) assertEquals("ENOSPC",err?.message)
        }
    }
    @Test fun seven() {
        val file = tmp.newFile("archive.7z")
        SevenZOutputFile(file).use { out ->
            out.putArchiveEntry(SevenZArchiveEntry().apply { name = "ps2.zso"; size = bytes.size.toLong() })
            out.write(bytes); out.closeArchiveEntry()
        }
        assertArrayEquals(bytes,install(file.name,file.readBytes()).single().readBytes())
    }
    @Test fun tarGz() {
        val data = ByteArrayOutputStream()
        TarArchiveOutputStream(GZIPOutputStream(data)).use { out ->
            out.putArchiveEntry(TarArchiveEntry("./run.nes").apply { size = bytes.size.toLong() })
            out.write(bytes); out.closeArchiveEntry()
        }
        assertArrayEquals(bytes,install("set.tar.gz",data.toByteArray()).single().readBytes())
        val raw = ByteArrayOutputStream()
        GZIPOutputStream(raw).use { it.write(bytes) }
        assertArrayEquals(bytes,install("run.gba.gz",raw.toByteArray()).single().readBytes())
    }
}
