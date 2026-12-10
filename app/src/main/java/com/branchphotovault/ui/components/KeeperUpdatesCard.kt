package com.branchphotovault.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.branchphotovault.BuildConfig
import com.branchphotovault.data.update.GithubReleaseUpdater
import com.phantom.update.core.*

/** Official updates use Android's download service and explicit installation confirmation. */
@Composable
fun KeeperUpdatesCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(context, scope) {
        val updater = GithubReleaseUpdater(context.applicationContext)
        UpdateController(
            UpdateStore(context, "keeper_official_updates", "keeper-update-", "Image Keeper",
                context.packageName + ".updates", GithubReleaseUpdater.Companion::compareVersions),
            scope, GithubReleaseUpdater.Companion::compareVersions
        ) { beta ->
            updater.latest(beta).takeIf { it.newer }?.let {
                UpdateAsset(it.tag.removePrefix("v"),it.apkUrl,it.size,it.sha256,it.title,it.notes)
            }
        }
    }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        state.installationResult(it.resultCode)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!context.packageManager.canRequestPackageInstalls()) state.permissionDenied()
    }
    fun install() {
        if (context.packageManager.canRequestPackageInstalls()) state.requestInstall { installer.launch(it) }
        else {
            try { permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName))) }
            catch (_: Exception) { state.permissionDenied() }
        }
    }
    LaunchedEffect(state) { state.restore() }
    val enabled = !state.busy && !state.checkingFile && !state.installing
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }
    val forceOpen=state.busy||state.checkingFile||state.installing||state.downloading
    CompactSettingsHeader("เกี่ยวกับแอป / อัปเดต","Image Keeper "+BuildConfig.VERSION_NAME,Icons.Outlined.SystemUpdate,
        expanded||forceOpen,{expanded=!expanded},enabled=!forceOpen)
    if(expanded||forceOpen) GlassCard(modifier) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.SystemUpdate, contentDescription = null,
                    tint = scheme.primary, modifier = Modifier.size(23.dp))
                Text("อัปเดตแอป", style = MaterialTheme.typography.titleMedium)
            }
            Text("Image Keeper ${BuildConfig.VERSION_NAME} • GitHub Release",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Text(state.status, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
            state.release?.let { item ->
                Text(item.title, style = MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.notes.isNotBlank()) Text(item.notes.trim().take(420),
                    style = MaterialTheme.typography.bodySmall, maxLines = 6,
                    color = scheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
            }
            if (state.downloading) {
                val progress = state.progress
                if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (state.checkingFile || state.busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("กำลังตรวจสอบอัปเดต")
                }
            }
            if (state.ready) GlassButton(onClick = { install() }, enabled = enabled,
                modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Security, contentDescription = null)
                Text("ติดตั้ง v" + state.pending?.asset?.version)
            }
            if (state.pending == null && state.release != null) GlassButton(
                onClick = { state.download() }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.CloudDownload, contentDescription = null)
                Text("ดาวน์โหลดอัปเดต v" + state.release?.version)
            }
            if (state.pending != null) GlassSecondaryButton(
                onClick = { state.discard() }, enabled = enabled, modifier = Modifier.fillMaxWidth()
            ) { Text("ยกเลิกไฟล์อัปเดต / ดาวน์โหลดใหม่") }
            GlassSecondaryButton(onClick = { state.check() }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text("ตรวจสอบเวอร์ชันล่าสุด")
            }
            GlassSecondaryButton(onClick = { state.check(includeBeta = true) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text("ตรวจสอบรุ่น Beta (สมัครใจ)")
            }
            Text("ดาวน์โหลดเบื้องหลัง • ตรวจ SHA-256 และลายเซ็น • ติดตั้งทับโดยยืนยันด้วยตนเอง",
                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}
