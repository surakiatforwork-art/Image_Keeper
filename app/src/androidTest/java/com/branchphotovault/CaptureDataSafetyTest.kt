package com.branchphotovault

import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.repository.*
import com.branchphotovault.util.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CaptureDataSafetyTest {
    @Test fun sourceSurvivesFailedDbInsertAndIsRemovedOnlyAfterSuccess() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "keeper-safety-" + UUID.randomUUID()).apply { mkdirs() }
        val files = File(root, "files").apply { mkdirs() }
        val cache = File(root, "cache").apply { mkdirs() }
        val ctx = object : ContextWrapper(base) {
            override fun getFilesDir() = files
            override fun getCacheDir() = cache
        }
        val db = Room.inMemoryDatabaseBuilder(base, AppDatabase::class.java).build()
        val dao = db.photoDao()
        val branch = BranchEntity("TEST", "001", "Test shop", null, null, null)
        val settings = SettingsRepository(base)
        val storage = FileStorageManager(ctx)
        val source = storage.createCaptureTempFile(branch.account, branch.branchCode)
        val bitmap = Bitmap.createBitmap(60,80,Bitmap.Config.ARGB_8888)
        try {
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,92,it)) }
            val original = source.readBytes()
            File(cache, "disposable.jpg").writeText("cache")
            assertTrue(cache.deleteRecursively())
            assertArrayEquals(original, source.readBytes())
            val fault = object : PhotoDao by dao {
                override suspend fun insert(photo: PhotoEntity) { throw IllegalStateException("test insert failure") }
            }
            fun repository(d: PhotoDao) = PhotoRepository(d, db.branchDao(), settings, ImageProcessor(ctx), MediaStoreExporter(ctx), ctx)
            val failed = runCatching { repository(fault).saveCapturedPhoto(branch,source.absolutePath,null,null,false) }
            assertTrue(failed.isFailure)
            assertArrayEquals(original,source.readBytes())
            assertTrue(dao.getAllForTransfer().isEmpty())
            assertFalse(File(files, "photos").walkTopDown().any { it.isFile })
            assertFalse(File(files, "thumbs").walkTopDown().any { it.isFile })
            val repo = repository(dao)
            val saved = repo.saveCapturedPhoto(branch,source.absolutePath,null,null,false)
            assertFalse(source.exists())
            assertTrue(File(saved.localMainPath).isFile)
            assertTrue(File(saved.localThumbPath).isFile)
            assertEquals("001",dao.getPhotoById(saved.id)?.branchCode)
            val mainBytes = File(saved.localMainPath).readBytes()
            val thumbBytes = File(saved.localThumbPath).readBytes()
            cache.mkdirs()
            File(cache, "arbitrary.tmp").writeText("cache")
            assertTrue(cache.deleteRecursively())
            assertArrayEquals(mainBytes, File(saved.localMainPath).readBytes())
            assertArrayEquals(thumbBytes, File(saved.localThumbPath).readBytes())
            assertNotNull(dao.getPhotoById(saved.id))
            cache.mkdirs()
            val duplicate = saved.copy(id=UUID.randomUUID().toString())
            dao.insert(duplicate)
            repo.deletePhotos(listOf(saved.id))
            assertTrue(File(saved.localMainPath).isFile)
            repo.deletePhotos(listOf(duplicate.id))
            assertFalse(File(saved.localMainPath).exists())
            assertFalse(File(saved.localThumbPath).exists())
            val transferred = File(files,"transfers/test/0-0.jpg").apply { parentFile!!.mkdirs(); writeText("test") }
            val outside = File(cache,"outside.jpg").apply { writeText("keep") }
            storage.deleteFile(transferred.absolutePath)
            storage.deleteFile(outside.absolutePath)
            assertFalse(transferred.exists())
            assertTrue(outside.exists())
        } finally {
            bitmap.recycle()
            db.close()
            root.deleteRecursively()
        }
    }
}
