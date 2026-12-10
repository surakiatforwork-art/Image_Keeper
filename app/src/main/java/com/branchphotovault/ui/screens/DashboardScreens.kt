package com.branchphotovault.ui.screens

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
import androidx.compose.material.icons.rounded.Settings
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

@Composable
internal fun DashboardNavigation(selected:String,onTab:(String)->Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF21194B)).navigationBarsPadding().padding(5.dp),
        horizontalArrangement=Arrangement.SpaceEvenly) {
        val labels=listOf("สาขา","รูปภาพ","ซิงก์","ตั้งค่า")
        val routes=listOf("branch_list","all_photos","sync","settings")
        val icons=listOf(Icons.Outlined.Storefront,Icons.Outlined.PhotoLibrary,Icons.Rounded.Refresh,Icons.Rounded.Settings)
        routes.forEachIndexed { i,route ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                .background(if(selected==route)Color(0xFF7545CE) else Color.Transparent)
                .clickable { onTab(route) }.padding(vertical=8.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(icons[i],contentDescription=labels[i],tint=Color.White,modifier=Modifier.size(23.dp))
                Text(labels[i],color=Color.White,style=MaterialTheme.typography.labelMedium)
            }
        }
    }
}
@Composable
internal fun DashboardSummary(photos:Int,branches:Int,last:Long?,syncing:Boolean,onTab:(String)->Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF38216F)).padding(horizontal=12.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        val values=listOf(photos.toString(),branches.toString(),if(syncing)"กำลังซิงก์" else if(last==null)"ยังไม่ซิงก์" else "เคยซิงก์")
        val labels=listOf("รูปภาพทั้งหมด","สาขาทั้งหมด","รายการสาขา")
        val routes=listOf("all_photos","branch_list","sync")
        val colors=listOf(Color(0xFF6636B8),Color(0xFF434EA8),Color(0xFF246675))
        values.forEachIndexed { i,v ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(colors[i])
                .clickable { onTab(routes[i]) }.padding(9.dp)) {
                Text(v,color=Color.White,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(labels[i],color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=1)
            }
        }
    }
}
@Composable
internal fun DashboardAllPhotos(onTab:(String)->Unit,onPhoto:(String,String,String)->Unit,onBranch:(String,String)->Unit) {
    val container=LocalAppContainer.current
    val photos by container.allPhotos.collectAsStateWithLifecycle(initialValue=emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var monthOnly by rememberSaveable { mutableStateOf(false) }
    var account by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected=photos.firstOrNull { it.id==selectedId }
    if(selected!=null) {
        AlertDialog(onDismissRequest={selectedId=null},title={Text(selected.shopName)},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                AsyncImage(File(selected.localThumbPath),contentDescription=selected.shopName,contentScale=ContentScale.Fit,
                    modifier=Modifier.fillMaxWidth().heightIn(max=280.dp))
                Text(selected.account+" · "+selected.branchCode)
                Text(android.text.format.DateFormat.getMediumDateFormat(androidx.compose.ui.platform.LocalContext.current).format(java.util.Date(selected.createdAt)))
            }
        },confirmButton={TextButton(onClick={selectedId=null;onPhoto(selected.account,selected.branchCode,selected.id)}) { Text("ดูภาพ / จัดการ") }},
            dismissButton={TextButton(onClick={selectedId=null;onBranch(selected.account,selected.branchCode)}) { Text("เปิดร้าน") }})
    }
    val month=remember { java.text.SimpleDateFormat("yyyy-MM",java.util.Locale.US).format(java.util.Date()) }
    val visible=remember(photos,query,monthOnly,month,account) {
        val tokens=query.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        photos.filter { p ->
            (account.isEmpty() || p.account==account) && (!monthOnly || p.monthKey==month) && tokens.all { t ->
                listOf(p.account,p.branchCode,p.shopName,p.tag.orEmpty(),p.note.orEmpty(),
                    if(p.account=="7-ELEVEN") p.branchCode.trimStart('0') else p.branchCode)
                    .any { it.contains(t,ignoreCase=true) }
            }
        }
    }
    GlassScaffold(topBar={Column {
        GlassToolbar(title={Text("รูปภาพทั้งหมด")})
        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box {
                FilterChip(account.isNotEmpty(),{menu=true},label={Text(if(account.isEmpty())"Account" else account,maxLines=1)})
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    DropdownMenuItem(text={Text("ทุก Account")},onClick={account="";menu=false})
                    com.branchphotovault.ui.viewmodel.AddBranchViewModel.ACCOUNTS.forEach { a ->
                        DropdownMenuItem(text={Text(a)},onClick={account=a;menu=false})
                    }
                }
            }
            FilterChip(!monthOnly,{monthOnly=false},label={Text("ทั้งหมด")})
            FilterChip(monthOnly,{monthOnly=true},label={Text("เดือนนี้")})
            Text("${visible.size} รูป",Modifier.align(Alignment.CenterVertically))
        }
    }},bottomBar={Column(Modifier.imePadding()) {
        GlassSearchBar(query,{query=it},Modifier.fillMaxWidth().padding(12.dp))
        DashboardNavigation("all_photos",onTab)
    }}) { padding ->
        LazyVerticalGrid(columns=GridCells.Adaptive(110.dp),modifier=Modifier.fillMaxSize().padding(padding),
            contentPadding=PaddingValues(10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(visible,key={it.id}) { p ->
                Column(Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable { selectedId=p.id }) {
                    AsyncImage(File(p.localThumbPath),contentDescription=p.shopName,contentScale=ContentScale.Crop,
                        modifier=Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(p.account+" "+p.branchCode,Modifier.padding(5.dp),style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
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
@Composable
internal fun DashboardBranchPicker(onDismiss:()->Unit,onPick:(String,String)->Unit) {
    val repo=LocalAppContainer.current.branchRepository
    var query by remember { mutableStateOf("") }
    val flow=remember(query) { repo.observeBranches(query,null,BranchSortOption.ACCOUNT) }
    val rows by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    AlertDialog(onDismissRequest=onDismiss,title={Text("เลือกร้านที่จะถ่ายภาพ")},text={
        Column {
            GlassSearchBar(query,{query=it},Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max=300.dp)) { items(rows.take(100),key={it.account+"|"+it.branchCode}) { b ->
                Column(Modifier.fillMaxWidth().clickable { onPick(b.account,b.branchCode) }.padding(10.dp)) {
                    Text(b.shopName);Text(b.account+" · "+b.branchCode,style=MaterialTheme.typography.labelSmall)
                }
            } }
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("ยกเลิก")}})
}
