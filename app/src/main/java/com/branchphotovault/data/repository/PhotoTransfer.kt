package com.branchphotovault.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import android.provider.OpenableColumns
import java.io.FileOutputStream
import java.util.zip.CRC32

data class TransferFilter(val from: LocalDate? = null, val through: LocalDate? = null, val shop: Pair<String, String>? = null) {
    fun matches(photo: PhotoEntity): Boolean {
        val zone = ZoneId.systemDefault()
        return (shop == null || KeeperBranchIdentity.canonical(shop.first,shop.second) == KeeperBranchIdentity.canonical(photo.account,photo.branchCode)) &&
            (from == null || photo.createdAt >= from.atStartOfDay(zone).toInstant().toEpochMilli()) &&
            (through == null || photo.createdAt < through.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }
}

data class TransferManifest(val format: String, val photos: List<PhotoEntity>, val branches: List<BranchEntity>, val restoreMarkers:List<String> = emptyList())
data class TransferResult(val imported: Int, val skipped: Int, val conflicts: Int = 0, val filtered: Int = 0)

class PhotoTransfer internal constructor(context: Context, private val db: AppDatabase, private val storageRoot: File) {
    constructor(context: Context) : this(context, AppDatabase.getInstance(context.applicationContext), context.applicationContext.filesDir)
    private val app = context.applicationContext
    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build().adapter(TransferManifest::class.java)

    suspend fun shops() = withContext(Dispatchers.IO) {
        db.photoDao().getAllForTransfer().distinctBy { it.account to it.branchCode }
            .sortedBy { "${it.account} ${it.shopName} ${it.branchCode}" }
    }

    private fun parseManifest(bytes: ByteArray): TransferManifest {
        val meta = requireNotNull(adapter.fromJson(bytes.toString(Charsets.UTF_8)))
        require((meta.format == FORMAT || meta.format == RESTORE_FORMAT) && meta.photos.size in 1..100_000 &&
            meta.photos.map { it.id }.toSet().size == meta.photos.size) { "Invalid Keeper archive." }
        require(meta.photos.all { it.id.isNotBlank() && it.account.isNotBlank() && it.branchCode.isNotBlank() && it.createdAt > 0 }) {
            "Invalid photo metadata."
        }
        require(meta.branches.size <= 100_000 && meta.branches.all { it.account.isNotBlank() && it.branchCode.isNotBlank() } &&
            meta.branches.map { it.account to it.branchCode }.toSet().size == meta.branches.size) { "Invalid branch metadata." }
        require(meta.restoreMarkers.size<=100_000 && meta.restoreMarkers.distinct().size==meta.restoreMarkers.size && meta.restoreMarkers.all { it.matches(Regex("restore:[a-f0-9]{64}")) } &&
            (meta.format==RESTORE_FORMAT)==meta.restoreMarkers.isNotEmpty()) { "Invalid restore-generation metadata." }
        val branches = KeeperBranchIdentity.mergeBranches(meta.branches)
        val byKey = branches.associateBy { it.account to it.branchCode }
        val photos = meta.photos.map { photo ->
            val key = KeeperBranchIdentity.canonical(photo.account,photo.branchCode)
            KeeperBranchIdentity.normalizePhoto(photo,byKey[key.account to key.branchCode]?.shopName ?: photo.shopName)
        }
        return meta.copy(photos=photos,branches=branches)
    }

    suspend fun archiveShops(uri: Uri): List<PhotoEntity> = withContext(Dispatchers.IO) {
        val ctx = kotlin.coroutines.coroutineContext
        BackupZipReader(requireNotNull(app.contentResolver.openInputStream(uri)), { ctx.ensureActive() }).use { reader ->
            parseManifest(reader.manifest()).photos.distinctBy { it.account to it.branchCode }.sortedBy { it.shopName }
        }
    }

