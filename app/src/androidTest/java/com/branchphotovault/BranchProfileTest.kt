package com.branchphotovault
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.repository.BranchProfileRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BranchProfileTest {
    @Test fun profilePersistsAndClearingDoesNotDeleteSourceOrOtherBranch()=runBlocking<Unit>{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val folder=File(ctx.cacheDir,"profile-test-"+UUID.randomUUID()).apply{mkdirs()}
        val source=File(folder,"original.jpg")
        val bitmap=Bitmap.createBitmap(1000,700,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GREEN)
        source.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,95,it)}
        bitmap.recycle()
        val bytes=source.readBytes()
        val root=File(folder,"profiles")
        try {
            db.branchDao().insertForTransfer(BranchEntity("7-ELEVEN","00497","Test A",null,null,null))
            db.branchDao().insertForTransfer(BranchEntity("CJ MORE","497","Test B",null,null,null))
            val repo=BranchProfileRepository(ctx,db.branchDao(),root)
            assertNull(repo.observe("7-ELEVEN","497").first())
            repo.set("7-ELEVEN","497",Uri.fromFile(source))
            val first=checkNotNull(repo.observe("7-ELEVEN","00497").first())
            assertTrue(first.file.isFile)
            val decoded=android.graphics.BitmapFactory.decodeFile(first.file.absolutePath)
            assertEquals(512,decoded.width);assertEquals(512,decoded.height);decoded.recycle()
            assertNull(repo.observe("CJ MORE","497").first())
            repo.set("CJ MORE","497",Uri.fromFile(source))
            val restarted=BranchProfileRepository(ctx,db.branchDao(),root)
            assertNotNull(restarted.observe("7-ELEVEN","00497").first())
            assertNotNull(restarted.observe("CJ MORE","497").first())
            assertTrue(runCatching{restarted.set("7-ELEVEN","99999",Uri.fromFile(source))}.isFailure)
            restarted.clear("7-ELEVEN","00497")
            assertNull(restarted.observe("7-ELEVEN","497").first())
            assertNotNull(restarted.observe("CJ MORE","497").first())
            assertArrayEquals(bytes,source.readBytes())
            assertTrue(db.photoDao().getAllForTransfer().isEmpty())
        }finally{db.close();folder.deleteRecursively()}
    }
}
