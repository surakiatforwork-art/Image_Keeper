package com.branchphotovault.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.model.*
import com.branchphotovault.ui.components.BranchAvatar
import com.branchphotovault.ui.components.ZoomableImageViewport
import java.io.File
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BranchMergeScreen(account:String,branchCode:String,onBack:()->Unit,onMerged:(String,String)->Unit) {
    val container=LocalAppContainer.current
    val repo=container.branchRepository
    val photoRepo=container.photoRepository
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var authorization by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var galleryAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var galleryCode by rememberSaveable { mutableStateOf<String?>(null) }
    var photoId by rememberSaveable { mutableStateOf<String?>(null) }
    var accountSource by rememberSaveable { mutableIntStateOf(0) }
    var codeSource by rememberSaveable { mutableIntStateOf(0) }
    var nameSource by rememberSaveable { mutableIntStateOf(0) }
    var profileSource by rememberSaveable { mutableIntStateOf(0) }
    var showExit by rememberSaveable { mutableStateOf(false) }
    val listState=rememberLazyListState()
    val stepScroll=key(step){rememberScrollState()}
    val all by remember(repo){repo.observeBranches("",null,BranchSortOption.ACCOUNT)}.collectAsStateWithLifecycle(initialValue=null)
    val source=all?.firstOrNull{it.account==account&&it.branchCode==branchCode}
    val selected=all?.firstOrNull{it.account==selectedAccount&&it.branchCode==selectedCode}
    val matches by remember(repo,query,filter){repo.observeBranches(query,filter,BranchSortOption.ACCOUNT)}.collectAsStateWithLifecycle(initialValue=emptyList())
    val candidates=remember(matches,source,query) {
        matches.filter{it.account!=account||it.branchCode!=branchCode}.let { rows ->
            if(query.isBlank()&&source!=null)rows.sortedByDescending{BranchMergePlanner.similarity(source,it)} else rows
        }
    }
    val plan=if(source!=null&&selected!=null)BranchMergePlanner.plan(source,selected,accountSource,codeSource,nameSource,profileSource) else null
    val conflict=plan!=null&&source!=null&&selected!=null&&plan.conflicts(source,selected,all.orEmpty())
    fun back(){
        if(busy)return
        when {
            photoId!=null -> photoId=null
            galleryAccount!=null -> {galleryAccount=null;galleryCode=null}
            step>0 -> step--
            selectedAccount!=null -> showExit=true
            else -> onBack()
        }
    }
    fun openGallery(row:BranchListItem){
        galleryAccount=row.account;galleryCode=row.branchCode;photoId=null
    }
    BackHandler { back() }
    if(authorization)AlertDialog(onDismissRequest={authorization=false;token=""},
        title={Text("ยืนยันสิทธิ์ผสานสาขา")},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("การผสานจะเปลี่ยนรายการใน Sheet ของ Keeper และย้ายภาพในเครื่อง กรุณากรอก PIN 6 หลักของผู้ดูแล")
            OutlinedTextField(token,{token=it.filter { c -> c in '0'..'9' }.take(6)},label={Text("PIN 6 หลัก")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),
                supportingText={Text("${token.length}/6")},
                visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        }},confirmButton={Button(enabled=token.length==6&&!busy,onClick={
            val a=source;val b=selected;val p=plan
            if(a!=null&&b!=null&&p!=null&&p.valid&&!conflict){
                val secret=token
                authorization=false;token="";busy=true;error=null
                scope.launch {
                    try{
                        val result=container.branchMergeRepository.merge(a,b,p,secret)
                        onMerged(result.account,result.branchCode)
                    }catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
                    catch(e:Exception){
                        error=when(e.message){
                            "MERGE_AUTH_REQUIRED"->"PIN ไม่ถูกต้อง กรุณาตรวจสอบแล้วลองใหม่"
                            "MERGE_PIN_NOT_CONFIGURED"->"ผู้ดูแลยังไม่ได้ตั้ง PIN 6 หลักใน Backend"
                            "MERGE_PIN_LOCKED"->"กรอก PIN ผิดหลายครั้ง ระบบพักการผสานชั่วคราว กรุณาลองใหม่ภายใน 5 นาที"
                            "MERGE_SERVICE_NOT_ENABLED"->"Backend ยังไม่เปิดบริการผสานสาขา"
                            "MERGE_SOURCE_CHANGED","MERGE_SOURCE_CONFLICT","MERGE_TARGET_CONFLICT","RETIRED_BRANCH"->"ข้อมูลบน Sheet เปลี่ยนแปลง กรุณาซิงค์และตรวจสอบใหม่"
                            "RESTORE_SYNC_REQUIRED"->"มีประวัติคืนสาขาใหม่ กรุณาซิงค์ก่อนผสานอีกครั้ง"
                            "RESTORE_CLIENT_UPGRADE_REQUIRED"->"กรุณาอัปเดต Keeper ก่อนผสาน"
                            "INVALID_MERGE_PLAN"->"ข้อมูลสาขาที่เลือกไม่ผ่านเงื่อนไขของ Backend กรุณาซิงค์และตรวจสอบข้อมูลอีกครั้ง"
                            "Missing or invalid photo file"->"พบไฟล์ภาพหรือภาพย่อที่ไม่สามารถอ่านได้ ระบบหยุดก่อนส่งคำสั่งผสาน"
                            "Finish pending captures first","Finish pending captures"->"กรุณาจัดการภาพที่รอบันทึกให้เสร็จก่อนผสานสาขา"
                            "Local target conflict","Target already exists"->"พบสาขาปลายทางซ้ำในเครื่อง กรุณาตรวจสอบข้อมูลก่อนผสาน"
                            else->{
                                val detail=(e.message ?: e.javaClass.simpleName)
                                    .replace(secret,"[PIN]")
                                    .replace(Regex("https?://[^\\s]+"),"[URL]")
                                    .replace(Regex("[\\r\\n]+")," ")
                                    .take(400)
                                "ผสานยังไม่เสร็จ กรุณาซิงค์รายการสาขาก่อนทดลองใหม่\n\nรายละเอียด: "+detail
                            }
                        }
                    }finally{busy=false}
                }
            }
        }){Text("ยืนยันและผสาน")}},dismissButton={TextButton(onClick={authorization=false;token=""}){Text("ยกเลิก")}})
    if(busy)AlertDialog(onDismissRequest={},properties=androidx.compose.ui.window.DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false),
        title={Text("กำลังผสานสาขา")},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("ตรวจสอบภาพ บันทึกลง Sheet และจัดข้อมูลในเครื่อง")
        }},confirmButton={})
    if(showExit) AlertDialog(onDismissRequest={showExit=false},title={Text("ออกจากการรวมสาขา?")},
        text={Text("ข้อมูลที่เลือกไว้จะไม่ถูกบันทึก ไม่มีข้อมูลร้านหรือภาพถูกเปลี่ยนแปลง")},
        confirmButton={TextButton(onClick=onBack){Text("ออก")}},
        dismissButton={TextButton(onClick={showExit=false}){Text("ทำต่อ")}})
    if(galleryAccount!=null&&galleryCode!=null){
        val ga=galleryAccount.orEmpty();val gc=galleryCode.orEmpty()
        val gallery by remember(photoRepo,ga,gc){photoRepo.observePhotosForBranch(ga,gc)}.collectAsStateWithLifecycle(initialValue=emptyList())
        val row=all?.firstOrNull{it.account==ga&&it.branchCode==gc}
        MergeReadOnlyGallery(row?.shopName?:gc,ga,gc,gallery,photoId,{photoId=it},::back)
        return
    }
    // Recreate Scaffold slots for each step so top/bottom actions cannot remain on a previous step.
    key(step) {
    Scaffold(
        topBar={TopAppBar(title={Text(listOf("รวมสาขา","ตรวจสอบสาขา","เลือกข้อมูลหลัก","ยืนยันการรวมสาขา")[step])},
            navigationIcon={IconButton(onClick=::back){Icon(Icons.AutoMirrored.Rounded.ArrowBack,"ย้อนกลับ")}})},
        bottomBar={
            Surface(tonalElevation=3.dp){
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=16.dp,vertical=10.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(step==0&&selected!=null)Text("เลือกแล้ว: "+selected.account+" · "+selected.branchCode,
                        style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    if(error!=null)MergeWarning(error.orEmpty())
                    val nextLabel=listOf("ตรวจสอบสาขา","เลือกข้อมูลหลัก","ตรวจสอบและยืนยัน","ผสานสาขา")[step]
                    Button(onClick={if(step<3)step++ else authorization=true},enabled=!busy&&when(step){
                        0,1 -> source!=null&&selected!=null
                        2,3 -> plan?.valid==true&&!conflict
                        else -> false
                    },modifier=Modifier.fillMaxWidth().heightIn(min=50.dp).semantics { contentDescription=nextLabel },
                        shape=RoundedCornerShape(14.dp)){
                        Text(nextLabel)
                    }
                    if(step==3)TextButton(onClick=onBack,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("กลับไปยังสาขา")}
                }
            }
        }
    ){padding->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()){
            MergeSteps(step)
            if(source==null){
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                    if(all==null)CircularProgressIndicator() else Text("ไม่พบสาขาต้นทาง")
                }
            }else if(step==0){
                LazyColumn(Modifier.weight(1f),state=listState,contentPadding=PaddingValues(16.dp,8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    item{
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("สาขาปัจจุบัน",style=MaterialTheme.typography.labelLarge)
                            MergeBranchCard(source,"A",true,onClick={},onPhotos={openGallery(source)})
                            Text("เลือกสาขาที่ต้องการรวม",style=MaterialTheme.typography.titleSmall)
                            OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,
                                shape=RoundedCornerShape(14.dp),placeholder={Text("ค้นหาชื่อร้าน รหัส หรือ Account")},
                                leadingIcon={Icon(Icons.Rounded.Search,null)},trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(Icons.Rounded.Close,"ล้างคำค้น")}})
                            var expanded by remember { mutableStateOf(false) }
                            Box{
                                OutlinedButton(onClick={expanded=true}){Text(filter?:"ทุก Account");Icon(Icons.Rounded.ArrowDropDown,null)}
                                DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
                                    DropdownMenuItem(text={Text("ทุก Account")},onClick={filter=null;expanded=false})
                                    all.orEmpty().map{it.account}.distinct().sorted().forEach { a->
                                        DropdownMenuItem(text={Text(a)},onClick={filter=a;expanded=false})
                                    }
                                }
                            }
                            Text(if(query.isBlank())"ร้านที่อาจตรงกัน / รายการสาขา" else "ผลการค้นหา ("+candidates.size+")",
                                style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(candidates,key={it.account+"|"+it.branchCode}){ row->
                        val chosen=row.account==selectedAccount&&row.branchCode==selectedCode
                        MergeBranchCard(row,"B",chosen,onClick={
                            selectedAccount=row.account;selectedCode=row.branchCode
                            accountSource=0;codeSource=0;nameSource=0;profileSource=0
                        },onPhotos={openGallery(row)},selectable=true)
                    }
                    if(candidates.isEmpty())item{Text("ไม่พบสาขาที่ตรงกับการค้นหา",Modifier.padding(12.dp))}
                }
            }else if(selected==null||plan==null){
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("สาขาที่เลือกไม่อยู่ในรายการแล้ว กรุณาย้อนกลับ")}
            }else{
                Column(Modifier.weight(1f).verticalScroll(stepScroll).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)){
                    when(step){
                        1 -> {
                            Text("ตรวจสอบว่าทั้งสองรายการคือร้านเดียวกัน",style=MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                MergeCompareCard(source,"สาขา A",Modifier.weight(1f)){openGallery(source)}
                                MergeCompareCard(selected,"สาขา B",Modifier.weight(1f)){openGallery(selected)}
                            }
                            MergeCountCard(source.photoCount,selected.photoCount)
                        }
                        2 -> {
                            Text("ใช้ข้อมูลทั้งหมดจาก",style=MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                FilledTonalButton(onClick={accountSource=0;codeSource=0;nameSource=0;profileSource=0},modifier=Modifier.weight(1f)){Text("สาขา A")}
                                FilledTonalButton(onClick={accountSource=1;codeSource=1;nameSource=1;profileSource=1},modifier=Modifier.weight(1f)){Text("สาขา B")}
                            }
                            MergeField("Account",source.account,selected.account,accountSource){accountSource=it}
                            MergeField("รหัสสาขา",source.branchCode,selected.branchCode,codeSource){codeSource=it}
                            MergeField("ชื่อสาขา",source.shopName,selected.shopName,nameSource){nameSource=it}
                            Text("รูปโปรไฟล์",style=MaterialTheme.typography.titleSmall)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                listOf("สาขา A","สาขา B","โลโก้").forEachIndexed{index,label->
                                    FilterChip(selected=profileSource==index,onClick={profileSource=index},label={Text(label)},modifier=Modifier.weight(1f))
                                }
                            }
                            MergeResultCard(plan,source,selected)
                            if(conflict)MergeWarning("Account และรหัสนี้ตรงกับสาขาที่สาม กรุณาเลือกข้อมูลหลักใหม่")
                            if(!plan.valid)MergeWarning("ข้อมูลหลักไม่ถูกต้อง กรุณาเลือกข้อมูลใหม่")
                        }
                        3 -> {
                            MergeResultCard(plan,source,selected)
                            MergeCountCard(source.photoCount,selected.photoCount)
                            Text("สิ่งที่จะดำเนินการ",style=MaterialTheme.typography.titleMedium)
                            listOf("รวมภาพทั้งหมดโดยไม่ลบภาพ","ปรับข้อมูลสาขาและแท็กภาพ","ซิงค์รายการสาขาลง Sheet","นำรายการสาขาที่ไม่ใช้ออกจากระบบ").forEach{
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    Icon(Icons.Rounded.CheckCircle,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(20.dp))
                                    Text(it,style=MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if(conflict)MergeWarning("พบสาขาที่สามที่ใช้ Account และรหัสเดียวกัน กรุณาย้อนกลับ")
                            Text("ควรสำรองข้อมูลก่อนผสาน และให้การซิงค์เสร็จสมบูรณ์",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun MergeSteps(step:Int){
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
            repeat(4){ i->Surface(Modifier.weight(1f).height(4.dp),shape=RoundedCornerShape(4.dp),
                color=if(i<=step)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant){} }
        }
        Text("ขั้นตอน "+(step+1)+" / 4  •  "+listOf("เลือกสาขา","ตรวจสอบภาพ","เลือกข้อมูลหลัก","สรุปผล")[step],
            style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MergeBranchCard(row:BranchListItem,label:String,selected:Boolean,onClick:()->Unit,onPhotos:()->Unit,selectable:Boolean=false){
    Surface(shape=RoundedCornerShape(14.dp),color=if(selected)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier=Modifier.fillMaxWidth().then(if(selectable)Modifier.clickable(onClick=onClick) else Modifier)){
        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            if(selectable)RadioButton(selected,onClick=onClick,modifier=Modifier.size(40.dp).semantics { contentDescription="เลือกสาขา "+row.branchCode })
            BranchAvatar(row.account,row.branchCode,Modifier.size(42.dp))
            Column(Modifier.weight(1f)){
                Text("$label · "+row.account,style=MaterialTheme.typography.labelSmall)
                Text(row.branchCode,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                Text(row.shopName,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(row.photoCount.toString()+" ภาพ",style=MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick=onPhotos){Text("ดูภาพ")}
        }
    }
}

@Composable
private fun MergeCompareCard(row:BranchListItem,title:String,modifier:Modifier,onPhotos:()->Unit){
    Surface(modifier,shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceVariant){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(title,style=MaterialTheme.typography.labelLarge)
            BranchAvatar(row.account,row.branchCode,Modifier.size(40.dp))
            Text(row.account,style=MaterialTheme.typography.labelMedium)
            Text(row.branchCode,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Text(row.shopName,style=MaterialTheme.typography.bodyMedium)
            Text(row.photoCount.toString()+" ภาพ",style=MaterialTheme.typography.labelMedium)
            val paths=row.previewThumbPaths.orEmpty().lines().filter{it.isNotBlank()}.take(4)
            if(paths.isEmpty())Box(Modifier.fillMaxWidth().height(88.dp),contentAlignment=Alignment.Center){Text("ยังไม่มีภาพ",style=MaterialTheme.typography.bodySmall)}
            else paths.chunked(2).forEach { pair->
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    pair.forEach{path->AsyncImage(File(path),"ภาพตัวอย่าง",Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick=onPhotos),contentScale=ContentScale.Crop)}
                    if(pair.size==1)Spacer(Modifier.weight(1f))
                }
            }
            TextButton(onClick=onPhotos,modifier=Modifier.fillMaxWidth().semantics{contentDescription="ดูทั้งหมด "+title}){Text("ดูทั้งหมด")}
        }
    }
}
@Composable
private fun MergeField(title:String,a:String,b:String,selected:Int,onSelect:(Int)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(title,style=MaterialTheme.typography.titleSmall)
        listOf(a,b).forEachIndexed{index,value->
            Surface(shape=RoundedCornerShape(12.dp),color=if(index==selected)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                modifier=Modifier.fillMaxWidth().clickable{onSelect(index)}){
                Row(Modifier.padding(horizontal=10.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                    RadioButton(selected==index,onClick={onSelect(index)})
                    Text(value,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Text(if(index==0)"A" else "B",style=MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
@Composable
private fun MergeCountCard(a:Int,b:Int){
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.secondaryContainer){
        Column(Modifier.padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Text("จำนวนภาพที่คาดว่าจะรวม",style=MaterialTheme.typography.labelLarge)
            Text((a+b).toString()+" ภาพ",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
            Text("$a + $b • ไม่ลบภาพ",style=MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable
private fun MergeResultCard(plan:BranchMergePlan,a:BranchListItem,b:BranchListItem){
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.primaryContainer){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("ผลลัพธ์หลังรวม",style=MaterialTheme.typography.titleSmall)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                val profile=if(plan.profileSource==0)a else b
                BranchAvatar(if(plan.profileSource==2)plan.account else profile.account,
                    if(plan.profileSource==2)plan.branchCode else profile.branchCode,Modifier.size(54.dp),forceDefault=plan.profileSource==2)
                Column(Modifier.weight(1f)){
                    Text(plan.account,style=MaterialTheme.typography.labelMedium)
                    Text(plan.branchCode,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    Text(plan.shopName,style=MaterialTheme.typography.bodyMedium)
                }
            }
            Text("2 สาขา → 1 สาขา • "+(a.photoCount+b.photoCount)+" ภาพ",style=MaterialTheme.typography.labelLarge)
        }
    }
}
@Composable
private fun MergeWarning(text:String){
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.errorContainer){
        Text(text,Modifier.padding(12.dp),color=MaterialTheme.colorScheme.onErrorContainer,style=MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalFoundationApi::class)
@Composable
private fun MergeReadOnlyGallery(name:String,account:String,code:String,photos:List<PhotoEntity>,photoId:String?,onPhoto:(String?)->Unit,onBack:()->Unit){
    Scaffold(topBar={TopAppBar(title={Column{
        Text(name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
        Text("$account · $code • "+photos.size+" ภาพ",style=MaterialTheme.typography.labelSmall)
    }},navigationIcon={IconButton(onClick=onBack){Icon(Icons.AutoMirrored.Rounded.ArrowBack,"ย้อนกลับ")}})}){padding->
        if(photos.isEmpty())Box(Modifier.fillMaxSize().padding(padding),contentAlignment=Alignment.Center){Text("ยังไม่มีภาพในสาขานี้")}
        else if(photoId==null)LazyVerticalGrid(GridCells.Fixed(3),Modifier.fillMaxSize().padding(padding),
            contentPadding=PaddingValues(12.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            itemsIndexed(photos,key={_,p->p.id}){i,p->
                AsyncImage(File(p.localThumbPath),"เปิดภาพ "+(i+1),Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable{onPhoto(p.id)},contentScale=ContentScale.Crop)
            }
        }else{
            val initial=photos.indexOfFirst{it.id==photoId}.coerceAtLeast(0)
            val pager=rememberPagerState(initialPage=initial){photos.size}
            var zoomed by remember { mutableStateOf(false) }
            LaunchedEffect(pager.currentPage){zoomed=false}
            Column(Modifier.fillMaxSize().padding(padding)){
                HorizontalPager(pager,key={photos[it].id},userScrollEnabled=!zoomed,modifier=Modifier.weight(1f).fillMaxWidth()){i->
                    val p=photos[i]
                    var size by remember(p.id){mutableStateOf(IntSize.Zero)}
                    ZoomableImageViewport(p.id,Modifier.fillMaxSize(),size,onZoomChanged={if(i==pager.currentPage)zoomed=it}){
                        AsyncImage(File(p.localMainPath),"ภาพ "+(i+1),Modifier.fillMaxSize(),contentScale=ContentScale.Fit,
                            onSuccess={size=IntSize(it.result.drawable.intrinsicWidth,it.result.drawable.intrinsicHeight)})
                    }
                }
                Text((pager.currentPage+1).toString()+" / "+photos.size+" • ปัดเพื่อดูภาพถัดไป",Modifier.align(Alignment.CenterHorizontally).padding(12.dp))
                TextButton(onClick={onPhoto(null)},modifier=Modifier.fillMaxWidth()){Text("กลับไปยังภาพทั้งหมด")}
            }
        }
    }
}
