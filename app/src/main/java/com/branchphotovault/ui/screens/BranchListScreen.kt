package com.branchphotovault.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.branchphotovault.R
import com.branchphotovault.data.model.BranchSortOption
import com.branchphotovault.ui.components.*
import com.branchphotovault.ui.viewmodel.AddBranchViewModel
import com.branchphotovault.ui.viewmodel.BranchListUiState
import com.branchphotovault.ui.viewmodel.BranchListViewModel
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/** Real implementation of the selected Ghost Gallery mockup, both light and dark. */
@Composable
fun BranchListScreen(
    viewModel: BranchListViewModel,
    onOpenSettings: () -> Unit,
    onAddBranch: () -> Unit,
    onOpenBranch: (account: String, branchCode: String) -> Unit,
    onTab: (String)->Unit = {},
    onPreviewPhoto: (String,String,String)->Unit = {_,_,_->},
    onExpired: ()->Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val container = com.branchphotovault.LocalAppContainer.current
    val totalPhotos by container.photoCount.collectAsStateWithLifecycle(initialValue=0)
    val totalBranches by container.branchCount.collectAsStateWithLifecycle(initialValue=0)
    val expiredCount by container.expiredPhotoCount.collectAsStateWithLifecycle(initialValue=null)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val dark = MaterialTheme.colorScheme.background.luminance() < .35f
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
    LaunchedEffect(uiState.message) {
        val message = uiState.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        viewModel.clearMessage()
    }
    // Reserve the keyboard/navigation area ONCE, outside Scaffold.
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                if (keyboardVisible) {
                    CompactSearchHeader(uiState.branches.size, dark)
                } else Column {
                    if(!LocalDashboardEmbedded.current) GalleryRibbonHeader(
                        dark = dark,syncing=uiState.isSyncing,onSync=viewModel::syncBranches,
                        onSettings=onOpenSettings,onAddBranch=onAddBranch
                    )
                    DashboardSummary(totalPhotos,totalBranches,expiredCount,uiState.isSyncing,onTab,onExpired)
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbar) }
        ) { padding ->
            BranchListContent(
                uiState = uiState,
                modifier = Modifier.padding(padding),
                compactSearch = keyboardVisible,
                onToggleAccountFilter = viewModel::toggleAccountFilter,
                onClearAccountFilters = viewModel::clearAccountFilters,
                onSortChange = viewModel::updateSortOption,
                onOnlyWithPhotosChange = viewModel::updateOnlyWithPhotos,
                onPhotoFilterChange = viewModel::updatePhotoFilter,
                onBranchClick = onOpenBranch,
                onPreview = { a,b,id -> onPreviewPhoto(a,b,id) }
            )
        }
    }
}

