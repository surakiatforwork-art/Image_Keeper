package com.branchphotovault.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.branchphotovault.data.local.*
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.branchphotovault.util.FileStorageManager
import com.branchphotovault.util.DateTimeUtils
import com.phantom.camera.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class PendingPhotoRepository(private val context:Context,private val db:AppDatabase) {
    private val dao=db.pendingPhotos()
    private val mutex=Mutex()
    private val root=File(context.filesDir,"pending_photos")
    private val storage=FileStorageManager(context)
    val photos=dao.observe()
    val count=dao.observeCount()
    companion object {
        const val SOURCE_ACCOUNT="__pending_capture__"
        const val SOURCE_CODE="inbox"
    }
    private fun owned(path:String):File {
        val f=File(path)
        require(f.isFile && f.length()>0 && !java.nio.file.Files.isSymbolicLink(f.toPath()) && f.canonicalFile.parentFile==root.canonicalFile)
        return f
    }
    suspend fun process(job:CaptureJob,id:String) = withContext(Dispatchers.IO+NonCancellable) {
        mutex.withLock {
            require(UUID.fromString(id).toString()==id)
            if(db.captureJobs().get(job.sequence)==null) return@withLock
            val source=File(job.sourcePath)
            require(storage.isCaptureSource(source,SOURCE_ACCOUNT,SOURCE_CODE))
            check(root.isDirectory || root.mkdirs())
            val main=File(root,id+"_main.jpg")
            val thumb=File(root,id+"_thumb.jpg")
            check(dao.get(id)==null && db.photoDao().getPhotoById(id)==null)
            for(f in listOf(main,thumb)) if(f.exists()) check(f.isFile && !java.nio.file.Files.isSymbolicLink(f.toPath()) && f.delete())
            var committed=false
            try {
                DurablePhotoFile.sync(source)
                CaptureProcessor.process(source,main,thumb,engine=NativeAttemptGuard.select(source,CaptureProcessor.experimentEngine(context)))
                NativeAttemptGuard.complete(source)
                check(main.length()>0 && thumb.length()>0)
                DurablePhotoFile.sync(main);DurablePhotoFile.sync(thumb)
                db.withTransaction {
                    check(db.captureJobs().get(job.sequence)!=null)
                    dao.insert(PendingPhoto(id,main.absolutePath,thumb.absolutePath,job.capturedAt))
                    db.captureJobs().remove(job.sequence)
                }
                committed=true
            } finally { if(!committed){main.delete();thumb.delete()} }
            source.delete()
        }
    }
    private fun digest(file:File):ByteArray {
        val d=java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer=ByteArray(65536)
            while(true){val n=input.read(buffer);if(n<0)break;d.update(buffer,0,n)}
        }
        return d.digest()
    }
    suspend fun assign(ids:List<String>,account:String,code:String):Int = withContext(Dispatchers.IO+NonCancellable) {
        mutex.withLock {
            val key=KeeperBranchIdentity.canonical(account,code)
            // This is a deliberate local picker selection, not an external deep link.
            // Existing test/sentinel records (e.g. 7-ELEVEN / 0) may hold local photos.
            require(key.account.isNotBlank() && key.branchCode.isNotBlank()) { "กรุณาเลือกสาขา" }
            val rows=ids.distinct().map { checkNotNull(dao.get(it)) }
            require(rows.isNotEmpty())
            val outputs=mutableListOf<File>()
            var committed=false
            try {
                val branch=checkNotNull(db.branchDao().getBranch(key.account,key.branchCode)) { "ไม่พบสาขาที่เลือกในเครื่อง" }
                val entities=rows.map { row ->
                    check(db.photoDao().getPhotoById(row.id)==null)
                    val month=DateTimeUtils.monthKey(row.createdAt)
                    // Unique filenames on every attempt; never overwrite a preexisting gallery file.
                    val fileId=UUID.randomUUID().toString()
                    val main=storage.createMainFile(key.account,key.branchCode,month,fileId)
                    val thumb=storage.createThumbFile(key.account,key.branchCode,month,fileId)
                    for((source,target) in listOf(owned(row.mainPath) to main,owned(row.thumbPath) to thumb)) {
                        check(!target.exists())
                        outputs.add(target)
                        source.copyTo(target)
                        DurablePhotoFile.sync(target)
                        check(source.length()==target.length() && digest(source).contentEquals(digest(target)))
                    }
                    PhotoEntity(row.id,key.account,key.branchCode,branch.shopName,null,main.absolutePath,thumb.absolutePath,row.createdAt,month,null,
                        KeeperBranchIdentity.photoTag(key.account,key.branchCode,branch.shopName))
                }
                db.withTransaction {
                    val latest=checkNotNull(db.branchDao().getBranch(key.account,key.branchCode))
                    check(rows.all { dao.get(it.id)==it })
                    for(e in entities) {
                        check(db.photoDao().insertForTransfer(KeeperBranchIdentity.normalizePhoto(e,latest.shopName))!=-1L)
                        check(dao.remove(e.id)==1)
                    }
                }
                committed=true
                rows.forEach { row -> runCatching { owned(row.mainPath).delete() };runCatching { owned(row.thumbPath).delete() } }
                rows.size
            } finally { if(!committed) outputs.forEach { it.delete() } }
        }
    }
    suspend fun delete(id:String) { deleteBatch(listOf(id)) }
    suspend fun deleteBatch(ids:List<String>):Int = withContext(Dispatchers.IO+NonCancellable) {
        mutex.withLock {
            val rows=ids.distinct().mapNotNull{dao.get(it)}
            val files=rows.flatMap{listOf(owned(it.mainPath),owned(it.thumbPath))}
            db.withTransaction {
                rows.forEach{check(dao.get(it.id)==it);check(dao.remove(it.id)==1)}
            }
            files.forEach{it.delete()}
            rows.size
        }
    }
}
