package com.branchphotovault

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.remote.*
import com.branchphotovault.data.repository.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BranchIdentityTest {
    @Test fun duplicateAndRenameKeepIdentityAndPhotoPaths() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val a = BranchEntity("LAWSON", "P01", "Old", null, 2, null)
        val b = a.copy(account = "CJ MORE")
        val c = a.copy(branchCode = "P02")
        val photo = PhotoEntity("photo-1", a.account, a.branchCode, a.shopName, 3, "/old/main.jpg", "/old/thumb.jpg", 123L, "2026-12", "note", "tag")
        try {
            db.branchDao().upsertAll(listOf(a,b,c))
            db.photoDao().insertAll(listOf(photo,photo.copy(id="photo-2",account=b.account),photo.copy(id="photo-3",branchCode=c.branchCode)))
            var addCalls = 0
            val server = object : AppsScriptService {
                override suspend fun health(url:String,action:String) = HealthResponse(true,action)
                override suspend fun branches(url:String,action:String,identityVersion:Int) = BranchesResponse(true,action,items=listOf(BranchDto(a.account,a.branchCode,"Sheet name",2),BranchDto(b.account,b.branchCode,b.shopName,3)))
                override suspend fun addBranch(url:String,action:String,account:String,branchCode:String,shopName:String,identityVersion:Int): MutationResponse {
                    addCalls++
                    return MutationResponse(false,error="DUPLICATE_BRANCH",item=BranchDto(account,branchCode,"Server existing",5))
                }
                override suspend fun renameBranch(url:String,action:String,account:String,branchCode:String,shopName:String,identityVersion:Int): MutationResponse =
                    MutationResponse(true,item=BranchDto(account,branchCode,shopName,2))
            }
            val repo=BranchRepository(db.branchDao(),db.photoDao(),server,SettingsRepository(ctx))
            val local=runCatching { repo.addBranch(" lawson ","p01","Different name") }.exceptionOrNull() as DuplicateBranchException
            assertEquals(a,local.branch); assertEquals(0,addCalls)
            val remote=runCatching { repo.addBranch("LAWSON","P99","New") }.exceptionOrNull() as DuplicateBranchException
            assertEquals("P99",remote.branch.branchCode); assertEquals(1,addCalls)
            assertNotNull(db.branchDao().getBranch("LAWSON","P99"))
            repo.renameBranch(a.account,a.branchCode,"Renamed")
            assertEquals(photo.copy(shopName="Renamed"),db.photoDao().getPhotoById(photo.id))
            assertEquals("Old",db.photoDao().getPhotoById("photo-2")?.shopName)
            assertEquals("Old",db.photoDao().getPhotoById("photo-3")?.shopName)
            repo.syncBranches()
            assertEquals(photo.copy(shopName="Sheet name"),db.photoDao().getPhotoById(photo.id))
            assertNotNull(db.branchDao().getBranch(c.account,c.branchCode))
            db.photoDao().insertWithCurrentName(photo.copy(id="photo-late"))
            assertEquals("Sheet name",db.photoDao().getPhotoById("photo-late")?.shopName)
        } finally { db.close() }
    }
}
