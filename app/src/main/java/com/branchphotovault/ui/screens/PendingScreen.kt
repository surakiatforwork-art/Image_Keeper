package com.branchphotovault.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import com.branchphotovault.ui.components.SelectionAction
import com.branchphotovault.ui.components.SelectionActions
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.ui.components.GlassScaffold
import com.branchphotovault.ui.components.GlassToolbar
import java.io.File
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PendingScreen() {
    val c=LocalAppContainer.current
    val rows by c.pendingRepository.photos.collectAsStateWithLifecycle(initialValue=emptyList())
    val queue by c.captureController.queue.status.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var preview by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<List<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val selection=remember(rows,chosen){chosen.intersect(rows.map { it.id }.toSet())}
    val active=LocalDashboardPageActive.current
    DashboardSwipeGuard(chosen.isNotEmpty()||busy||picker||preview!=null||delete!=null)
    BackHandler(enabled=active&&(chosen.isNotEmpty()||busy)){if(!busy)chosen=emptySet()}
    val current=rows.firstOrNull { it.id==preview }
    fun toggle(id:String) {chosen=if(id in chosen)chosen-id else chosen+id}
    fun assign(a:String,b:String) {
        picker=false
        val ids=selection.toList()
        busy=true
        scope.launch {
            try { val n=c.pendingRepository.assign(ids,a,b);chosen=emptySet();preview=null;message="จัดเก็บ "+n+" ภาพสำเร็จ" }
            catch(e:Exception) { message="จัดเก็บไม่สำเร็จ: "+(e.message?:"ตรวจสอบสาขาและพื้นที่ว่าง") }
            finally { busy=false }
        }
    }
    if(picker) DashboardBranchPicker(photoCount=selection.size,onDismiss={picker=false},onPick=::assign)
    if(current!=null) AlertDialog(onDismissRequest={preview=null},title={Text("ภาพรอจัดเก็บ")},text={
        AsyncImage(File(current.mainPath),contentDescription="ภาพเต็ม",contentScale=ContentScale.Fit,
            modifier=Modifier.fillMaxWidth().heightIn(max=400.dp))
    },confirmButton={TextButton(onClick={chosen=setOf(current.id);preview=null;picker=true}){Text("เลือกสาขา")}},
        dismissButton={TextButton(onClick={delete=listOf(current.id);preview=null}){Text("ลบภาพ")}})
    delete?.let { ids -> AlertDialog(onDismissRequest={delete=null},title={Text("ลบภาพรอจัดเก็บ?")},
        text={Text("ลบ "+ids.size+" ภาพรอจัดเก็บถาวร ไม่สามารถกู้คืนจากแอปได้")},confirmButton={TextButton(onClick={
            delete=null;busy=true;scope.launch {
                try { val n=c.pendingRepository.deleteBatch(ids);chosen=chosen-ids.toSet();message="ลบ "+n+" ภาพแล้ว" }
                catch(e:Exception){message="ลบไม่สำเร็จ"}
                finally{busy=false}
            }
        }){Text("ยืนยันลบ")}},dismissButton={TextButton(onClick={delete=null}){Text("ยกเลิก")}}) }
    GlassScaffold(topBar={com.branchphotovault.ui.components.CompactDashboardTitle(title={Text(if(selection.isEmpty())"รอจัดเก็บ · "+rows.size else "เลือก "+selection.size+" ภาพ")},actions={if(selection.isNotEmpty())IconButton(enabled=!busy,onClick={chosen=emptySet()}){Icon(Icons.Rounded.Close,"ยกเลิกการเลือก")}})},bottomBar={
        Column {
            androidx.compose.animation.AnimatedVisibility(selection.isNotEmpty()) {
                SelectionActions(listOf(
                    SelectionAction(Icons.Rounded.Folder,"จัดเก็บ",{picker=true}),
                    SelectionAction(Icons.Rounded.Delete,"ลบ",{delete=selection.toList()})
                ),enabled=!busy)
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal=10.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ถ่ายก่อน เลือกสาขาทีหลัง",style=MaterialTheme.typography.bodySmall)
                }
                TextButton(enabled=!busy,onClick={chosen=if(selection.size==rows.size)emptySet() else rows.map{it.id}.toSet()}) {
                    Text(if(selection.isNotEmpty()&&selection.size==rows.size)"ยกเลิกทั้งหมด" else "เลือกทั้งหมด")
                }
            }
            com.phantom.camera.core.CaptureQueueIndicator(queue,c.captureController.queue::retry)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotEmpty()) Text(message)
            if(rows.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) { Text("ยังไม่มีภาพรอจัดเก็บ") }
            else LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f),
                contentPadding=PaddingValues(bottom=80.dp),verticalArrangement=Arrangement.spacedBy(6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                items(rows,key={it.id}) { row ->
                    val interaction=remember{MutableInteractionSource()}
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(if(pressed).91f else if(row.id in selection).94f else 1f,spring(dampingRatio=.72f,stiffness=500f),label="pendingPress")
                    Card(Modifier.graphicsLayer{scaleX=scale;scaleY=scale}.combinedClickable(interactionSource=interaction,indication=ripple(),enabled=!busy,onClick={if(selection.isEmpty())preview=row.id else toggle(row.id)},onLongClick={toggle(row.id)}),shape=RoundedCornerShape(6.dp)) {
                        Box {
                            AsyncImage(File(row.thumbPath),contentDescription="ภาพรอจัดเก็บ",contentScale=ContentScale.Crop,
                                modifier=Modifier.fillMaxWidth().aspectRatio(3f/4f).clip(RoundedCornerShape(12.dp)))
                            if(row.id in selection) Icon(Icons.Rounded.CheckCircle,"เลือกแล้ว",tint=MaterialTheme.colorScheme.primary,
                                modifier=Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp))
                        }
                        Text(android.text.format.DateFormat.getTimeFormat(androidx.compose.ui.platform.LocalContext.current).format(java.util.Date(row.createdAt)),
                            Modifier.padding(6.dp),style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