    suspend fun export(uri: Uri, filter: TransferFilter, onProgress: (BackupProgress) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        // One consistent metadata snapshot, without holding a DB lock during I/O.
        val (photos, branches, restoreMarkers) = db.withTransaction {
            require(db.pendingPhotos().count()==0 && db.captureJobs().all().isEmpty()) {
                "มีภาพรอจัดเก็บหรือรอประมวลผล กรุณาจัดเก็บเข้าสาขาก่อนสำรอง ZIP"
            }
            val selected = db.photoDao().getAllForTransfer().filter(filter::matches)
            require(selected.isNotEmpty()) { "No photos match the filter." }
            val branchMap = db.branchDao().getAllForTransfer().associateBy { it.account to it.branchCode }
            val branchList = selected.distinctBy { it.account to it.branchCode }.map { photo ->
                branchMap[photo.account to photo.branchCode]
                    ?: BranchEntity(photo.account, photo.branchCode, photo.shopName, photo.routeAtCapture, null, null)
            }
            Triple(selected,branchList,db.mergeLocal().restoreMarkers())
        }
        val manifest = TransferManifest(if(restoreMarkers.isEmpty())FORMAT else RESTORE_FORMAT, photos.map { it.copy(localMainPath = "", localThumbPath = "") }, branches,restoreMarkers)
        val bytes = adapter.toJson(manifest).toByteArray(Charsets.UTF_8)
        require(bytes.size <= 32*1024*1024 && photos.size <= 100_000) { "Backup exceeds supported import limits." }
        val images = photos.map { photo ->
            ensureActive()
            require(photo.id.isNotBlank() && photo.account.isNotBlank() && photo.branchCode.isNotBlank() && photo.createdAt > 0) { "Invalid photo metadata." }
            BackupZipWriter.inspect(File(photo.localMainPath)) to BackupZipWriter.inspect(File(photo.localThumbPath))
        }
        ensureActive()
        val job = kotlin.coroutines.coroutineContext
        BackupZipWriter.write(
            requireNotNull(app.contentResolver.openOutputStream(uri, "wt")) { "Cannot open backup destination." },
            bytes, images, check = { job.ensureActive() }, progress = onProgress
        )
        photos.size
    }

    private fun archiveSize(uri: Uri): Long = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).coerceAtLeast(0L) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    // Only folders created by this restore version with a pending marker are eligible
    // for recovery. Never delete a folder that Room references, even after process death.
    suspend fun recoverInterruptedImports(): Int = withContext(Dispatchers.IO) {
        val root = File(storageRoot, "transfers")
        val pending = root.listFiles()?.filter { it.isDirectory &&
            it.name.matches(Regex("restore-[0-9a-f-]{36}")) &&
            !java.nio.file.Files.isSymbolicLink(it.toPath()) && File(it, ".pending").isFile }.orEmpty()
        if (pending.isEmpty()) return@withContext 0
        val referenced = db.photoDao().getAllForTransfer().flatMap {
            listOf(File(it.localMainPath).canonicalFile.parentFile, File(it.localThumbPath).canonicalFile.parentFile)
        }.toSet()
        var cleaned = 0
        for (folder in pending) {
            if (folder.canonicalFile in referenced) {
                File(folder, ".pending").delete()
            } else if(folder.deleteRecursively()) cleaned++
            else if(folder.isDirectory) runCatching { File(folder,".pending").writeText("keeper-restore-v1") }
        }
        cleaned
    }

