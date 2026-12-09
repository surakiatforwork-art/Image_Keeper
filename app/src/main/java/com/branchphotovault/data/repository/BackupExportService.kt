package com.branchphotovault.data.repository

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.branchphotovault.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.util.UUID

internal enum class BackupPhase { IDLE, PREPARING, WRITING, CANCELLING, COMMITTING, SUCCESS, CANCELLED, FAILED, INTERRUPTED }
internal data class BackupState(
    val id: String = "", val phase: BackupPhase = BackupPhase.IDLE,
    val progress: BackupProgress? = null, val message: String = "", val importing: Boolean = false
) {
    val canCancel get() = phase == BackupPhase.PREPARING || phase == BackupPhase.WRITING
    val active get() = canCancel || phase == BackupPhase.CANCELLING || phase == BackupPhase.COMMITTING
    val percent get() = if (phase == BackupPhase.SUCCESS) 100 else ((progress?.fraction ?: 0f)*100).toInt().coerceIn(0,99)
}

internal object BackupExport {
    private val state = MutableStateFlow(BackupState())
    private var loaded = false
    private const val PREFS = "keeper_backup_export_v1"
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized fun observe(context: Context): StateFlow<BackupState> {
        if (!loaded) {
            val p = prefs(context)
            val phase = runCatching { BackupPhase.valueOf(p.getString("phase", "IDLE")!!) }.getOrDefault(BackupPhase.IDLE)
            val interrupted = phase in listOf(BackupPhase.PREPARING, BackupPhase.WRITING, BackupPhase.CANCELLING, BackupPhase.COMMITTING)
            val importing = p.getBoolean("importing",false)
            state.value = BackupState(p.getString("id","").orEmpty(),
                if (interrupted) BackupPhase.INTERRUPTED else phase,
                message = if(interrupted) {
                    if(importing) "การนำเข้าครั้งก่อนถูกระบบหยุด ตรวจสอบผลในคลังภาพก่อนลองใหม่ ไฟล์ ZIP ต้นฉบับไม่ได้ถูกแก้ไข"
                    else "การสำรองข้อมูลครั้งก่อนถูกระบบหยุด ไฟล์ ZIP อาจไม่สมบูรณ์ กรุณาตรวจสอบหรือลบไฟล์นั้นก่อนใช้"
                } else p.getString("message","").orEmpty(), importing = importing)
            loaded = true
        }
        return state
    }

    @Synchronized fun start(context: Context, uri: Uri, filter: TransferFilter, importing: Boolean = false): Boolean {
        observe(context)
        if (state.value.active) return false
        val id = UUID.randomUUID().toString()
        val app = context.applicationContext
        val mode = if(importing) Intent.FLAG_GRANT_READ_URI_PERMISSION else Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val grant = runCatching {
            val already = app.contentResolver.persistedUriPermissions.any {
                it.uri == uri && if(importing) it.isReadPermission else it.isWritePermission
            }
            if(!already) app.contentResolver.takePersistableUriPermission(uri, mode)
            !already
        }.getOrDefault(false)
        val next = BackupState(id, BackupPhase.PREPARING, message = if(importing) "กำลังตรวจสอบไฟล์สำรอง" else "กำลังตรวจสอบไฟล์รูปและข้อมูลร้าน", importing = importing)
        if (!prefs(app).edit().putString("id",id).putString("phase",next.phase.name)
                .putString("message",next.message).putString("uri",uri.toString()).putBoolean("importing",importing).commit()) {
            state.value = BackupState(id, BackupPhase.FAILED, message = if(importing) "บันทึกสถานะการนำเข้าไม่ได้" else "บันทึกสถานะไม่ได้ กรุณาลบไฟล์ ZIP เปล่า", importing = importing)
            release(app,uri,grant,importing)
            return false
        }
        state.value = next
        val intent = Intent(app, BackupExportService::class.java).apply {
            action = BackupExportService.START
            data = uri
            addFlags(mode)
            putExtra("id",id); putExtra("grant",grant); putExtra("importing",importing)
            putExtra("from",filter.from?.toString()); putExtra("through",filter.through?.toString())
            putExtra("account",filter.shop?.first); putExtra("code",filter.shop?.second)
        }
        return try {
            ContextCompat.startForegroundService(app,intent)
            true
        } catch(e: Exception) {
            CoroutineScope(Dispatchers.IO).launch {
                val warning = if(importing) "" else cleanupWarning(discard(app,uri))
                release(app,uri,grant,importing)
                finish(app,id,BackupPhase.FAILED,"เริ่มถ่ายโอนข้อมูลไม่ได้" + warning)
            }
            false
        }
    }

