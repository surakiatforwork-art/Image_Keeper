package com.branchphotovault.data.repository

import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class BackupImage(val file: File, val size: Long, val modified: Long)
data class BackupProgress(val photos: Int, val totalPhotos: Int, val bytes: Long, val totalBytes: Long,
    val staged: Int = 0, val skipped: Int = 0, val conflicts: Int = 0, val filtered: Int = 0) {
    val fraction: Float get() = if (totalBytes > 0) (bytes.toDouble()/totalBytes).toFloat().coerceIn(0f, 1f) else if (totalPhotos > 0) (photos.toFloat()/totalPhotos).coerceIn(0f,1f) else 0f
}

internal object BackupZipWriter {
    fun inspect(file: File): BackupImage {
        val size = file.length()
        require(file.isFile && size in 1..100L*1024*1024) { "Missing or invalid source image: " + file.name }
        return BackupImage(file, size, file.lastModified())
    }

    // DEFLATED level 0 for JPEGs: streaming ZIP CRC, no pre-read or costly recompression.
    fun write(output: OutputStream, manifest: ByteArray, images: List<Pair<BackupImage, BackupImage>>,
              check: () -> Unit, progress: (BackupProgress) -> Unit, imageLevel: Int = Deflater.NO_COMPRESSION) {
        output.use { stream ->
            require(manifest.size <= 32*1024*1024 && images.size in 1..100_000)
            val total = images.sumOf { it.first.size + it.second.size }
            var done = 0L
            val buffer = ByteArray(256*1024)
            ZipOutputStream(stream.buffered(256*1024)).use { zip ->
                check()
                zip.setLevel(Deflater.BEST_SPEED)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest)
                zip.closeEntry()
                zip.setLevel(imageLevel)
                progress(BackupProgress(0, images.size, 0, total))
                images.forEachIndexed { i, pair ->
                    listOf(pair.first, pair.second).forEachIndexed { variant, source ->
                        check()
                        require(source.file.length() == source.size && source.file.lastModified() == source.modified) { "Source image changed during backup." }
                        zip.putNextEntry(ZipEntry("photos/$i-$variant.jpg"))
                        var read = 0L
                        source.file.inputStream().use { input ->
                            while (true) {
                                check()
                                val count = input.read(buffer)
                                if (count < 0) break
                                read += count
                                require(read <= source.size) { "Source image grew during backup." }
                                zip.write(buffer, 0, count)
                                done += count
                                progress(BackupProgress(i, images.size, done, total))
                            }
                        }
                        require(read == source.size && source.file.lastModified() == source.modified) { "Source image changed during backup." }
                        zip.closeEntry()
                    }
                    progress(BackupProgress(i+1, images.size, done, total))
                }
                check()
                zip.finish()
            }
        }
        check()
    }
}
