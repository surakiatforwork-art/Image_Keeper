package com.branchphotovault.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.branchphotovault.data.local.*
import com.branchphotovault.data.model.*
import com.branchphotovault.data.remote.*
import com.branchphotovault.util.FileStorageManager
import com.phantom.camera.core.DurablePhotoFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Remote receipt is the durable replay log; local rows change in one Room transaction.
 * Original files are retained until the transaction commits. No image is recompressed. */
internal class BranchMergeRepository(
    private val context:Context, private val db:AppDatabase, private val photos:PhotoRepository,
    private val profiles:BranchProfileRepository, private val settings:SettingsRepository,
    private val api:MergeApi, private val branchMutex:Mutex
) {
    private val storage=FileStorageManager(context)
    private val journal=MergeStagingJournal(context,db.photoDao())
    private fun key(b:BranchDto)=KeeperBranchIdentity.canonical(b.account,b.branchCode)
    private fun key(b:BranchListItem)=b.identity()
    private fun key(b:BranchEntity)=KeeperBranchIdentity.canonical(b.account,b.branchCode)
    private fun digest(file:File):ByteArray {
        val d=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{ input ->
            val buf=ByteArray(65536)
            while(true){val n=input.read(buf);if(n<0)break;d.update(buf,0,n)}
        }
        return d.digest()
    }
    private fun operationId(a:BranchListItem,b:BranchListItem,p:BranchMergePlan,revision:Int):String {
        val parts=listOf(a.account,a.branchCode,a.shopName,b.account,b.branchCode,b.shopName,p.account,p.branchCode,p.shopName,p.profileSource.toString()) + if(revision>0)listOf("restore",revision.toString()) else emptyList()
        return MessageDigest.getInstance("SHA-256").digest(parts.joinToString(""){it.length.toString()+":"+it}.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    }
    private fun verifyFile(path:String):File {
        val file=File(path)
        require(file.isFile&&file.length()>0&&!java.nio.file.Files.isSymbolicLink(file.toPath())&&
            file.canonicalFile.toPath().startsWith(context.filesDir.canonicalFile.toPath())){"Missing or invalid photo file"}
        return file
    }
    private fun copyVerified(source:File,target:File):String {
        check(!target.exists())
        source.copyTo(target)
        DurablePhotoFile.sync(target)
        check(source.length()==target.length()&&digest(source).contentEquals(digest(target))){"Photo verification failed"}
        return target.absolutePath
    }
    suspend fun merge(a:BranchListItem,b:BranchListItem,p:BranchMergePlan,token:String):BranchDto =
        branchMutex.withLock {
            require(p.valid&&key(a)!=key(b)&&token.length==6&&token.all { it in '0'..'9' })
            val current=db.branchDao().getAllForTransfer()
            require(current.any{key(it)==key(a)&&it.shopName==a.shopName}&&current.any{key(it)==key(b)&&it.shopName==b.shopName}){"Branch changed; sync and review again"}
            require(current.none{key(it)==p.key&&key(it)!=key(a)&&key(it)!=key(b)}){"Target already exists"}
            val url=settings.getBaseUrl()
            val endpoint=java.net.URI(url)
            require(endpoint.scheme=="https"&&endpoint.host=="script.google.com"&&endpoint.userInfo==null){"Configure HTTPS Apps Script"}
            photos.withExclusivePhotoWork {
                journal.recoverAll()
                require(db.captureJobs().all().isEmpty()){"Finish pending captures first"}
                val revision=db.mergeLocal().restoreCount()
                val id=operationId(a,b,p,revision)
                val proposed=MergeReceipt(id,BranchDto(a.account,a.branchCode,a.shopName),
                    BranchDto(b.account,b.branchCode,b.shopName),BranchDto(p.account,p.branchCode,p.shopName),p.profileSource)
                var result:BranchDto?=null
                // Stage and verify all local copies before asking the server to commit.
                applyLocked(proposed){
                    val response=api.merge(url,operationId=id,token=token,
                        aAccount=a.account,aCode=a.branchCode,aName=a.shopName,
                        bAccount=b.account,bCode=b.branchCode,bName=b.shopName,
                        account=p.account,code=p.branchCode,name=p.shopName,profileSource=p.profileSource,restoreRevision=revision)
                    check(response.ok){response.error?:response.message?:"Merge rejected"}
                    val receipt=checkNotNull(response.receipt)
                    check(receipt.operationId==id&&key(receipt.sourceA)==key(a)&&key(receipt.sourceB)==key(b)&&
                        receipt.sourceA.shopName==a.shopName&&receipt.sourceB.shopName==b.shopName&&
                        key(receipt.target)==p.key&&receipt.target.shopName==p.shopName&&receipt.profileSource==p.profileSource){"MERGE_RECEIPT_MISMATCH"}
                    result=receipt.target
                    receipt.target
                }
                checkNotNull(result)
            }
        }

    /** Call while branch mutation mutex is held. Replay in server order, including after a lost response. */
    suspend fun replay(receipts:List<MergeReceipt>,restores:List<RestoreReceipt> = emptyList()) {
        photos.withExclusivePhotoWork {
            journal.recoverAll()
            if(receipts.isEmpty()&&restores.isEmpty())return@withExclusivePhotoWork
            require(db.captureJobs().all().isEmpty()){"Finish pending captures before syncing merges"}
            require(restores.all { it.afterMergeCount in 1..receipts.size && it.operationId.matches(Regex("[a-f0-9]{64}")) && receipts.take(it.afterMergeCount).any { r -> r.operationId==it.retiredOperationId && key(it.restored) in setOf(key(r.sourceA),key(r.sourceB))-key(r.target) } }){"Invalid restore ledger"}
            // Already-applied restore markers fence off historical generations.
            val applied=restores.filter { db.mergeLocal().get("restore:"+it.operationId)!=null }
            for((index,receipt) in receipts.withIndex()){
                val keys=setOf(key(receipt.sourceA),key(receipt.sourceB),key(receipt.target))
                if(applied.none { it.afterMergeCount>index && key(it.restored) in keys })applyLocked(receipt)
                for(event in restores.filter { it.afterMergeCount==index+1 }){
                    val marker="restore:"+event.operationId
                    if(db.mergeLocal().get(marker)!=null)continue
                    val k=key(event.restored)
                    check(db.photoDao().getAllForTransfer().none { KeeperBranchIdentity.canonical(it.account,it.branchCode)==k }){"RESTORE_LOCAL_PHOTOS_REMAIN"}
                    // Clear the retired avatar once, before exposing the new identity.
                    profiles.applyMergeProfile(k,k,k,2)
                    db.mergeLocal().put(MergeLocalState(marker,false))
                }
            }
        }
    }
    private suspend fun applyLocked(r:MergeReceipt, remoteCommit:(suspend ()->BranchDto)?=null) = withContext(Dispatchers.IO+NonCancellable) {
        val a=key(r.sourceA);val b=key(r.sourceB);val target=key(r.target)
        require(a!=b&&r.operationId.matches(Regex("[a-f0-9]{64}"))&&r.profileSource in 0..2)
        require(BranchMergePlan(target.account,target.branchCode,r.target.shopName,r.profileSource).valid)
        require(target.account in setOf(a.account,b.account)&&target.branchCode in
            setOf(KeeperBranchIdentity.canonical(target.account,a.branchCode).branchCode,
                KeeperBranchIdentity.canonical(target.account,b.branchCode).branchCode)){"Invalid merge receipt target"}
        val retired=setOf(a,b)-target
        val branches=db.branchDao()
        val dao=db.photoDao()
        val localRows=branches.getAllForTransfer()
        val allPhotos=dao.getAllForTransfer()
        fun belongs(p:PhotoEntity,k:CanonicalBranchKey)=KeeperBranchIdentity.canonical(p.account,p.branchCode)==k
        val state=db.mergeLocal().get(r.operationId)
        suspend fun finishProfile(){
            if(branches.getBranch(target.account,target.branchCode)!=null)
                profiles.applyMergeProfile(a,b,target,r.profileSource)
            db.mergeLocal().put(MergeLocalState(r.operationId,false))
        }
        if(retired.none{k->localRows.any{key(it)==k}||allPhotos.any{belongs(it,k)}}){
            if(state?.profilePending==true)finishProfile()
            return@withContext
        }
        // Refuse an unexpected independently-created target rather than silently swallowing it.
        require(target in setOf(a,b)||state!=null||(localRows.none{key(it)==target}&&allPhotos.none{belongs(it,target)})){"Local target conflict"}
        val moving=allPhotos.filter{belongs(it,a)||belongs(it,b)||belongs(it,target)}
        val staged=moving.filter{!belongs(it,target)}.associate{p->
            require(p.monthKey.matches(Regex("[0-9]{4}-[0-9]{2}"))){"Invalid photo month"}
            val id=UUID.randomUUID().toString()
            p.id to (storage.createMainFile(target.account,target.branchCode,p.monthKey,id) to
                storage.createThumbFile(target.account,target.branchCode,p.monthKey,id))
        }
        val cleanupCandidates=moving.flatMap{listOf(it.localMainPath,it.localThumbPath)}+
            staged.values.flatMap{listOf(it.first.absolutePath,it.second.absolutePath)}
        journal.record(r.operationId,cleanupCandidates)
        try {
            val mapped=moving.map{p->
                val old=KeeperBranchIdentity.normalizePhoto(p)
                val tag=if(old.tag==KeeperBranchIdentity.photoTag(old.account,old.branchCode,old.shopName))
                    KeeperBranchIdentity.photoTag(target.account,target.branchCode,r.target.shopName) else old.tag
                val destinations=staged[p.id]
                val main=if(destinations!=null)copyVerified(verifyFile(p.localMainPath),destinations.first) else verifyFile(p.localMainPath).absolutePath
                val thumb=if(destinations!=null)copyVerified(verifyFile(p.localThumbPath),destinations.second) else verifyFile(p.localThumbPath).absolutePath
                p.copy(account=target.account,branchCode=target.branchCode,shopName=r.target.shopName,tag=tag,localMainPath=main,localThumbPath=thumb)
            }
            val authoritative=remoteCommit?.invoke()?:r.target
            db.withTransaction {
                check(dao.getAllForTransfer().filter{belongs(it,a)||belongs(it,b)||belongs(it,target)}.toSet()==moving.toSet()){"Photos changed; retry sync"}
                check(branches.getAllForTransfer().filter{key(it) in setOf(a,b,target)}.toSet()==localRows.filter{key(it) in setOf(a,b,target)}.toSet()){"Branches changed; retry sync"}
                check(db.captureJobs().all().isEmpty()){"Finish pending captures"}
                branches.upsert(authoritative.toEntity(null))
                dao.insertAll(mapped)
                for(k in retired)branches.deleteIdentity(k.account,k.branchCode)
                check(dao.getAllForTransfer().count{belongs(it,target)}==mapped.size)
                check(dao.getAllForTransfer().none{p->retired.any{belongs(p,it)}})
                if(state==null)db.mergeLocal().put(MergeLocalState(r.operationId,true))
            }
            // Profile files are independent; copy the chosen image without touching gallery bytes.
            if(state==null||state.profilePending)finishProfile()
        }finally{
            // The journal survives interruption. Only unreferenced copies can be deleted.
            journal.recover(r.operationId)
        }
    }
}