    fun cancel(context: Context) {
        val current = observe(context).value
        if (!current.canCancel) return
        runCatching { context.startService(Intent(context,BackupExportService::class.java).apply {
            action = BackupExportService.CANCEL; putExtra("id",current.id)
        }) }
    }

    @Synchronized fun markCancelling(id: String): Boolean {
        val current=state.value
        if(current.id!=id || !current.canCancel) return false
        state.value=current.copy(phase=BackupPhase.CANCELLING,message="กำลังยกเลิกและจัดการไฟล์ชั่วคราว")
        return true
    }

    fun checkCancelled(id: String) {
        val current=state.value
        if(current.id!=id || current.phase==BackupPhase.CANCELLING) throw CancellationException("Transfer cancelled")
    }

    @Synchronized fun beginCommit(context: Context, id: String) {
        checkCancelled(id)
        val current=state.value
        check(current.canCancel && current.importing)
        check(prefs(context).edit().putString("phase",BackupPhase.COMMITTING.name).commit()) { "Cannot journal restore commit." }
        state.value=current.copy(phase=BackupPhase.COMMITTING,message="กำลังบันทึกข้อมูลเข้าคลังภาพ")
    }

    @Synchronized fun progress(id: String, value: BackupProgress) {
        val current=state.value
        if(current.id==id && current.canCancel) state.value=current.copy(phase=BackupPhase.WRITING,progress=value,
            message=if(current.importing) "กำลังอ่านไฟล์ ZIP" else "กำลังส่งออก ZIP")
    }

    @Synchronized fun finish(context: Context, id: String, phase: BackupPhase, message: String) {
        val current = state.value
        if(current.id != id) return
        prefs(context).edit().putString("phase",phase.name).putString("message",message).remove("uri").commit()
        state.value = current.copy(phase=phase,message=message)
    }

