package com.branchphotovault.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.branchphotovault.integration.StoreContextLink

@Composable
internal fun MissingBranchDialog(
    request: StoreContextLink.Request,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: () -> Unit
) {
    val colors=MaterialTheme.colorScheme
    val name=request.creationName ?: return
    val source=if(request.source=="phantom-cvs") "PHANToM CVS" else "SME CVS"
    Dialog(onDismissRequest={ if(!busy)onDismiss() },
        properties=DialogProperties(dismissOnBackPress=!busy,dismissOnClickOutside=false)) {
        Surface(shape=RoundedCornerShape(20.dp),color=colors.surface,tonalElevation=3.dp) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    IconButton(onClick=onDismiss,enabled=!busy,modifier=Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Close,contentDescription="ปิด")
                    }
                }
                Surface(shape=RoundedCornerShape(16.dp),color=colors.primaryContainer) {
                    Icon(Icons.Rounded.Add,contentDescription=null,tint=colors.onPrimaryContainer,
                        modifier=Modifier.padding(12.dp).size(30.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text(if(busy)"กำลังสร้างสาขา" else "ไม่พบสาขานี้",
                    style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
                if(!busy)Text("ต้องการสร้างโฟลเดอร์ร้านใหม่หรือไม่?",
                    style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Surface(shape=RoundedCornerShape(14.dp),color=colors.surfaceVariant) {
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        BranchAvatar(request.key.account,request.key.branchCode,Modifier.size(52.dp),forceDefault=true)
                        Column(Modifier.weight(1f)) {
                            Text(request.key.account,style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                            Text(request.key.branchCode,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                            Text(name,style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("ข้อมูลจาก $source",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
                if(busy) {
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Text("กำลังตรวจสอบและบันทึกลง Sheet",style=MaterialTheme.typography.bodyMedium)
                    Text("จะเปิดโฟลเดอร์เมื่อบันทึกสำเร็จ",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                } else {
                    Text("สร้างสาขาและซิงค์ลง Sheet อัตโนมัติ",
                        style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    if(error!=null) {
                        Spacer(Modifier.height(12.dp))
                        Surface(shape=RoundedCornerShape(12.dp),color=colors.errorContainer) {
                            Text(error,Modifier.fillMaxWidth().padding(12.dp),color=colors.onErrorContainer,
                                style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(onClick=onCreate,modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),
                        shape=RoundedCornerShape(14.dp)) { Text(if(error==null)"สร้างโฟลเดอร์" else "ลองอีกครั้ง") }
                    TextButton(onClick=onDismiss,modifier=Modifier.fillMaxWidth().heightIn(min=44.dp)) { Text("ยังก่อน") }
                }
            }
        }
    }
}
