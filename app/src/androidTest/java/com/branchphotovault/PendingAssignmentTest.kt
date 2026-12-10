package com.branchphotovault

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.repository.PendingPhotoRepository
import com.branchphotovault.integration.StoreContextLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PendingAssignmentTest {
    @Test fun localTestBranchAcceptsBatchWithoutRelaxingExternalLink() = runBlocking<Unit> {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val repo=PendingPhotoRepository(ctx,db)
        val root=File(ctx.filesDir,"pending_photos").apply{mkdirs()}
        val rows=(1..2).map { n ->
            val id=UUID.randomUUID().toString()
            val main=File(root,id+"_main.jpg").apply { writeBytes(byteArrayOf(1,2,n.toByte())) }
            val thumb=File(root,id+"_thumb.jpg").apply { writeBytes(byteArrayOf(4,5,n.toByte())) }
            PendingPhoto(id,main.absolutePath,thumb.absolutePath,1760000000000L+n)
        }
        try {
            db.branchDao().insertForTransfer(BranchEntity("7-ELEVEN","0","test 0000",null,null,null))
            rows.forEach { db.pendingPhotos().insert(it) }
            assertNull(StoreContextLink.create("7-ELEVEN","0"))
            val failed=runCatching { repo.assign(rows.map{it.id},"7-ELEVEN","99999") }
            assertTrue(failed.isFailure)
            assertEquals(2,db.pendingPhotos().count())
            assertTrue(rows.all{File(it.mainPath).isFile && File(it.thumbPath).isFile})
            assertEquals(2,repo.assign(rows.map{it.id},"7-ELEVEN","0"))
            assertEquals(0,db.pendingPhotos().count())
            assertEquals(2,db.photoDao().getAllForTransfer().size)
            rows.forEachIndexed { i,row ->
                val photo=requireNotNull(db.photoDao().getPhotoById(row.id))
                assertEquals("0",photo.branchCode)
                assertEquals("test 0000",photo.shopName)
                assertEquals(row.createdAt,photo.createdAt)
                assertArrayEquals(byteArrayOf(1,2,(i+1).toByte()),File(photo.localMainPath).readBytes())
                assertArrayEquals(byteArrayOf(4,5,(i+1).toByte()),File(photo.localThumbPath).readBytes())
                assertFalse(File(row.mainPath).exists())
                assertFalse(File(row.thumbPath).exists())
            }
            assertTrue(runCatching { repo.assign(rows.map{it.id},"7-ELEVEN","0") }.isFailure)
            assertEquals(2,db.photoDao().getAllForTransfer().size)
        } finally {
            db.photoDao().getAllForTransfer().forEach { File(it.localMainPath).delete();File(it.localThumbPath).delete() }
            rows.forEach { File(it.mainPath).delete();File(it.thumbPath).delete() }
            db.close()
        }
    }
}
