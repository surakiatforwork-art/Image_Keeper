package com.branchphotovault.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.model.KeeperBranchIdentity
import com.phantom.camera.core.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

class KeeperCaptureController(
    context: Context,
    private val db: AppDatabase,
    private val repo: PhotoRepository,
    private val pending:PendingPhotoRepository=PendingPhotoRepository(context,db)
) {
    private val jobs = db.captureJobs()
    val queue = PersistentCaptureQueue(context, jobs, ::process)

    fun submit(source: File, account: String, branchCode: String,
               note: String? = null, snapshot: BranchEntity? = null) {
        // The account and branch code identify the branch even after screen destruction.
        val branch = snapshot?.takeIf { it.account == account && it.branchCode == branchCode }
        queue.submit(source, JSONObject().put("id", UUID.randomUUID().toString())
            .put("account", account).put("branch", branchCode)
            .put("shop", branch?.shopName ?: JSONObject.NULL)
            .put("note", note ?: JSONObject.NULL).toString())
    }

    fun submitPending(source:File) {
        queue.submit(source,JSONObject().put("id",UUID.randomUUID().toString()).put("mode","pending").toString())
    }
    private suspend fun process(job: CaptureJob) {
        if (jobs.get(job.sequence) == null) return
        val json = JSONObject(job.payload)
        if(json.optString("mode")=="pending") {
            pending.process(job,json.getString("id"))
            return
        }
        val originalAccount = json.getString("account")
        val originalCode = json.getString("branch")
        val key = KeeperBranchIdentity.canonical(originalAccount,originalCode)
        val account = key.account
        val branchCode = key.branchCode
        val shop = repo.getBranch(account, branchCode)?.shopName
            ?: if (json.isNull("shop")) branchCode else json.getString("shop")
        val branch = BranchEntity(account, branchCode, shop, null, null, null)
        val note = if (json.isNull("note")) null else json.getString("note")
        repo.saveCapturedPhoto(branch, job.sourcePath, note, false,
            jobId = json.getString("id"), capturedAt = job.capturedAt,
            sourceAccount = originalAccount, sourceBranchCode = originalCode) { entity ->
            db.withTransaction {
                check(jobs.get(job.sequence) != null)
                db.branchDao().insertForTransfer(branch)
                val latest = db.branchDao().getBranch(account, branchCode)?.shopName
                check(db.photoDao().insertForTransfer(KeeperBranchIdentity.normalizePhoto(entity, latest ?: entity.shopName)) != -1L) { "Duplicate photo ID" }
                jobs.remove(job.sequence)
            }
        }
    }
}