    suspend fun import(
        uri: Uri,
        filter: TransferFilter,
        checkCancelled: () -> Unit = {},
        onProgress: (BackupProgress) -> Unit = {},
        onCommit: () -> Unit = {}
    ): TransferResult = withContext(Dispatchers.IO) {
        val ctx = kotlin.coroutines.coroutineContext
        fun check() { ctx.ensureActive(); checkCancelled() }
        recoverInterruptedImports()
        val folder = File(storageRoot, "transfers/restore-" + UUID.randomUUID())
        val added = mutableListOf<PhotoEntity>()
        val duplicates = mutableListOf<PhotoEntity>()
        var skipped = 0
        var conflicts = 0
        var filtered = 0
        var committed = false
        val totalBytes = archiveSize(uri)
        val existing = db.photoDao().getAllForTransfer().associateBy { it.id }
        val reserve = 16L*1024*1024
        var sinceSpaceCheck = 0L
        fun ensureSpace(force: Boolean = false) {
            if (force || sinceSpaceCheck >= 8L*1024*1024) {
                require(storageRoot.usableSpace > reserve) { "Not enough free storage to restore safely." }
                sinceSpaceCheck = 0
            }
        }
        fun sameMetadata(a: PhotoEntity, b: PhotoEntity): Boolean =
            KeeperBranchIdentity.normalizePhoto(a, "").copy(localMainPath="",localThumbPath="") ==
                KeeperBranchIdentity.normalizePhoto(b, "").copy(localMainPath="",localThumbPath="")
        fun validFiles(p: PhotoEntity): Boolean = listOf(p.localMainPath,p.localThumbPath).all {
            val f=File(it); f.isFile && f.length()>0
        }
        val crcBuffer=ByteArray(256*1024)
        fun matchesBytes(path: String, length: Long, expectedCrc: Long): Boolean {
            val f=File(path)
            if(!f.isFile || f.length()!=length) return false
            val crc=CRC32()
            f.inputStream().use { input ->
                while(true) {
                    check()
                    val n=input.read(crcBuffer)
                    if(n<0) break
                    crc.update(crcBuffer,0,n)
                }
            }
            return crc.value==expectedCrc
        }
        try {
            lateinit var meta: TransferManifest
            BackupZipReader(requireNotNull(app.contentResolver.openInputStream(uri)), ::check).use { reader ->
                meta = parseManifest(reader.manifest())
                requireMatchingRestoreHistory(meta.restoreMarkers)
                val total = meta.photos.size
                fun publish(processed: Int) = onProgress(BackupProgress(processed,total,reader.bytesRead,totalBytes,
                    staged=added.size,skipped=skipped,conflicts=conflicts,filtered=filtered))
                publish(0)
                meta.photos.forEachIndexed { i, photo ->
                    check()
                    val matches=filter.matches(photo)
                    val old=existing[photo.id]
                    val take=matches && old==null
                    var duplicateValid = matches && old!=null && sameMetadata(old,photo) && validFiles(old)
                    if (!matches) filtered++
                    else if(old!=null) duplicates += old
                    val paths=(0..1).map { variant ->
                        check()
                        if(take) {
                            if(!folder.isDirectory) {
                                ensureSpace(true)
                                check(folder.mkdirs()) { "Cannot create restore staging directory." }
                                File(folder,".pending").writeText("keeper-restore-v1")
                            }
                            val file=File(folder,"$i-$variant.jpg")
                            FileOutputStream(file).use { output ->
                                val buffered=output.buffered(256*1024)
                                var previous=0L
                                reader.image(i,variant,buffered) { count ->
                                    sinceSpaceCheck+=count-previous
                                    previous=count
                                    ensureSpace()
                                    publish(i)
                                }
                                check()
                                buffered.flush()
                                output.fd.sync()
                            }
                            file.absolutePath
                        } else {
                            // Even skipped entries are streamed and CRC-checked. No writes.
                            val length=reader.image(i,variant,null) { publish(i) }
                            if(duplicateValid && old!=null) {
                                val path=if(variant==0) old.localMainPath else old.localThumbPath
                                duplicateValid=matchesBytes(path,length,reader.lastCrc)
                            }
                            ""
                        }
                    }
                    if(take) added += photo.copy(localMainPath=paths[0],localThumbPath=paths[1])
                    else if(matches && old!=null) {
                        if(duplicateValid) skipped++ else conflicts++
                    }
                    publish(i+1)
                }
                reader.finish(total)
                publish(total)
            }
            check()
            // This transition is atomic with the service's cancel request. Once it
            // succeeds, disable user cancellation for the short Room transaction.
            onCommit()
            val result = withContext(NonCancellable) {
                val branchMap=meta.branches.associateBy { it.account to it.branchCode }
                db.withTransaction {
                    // Recheck selected existing IDs: a concurrent deletion must not
                    // turn a skipped photo into an undetected missing restore.
                    requireMatchingRestoreHistory(meta.restoreMarkers)
                    val current=db.photoDao().getAllForTransfer().associateBy { it.id }
                    require(duplicates.all { current[it.id] == it }) { "Existing photos changed during restore. Retry." }
                    require(added.none { db.pendingPhotos().get(it.id)!=null }) { "มีภาพรอจัดเก็บที่ใช้ ID เดียวกัน" }
                    require(added.none { current.containsKey(it.id) }) { "New photo ID appeared during restore. Retry." }
                    val branches=added.distinctBy { it.account to it.branchCode }.map { p ->
                        (branchMap[p.account to p.branchCode]
                            ?: BranchEntity(p.account,p.branchCode,p.shopName,p.routeAtCapture,null,null)).copy(rowNumber=null)
                    }
                    branches.chunked(500).forEach { db.branchDao().insertAllForTransfer(it) }
                    added.chunked(500).forEach { chunk ->
                        val normalized = chunk.map { p ->
                            val name = db.branchDao().getBranch(p.account,p.branchCode)?.shopName ?: p.shopName
                            KeeperBranchIdentity.normalizePhoto(p,name)
                        }
                        val inserted=db.photoDao().insertAllForTransfer(normalized)
                        check(inserted.size==chunk.size && inserted.all { it!=-1L }) { "Photo ID conflict during commit." }
                    }
                    db.branchDao().refreshPhotoNames()
                }
                committed=true
                File(folder,".pending").delete()
                TransferResult(added.size,skipped,conflicts,filtered)
            }
            result
        } finally {
            if(!committed && folder.exists()) {
                // DB transaction rolled back; only this job's private staging files.
                // Leave marker on failure so a later restore can safely recover.
                if(!folder.deleteRecursively() && folder.isDirectory) runCatching { File(folder,".pending").writeText("keeper-restore-v1") }
            }
        }
    }

    private suspend fun requireMatchingRestoreHistory(markers:List<String>){
        require(db.mergeLocal().restoreMarkers().toSet()==markers.toSet()) {
            "ประวัติการสร้างสาขากลับมาไม่ตรงกับไฟล์สำรอง กรุณาซิงค์ทั้งสองเครื่องและส่งออกไฟล์ใหม่ เพื่อป้องกันภาพเข้าผิดสาขา"
        }
    }
    private companion object {
        const val FORMAT = "image-keeper-transfer-v1"
        const val RESTORE_FORMAT = "image-keeper-transfer-v2"
    }
}
