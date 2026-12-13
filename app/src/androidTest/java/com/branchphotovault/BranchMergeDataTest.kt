package com.branchphotovault

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.branchphotovault.data.local.*
import com.branchphotovault.data.model.*
import com.branchphotovault.data.remote.*
import com.branchphotovault.data.repository.*
import com.branchphotovault.util.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BranchMergeDataTest {
    @Test fun verifiedMergeRollbackReplayAndCustomTags()=runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val db=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val settings=SettingsRepository(ctx)
        val priorUrl=settings.getBaseUrl()
        val storage=FileStorageManager(ctx)
        val token=UUID.randomUUID().toString().take(8)
        val a=BranchEntity("TOPS","QA_"+token+"A","Name A",null,null,null)
        val b=BranchEntity("TOPS DAILY","QA_"+token+"B","Name B",null,null,null)
        val other=BranchEntity("CJ MORE","QA_"+token+"C","Unrelated",null,null,null)
        val owned=mutableListOf<File>()
        fun fixture(branch:BranchEntity,custom:Boolean):PhotoEntity{
            val id=UUID.randomUUID().toString()
            val main=storage.createMainFile(branch.account,branch.branchCode,"2026-12",id)
            val thumb=storage.createThumbFile(branch.account,branch.branchCode,"2026-12",id)
            main.writeBytes(byteArrayOf(1,2,3,4));thumb.writeBytes(byteArrayOf(9,8,7))
            owned+=main;owned+=thumb
            return PhotoEntity(id,branch.account,branch.branchCode,branch.shopName,7,main.absolutePath,thumb.absolutePath,123L,"2026-12","note",
                if(custom)"custom tag" else KeeperBranchIdentity.photoTag(branch.account,branch.branchCode,branch.shopName))
        }
        val pa=fixture(a,false);val pb=fixture(b,true);val pc=fixture(other,false)
        val original=listOf(pa,pb,pc)
        val profileRoot=File(ctx.filesDir,"merge-test-profiles-"+token)
        val photos=PhotoRepository(db.photoDao(),db.branchDao(),settings,ImageProcessor(ctx),MediaStoreExporter(ctx),ctx)
        val profiles=BranchProfileRepository(ctx,db.branchDao(),profileRoot)
        var calls=0;var reject=true;var receipt:MergeReceipt?=null
        val api=object:MergeApi{
            override suspend fun merge(url:String,action:String,operationId:String,token:String,aAccount:String,aCode:String,aName:String,
                bAccount:String,bCode:String,bName:String,account:String,code:String,name:String,profileSource:Int,identityVersion:Int,restoreRevision:Int):MergeResponse{
                calls++
                if(reject)return MergeResponse(false,error="MOCK_REJECT")
                val r=MergeReceipt(operationId,BranchDto(aAccount,aCode,aName),BranchDto(bAccount,bCode,bName),
                    BranchDto(account,code,name,2),profileSource)
                receipt=r
                return MergeResponse(true,receipt=r)
            }
        }
        val repo=BranchMergeRepository(ctx,db,photos,profiles,settings,api,Mutex())
        fun row(b:BranchEntity)=BranchListItem(b.account,b.branchCode,b.shopName,null,null,null,1)
        val plan=BranchMergePlanner.plan(row(a),row(b),0,0,1,2)
        try{
            settings.setBaseUrl("https://script.google.com/macros/s/mock/exec")
            db.branchDao().upsertAll(listOf(a,b,other));db.photoDao().insertAll(original)
            // Simulated process death: an abandoned staged file must be removed, never its referenced original.
            val orphan=storage.createMainFile(a.account,a.branchCode,"2026-12",UUID.randomUUID().toString())
            orphan.writeBytes(byteArrayOf(42));owned+=orphan
            val journal=MergeStagingJournal(ctx,db.photoDao())
            val journalId=UUID.randomUUID().toString().replace("-","").repeat(2)
            journal.record(journalId,listOf(pa.localMainPath,orphan.absolutePath))
            journal.recoverAll()
            assertFalse(orphan.exists());assertTrue(File(pa.localMainPath).isFile)
            // A missing original stops before any backend call.
            val missing=File(pb.localThumbPath);val bytes=missing.readBytes();missing.delete()
            assertTrue(runCatching{repo.merge(row(a),row(b),plan,"012345")}.isFailure)
            assertEquals(0,calls);missing.writeBytes(bytes)
            assertTrue(runCatching{repo.merge(row(a),row(b),plan,"012345")}.isFailure)
            assertEquals(1,calls)
            assertEquals(original.toSet(),db.photoDao().getAllForTransfer().toSet())
            assertEquals(setOf(a,b,other),db.branchDao().getAllForTransfer().toSet())
            assertTrue(original.all{File(it.localMainPath).isFile&&File(it.localThumbPath).isFile})
            reject=false
            val target=repo.merge(row(a),row(b),plan,"012345")
            assertEquals(a.branchCode,target.branchCode)
            assertEquals(2,calls)
            val aa=checkNotNull(db.photoDao().getPhotoById(pa.id))
            val bb=checkNotNull(db.photoDao().getPhotoById(pb.id))
            owned+=File(bb.localMainPath);owned+=File(bb.localThumbPath)
            assertEquals(pa.copy(shopName=b.shopName,tag=a.branchCode+" "+b.shopName),aa)
            assertEquals(pb.copy(account=a.account,branchCode=a.branchCode,shopName=b.shopName,
                localMainPath=bb.localMainPath,localThumbPath=bb.localThumbPath),bb)
            assertArrayEquals(byteArrayOf(1,2,3,4),File(bb.localMainPath).readBytes())
            assertArrayEquals(byteArrayOf(9,8,7),File(bb.localThumbPath).readBytes())
            assertEquals(pc,db.photoDao().getPhotoById(pc.id))
            assertNull(db.branchDao().getBranch(b.account,b.branchCode))
            assertEquals(2,db.branchDao().getAllForTransfer().size)
            assertEquals(3,db.photoDao().getAllForTransfer().size)
            val r=checkNotNull(receipt)
            assertEquals(false,db.mergeLocal().get(r.operationId)?.profilePending)
            val after=db.photoDao().getAllForTransfer().toSet()
            repo.replay(listOf(r,r))
            assertEquals(after,db.photoDao().getAllForTransfer().toSet())
            // A second device still holding the retired identity replays the receipt.
            val late=fixture(b,false)
            db.branchDao().upsert(b);db.photoDao().insert(late)
            repo.replay(listOf(r))
            val moved=checkNotNull(db.photoDao().getPhotoById(late.id))
            owned+=File(moved.localMainPath);owned+=File(moved.localThumbPath)
            assertEquals(a.account,moved.account);assertEquals(a.branchCode,moved.branchCode)
            assertEquals(a.branchCode+" "+b.shopName,moved.tag)
            assertArrayEquals(byteArrayOf(1,2,3,4),File(moved.localMainPath).readBytes())
            assertNull(db.branchDao().getBranch(b.account,b.branchCode))
            assertEquals(4,db.photoDao().getAllForTransfer().size)
            val restored=b.copy(shopName="New generation")
            val restore=RestoreReceipt("c".repeat(64),BranchDto(restored.account,restored.branchCode,restored.shopName),r.operationId,1)
            val oldPhotos=db.photoDao().getAllForTransfer().toSet()
            repo.replay(listOf(r),listOf(restore))
            assertEquals(1,db.mergeLocal().restoreCount())
            db.branchDao().upsert(restored)
            val fresh=fixture(restored,false)
            db.photoDao().insert(fresh)
            repo.replay(listOf(r),listOf(restore))
            assertEquals(oldPhotos+fresh,db.photoDao().getAllForTransfer().toSet())
            assertEquals(restored,db.branchDao().getBranch(restored.account,restored.branchCode))
            assertArrayEquals(byteArrayOf(1,2,3,4),File(fresh.localMainPath).readBytes())
            // A deliberate second merge of the new generation is still possible.
            val currentA=checkNotNull(db.branchDao().getBranch(a.account,a.branchCode))
            val nextPlan=BranchMergePlanner.plan(row(currentA),row(restored),0,0,0,2)
            repo.merge(row(currentA),row(restored),nextPlan,"012345")
            val r2=checkNotNull(receipt)
            assertNotEquals(r.operationId,r2.operationId)
            val freshMoved=checkNotNull(db.photoDao().getPhotoById(fresh.id))
            owned+=File(freshMoved.localMainPath);owned+=File(freshMoved.localThumbPath)
            assertEquals(a.branchCode,freshMoved.branchCode)
            val restore2=RestoreReceipt("d".repeat(64),restore.restored,r2.operationId,2)
            repo.replay(listOf(r,r2),listOf(restore,restore2))
            db.branchDao().upsert(restored)
            val fresh2=fixture(restored,true)
            db.photoDao().insert(fresh2)
            repo.replay(listOf(r,r2),listOf(restore,restore2))
            assertEquals(fresh2,db.photoDao().getPhotoById(fresh2.id))
            assertEquals(2,db.mergeLocal().restoreCount())
        }finally{
            settings.setBaseUrl(priorUrl)
            db.close()
            owned.distinct().forEach{it.delete()}
            profileRoot.deleteRecursively()
        }
    }

    @Test fun lostServerResponseReplaysMixedTargetAndSelectedProfile()=runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".backupqa"))
        val db=Room.inMemoryDatabaseBuilder(ctx,AppDatabase::class.java).build()
        val settings=SettingsRepository(ctx)
        val priorUrl=settings.getBaseUrl()
        val token=UUID.randomUUID().toString().take(8)
        val a=BranchEntity("TOPS","QA_"+token+"A","Name A",null,null,null)
        val b=BranchEntity("TOPS DAILY","QA_"+token+"B","Name B",null,null,null)
        val storage=FileStorageManager(ctx)
        val id=UUID.randomUUID().toString()
        val main=storage.createMainFile(b.account,b.branchCode,"2026-12",id)
        val thumb=storage.createThumbFile(b.account,b.branchCode,"2026-12",id)
        main.writeBytes(byteArrayOf(1,3,5));thumb.writeBytes(byteArrayOf(7,9))
        val p=PhotoEntity(id,b.account,b.branchCode,b.shopName,null,main.absolutePath,thumb.absolutePath,123L,"2026-12","note",b.branchCode+" "+b.shopName)
        val profileRoot=File(ctx.filesDir,"merge-test-profile-"+token).apply{mkdirs()}
        val bProfile=File(profileRoot,BranchProfileRepository.key(b.account,b.branchCode)+".jpg")
        val profileBytes=byteArrayOf(7,6,5,4)
        bProfile.writeBytes(profileBytes)
        val photos=PhotoRepository(db.photoDao(),db.branchDao(),settings,ImageProcessor(ctx),MediaStoreExporter(ctx),ctx)
        val profiles=BranchProfileRepository(ctx,db.branchDao(),profileRoot)
        var receipt:MergeReceipt?=null
        var calls=0
        val api=object:MergeApi{
            override suspend fun merge(url:String,action:String,operationId:String,token:String,aAccount:String,aCode:String,aName:String,
                bAccount:String,bCode:String,bName:String,account:String,code:String,name:String,profileSource:Int,identityVersion:Int,restoreRevision:Int):MergeResponse{
                calls++
                receipt=MergeReceipt(operationId,BranchDto(aAccount,aCode,aName),BranchDto(bAccount,bCode,bName),BranchDto(account,code,name,2),profileSource)
                throw java.io.IOException("Simulated lost HTTP response after server commit")
            }
        }
        val repo=BranchMergeRepository(ctx,db,photos,profiles,settings,api,Mutex())
        fun row(e:BranchEntity)=BranchListItem(e.account,e.branchCode,e.shopName,null,null,null,0)
        val plan=BranchMergePlanner.plan(row(a),row(b),0,1,1,1)
        val third=BranchEntity(plan.account,plan.branchCode,"Independent",null,null,null)
        val movedFiles=mutableListOf<File>()
        try{
            settings.setBaseUrl("https://script.google.com/macros/s/mock/exec")
            db.branchDao().upsertAll(listOf(a,b,third));db.photoDao().insert(p)
            assertTrue(runCatching{repo.merge(row(a),row(b),plan,"012345")}.isFailure)
            assertEquals(0,calls)
            db.branchDao().deleteIdentity(third.account,third.branchCode)
            assertTrue(runCatching{repo.merge(row(a),row(b),plan,"012345")}.isFailure)
            assertEquals(1,calls)
            assertEquals(setOf(a,b),db.branchDao().getAllForTransfer().toSet())
            assertEquals(p,db.photoDao().getPhotoById(id))
            assertTrue(main.isFile&&thumb.isFile)
            repo.replay(listOf(checkNotNull(receipt)))
            val result=checkNotNull(db.photoDao().getPhotoById(id))
            movedFiles+=File(result.localMainPath);movedFiles+=File(result.localThumbPath)
            assertEquals(plan.account,result.account);assertEquals(plan.branchCode,result.branchCode)
            assertEquals(plan.shopName,result.shopName)
            assertArrayEquals(byteArrayOf(1,3,5),File(result.localMainPath).readBytes())
            assertArrayEquals(byteArrayOf(7,9),File(result.localThumbPath).readBytes())
            assertEquals(1,db.branchDao().getAllForTransfer().size)
            assertEquals(1,db.photoDao().getAllForTransfer().size)
            assertArrayEquals(profileBytes,File(profileRoot,BranchProfileRepository.key(plan.account,plan.branchCode)+".jpg").readBytes())
            assertTrue(bProfile.isFile)
            repo.replay(listOf(checkNotNull(receipt)))
            assertEquals(result,db.photoDao().getPhotoById(id))
        }finally{
            settings.setBaseUrl(priorUrl);db.close()
            (movedFiles+listOf(main,thumb)).forEach{it.delete()}
            profileRoot.deleteRecursively()
        }
    }
}
