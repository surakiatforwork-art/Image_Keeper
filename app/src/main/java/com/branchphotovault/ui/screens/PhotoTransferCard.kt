package com.branchphotovault.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import com.branchphotovault.ui.components.CompactSettingsHeader
import com.branchphotovault.ui.components.GlassCard as Card
import com.branchphotovault.ui.components.GlassButton as Button
import com.branchphotovault.ui.components.GlassSecondaryButton as OutlinedButton
import com.branchphotovault.ui.components.GlassTextField as OutlinedTextField
import com.branchphotovault.ui.components.GlassDialog as AlertDialog
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.branchphotovault.data.repository.BackupExport
import com.branchphotovault.data.repository.BackupPhase
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.repository.PhotoTransfer
import com.branchphotovault.data.repository.TransferFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun PhotoTransferCard() {
    val context = LocalContext.current
    val transfer = remember(context) { PhotoTransfer(context) }
    val scope = rememberCoroutineScope()
    var shops by remember { mutableStateOf(emptyList<PhotoEntity>()) }
    var shop by remember { mutableStateOf<Pair<String, String>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf("") }
    var through by remember { mutableStateOf("") }
    val backup by remember(context.applicationContext) { BackupExport.observe(context) }.collectAsStateWithLifecycle()
    var importBusy by remember { mutableStateOf(false) }
    val busy = importBusy || backup.active
    DashboardSwipeGuard(busy)
    var confirmCancel by remember { mutableStateOf(false) }
    var choosingDestination by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pendingFilter by rememberSaveable(stateSaver = listSaver<TransferFilter, String>(
        save = { listOf(it.from?.toString().orEmpty(), it.through?.toString().orEmpty(), it.shop?.first.orEmpty(), it.shop?.second.orEmpty()) },
        restore = { TransferFilter(it[0].takeIf(String::isNotEmpty)?.let(LocalDate::parse),
            it[1].takeIf(String::isNotEmpty)?.let(LocalDate::parse),
            if(it[2].isNotEmpty() && it[3].isNotEmpty()) it[2] to it[3] else null) }
    )) { mutableStateOf(TransferFilter()) }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var importShops by remember { mutableStateOf(emptyList<PhotoEntity>()) }
    var importShop by remember { mutableStateOf<Pair<String, String>?>(null) }
    var importMenu by remember { mutableStateOf(false) }

    fun launchTransfer(task: suspend () -> String) {
        importBusy = true
        status = "กำลังถ่ายโอนรูป โปรดอยู่ในหน้านี้จนเสร็จ"
        scope.launch {
            try {
                status = task()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = "ถ่ายโอนไม่สำเร็จ: ${error.message.orEmpty()}"
            } finally {
                importBusy = false
            }
        }
    }

    fun filter(): TransferFilter? = runCatching {
        val start = from.trim().takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
        val end = through.trim().takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
        require(start == null || end == null || end >= start)
        TransferFilter(start, end, shop)
    }.getOrElse {
        status = "ตรวจช่วงวันที่ ใช้รูปแบบ YYYY-MM-DD และวันสิ้นสุดต้องไม่ก่อนวันเริ่ม"
        null
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        choosingDestination = false
        if (uri != null) {
            status = ""
            BackupExport.start(context, uri, pendingFilter)
        }
    }
    fun chooseDestination() {
        choosingDestination = true
        export.launch("Keeper-" + LocalDate.now() + ".zip")
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Export works even if notifications are denied. Progress remains in Settings.
        chooseDestination()
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text(if(backup.importing) "ยกเลิกการนำเข้า?" else "ยกเลิกการสำรองข้อมูล?") },
            text = { Text(if(backup.importing) "จะลบเฉพาะไฟล์ชั่วคราว ไม่แก้ไขไฟล์ ZIP หรือภาพที่มีอยู่เดิม" else "ไฟล์ ZIP ที่ยังไม่สมบูรณ์จะถูกจัดการ โดยไม่ลบหรือแก้ไขรูปภาพเดิม") },
            confirmButton = { TextButton(onClick = {
                confirmCancel = false
                BackupExport.cancel(context)
            }) { Text("ยืนยันยกเลิก", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("ทำงานต่อ") } }
        )
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        choosingDestination = false
        if (uri != null && !backup.active) launchTransfer {
            importShops = transfer.archiveShops(uri)
            importShop = pendingFilter.shop?.takeIf { key -> importShops.any { (it.account to it.branchCode) == key } }
            importUri = uri
            ""
        }
    }
    val importNotificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        import.launch(arrayOf("application/zip", "application/octet-stream"))
    }
    importUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { importUri = null },
            title = { Text("เลือกร้านจากไฟล์สำรอง") },
            text = {
                Column {
                    Text("ช่วงวันที่: ${pendingFilter.from ?: "ทุกวัน"} ถึง ${pendingFilter.through ?: "ไม่จำกัด"}")
                    Box {
                        OutlinedButton(onClick = { importMenu = true }) {
                            Text(importShops.firstOrNull { (it.account to it.branchCode) == importShop }
                                ?.let { "${it.branchCode} · ${it.shopName}" } ?: "ทุกร้าน")
                        }
                        DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                            DropdownMenuItem(text = { Text("ทุกร้าน") }, onClick = { importShop = null; importMenu = false })
                            importShops.forEach { photo ->
                                DropdownMenuItem(text = { Text("${photo.account} · ${photo.branchCode} · ${photo.shopName}") },
                                    onClick = { importShop = photo.account to photo.branchCode; importMenu = false })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                val selectedFilter = pendingFilter.copy(shop = importShop)
                importUri = null
                status = ""
                BackupExport.start(context, uri, selectedFilter, importing = true)
            }) { Text("นำเข้า") } },
            dismissButton = { TextButton(onClick = { importUri = null }) { Text("ยกเลิก") } }
        )
    }

    var expanded by rememberSaveable { mutableStateOf(false) }
    val forceOpen=busy||choosingDestination||importUri!=null
    CompactSettingsHeader("นำเข้า / ส่งออก","สำรองและกู้คืนไฟล์ ZIP ในเครื่อง",Icons.Outlined.Archive,
        expanded||forceOpen,{expanded=!expanded},enabled=!forceOpen)
    if(expanded||forceOpen) Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("นำเข้า / ส่งออกรูป", style = MaterialTheme.typography.titleMedium)
            Text("เก็บภาพและข้อมูลสาขาเป็นไฟล์ ZIP · เว้นตัวกรองว่างเพื่อใช้ทุกรูป",
                style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it },
                    label = { Text("ตั้งแต่") },placeholder={Text("YYYY-MM-DD")},
                    singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
                OutlinedTextField(through, { through = it },
                    label = { Text("ถึง") },placeholder={Text("YYYY-MM-DD")},
                    singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
            }
            Box {
                OutlinedButton(enabled = !busy, onClick = {
                    scope.launch {
                        try { shops = transfer.shops(); menu = true }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { status = "อ่านรายชื่อร้านไม่สำเร็จ" }
                    }
                }) { Text(shops.firstOrNull { (it.account to it.branchCode) == shop }?.let { "${it.branchCode} · ${it.shopName}" } ?: "ทุกร้าน") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("ทุกร้าน") }, onClick = { shop = null; menu = false })
                    shops.forEach { photo ->
                        DropdownMenuItem(text = { Text("${photo.account} · ${photo.branchCode} · ${photo.shopName}") },
                            onClick = { shop = photo.account to photo.branchCode; menu = false })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && !choosingDestination, onClick = {
                    filter()?.let {
                        pendingFilter = it
                        status = ""
                        choosingDestination = true
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else chooseDestination()
                    }
                }) { Text("ส่งออก ZIP") }
                OutlinedButton(enabled = !busy && !choosingDestination, onClick = {
                    filter()?.let {
                        pendingFilter = it
                        choosingDestination = true
                        if(Build.VERSION.SDK_INT>=33 &&
                            ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                            importNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else import.launch(arrayOf("application/zip", "application/octet-stream"))
                    }
                }) { Text("นำเข้า ZIP") }
            }
            if (importBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (backup.phase != BackupPhase.IDLE) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val progress = backup.progress
                if (backup.active) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(when (backup.phase) {
                            BackupPhase.CANCELLING -> "กำลังยกเลิก…"
                            BackupPhase.PREPARING -> if(backup.importing) "กำลังตรวจสอบไฟล์สำรอง…" else "กำลังเตรียมสำรองข้อมูล…"
                            BackupPhase.COMMITTING -> "กำลังบันทึกข้อมูลเข้าคลังภาพ…"
                            else -> if(backup.importing) "กำลังนำเข้าข้อมูล" else if (backup.percent >= 99) "กำลังปิดไฟล์ ZIP…" else "กำลังสำรองข้อมูล"
                        }, style = MaterialTheme.typography.titleSmall)
                        if (progress != null && backup.canCancel)
                            Text(backup.percent.toString() + "%", style = MaterialTheme.typography.titleMedium)
                    }
                    if (progress == null || !backup.canCancel) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        val animated by animateFloatAsState(
                            targetValue = progress.fraction.coerceAtMost(.99f),
                            animationSpec = tween(220), label = "backupProgress")
                        LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth())
                        Text(progress.photos.toString() + " / " + progress.totalPhotos + " รูป · " +
                            android.text.format.Formatter.formatFileSize(context, progress.bytes) +
                            if(progress.totalBytes>0) " / " + android.text.format.Formatter.formatFileSize(context, progress.totalBytes) else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if(backup.importing && progress!=null) {
                        Text("เตรียมนำเข้า " + progress.staged + " · ข้ามซ้ำ " + progress.skipped +
                            " · ขัดแย้ง " + progress.conflicts + " · นอกตัวกรอง " + progress.filtered,
                            style=MaterialTheme.typography.bodySmall)
                        if(backup.phase==BackupPhase.COMMITTING)
                            Text("กำลังยืนยันข้อมูล ไม่สามารถยกเลิกในขั้นตอนนี้ได้",style=MaterialTheme.typography.bodySmall)
                    }
                    Text("ออกจากหน้านี้หรือสลับแอปได้ งานจะทำต่อในเบื้องหลัง", style = MaterialTheme.typography.bodySmall)
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        Text("เปิดสิทธิ์แจ้งเตือนเพื่อดูความคืบหน้าและยกเลิกจากแถบแจ้งเตือน", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(enabled = backup.canCancel,
                        modifier = Modifier.fillMaxWidth(), onClick = { confirmCancel = true }) {
                        Text(if(backup.importing) "ยกเลิกการนำเข้า" else "ยกเลิกการส่งออก", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(backup.message, style = MaterialTheme.typography.bodyMedium,
                        color = if(backup.phase == BackupPhase.FAILED || backup.phase == BackupPhase.INTERRUPTED)
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
            }
            if (status.isNotEmpty()) Text(status,
                style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
