package com.branchphotovault.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.branchphotovault.data.local.AppDatabase
import com.branchphotovault.data.local.BranchEntity
import com.phantom.camera.core.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

class KeeperCaptureController(
    context: Context,
    private val db: AppDatabase,
    private val repo: PhotoRepository
) {
    private val jobs = db.captureJobs()
    val queue = PersistentCaptureQueue(context, jobs, ::process)

    fun submit(source: File, account: String, branchCode: String,
               route: Int? = null, note: String? = null, snapshot: BranchEntity? = null) {
        // The route arguments identify the branch even if its screen has been destroyed.
        val branch = snapshot?.takeIf { it.account == account && it.branchCode == branchCode }
        queue.submit(source, JSONObject().put("id", UUID.randomUUID().toString())
            .put("account", account).put("branch", branchCode)
            .put("shop", branch?.shopName ?: JSONObject.NULL)
            .put("route", route ?: JSONObject.NULL)
            .put("note", note ?: JSONObject.NULL).toString())
    }

    private suspend fun process(job: CaptureJob) {
        if (jobs.get(job.sequence) == null) return
        val json = JSONObject(job.payload)
        val account = json.getString("account")
        val branchCode = json.getString("branch")
        val shop = if (json.isNull("shop")) repo.getBranch(account, branchCode)?.shopName ?: branchCode
            else json.getString("shop")
        val branch = BranchEntity(account, branchCode, shop, null, null, null)
        val route = if (json.isNull("route")) null else json.getInt("route")
        val note = if (json.isNull("note")) null else json.getString("note")
        repo.saveCapturedPhoto(branch, job.sourcePath, route, note, false,
            jobId = json.getString("id"), capturedAt = job.capturedAt) { entity ->
            db.withTransaction {
                check(jobs.get(job.sequence) != null)
                check(db.photoDao().insertForTransfer(entity) != -1L) { "Duplicate photo ID" }
                jobs.remove(job.sequence)
            }
        }
    }
}
