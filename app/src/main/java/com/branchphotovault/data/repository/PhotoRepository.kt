package com.branchphotovault.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.branchphotovault.data.local.BranchDao
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoDao
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.branchphotovault.data.model.ImageAspectRatioOption
import com.branchphotovault.data.model.ExportSummary
import com.branchphotovault.util.AppConfig
import com.branchphotovault.util.DateTimeUtils
import com.branchphotovault.util.FileStorageManager
import com.branchphotovault.util.ImageProcessor
import com.branchphotovault.util.MediaStoreExporter
import com.branchphotovault.util.GalleryNaming
import com.branchphotovault.worker.ExportPhotosWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.UUID

class PhotoRepository(
    private val photoDao: PhotoDao,
    private val branchDao: BranchDao,
    private val settingsRepository: SettingsRepository,
    private val imageProcessor: ImageProcessor,
    private val mediaStoreExporter: MediaStoreExporter,
    private val context: Context
) {

    private val fileStorageManager = FileStorageManager(context)
    private val photoMutex = Mutex()

    internal suspend fun <T> withExclusivePhotoWork(block:suspend ()->T):T=serializedPhotoWork(block)

    private suspend fun <T> serializedPhotoWork(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { photoMutex.withLock { block() } }

    private suspend fun removeRowsAndFiles(photos: List<PhotoEntity>) {
        if (photos.isEmpty()) return
        withContext(NonCancellable) {
            photos.map { it.id }.chunked(400).forEach { photoDao.deleteByIds(it) }
            // Never remove a file that is still referenced by another record.
            val paths = try {
                photoDao.getAllForTransfer().flatMap { listOf(it.localMainPath, it.localThumbPath) }
                    .filter { it.isNotBlank() }.map { File(it).canonicalFile }.toSet()
            } catch (e: Exception) {
                android.util.Log.w("PhotoRepository", "Skip cleanup: cannot check references", e)
                return@withContext
            }
            photos.flatMap { listOf(it.localMainPath, it.localThumbPath) }.distinct().forEach { path ->
                if (path.isNotBlank() && runCatching { File(path).canonicalFile !in paths }.getOrDefault(false)) {
                    fileStorageManager.deleteFile(path)
                }
            }
        }
    }

    suspend fun saveRetouchedCopy(source: PhotoEntity, bitmap: android.graphics.Bitmap): PhotoEntity = serializedPhotoWork {
        check(photoDao.getPhotoById(source.id) != null) { "Original photo no longer exists." }
        val id = UUID.randomUUID().toString()
        val main = fileStorageManager.createMainFile(source.account, source.branchCode, source.monthKey, id)
        val thumb = fileStorageManager.createThumbFile(source.account, source.branchCode, source.monthKey, id)
        var committed = false
        try {
            main.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it)) }
            val scale = minOf(1f, 512f / maxOf(bitmap.width, bitmap.height))
            val small = android.graphics.Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * scale).toInt()), maxOf(1, (bitmap.height * scale).toInt()), true)
            try { thumb.outputStream().use { check(small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it)) } }
            finally { if (small !== bitmap) small.recycle() }
            com.phantom.camera.core.DurablePhotoFile.sync(main)
            com.phantom.camera.core.DurablePhotoFile.sync(thumb)
            val copy = source.copy(id = id, localMainPath = main.absolutePath, localThumbPath = thumb.absolutePath,
                note = listOfNotNull(source.note, "Retouched moustache; source=${source.id}; AttGAN+BiSeNet-v2").joinToString("\n"))
            withContext(NonCancellable) {
                check(photoDao.insertForTransfer(copy) != -1L)
                committed = true
            }
            copy
        } catch (error: Exception) {
            if (!committed) { main.delete(); thumb.delete() }
            throw error
        }
    }

    fun observeAllPhotos():Flow<List<PhotoEntity>> = photoDao.observeAllPhotos()

    // Only the IDs the user confirmed, and only if still expired under the saved policy.
    suspend fun deleteConfirmedExpired(ids:List<String>):Int = serializedPhotoWork {
        val cutoff=com.branchphotovault.util.GalleryDates.cutoff(settingsRepository.getRetentionMonths())
        val candidates=ids.distinct().chunked(400).flatMap { photoDao.getPhotosByIds(it) }
            .filter { it.createdAt<cutoff }
        removeRowsAndFiles(candidates)
        candidates.size
    }

    fun observePhotosForBranch(account: String, branchCode: String): Flow<List<PhotoEntity>> {
        return photoDao.observePhotosForBranch(account, branchCode)
    }

    suspend fun getPhotosForBranch(account: String, branchCode: String): List<PhotoEntity> {
        return photoDao.getPhotosForBranch(account, branchCode)
    }

    suspend fun getBranch(account: String, branchCode: String): BranchEntity? {
        return branchDao.getBranch(account, branchCode)
    }

    suspend fun importPhoto(
        branch: BranchEntity,
        sourceUri: Uri,
        note: String?
    ): PhotoEntity = serializedPhotoWork {
        val imageLongEdge = settingsRepository.getImageLongEdge()
        val aspectRatioOption = ImageAspectRatioOption.fromKey(settingsRepository.getImageAspectRatioKey())
        savePhoto(
            inputBranch = branch,
            note = note
        ) { mainFile, thumbFile ->
            imageProcessor.processUri(
                uri = sourceUri,
                mainFile = mainFile,
                thumbFile = thumbFile,
                mainLongEdge = imageLongEdge,
                aspectRatioOption = aspectRatioOption
            )
        }
    }

    suspend fun saveCapturedPhoto(
        branch: BranchEntity,
        tempFilePath: String,
        note: String?,
        mirrorHorizontally: Boolean,
        jobId: String? = null,
        capturedAt: Long = System.currentTimeMillis(),
        sourceAccount: String = branch.account,
        sourceBranchCode: String = branch.branchCode,
        commit: (suspend (PhotoEntity) -> Unit)? = null
    ): PhotoEntity = withContext(Dispatchers.IO + NonCancellable) {
        // Once accepted, finishing this capture must not depend on the branch screen.
        // Phase 2 adds a durable job queue for process death; this is only in-process safety.
        photoMutex.withLock {
            val sourceFile = File(tempFilePath)
            require(KeeperBranchIdentity.canonical(sourceAccount,sourceBranchCode) ==
                KeeperBranchIdentity.canonical(branch.account,branch.branchCode) &&
                fileStorageManager.isCaptureSource(sourceFile, sourceAccount, sourceBranchCode)) {
                "Invalid capture source"
            }
            com.phantom.camera.core.DurablePhotoFile.sync(sourceFile)
            val photo = savePhoto(
                inputBranch = branch,
                note = note,
                photoId = jobId ?: UUID.randomUUID().toString(),
                createdAt = capturedAt,
                commit = commit
            ) { mainFile, thumbFile ->
                com.phantom.camera.core.CaptureProcessor.process(sourceFile, mainFile, thumbFile,
                    engine = com.phantom.camera.core.NativeAttemptGuard.select(sourceFile,
                        com.phantom.camera.core.CaptureProcessor.experimentEngine(context)))
                com.phantom.camera.core.NativeAttemptGuard.complete(sourceFile)
            }
            // Only after main, thumbnail and Room insert all succeeded.
            if (!sourceFile.delete() && sourceFile.exists())
                android.util.Log.w("PhantomCameraCore", "Capture source cleanup failed")
            photo
        }
    }

    suspend fun deletePhotos(photoIds: List<String>): Int = serializedPhotoWork {
        if (photoIds.isEmpty()) return@serializedPhotoWork 0
        val photos = photoIds.distinct().chunked(400).flatMap { photoDao.getPhotosByIds(it) }
        removeRowsAndFiles(photos)
        photos.size
    }

    suspend fun cleanupExpiredPhotos(retentionMonths: Int? = null): Int = serializedPhotoWork {
        val months = retentionMonths ?: settingsRepository.getRetentionMonths()
        val cutoff = com.branchphotovault.util.GalleryDates.cutoff(months)
        val expiredPhotos = photoDao.getPhotosOlderThan(cutoff)
        if (expiredPhotos.isEmpty()) return@serializedPhotoWork 0
        removeRowsAndFiles(expiredPhotos)
        expiredPhotos.size
    }

    suspend fun exportPhotos(
        photoIds: List<String>?,
        account: String?,
        branchCode: String?,
        onProgress: suspend (exported: Int, total: Int) -> Unit
    ): ExportSummary = serializedPhotoWork {
        val photos = when {
            !photoIds.isNullOrEmpty() -> photoIds.distinct().chunked(400).flatMap { photoDao.getPhotosByIds(it) }
            !account.isNullOrBlank() && !branchCode.isNullOrBlank() -> {
                photoDao.getPhotosForBranch(account, branchCode)
            }

            else -> emptyList()
        }

        exportResolvedPhotos(photos, onProgress)
    }

    suspend fun exportPhotoEntities(
        photos: List<PhotoEntity>,
        onProgress: suspend (exported: Int, total: Int) -> Unit
    ): ExportSummary = serializedPhotoWork {
        // Keep the selected order, but re-read the current record under the same lock.
        val current = photos.map { photoDao.getPhotoById(it.id) ?: it }
        exportResolvedPhotos(current, onProgress)
    }

    private suspend fun exportResolvedPhotos(
        photos: List<PhotoEntity>,
        onProgress: suspend (exported: Int, total: Int) -> Unit
    ): ExportSummary {
        var exported = 0
        var failed = 0
        val total = photos.size

        photos.forEachIndexed { index, photo ->
            val displayName = GalleryNaming.fileName(photo.account, photo.branchCode)
            val success = mediaStoreExporter.exportImage(
                sourceFile = File(photo.localMainPath),
                displayName = displayName
            )
            if (success) {
                exported += 1
            } else {
                failed += 1
            }
            onProgress(index + 1, total)
        }

        return ExportSummary(exportedCount = exported, failedCount = failed)
    }

    fun enqueueExportSelected(
        workManager: WorkManager,
        account: String,
        branchCode: String,
        photoIds: List<String>
    ): UUID {
        return enqueueExportWork(
            workManager = workManager,
            account = account,
            branchCode = branchCode,
            photoIds = photoIds
        )
    }

    fun enqueueExportAll(
        workManager: WorkManager,
        account: String,
        branchCode: String
    ): UUID {
        return enqueueExportWork(
            workManager = workManager,
            account = account,
            branchCode = branchCode,
            photoIds = null
        )
    }

    fun createTempCaptureFile(account: String, branchCode: String): File {
        return fileStorageManager.createCaptureTempFile(account, branchCode)
    }

    private fun enqueueExportWork(
        workManager: WorkManager,
        account: String,
        branchCode: String,
        photoIds: List<String>?
    ): UUID {
        val request = OneTimeWorkRequestBuilder<ExportPhotosWorker>()
            .setInputData(
                ExportPhotosWorker.buildInputData(
                    account = account,
                    branchCode = branchCode,
                    photoIds = photoIds
                )
            )
            .build()

        workManager.enqueueUniqueWork(
            "export_${account}_${branchCode}_${request.id}",
            ExistingWorkPolicy.REPLACE,
            request
        )
        return request.id
    }

    private suspend fun savePhoto(
        inputBranch: BranchEntity,
        note: String?,
        photoId: String = UUID.randomUUID().toString(),
        createdAt: Long = System.currentTimeMillis(),
        commit: (suspend (PhotoEntity) -> Unit)? = null,
        processor: suspend (mainFile: File, thumbFile: File) -> Unit
    ): PhotoEntity {
        val key = KeeperBranchIdentity.canonical(inputBranch.account,inputBranch.branchCode)
        val branch = branchDao.getBranch(key.account,key.branchCode)
            ?: inputBranch.copy(account=key.account,branchCode=key.branchCode)
        require(UUID.fromString(photoId).toString() == photoId)
        check(photoDao.getPhotoById(photoId) == null) { "Photo already exists" }
        val monthKey = DateTimeUtils.monthKey(createdAt)
        val mainFile = fileStorageManager.createMainFile(
            account = branch.account,
            branchCode = branch.branchCode,
            monthKey = monthKey,
            photoId = photoId
        )
        val thumbFile = fileStorageManager.createThumbFile(
            account = branch.account,
            branchCode = branch.branchCode,
            monthKey = monthKey,
            photoId = photoId
        )

        var committed = false
        try {
            // A queued retry may find partial output from its interrupted prior attempt.
            for (output in listOf(mainFile, thumbFile)) {
                if (output.exists()) check(output.isFile && output.delete())
            }
            processor(mainFile, thumbFile)
            check(mainFile.isFile && mainFile.length() > 0 &&
                thumbFile.isFile && thumbFile.length() > 0) { "Image output is incomplete" }
            com.phantom.camera.core.DurablePhotoFile.sync(mainFile)
            com.phantom.camera.core.DurablePhotoFile.sync(thumbFile)
            val photo = PhotoEntity(
                id = photoId,
                account = branch.account,
                branchCode = branch.branchCode,
                shopName = branch.shopName,
                routeAtCapture = null,
                localMainPath = mainFile.absolutePath,
                localThumbPath = thumbFile.absolutePath,
                createdAt = createdAt,
                monthKey = monthKey,
                note = note?.trim().takeUnless { it.isNullOrBlank() },
                tag = KeeperBranchIdentity.photoTag(branch.account, branch.branchCode, branch.shopName)
            )
            withContext(NonCancellable) {
                if (commit == null) photoDao.insertWithCurrentName(photo) else commit(photo)
                committed = true
            }
            return photo
        } catch (error: Exception) {
            if (!committed) {
                fileStorageManager.deleteFile(mainFile.absolutePath)
                fileStorageManager.deleteFile(thumbFile.absolutePath)
            }
            throw error
        }
    }

}
