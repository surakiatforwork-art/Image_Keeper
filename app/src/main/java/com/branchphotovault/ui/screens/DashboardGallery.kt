package com.branchphotovault.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import com.branchphotovault.ui.components.SelectionAction
import com.branchphotovault.ui.components.SelectionActions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.ui.components.GlassScaffold
import com.branchphotovault.ui.components.GlassToolbar
import com.branchphotovault.ui.viewmodel.AddBranchViewModel
import com.branchphotovault.util.GalleryDates
import com.branchphotovault.util.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardAllPhotos(query:String,onPhoto:(String)->Unit,expiredRequest:Int=0) {
    val c=LocalAppContainer.current
    val photos by c.allPhotos.collectAsStateWithLifecycle(initialValue=emptyList())
    val retention by c.settingsRepository.retentionMonthsFlow.collectAsStateWithLifecycle(initialValue=AppConfig.DEFAULT_RETENTION_MONTHS)
    var accounts by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var expiredOnly by rememberSaveable { mutableStateOf(false) }
    var handledExpiredRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(expiredRequest) {
        if(expiredRequest!=handledExpiredRequest) {
            if(expiredRequest>0) { accounts=arrayListOf();expiredOnly=true }
            handledExpiredRequest=expiredRequest
        }
    }
    var menu by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var confirmation by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    var expiryConfirmation by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var sendMenu by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    val context=androidx.compose.ui.platform.LocalContext.current
    val keyboard=WindowInsets.ime.getBottom(LocalDensity.current)>0
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true){ now=System.currentTimeMillis(); kotlinx.coroutines.delay(30_000) } }
    val cutoff=remember(retention,now){GalleryDates.cutoff(retention,now)}
    val filterCutoff=if(expiredOnly)cutoff else 0L
    val request=remember(photos,query,accounts,expiredOnly,filterCutoff){Any()}
    val computed by produceState<Pair<Any,Map<LocalDate,List<PhotoEntity>>>?>(null,request) {
        val result=withContext(Dispatchers.Default){GalleryDates.groups(photos,query,accounts.toSet(),expiredOnly,cutoff)}
        value=request to result
    }
    val ready=computed?.first===request
    val groups=computed?.second.orEmpty()
    val visible=remember(groups){groups.values.flatten()}
    val expired=remember(visible,cutoff){visible.filter{it.createdAt<cutoff}}
    val expiredTotal by c.expiredPhotoCount.collectAsStateWithLifecycle(initialValue=0)
    val selection=remember(visible,chosen,ready){if(ready)visible.filter{it.id in chosen} else emptyList()}
    val grid=rememberLazyGridState()
    LaunchedEffect(query,accounts,expiredOnly){chosen=emptySet();grid.scrollToItem(0)}
    val active=LocalDashboardPageActive.current
    DashboardSwipeGuard(chosen.isNotEmpty()||busy||confirmation!=null||sendMenu||menu)
    BackHandler(enabled=active&&(chosen.isNotEmpty()||busy)){if(!busy)chosen=emptySet()}
    val dates=remember(context){android.text.format.DateFormat.getLongDateFormat(context)}
    val today=GalleryDates.day(now)
    fun confirm(rows:List<PhotoEntity>,isExpired:Boolean) {
        expiryConfirmation=isExpired;confirmation=rows.toList()
    }
    fun shareSelected() {
        try { com.branchphotovault.integration.GalleryShare.share(context,selection) }
        catch(e:Exception){message=e.message?:"แชร์ภาพไม่สำเร็จ"}
    }
    fun downloadSelected() {
        val ids=selection.map{it.id}
        if(ids.isEmpty())return
        busy=true
        scope.launch {
            try {
                val result=c.photoRepository.exportPhotos(ids,null,null){done,total->message="กำลังดาวน์โหลด "+done+"/"+total}
                message="บันทึก "+result.exportedCount+" ภาพ · ไม่สำเร็จ "+result.failedCount
            }catch(e:Exception){message="ดาวน์โหลดไม่สำเร็จ"}
            finally{busy=false}
        }
    }
    fun sendSelected(timestamp:Boolean) {
        sendMenu=false
        try {
            if(selection.size>300) {message="ส่งได้สูงสุด 300 ภาพต่อครั้ง";return}
            val sent=com.branchphotovault.integration.GhostShiftSender.send(context,selection,timestamp)
            if(!sent) message="ไม่พบแอปปลายทางหรือไฟล์ภาพ"
        }catch(e:Exception){message=e.message?:"ส่งภาพไม่สำเร็จ"}
    }
    if(sendMenu) AlertDialog(onDismissRequest={sendMenu=false},title={Text("ส่ง "+selection.size+" ภาพไปยัง")},
        text={Column{
            TextButton(onClick={sendSelected(false)}){Text("GhostShift")}
            TextButton(onClick={sendSelected(true)}){Text("Timestamp")}
        }},confirmButton={TextButton(onClick={sendMenu=false}){Text("ยกเลิก")}})
    confirmation?.let { targets ->
        val oldest=targets.minOfOrNull{it.createdAt}
        val newest=targets.maxOfOrNull{it.createdAt}
        AlertDialog(onDismissRequest={confirmation=null},title={Text(if(expiryConfirmation)"ลบภาพที่หมดอายุ?" else "ลบภาพที่เลือก?")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("การลบภาพจะกู้คืนไม่ได้จากแอป")
                if(expiryConfirmation) Text("ภาพหมดอายุคือภาพที่ถ่ายเกิน "+retention+" เดือน ตามระยะเวลาเก็บภาพในการตั้งค่า")
                Text("จำนวน "+targets.size+" ภาพ จาก "+targets.distinctBy{it.account to it.branchCode}.size+" สาขา")
                if(oldest!=null&&newest!=null) Text("ช่วงวันที่ "+dates.format(java.util.Date(oldest))+" – "+dates.format(java.util.Date(newest)))
                if(expiryConfirmation) Text("ลบเฉพาะภาพหมดอายุที่แสดงตามตัวกรองปัจจุบัน ไม่รวม Pending หรือภาพอื่น")
            }},confirmButton={TextButton(onClick={
                val ids=targets.map{it.id};val isExpired=expiryConfirmation
                confirmation=null;busy=true;scope.launch{
                    try{
                        val n=if(isExpired)c.photoRepository.deleteConfirmedExpired(ids) else c.photoRepository.deletePhotos(ids)
                        chosen=emptySet();message="ลบ "+n+" ภาพแล้ว"
                    }catch(e:Exception){message="ลบไม่สำเร็จ กรุณาตรวจสอบรายการ"}
                    finally{busy=false}
                }
            }){Text("ลบถาวร",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={confirmation=null}){Text("ยกเลิก")}})
    }
    GlassScaffold(topBar={Column {
        com.branchphotovault.ui.components.CompactDashboardTitle(title={Text(if(selection.isNotEmpty())"เลือก "+selection.size+" ภาพ" else "รูปภาพทั้งหมด")},actions={
            if(selection.isNotEmpty()) {
                TextButton(enabled=!busy,onClick={chosen=if(chosen.size==visible.size)emptySet() else visible.map{it.id}.toSet()}){Text(if(chosen.size==visible.size)"ยกเลิกทั้งหมด" else "ทั้งหมด")}
                IconButton(enabled=!busy,onClick={chosen=emptySet()}){Icon(Icons.Rounded.Close,"ยกเลิกการเลือก")}
            }
        })
        if(!keyboard) Column(Modifier.padding(horizontal=10.dp,vertical=2.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Box(Modifier.weight(1f)){
                    CompactBranchFilter(when(accounts.size){0->"ทุก Account";1->accounts.first();else->accounts.size.toString()+" Account"},"Filter",{menu=true},Modifier.fillMaxWidth())
                    DropdownMenu(menu,{menu=false}){
                        DropdownMenuItem(text={Text("ทุก Account")},leadingIcon={Checkbox(accounts.isEmpty(),null)},onClick={accounts=arrayListOf()})
                        HorizontalDivider()
                        AddBranchViewModel.ACCOUNTS.forEach{ a ->
                            DropdownMenuItem(text={Text(a)},leadingIcon={Checkbox(a in accounts,null)},onClick={
                                accounts=ArrayList(if(a in accounts)accounts.filter{it!=a} else accounts+a)
                            })
                        }
                    }
                }
                FilterChip(expiredOnly,{expiredOnly=!expiredOnly},label={Text("หมดอายุ "+expiredTotal)})
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(visible.size.toString()+" ภาพ · ล่าสุดก่อน",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                if(expiredOnly) TextButton(enabled=ready&&expired.isNotEmpty()&&!busy,onClick={confirm(expired,true)}){
                    Text("ลบภาพหมดอายุ",color=MaterialTheme.colorScheme.error)
                }
            }
            if(expiredOnly) Text("เก็บภาพ "+retention+" เดือน ตามการตั้งค่า",style=MaterialTheme.typography.bodySmall)
        }
        if(busy || !ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotEmpty()) Text(message,Modifier.padding(horizontal=12.dp))
    }},bottomBar={Column{
        AnimatedVisibility(selection.isNotEmpty()&&!keyboard) {
            SelectionActions(listOf(
                SelectionAction(Icons.Rounded.Share,"แชร์",::shareSelected),
                SelectionAction(Icons.Rounded.Download,"ดาวน์โหลด",::downloadSelected),
                SelectionAction(Icons.Rounded.Send,"ส่งไปยัง",{sendMenu=true}),
                SelectionAction(Icons.Rounded.Delete,"ลบ",{confirm(selection,false)})
            ),enabled=ready&&!busy)
        }
    }}){ padding ->
        if(ready && visible.isEmpty()) Box(Modifier.fillMaxSize().padding(padding),contentAlignment=Alignment.Center){Text(if(expiredOnly)"ไม่พบภาพหมดอายุ" else "ไม่พบรูปภาพ")}
        else LazyVerticalGrid(GridCells.Fixed(3),state=grid,modifier=Modifier.fillMaxSize().padding(padding),
            contentPadding=PaddingValues(start=8.dp,end=8.dp,bottom=80.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            groups.forEach{(day,itemsForDay)->
                item(key="day:"+day,span={GridItemSpan(maxLineSpan)},contentType="date"){
                    val label=when(day){today->"วันนี้";today.minusDays(1)->"เมื่อวาน";else->java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy",java.util.Locale("th","TH")).format(day)}
                    Text(label,Modifier.fillMaxWidth().padding(start=7.dp,top=8.dp,bottom=3.dp),style=MaterialTheme.typography.titleMedium)
                }
                items(itemsForDay,key={it.id},contentType={"photo"}){p->
                    val selected=p.id in chosen
                    val interaction=remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(if(pressed).92f else if(selected).94f else 1f,spring(dampingRatio=.72f,stiffness=500f),label="photoPress")
                    Box(Modifier.aspectRatio(1f).graphicsLayer{scaleX=scale;scaleY=scale}.clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .combinedClickable(interactionSource=interaction,indication=ripple(),enabled=!busy&&ready,onClick={if(chosen.isEmpty())onPhoto(p.id) else chosen=if(selected)chosen-p.id else chosen+p.id},
                            onLongClick={chosen=if(selected)chosen-p.id else chosen+p.id})){
                        AsyncImage(File(p.localThumbPath),contentDescription=p.shopName+" "+p.branchCode,contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize())
                        if(selected) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha=.22f)))
                        if(selected) Icon(Icons.Rounded.CheckCircle,"เลือกแล้ว",Modifier.align(Alignment.TopEnd).padding(5.dp),tint=MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
