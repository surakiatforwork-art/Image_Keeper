package com.branchphotovault.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.rememberLazyListState
import com.branchphotovault.data.model.BranchListItem
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.data.model.BranchSortOption
import com.branchphotovault.ui.components.GlassSearchBar
import com.branchphotovault.ui.components.GlassScaffold
import com.branchphotovault.ui.components.GlassToolbar
import kotlinx.coroutines.launch
import java.io.File

internal val LocalPreviousDashboardTab=staticCompositionLocalOf { "" }

@Composable
internal fun DashboardNavigation(selected:String,onTab:(String)->Unit) {
    if(LocalDashboardEmbedded.current) return
    val pending by LocalAppContainer.current.pendingRepository.count.collectAsStateWithLifecycle(initialValue=0)
    val labels=remember{listOf("สาขา","รูปภาพ","รอจัดเก็บ","ตั้งค่า")}
    val routes=remember{listOf("branch_list","all_photos","pending","settings")}
    val icons=remember{listOf(Icons.Outlined.Storefront,Icons.Outlined.PhotoLibrary,Icons.Rounded.Inbox,Icons.Rounded.Settings)}
    val scheme=MaterialTheme.colorScheme
    Surface(color=scheme.surface) {
        Column(Modifier.navigationBarsPadding()){
            HorizontalDivider(color=scheme.outlineVariant)
            BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp).padding(horizontal=4.dp)) {
                val cell=maxWidth/4
                val index=routes.indexOf(selected).coerceAtLeast(0)
                val offset by animateDpAsState(cell*index+(cell-54.dp)/2,spring(dampingRatio=.78f,stiffness=340f),label="navIndicator")
                Box(Modifier.offset(x=offset,y=5.dp).size(54.dp,32.dp).clip(RoundedCornerShape(16.dp)).background(scheme.primaryContainer))
                Row(Modifier.fillMaxSize()){
                    routes.forEachIndexed { i,route ->
                        val interaction=remember{MutableInteractionSource()}
                        val pressed by interaction.collectIsPressedAsState()
                        val scale by animateFloatAsState(if(pressed).82f else if(index==i)1.08f else 1f,spring(dampingRatio=.65f,stiffness=400f),label="navPress")
                        val tint by animateColorAsState(if(index==i)scheme.primary else scheme.onSurfaceVariant,tween(220),label="navTint")
                        Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                            .clickable(interactionSource=interaction,indication=ripple(),role=Role.Tab){onTab(route)}
                            .padding(top=6.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            BadgedBox(badge={if(i==2&&pending>0)Badge{Text(pending.toString())}}){
                                Icon(icons[i],contentDescription=labels[i],tint=tint,modifier=Modifier.size(24.dp).graphicsLayer{scaleX=scale;scaleY=scale})
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(labels[i],color=tint,style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
@Composable
internal fun DashboardSummary(photos:Int,branches:Int,expired:Int?,syncing:Boolean,onTab:(String)->Unit,onExpired:()->Unit) {
    val dark=MaterialTheme.colorScheme.background.luminance()<.35f
    val scheme=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        CompactSummaryTile("รูปภาพ",photos.toString(),Icons.Outlined.PhotoLibrary,
            if(dark)Color(0xFF3B2855) else Color(0xFFF0E3FF),
            if(dark)Color(0xFFDCC6FF) else Color(0xFF6532B0),Modifier.weight(1f),{onTab("all_photos")})
        CompactSummaryTile("สาขา",branches.toString(),Icons.Outlined.Storefront,
            if(dark)Color(0xFF253550) else Color(0xFFE5EDFF),
            if(dark)Color(0xFFC3D5FF) else Color(0xFF315C9A),Modifier.weight(1f),null)
        val hasExpired=(expired?:0)>0
        CompactSummaryTile("ภาพหมดอายุ",expired?.toString()?:"–",Icons.Outlined.EventBusy,
            if(hasExpired)scheme.errorContainer else if(dark)Color(0xFF432D30) else Color(0xFFFFEEE2),
            if(hasExpired)scheme.onErrorContainer else if(dark)Color(0xFFFFCCB9) else Color(0xFF9D4B32),
            Modifier.weight(1f),onExpired)
    }
    if(syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
}
@Composable
private fun CompactSummaryTile(label:String,count:String,icon:ImageVector,fill:Color,ink:Color,modifier:Modifier,onClick:(()->Unit)?) {
    val shape=RoundedCornerShape(10.dp)
    Column(modifier.clip(shape).background(fill).then(if(onClick!=null)Modifier.clickable(onClick=onClick) else Modifier)
        .padding(horizontal=8.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Icon(icon,null,tint=ink,modifier=Modifier.size(16.dp))
            Text(label,style=MaterialTheme.typography.labelSmall,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Text(count,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=ink,maxLines=1)
    }
}
@Composable
internal fun DashboardSync(onTab:(String)->Unit) {
    val c=LocalAppContainer.current
    val last by c.settingsRepository.lastSyncAtFlow.collectAsStateWithLifecycle(initialValue=null)
    val count by c.branchCount.collectAsStateWithLifecycle(initialValue=0)
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    GlassScaffold(topBar={GlassToolbar(title={Text("ซิงก์รายการสาขา")})},
        bottomBar={DashboardNavigation("sync",onTab)}) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(if(busy)"กำลังซิงก์" else "รายการสาขา $count ร้าน",style=MaterialTheme.typography.titleLarge)
                Text("ซิงก์ล่าสุด: "+(last?.let { java.util.Date(it).toLocaleString() } ?: "ยังไม่เคยซิงก์"))
                Text("ซิงก์เฉพาะข้อมูลสาขา · รูปภาพเก็บในเครื่อง")
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(enabled=!busy,onClick={
                    busy=true;scope.launch {
                        try { message="ซิงก์สำเร็จ "+c.branchRepository.syncBranches()+" ร้าน" }
                        catch(e:Exception) { message="ซิงก์ไม่สำเร็จ" }
                        finally {busy=false}
                    }
                }) { Text("รีเฟรชรายการสาขา") }
                if(message.isNotEmpty()) Text(message)
            } } }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                Text("การเชื่อมต่อ Ecosystem",style=MaterialTheme.typography.titleMedium)
                Text("Keeper รองรับตัวรับลิงก์สาขา V1 · รอทดสอบจาก CVS และ GhostShift")
                Text("ไม่มีการอัปโหลดภาพขึ้นคลาวด์")
                TextButton(onClick={onTab("settings")}) { Text("สำรอง / นำเข้า / ตั้งค่า") }
            } } }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardBranchPicker(photoCount:Int,onDismiss:()->Unit,onPick:(String,String)->Unit) {
    val repo=LocalAppContainer.current.branchRepository
    val scheme=MaterialTheme.colorScheme
    val keyboard=LocalSoftwareKeyboardController.current
    val focus=LocalFocusManager.current
    val sheet=rememberModalBottomSheetState(skipPartiallyExpanded=true)
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf<BranchListItem?>(null) }
    val flow=remember(query) { repo.observeBranches(query,null,BranchSortOption.ACCOUNT) }
    val rows by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    val listState=rememberLazyListState()
    LaunchedEffect(query){listState.scrollToItem(0)}
    ModalBottomSheet(onDismissRequest=onDismiss,sheetState=sheet,
        containerColor=scheme.surface,contentColor=scheme.onSurface,
        shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding().padding(horizontal=18.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text("เลือกสาขา",style=MaterialTheme.typography.headlineSmall)
                    Text("จัดเก็บ "+photoCount+" ภาพเข้าสาขาที่เลือก",style=MaterialTheme.typography.bodyMedium,color=scheme.onSurfaceVariant)
                }
                IconButton(onClick=onDismiss){Icon(Icons.Rounded.Close,"ปิด")}
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),
                singleLine=true,shape=RoundedCornerShape(14.dp),
                placeholder={Text("ชื่อร้าน / รหัสสาขา / Account")},
                leadingIcon={Icon(Icons.Rounded.Search,null)},
                trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(Icons.Rounded.Close,"ล้างคำค้นหา")}},
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={keyboard?.hide();focus.clearFocus()}))
            Spacer(Modifier.height(10.dp))
            Text(if(query.isBlank())"รายการสาขา" else "ผลการค้นหา · "+rows.size+" สาขา",
                style=MaterialTheme.typography.labelLarge,color=scheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            if(rows.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                Text(if(query.isBlank())"ยังไม่มีสาขา" else "ไม่พบสาขาที่ตรงกับคำค้นหา",color=scheme.onSurfaceVariant)
            } else LazyColumn(Modifier.weight(1f),state=listState,verticalArrangement=Arrangement.spacedBy(3.dp)){
                items(rows,key={it.account+"|"+it.branchCode}){ b ->
                    val selected=chosen?.let{it.account==b.account&&it.branchCode==b.branchCode}==true
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if(selected)scheme.primaryContainer else scheme.surface)
                        .selectable(selected=selected,role=Role.RadioButton,onClick={
                            chosen=b;keyboard?.hide();focus.clearFocus()
                        }).padding(horizontal=10.dp,vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(scheme.surfaceVariant),contentAlignment=Alignment.Center){
                            Icon(Icons.Rounded.Folder,null,tint=if(selected)scheme.primary else scheme.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f)){
                            Text(b.shopName,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(b.account+" · "+b.branchCode,style=MaterialTheme.typography.bodySmall,color=scheme.onSurfaceVariant)
                        }
                        if(selected)Icon(Icons.Rounded.CheckCircle,"สาขาที่เลือก",tint=scheme.primary)
                        else RadioButton(selected=false,onClick=null)
                    }
                }
            }
            HorizontalDivider(color=scheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            val target=chosen
            Text(if(target==null)"แตะสาขาที่ต้องการจัดเก็บ" else "ปลายทาง: "+target.shopName,
                style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(target!=null)Text(target.account+" · "+target.branchCode,style=MaterialTheme.typography.bodySmall,color=scheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Button(enabled=target!=null&&photoCount>0,onClick={target?.let{onPick(it.account,it.branchCode)}},
                modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(12.dp)){
                Icon(Icons.Rounded.Folder,null);Spacer(Modifier.width(8.dp));Text("จัดเก็บ "+photoCount+" ภาพ")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
