package com.branchphotovault.data.repository

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32

class BackupZipReaderTest {
    private fun archive(count: Int = 3, stored: Boolean = false): ByteArray {
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            if(stored) zip.setLevel(0)
            fun entry(name:String, data:ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            entry("manifest.json",byteArrayOf(1,2,3))
            repeat(count) { i ->
                repeat(2) { v -> entry("photos/$i-$v.jpg",byteArrayOf(5,6,7)) }
            }
        }
        return bytes.toByteArray()
    }
    private fun restore(data:ByteArray,count:Int,check:()->Unit={}) {
        BackupZipReader(ByteArrayInputStream(data),check).use { reader ->
            assertArrayEquals(byteArrayOf(1,2,3),reader.manifest())
            repeat(count) { i -> repeat(2) { v ->
                val out=ByteArrayOutputStream()
                assertEquals(3L,reader.image(i,v,out))
                assertArrayEquals(byteArrayOf(5,6,7),out.toByteArray())
                assertEquals(CRC32().apply { update(out.toByteArray()) }.value,reader.lastCrc)
            } }
            reader.finish(count)
            assertEquals(data.size.toLong(),reader.bytesRead)
        }
    }
    @Test fun oldAndFastZip() { restore(archive(),3); restore(archive(stored=true),3) }
    @Test fun missingCentralDirectoryRejected() {
        val data=archive()
        assertTrue(runCatching { restore(data.copyOf(data.size-22),3) }.isFailure)
        assertTrue(runCatching { restore(data.copyOf(data.size/2),3) }.isFailure)
    }
    @Test fun invalidCrcRejected() {
        val out=ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("manifest.json"));z.write(byteArrayOf(1,2,3));z.closeEntry()
            val b=byteArrayOf(5,6,7)
            z.putNextEntry(ZipEntry("photos/0-0.jpg").apply {
                method=ZipEntry.STORED;size=3;crc=CRC32().apply{update(b)}.value
            });z.write(b);z.closeEntry()
            z.putNextEntry(ZipEntry("photos/0-1.jpg"));z.write(b);z.closeEntry()
        }
        val data=out.toByteArray()
        val at=data.indices.first { i -> i+2<data.size && data[i]==5.toByte() && data[i+1]==6.toByte() && data[i+2]==7.toByte() }
        data[at]=8
        assertTrue(runCatching{restore(data,1)}.isFailure)
    }
    @Test fun cancelWhileReading() {
        var checks=0
        val failure=runCatching { restore(archive(),3) {
            if(++checks>=5) throw java.util.concurrent.CancellationException()
        } }.exceptionOrNull()
        assertTrue(failure is java.util.concurrent.CancellationException)
    }
    @Test fun zip64EntryCount() { restore(archive(32768,true),32768) }
}
