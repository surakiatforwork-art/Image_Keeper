package com.branchphotovault.data.repository

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import java.util.zip.ZipFile
import java.util.zip.Deflater
import kotlin.system.measureNanoTime

class BackupZipWriterTest {
    private fun fixture(block: (File, List<Pair<BackupImage, BackupImage>>) -> Unit) {
        val dir = java.nio.file.Files.createTempDirectory("keeper-backup-test").toFile()
        try {
            val main = File(dir,"main.jpg")
            val thumb = File(dir,"thumb.jpg")
            for (file in listOf(main,thumb)) {
                requireNotNull(javaClass.getResourceAsStream("/backup-fixture/" + file.name)).use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            val pair = BackupZipWriter.inspect(main) to BackupZipWriter.inspect(thumb)
            block(dir, List(24) { pair })
        } finally { dir.deleteRecursively() }
    }

    @Test fun exactBytesAndManifestAndProgress() = fixture { dir, images ->
        val output = File(dir, "backup.zip")
        val manifest = """{"format":"image-keeper-transfer-v1","photos":[{"tag":"CJ","note":"unchanged"}]}""".toByteArray()
        val progress = mutableListOf<BackupProgress>()
        BackupZipWriter.write(output.outputStream(),manifest,images,{}, { progress += it })
        assertEquals(0L,progress.first().bytes)
        assertEquals(24,progress.last().photos)
        assertEquals(progress.last().totalBytes,progress.last().bytes)
        assertTrue(progress.zipWithNext().all { (a,b) -> b.bytes>=a.bytes && b.photos>=a.photos })
        ZipFile(output).use { zip ->
            assertEquals(49,zip.size())
            assertArrayEquals(manifest,zip.getInputStream(zip.getEntry("manifest.json")).use { it.readBytes() })
            images.forEachIndexed { i,pair ->
                listOf(pair.first,pair.second).forEachIndexed { v,f ->
                    assertArrayEquals(f.file.readBytes(),zip.getInputStream(zip.getEntry("photos/$i-$v.jpg")).use { it.readBytes() })
                }
            }
        }
        // Existing import uses ZipInputStream and the same manifest-first entry order.
        ZipInputStream(output.inputStream()).use { zip ->
            assertEquals("manifest.json",zip.nextEntry.name)
            assertArrayEquals(manifest,zip.readBytes())
            images.forEachIndexed { i,pair ->
                listOf(pair.first,pair.second).forEachIndexed { v,f ->
                    assertEquals("photos/$i-$v.jpg",zip.nextEntry.name)
                    assertArrayEquals(f.file.readBytes(),zip.readBytes())
                }
            }
            assertNull(zip.nextEntry)
        }
    }

    @Test fun cancellationDuringSingleImage() = fixture { dir, images ->
        var latest: BackupProgress? = null
        try {
            BackupZipWriter.write(File(dir,"cancel.zip").outputStream(),byteArrayOf(1),images,
                { if ((latest?.bytes ?: 0)>0) throw java.util.concurrent.CancellationException("cancel") },
                { latest=it })
            fail("cancel must interrupt export")
        } catch(_: java.util.concurrent.CancellationException) {
            assertEquals(0,latest!!.photos)
            assertTrue(latest!!.bytes<latest!!.totalBytes)
        }
    }

    @Test fun rejectMissingOrChangedImage() = fixture { dir, images ->
        val missing = File(dir,"missing.jpg")
        assertTrue(runCatching { BackupZipWriter.inspect(missing) }.isFailure)
        images.first().first.file.appendBytes(byteArrayOf(1))
        assertTrue(runCatching {
            BackupZipWriter.write(ByteArrayOutputStream(), byteArrayOf(1), images, {}, {})
        }.isFailure)
    }

    @Test fun destinationFailurePropagates() = fixture { _, images ->
        val output = object : java.io.OutputStream() {
            override fun write(b:Int) { throw IOException("disk full") }
        }
        assertTrue(runCatching { BackupZipWriter.write(output,byteArrayOf(1),images,{}, {}) }.isFailure)
    }

    @Test fun benchmarkJpegZip() = fixture { dir, images ->
        fun run(level:Int): Pair<Double,Long> {
            val dest=File(dir,"level-$level.zip")
            val ms=measureNanoTime { BackupZipWriter.write(dest.outputStream(),byteArrayOf(1),images,{}, {},level) }/1e6
            return ms to dest.length()
        }
        run(Deflater.NO_COMPRESSION);run(Deflater.DEFAULT_COMPRESSION)
        val old=run(Deflater.DEFAULT_COMPRESSION)
        val fast=run(Deflater.NO_COMPRESSION)
        println("BACKUP_BENCHMARK images="+images.size+" inputBytes="+images.sumOf{it.first.size+it.second.size}+" defaultMs="+old.first+" noCompressionMs="+fast.first+" defaultZip="+old.second+" fastZip="+fast.second)
    }
}