    fun discard(context: Context, uri: Uri): Boolean {
        if(runCatching { DocumentsContract.deleteDocument(context.contentResolver,uri) }.getOrDefault(false)) return true
        // Provider may not support deletion. Invalidate the partial document where supported.
        runCatching { requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { } }
        return false
    }
    fun cleanupWarning(removed: Boolean) = if(removed) " · ลบไฟล์ที่ไม่สมบูรณ์แล้ว" else " · โปรดลบไฟล์ ZIP ที่ไม่สมบูรณ์ด้วยตนเอง"
    fun release(context: Context,uri: Uri,granted: Boolean,importing: Boolean = false) {
        if(granted) runCatching { context.contentResolver.releasePersistableUriPermission(uri,if(importing) Intent.FLAG_GRANT_READ_URI_PERMISSION else Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }
}

class BackupExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var activeId = ""
    private var importing = false
    private val notifications get() = getSystemService(NotificationManager::class.java)
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action == CANCEL) {
            if(activeId.isNotEmpty() && intent.getStringExtra("id") == activeId) {
                if(BackupExport.markCancelling(activeId)) {
                    runCatching { notifications.notify(NOTIFICATION, notification(BackupExport.observe(this).value)) }
                    if(!importing) job?.cancel()
                }
            } else if(job == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if(job != null) return START_NOT_STICKY
        val id = intent?.getStringExtra("id").orEmpty()
        val uri = intent?.data
        val initial = BackupExport.observe(this).value
        if(intent?.action != START || id.isEmpty() || uri == null || initial.id != id || !initial.active) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        activeId = id
        importing = initial.importing
        val granted = intent.getBooleanExtra("grant",false)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL,"Keeper Backup",NotificationManager.IMPORTANCE_LOW))
        notifications.cancel(RESULT_NOTIFICATION)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(initial),
                if(Build.VERSION.SDK_INT>=29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        } catch(e: Exception) {
            job = scope.launch {
                val warning = if(importing) "" else withContext(Dispatchers.IO) { BackupExport.cleanupWarning(BackupExport.discard(this@BackupExportService,uri)) }
                BackupExport.release(this@BackupExportService,uri,granted,importing)
                BackupExport.finish(this@BackupExportService,id,BackupPhase.FAILED,"เริ่มงานเบื้องหลังไม่ได้" + warning)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        job = scope.launch {
            var phase = BackupPhase.FAILED
            var message = "สำรองข้อมูลไม่สำเร็จ"
            try {
                val account = intent.getStringExtra("account")
                val code = intent.getStringExtra("code")
                val filter = TransferFilter(intent.getStringExtra("from")?.let(LocalDate::parse),
                    intent.getStringExtra("through")?.let(LocalDate::parse),
                    if(account != null && code != null) account to code else null)
                var last = 0L
                val publish: (BackupProgress) -> Unit = { p ->
                    val now = SystemClock.elapsedRealtime()
                    if(now-last >= 200 || p.photos == p.totalPhotos) {
                        last = now
                        BackupExport.progress(id,p)
                        runCatching { notifications.notify(NOTIFICATION,notification(BackupExport.observe(this@BackupExportService).value)) }
                    }
                }
                val transfer=PhotoTransfer(this@BackupExportService)
                if(importing) {
                    val result=transfer.import(uri,filter,
                        checkCancelled={ BackupExport.checkCancelled(id) },onProgress=publish,
                        onCommit={
                            BackupExport.beginCommit(this@BackupExportService,id)
                            runCatching { notifications.notify(NOTIFICATION,notification(BackupExport.observe(this@BackupExportService).value)) }
                        })
                    phase=BackupPhase.SUCCESS
                    message="นำเข้า " + result.imported + " รูป · ข้ามซ้ำ " + result.skipped + " รูป" +
                        " · ข้อมูลขัดแย้ง " + result.conflicts + " รูป · นอกตัวกรอง " + result.filtered + " รูป" +
                        if(result.conflicts>0) " (ไม่ได้แก้ไขภาพเดิม กรุณาตรวจสอบ)" else ""
                } else {
                    val count=transfer.export(uri,filter,publish)
                    ensureActive()
                    phase=BackupPhase.SUCCESS
                    message="ส่งออก ZIP สำเร็จ $count รูป"
                }
            } catch(e: CancellationException) {
                phase = BackupPhase.CANCELLED
                message = if(importing) "ยกเลิกการนำเข้าแล้ว · ไม่มีการบันทึกภาพชุดใหม่" else "ยกเลิกการส่งออกแล้ว"
            } catch(e: Exception) {
                message = (if(importing) "นำเข้าไม่สำเร็จ: " else "ส่งออกไม่สำเร็จ: ") + (e.message ?: "ไม่สามารถถ่ายโอนข้อมูลได้")
            } finally {
                withContext(NonCancellable) {
                    if(!importing && phase != BackupPhase.SUCCESS) {
                        val removed = withContext(Dispatchers.IO) { BackupExport.discard(this@BackupExportService,uri) }
                        message += BackupExport.cleanupWarning(removed)
                    }
                    BackupExport.release(this@BackupExportService,uri,granted,importing)
                    BackupExport.finish(this@BackupExportService,id,phase,message)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    runCatching { notifications.notify(RESULT_NOTIFICATION,notification(BackupExport.observe(this@BackupExportService).value)) }
                    activeId = ""
                    job = null
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(state: BackupState): Notification {
        val open = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel = PendingIntent.getService(this,state.id.hashCode(),Intent(this,BackupExportService::class.java).apply {
            action=CANCEL; putExtra("id",state.id)
        },PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val detail = state.progress?.let { it.photos.toString() + "/" + it.totalPhotos + " รูป · " + state.percent + "%" }
        return NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if(state.importing) "Keeper · นำเข้าข้อมูล" else "Keeper · สำรองข้อมูล")
            .setContentText(if(state.phase==BackupPhase.WRITING) detail ?: state.message else state.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if(state.phase==BackupPhase.WRITING) detail ?: state.message else state.message))
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(state.active).setAutoCancel(!state.active)
            .apply {
                if(state.active) setProgress(100,state.percent,state.progress==null || state.phase==BackupPhase.CANCELLING || state.phase==BackupPhase.COMMITTING)
                if(state.canCancel) addAction(0,"ยกเลิก",cancel)
            }.build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        if(BackupExport.markCancelling(activeId) && !importing) job?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if(importing) BackupExport.markCancelling(activeId) else job?.cancel()
        super.onDestroy()
    }

    companion object {
        internal const val START = "com.branchphotovault.backup.START"
        internal const val CANCEL = "com.branchphotovault.backup.CANCEL"
        private const val CHANNEL = "keeper_backup_export"
        private const val NOTIFICATION = 4170
        private const val RESULT_NOTIFICATION = 4171
    }
}