@Composable
internal fun GalleryRibbonHeader(
    dark: Boolean,
    syncing: Boolean,
    onSync: () -> Unit,
    onSettings: () -> Unit,
    onAddBranch: () -> Unit,
    enabled:Boolean=true,
    lastSyncAt:Long?=null
) {
    var overflowExpanded by remember { mutableStateOf(false) }
    val scheme=MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(if(dark)listOf(Color(0xFF3C246A),Color(0xFF59348E)) else listOf(Color(0xFF5827A8),Color(0xFF7A38DD))))) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding()
                .height(52.dp)
                .padding(start=12.dp,end=6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painterResource(R.drawable.keeper_ghost_inapp),
                contentDescription="ผีน้อย Image Keeper",
                modifier=Modifier.size(32.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text("Image Keeper",modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,
                fontWeight=FontWeight.Bold,color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
            // Keep secondary actions together; search stays in the bottom dock.
            Box {
                IconButton(onClick={overflowExpanded=true},enabled=enabled) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription="เมนูเพิ่มเติม",
                        tint=Color.White,
                        modifier=Modifier.size(24.dp)
                    )
                }
                DropdownMenu(
                    expanded=overflowExpanded,
                    onDismissRequest={overflowExpanded=false}
                ) {
                    lastSyncAt?.let { at ->
                        val context=LocalContext.current
                        DropdownMenuItem(text={Text("ซิงก์ล่าสุด "+DateFormat.getMediumDateFormat(context).format(Date(at))+" "+DateFormat.getTimeFormat(context).format(Date(at)),style=MaterialTheme.typography.bodySmall)},onClick={},enabled=false)
                        HorizontalDivider()
                    }
                    DropdownMenuItem(
                        text={Text("ตั้งค่า")},
                        leadingIcon={Icon(Icons.Rounded.Settings,contentDescription=null)},
                        onClick={
                            overflowExpanded=false
                            onSettings()
                        }
                    )
                    DropdownMenuItem(
                        text={Text(if(syncing) "กำลังรีเฟรช..." else "รีเฟรชรายการสาขา")},
                        leadingIcon={
                            if(syncing) {
                                CircularProgressIndicator(
                                    modifier=Modifier.size(21.dp), strokeWidth=2.dp
                                )
                            } else {
                                Icon(Icons.Rounded.Refresh,contentDescription=null)
                            }
                        },
                        enabled=!syncing,
                        onClick={
                            overflowExpanded=false
                            onSync()
                        }
                    )
                    DropdownMenuItem(
                        text={Text("เพิ่มรายการร้าน")},
                        leadingIcon={Icon(Icons.Rounded.Add,contentDescription=null)},
                        onClick={
                            overflowExpanded=false
                            onAddBranch()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryBackgroundWaves(dark: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val w=size.width
        val h=size.height
        val back=Path().apply{
            moveTo(0f,h*.86f)
            cubicTo(w*.25f,h*.80f,w*.39f,h*.95f,w*.58f,h*.91f)
            cubicTo(w*.79f,h*.84f,w*.91f,h*.89f,w,h*.92f)
            lineTo(w,h);lineTo(0f,h);close()
        }
        val front=Path().apply{
            moveTo(0f,h*.94f)
            cubicTo(w*.25f,h*.88f,w*.42f,h*1.01f,w*.64f,h*.95f)
            cubicTo(w*.84f,h*.92f,w*.92f,h*.98f,w,h*.96f)
            lineTo(w,h);lineTo(0f,h);close()
        }
        drawPath(back,Brush.horizontalGradient(if(dark)
            listOf(Color(0xFF35297E),Color(0xFF222356))
            else listOf(Color(0xFFDCD4FF),Color(0xFFD2D0FA))))
        drawPath(front,Brush.horizontalGradient(if(dark)
            listOf(Color(0xFF282069),Color(0xFF1C1B48))
            else listOf(Color(0xFFE9E4FF),Color(0xFFE4E2FF))))
    }
}

@Composable
internal fun BranchListContent(
    uiState: BranchListUiState,
    modifier: Modifier=Modifier,
    compactSearch: Boolean=false,
    onToggleAccountFilter: (String)->Unit,
    onClearAccountFilters: ()->Unit,
    onSortChange: (BranchSortOption)->Unit,
    onOnlyWithPhotosChange: (Boolean)->Unit,
    onBranchClick: (account:String,branchCode:String)->Unit,
    onPreview: ((String,String,String)->Unit)? = null,
    onPhotoFilterChange: (String)->Unit = { onOnlyWithPhotosChange(it=="with") }
) {
    var accountExpanded by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    val context=LocalContext.current
    val scheme=MaterialTheme.colorScheme
    val filtered=uiState.searchText.isNotBlank() ||
        uiState.selectedAccounts.isNotEmpty() || uiState.onlyWithPhotos || uiState.onlyWithoutPhotos

    val browseState=rememberLazyListState()
    val searchState=rememberLazyListState()
    LaunchedEffect(compactSearch,uiState.searchText) {
        if(compactSearch) searchState.scrollToItem(0)
        else if(uiState.searchText.isNotBlank()) browseState.scrollToItem(0)
    }
    LazyColumn(
        state=if(compactSearch) searchState else browseState,
        modifier=modifier.fillMaxSize(),
        contentPadding=PaddingValues(start=10.dp,end=10.dp,top=if(compactSearch) 4.dp else 6.dp,bottom=if(compactSearch) 4.dp else 80.dp),
        verticalArrangement=if(compactSearch) Arrangement.spacedBy(4.dp,Alignment.Bottom) else Arrangement.spacedBy(4.dp)
    ) {
        if(!compactSearch) item {
            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("สาขา",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
                    Text(uiState.branches.size.toString()+" สาขา",style=MaterialTheme.typography.labelMedium,color=scheme.onSurfaceVariant)
                }
                // 60% Filter | 30% Sort | 10% Photos only, all on one row.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement=Arrangement.spacedBy(4.dp),
                    verticalAlignment=Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(6f)) {
                        CompactBranchFilter(
                            value = when (uiState.selectedAccounts.size) {
                                0 -> "ทุก Account"
                                1 -> uiState.selectedAccounts.first()
                                else -> "${uiState.selectedAccounts.size} Account"
                            },
                            label="Filter", onClick={accountExpanded=true},
                            modifier=Modifier.fillMaxWidth()
                        )
                        DropdownMenu(
                            expanded=accountExpanded,
                            onDismissRequest={accountExpanded=false}
                        ) {
                            DropdownMenuItem(
                                text={Text("ทุก Account")},
                                leadingIcon={
                                    Checkbox(
                                        checked=uiState.selectedAccounts.isEmpty(),
                                        onCheckedChange=null,
                                        modifier=Modifier.size(28.dp)
                                    )
                                },
                                onClick={onClearAccountFilters()}
                            )
                            HorizontalDivider()
                            AddBranchViewModel.ACCOUNTS.forEach { account ->
                                DropdownMenuItem(
                                    text={Text(account)},
                                    leadingIcon={
                                        Checkbox(
                                            checked=account in uiState.selectedAccounts,
                                            onCheckedChange=null,
                                            modifier=Modifier.size(28.dp)
                                        )
                                    },
                                    onClick={onToggleAccountFilter(account)}
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(3f)) {
                        CompactBranchFilter(
                            value=uiState.sortOption.label,
                            label="Sort", onClick={sortExpanded=true},
                            modifier=Modifier.fillMaxWidth(),
                            short=true
                        )
                        DropdownMenu(
                            expanded=sortExpanded,
                            onDismissRequest={sortExpanded=false}
                        ) {
                            BranchSortOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text={Text(option.label)},
                                    onClick={onSortChange(option); sortExpanded=false}
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "ทั้งหมด","with" to "มีรูปภาพ","without" to "ไม่มีรูปภาพ").forEach { (key,label) ->
                        val current=if(uiState.onlyWithPhotos) "with" else if(uiState.onlyWithoutPhotos) "without" else "all"
                        FilterChip(selected=current==key,onClick={onPhotoFilterChange(key)},label={Text(label,maxLines=1)},modifier=Modifier.weight(1f))
                    }
                }

            }
        }
        if(uiState.branches.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top=if(compactSearch) 8.dp else 64.dp,bottom=if(compactSearch) 8.dp else 40.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(12.dp)
                ) {
                    Box(Modifier.size(64.dp).background(scheme.primaryContainer,
                        RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center) {
                        Icon(Icons.Outlined.PhotoLibrary,null,Modifier.size(28.dp),
                            tint=scheme.primary)
                    }
                    Text(if(filtered) "ไม่พบสาขาที่ตรงกับตัวกรอง"
                        else "ยังไม่มีสาขาในรายการ",
                        style=MaterialTheme.typography.titleMedium)
                    Text(if(filtered) "ลองเปลี่ยนคำค้นหาหรือตัวกรอง"
                        else "กดซิงก์ด้านบนเพื่อโหลดรายชื่อสาขา",
                        style=MaterialTheme.typography.bodyMedium,
                        color=scheme.onSurfaceVariant)
                }
            }
        } else {
            items(uiState.branches,key={it.account+"_"+it.branchCode}) {branch->
                BranchListItemCard(branch=branch,
                    onClick={onBranchClick(branch.account,branch.branchCode)},
                    onPreview=branch.latestPhotoId?.let { id -> onPreview?.let { preview -> { preview(branch.account,branch.branchCode,id) } } })
            }
        }
    }
}


@Composable
private fun CompactSearchHeader(count: Int, dark: Boolean) {
    Row(
        Modifier.fillMaxWidth().background(if(dark) Color(0xFF211E40) else Color(0xFFF4F0FF))
            .height(36.dp).padding(horizontal=16.dp),
        horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically
    ) {
        Text("ผลการค้นหา", style=MaterialTheme.typography.labelLarge)
        Text("$count สาขา", style=MaterialTheme.typography.labelMedium,
            color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Permanent bottom search field; IME insets are handled by BranchListScreen. */
@Composable
internal fun GallerySearchDock(
    value: String,
    onValueChange: (String) -> Unit,
    keyboardVisible: Boolean,
    enabled:Boolean=true
) {
    val keyboard=LocalSoftwareKeyboardController.current
    val focus=LocalFocusManager.current
    GlassSearchBar(
        value=value,
        onValueChange=onValueChange,
        enabled=enabled,
        modifier=Modifier.fillMaxWidth()
            .padding(start=10.dp,end=10.dp,top=4.dp,bottom=6.dp),
        onSearch={
            keyboard?.hide()
            focus.clearFocus()
        }
    )
}

/** One-line 44dp filter controls in place of full-size 66dp cards. */
@Composable
internal fun CompactBranchFilter(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier=Modifier,
    short: Boolean=false
) {
    val scheme=MaterialTheme.colorScheme
    val dark=scheme.background.luminance()<.35f
    val shape=RoundedCornerShape(10.dp)
    Row(
        modifier
            .clip(shape)
            .background(scheme.surface)
            .border(.8.dp,scheme.outlineVariant,shape)
            .clickable(role=Role.Button,onClick=onClick)
            .heightIn(min=44.dp)
            .padding(horizontal=if (short) 7.dp else 11.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)
    ) {
        if (!short) {
            Text(label,style=MaterialTheme.typography.labelSmall,
                color=scheme.onSurfaceVariant,maxLines=1)
        }
        Text(value,modifier=Modifier.weight(1f),
            style=MaterialTheme.typography.labelMedium,
            color=scheme.onSurface,maxLines=1,
            overflow=TextOverflow.Ellipsis)
        Icon(Icons.Outlined.KeyboardArrowDown,contentDescription=null,
            modifier=Modifier.size(16.dp),tint=scheme.onSurfaceVariant)
    }
}

/** Accessible icon-only photos filter fitting the rightmost 10%. */
@Composable
private fun PhotosOnlyCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val scheme=MaterialTheme.colorScheme
    Box(
        Modifier.size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if(checked) scheme.primaryContainer else scheme.surfaceVariant)
            .clickable(role=Role.Checkbox, onClick={onCheckedChange(!checked)})
            .semantics {
                contentDescription="เฉพาะสาขาที่มีรูป"
                stateDescription=if(checked) "เปิด" else "ปิด"
            },
        contentAlignment=Alignment.Center
    ) {
        Icon(
            imageVector=if(checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
            contentDescription=null,
            tint=if(checked) scheme.primary else scheme.onSurfaceVariant,
            modifier=Modifier.size(25.dp)
        )
    }
}
