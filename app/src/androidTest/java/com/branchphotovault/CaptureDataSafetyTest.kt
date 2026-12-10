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
    @Test fun recoveredQueueKeepsEachBranchAndDoesNotDuplicate() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "keeper-queue-" + UUID.randomUUID()).apply { mkdirs() }
        val files = File(root, "files").apply { mkdirs() }
        val cache = File(root, "cache").apply { mkdirs() }
        val ctx = object : ContextWrapper(base) {
            override fun getFilesDir() = files
            override fun getCacheDir() = cache
            override fun getApplicationContext(): android.content.Context = this
        }
        val db = Room.inMemoryDatabaseBuilder(base, AppDatabase::class.java).build()
        val repo = PhotoRepository(db.photoDao(),db.branchDao(),SettingsRepository(base),
            ImageProcessor(ctx),MediaStoreExporter(ctx),ctx)
        val controller = KeeperCaptureController(ctx, db, repo)
        val storage = FileStorageManager(ctx)
        val inbox = com.phantom.camera.core.CaptureInbox(File(files,"capture_temp"))
        val bitmap = Bitmap.createBitmap(60,80,Bitmap.Config.ARGB_8888)
        try {
            val identities = listOf("7-ELEVEN" to "56","CJ" to "730","7-ELEVEN" to "00056")
            val captures = identities.mapIndexed { index, (account,branch) ->
                val source = storage.createCaptureTempFile(account,branch)
                source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG,92,it)) }
                val payload = org.json.JSONObject().put("id", UUID.randomUUID().toString())
                    .put("account",account).put("branch",branch).put("shop","Shop $branch")
                    .put("route",org.json.JSONObject.NULL).put("note",org.json.JSONObject.NULL).toString()
                inbox.write(source,payload,1000L+index)
                source
            }
            db.captureJobs().insert(inbox.read(inbox.journal(captures.first())))
            assertTrue(cache.deleteRecursively())
            assertFalse(controller.queue.drain())
            val rows = db.photoDao().getAllForTransfer()
            assertEquals(listOf("00056","730","00056"),rows.map { it.branchCode })
            assertEquals(listOf("7-ELEVEN","CJ MORE","7-ELEVEN"),rows.map { it.account })
            assertEquals(listOf(1000L,1001L,1002L),rows.map { it.createdAt })
            assertEquals(listOf("Shop 56","Shop 730","Shop 56"),rows.map { it.shopName })
            assertEquals(listOf("00056 Shop 56","730 Shop 730","00056 Shop 56"),rows.map { it.tag })
            assertTrue(rows.all { File(it.localMainPath).isFile && File(it.localThumbPath).isFile })
            assertTrue(captures.none { it.exists() })
            assertTrue(inbox.pending().isEmpty())
            assertTrue(db.captureJobs().all().isEmpty())
            assertFalse(controller.queue.drain())
            assertEquals(3,db.photoDao().getAllForTransfer().size)
        } finally {
            controller.queue.close()
            bitmap.recycle()
            db.close()
            root.deleteRecursively()
        }
    }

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
                override suspend fun insertWithCurrentName(photo: PhotoEntity) { throw IllegalStateException("test insert failure") }
            }
            fun repository(d: PhotoDao) = PhotoRepository(d, db.branchDao(), settings, ImageProcessor(ctx), MediaStoreExporter(ctx), ctx)
            val failed = runCatching { repository(fault).saveCapturedPhoto(branch,source.absolutePath,null,false) }
            assertTrue(failed.isFailure)
            assertArrayEquals(original,source.readBytes())
            assertTrue(dao.getAllForTransfer().isEmpty())
            assertFalse(File(files, "photos").walkTopDown().any { it.isFile })
            assertFalse(File(files, "thumbs").walkTopDown().any { it.isFile })
            val repo = repository(dao)
            val saved = repo.saveCapturedPhoto(branch,source.absolutePath,null,false)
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
