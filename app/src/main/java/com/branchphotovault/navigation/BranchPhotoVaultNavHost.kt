package com.branchphotovault.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.navigation.compose.currentBackStackEntryAsState
import com.branchphotovault.ui.screens.DashboardAllPhotos
import com.branchphotovault.ui.screens.GalleryRibbonHeader
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import com.branchphotovault.ui.screens.DashboardSync
import com.branchphotovault.ui.screens.LocalDashboardEmbedded
import com.branchphotovault.ui.screens.LocalDashboardPageActive
import com.branchphotovault.ui.screens.LocalDashboardGuard
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import com.branchphotovault.ui.components.SharedCaptureFab
import com.branchphotovault.ui.components.SharedDashboardSearch
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.CompositionLocalProvider
import com.branchphotovault.ui.screens.PendingScreen
import com.branchphotovault.ui.screens.DashboardNavigation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.branchphotovault.LocalAppContainer
import com.branchphotovault.ui.screens.AddBranchScreen
import com.branchphotovault.ui.screens.BranchListScreen
import com.branchphotovault.ui.screens.BranchPreviewScreen
import com.branchphotovault.ui.screens.CapturePhotoScreen
import com.branchphotovault.ui.screens.PhotoViewerScreen
import com.branchphotovault.ui.screens.SettingsScreen
import com.branchphotovault.ui.viewmodel.AddBranchViewModel
import com.branchphotovault.ui.viewmodel.BranchListViewModel
import com.branchphotovault.ui.viewmodel.BranchPreviewViewModel
import com.branchphotovault.ui.viewmodel.PhotoViewerViewModel
import com.branchphotovault.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BranchPhotoVaultNavHost(incomingLink: String? = null, onLinkConsumed: () -> Unit = {}) {
    val navController = rememberNavController()
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val workSession = remember(context) { BranchWorkSession(context) }

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tabs=remember{listOf("branch_list","all_photos","pending","settings")}
    val pager=rememberPagerState(initialPage=0){tabs.size}
    val scope=rememberCoroutineScope()
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val imeVisible=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val guards=remember { mutableStateMapOf<Any,Boolean>() }
    val registerGuard=remember { { token:Any, blocked:Boolean ->
        if(blocked)guards[token]=true else guards.remove(token)
        Unit
    } }
    val locked=guards.isNotEmpty()
    var expiredRequest by rememberSaveable { mutableIntStateOf(0) }
    var readyBranch by remember { mutableStateOf<Pair<String,String>?>(null) }
    val latestIme=androidx.compose.runtime.rememberUpdatedState(imeVisible)
    // Keep the latest request pending across lifecycle and navigation transitions.
    // Never interrupt capture, selection, imports or an unsaved edit.
    var waitingNotice by remember { mutableStateOf<String?>(null) }
    var creationPrompt by remember { mutableStateOf<String?>(null) }
    var creatingBranch by remember { mutableStateOf(false) }
    var creationError by remember { mutableStateOf<String?>(null) }
    var retiredBranch by remember { mutableStateOf<com.branchphotovault.data.repository.RetiredBranchException?>(null) }
    var creationRevision by remember { mutableIntStateOf(0) }
    val latestLink=androidx.compose.runtime.rememberUpdatedState(incomingLink)
    val consumeLink=androidx.compose.runtime.rememberUpdatedState(onLinkConsumed)
    LaunchedEffect(incomingLink,entry,creatingBranch,creationRevision) {
        if(creatingBranch)return@LaunchedEffect
        if(creationPrompt!=incomingLink){creationPrompt=null;creationError=null;retiredBranch=null}
        if(creationPrompt!=null)return@LaunchedEffect
        val raw=incomingLink?:run { waitingNotice=null; return@LaunchedEffect }
        val current=entry?:return@LaunchedEffect
        if(navController.currentBackStackEntry!=current)return@LaunchedEffect
        val request=com.branchphotovault.integration.StoreContextLink.parse(raw)
        fun reject(message:String){
            onLinkConsumed()
            android.widget.Toast.makeText(context,message,android.widget.Toast.LENGTH_SHORT).show()
        }
        if(request==null){reject("ลิงก์สาขาไม่ถูกต้อง");return@LaunchedEffect}
        val currentRoute=current.destination.route
        val currentKey=current.arguments?.let{args->
            val account=args.getString("account")
            val code=args.getString("branchCode")
            if(account!=null&&code!=null)account to code else null
        }
        val target=request.key.account to request.key.branchCode
        fun notifyWaiting(){
            if(waitingNotice!=raw){
                waitingNotice=raw
                android.widget.Toast.makeText(context,"จะเปิดสาขาจาก CVS เมื่อทำงานเดิมเสร็จ",android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        // A route change restarts this effect with the new entry. A destroyed
        // entry is not a failed request; leave it pending for the next entry.
        current.lifecycle.currentStateFlow.first {
            it==Lifecycle.State.RESUMED || it==Lifecycle.State.DESTROYED
        }
        if(current.lifecycle.currentState!=Lifecycle.State.RESUMED||
            navController.currentBackStackEntry!=current)return@LaunchedEffect

        // Acknowledge only after the exact destination is the active, resumed
        // entry. Repeated links to that branch do not push another screen.
        if(currentRoute==Destination.BranchPreview.route&&currentKey==target){
            workSession.rememberBranch(target.first,target.second)
            onLinkConsumed()
            return@LaunchedEffect
        }
        val dashboard=currentRoute==Destination.BranchList.route
        val preview=currentRoute==Destination.BranchPreview.route&&currentKey!=null
        if(!dashboard&&!preview){
            notifyWaiting()
            return@LaunchedEffect
        }
        fun uiReady(requireImeHidden:Boolean):Boolean=guards.isEmpty()&&
            !pager.isScrollInProgress&&(!requireImeHidden||!latestIme.value)&&
            (dashboard||(preview&&readyBranch==currentKey))
        fun safe(requireImeHidden:Boolean):Boolean=navController.currentBackStackEntry==current&&
            current.lifecycle.currentState==Lifecycle.State.RESUMED&&uiReady(requireImeHidden)
        suspend fun awaitSafe(requireImeHidden:Boolean):Boolean {
            val state=current.lifecycle.currentStateFlow.combine(
                androidx.compose.runtime.snapshotFlow { uiReady(requireImeHidden) }
            ){lifecycle,ready->lifecycle to ready}.first { (lifecycle,ready)->
                lifecycle==Lifecycle.State.DESTROYED||(lifecycle==Lifecycle.State.RESUMED&&ready)
            }
            return state.first!=Lifecycle.State.DESTROYED&&navController.currentBackStackEntry==current
        }
        if(guards.isNotEmpty()||(preview&&readyBranch!=currentKey))notifyWaiting()
        while(true){
            if(!awaitSafe(false))return@LaunchedEffect
            if(!safe(false))continue
            // Search focus may survive switching apps. Dismiss it only after
            // confirming that the active screen has no protected work.
            focus.clearFocus();keyboard?.hide()
            if(!awaitSafe(true))return@LaunchedEffect
            if(!safe(true))continue
            val branch=container.photoRepository.getBranch(target.first,target.second)
            if(!safe(true))continue
            if(branch==null){
                if(request.creationName==null){
                    reject("ไม่พบสาขา หรือข้อมูลจาก CVS ไม่ครบ กรุณารีเฟรชรายการสาขา")
                }else{
                    creationError=null
                    creationPrompt=raw
                }
                return@LaunchedEffect
            }
            if(dashboard&&pager.settledPage!=0)pager.scrollToPage(0)
            if(!safe(true))continue
            navController.navigate(Destination.BranchPreview.createRoute(branch.account,branch.branchCode)){
                if(currentRoute==Destination.BranchPreview.route)popUpTo(Destination.BranchList.route){inclusive=false}
                launchSingleTop=true
            }
            // Do not consume here. The target entry acknowledges on RESUMED.
            return@LaunchedEffect
        }
    }
    val promptRaw=creationPrompt
    val promptRequest=promptRaw?.let(com.branchphotovault.integration.StoreContextLink::parse)
    if(promptRaw!=null&&promptRequest!=null&&(creatingBranch||promptRaw==incomingLink)){
        val retired=retiredBranch
        if(retired!=null){
            fun resolve(pin:String?){
                if(creatingBranch||latestLink.value!=promptRaw)return
                creatingBranch=true;creationError=null
                scope.launch {
                    try{
                        val branch=if(pin==null)container.branchRepository.openMergedBranch(checkNotNull(retired.target))
                            else container.branchRepository.restoreBranch(promptRequest.key.account,promptRequest.key.branchCode,checkNotNull(promptRequest.creationName),checkNotNull(retired.operationId),pin)
                        if(latestLink.value==promptRaw){
                            retiredBranch=null;creationPrompt=null
                            if(pin==null){
                                consumeLink.value.invoke()
                                navController.navigate(Destination.BranchPreview.createRoute(branch.account,branch.branchCode)){
                                    popUpTo(Destination.BranchList.route){inclusive=false};launchSingleTop=true
                                }
                            }else creationRevision++
                        }
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(e:Exception){creationError=e.message}
                    finally{creatingBranch=false}
                }
            }
            com.branchphotovault.ui.components.RestoreBranchDialog(promptRequest.key.account,promptRequest.key.branchCode,promptRequest.creationName.orEmpty(),retired,creatingBranch,creationError,
                onDismiss={if(!creatingBranch&&latestLink.value==promptRaw){retiredBranch=null;creationPrompt=null;creationError=null;consumeLink.value.invoke()}},
                onOpen={resolve(null)},onRestore={resolve(it)})
        }else com.branchphotovault.ui.components.MissingBranchDialog(
            request=promptRequest,
            busy=creatingBranch,
            error=creationError,
            onDismiss={
                if(!creatingBranch&&latestLink.value==promptRaw){
                    creationPrompt=null;creationError=null
                    consumeLink.value.invoke()
                }
            },
            onCreate={
                val name=promptRequest.creationName
                if(!creatingBranch&&name!=null&&latestLink.value==promptRaw){
                    creatingBranch=true
                    creationError=null
                    scope.launch {
                        try {
                            val branch=try {
                                container.branchRepository.addBranch(promptRequest.key.account,promptRequest.key.branchCode,name)
                            }catch(duplicate:com.branchphotovault.data.repository.DuplicateBranchException){
                                duplicate.branch
                            }
                            check(branch.account==promptRequest.key.account&&branch.branchCode==promptRequest.key.branchCode)
                            creationPrompt=null
                            creationRevision++
                        }catch(cancelled:kotlinx.coroutines.CancellationException){
                            throw cancelled
                        }catch(retired:com.branchphotovault.data.repository.RetiredBranchException){
                            retiredBranch=retired;creationError=null
                        }catch(error:Exception){
                            creationError="บันทึกสาขาไม่สำเร็จ ตรวจสอบอินเทอร์เน็ตแล้วลองอีกครั้ง"
                        }finally{
                            creatingBranch=false
                        }
                    }
                }
            }
        )
    }
    fun selectTab(target:String) {
        val index=tabs.indexOf(target)
        if(index<0 || guards.isNotEmpty() || navController.currentDestination?.route!=Destination.BranchList.route)return
        focus.clearFocus();keyboard?.hide()
        workSession.clearBranch()
        scope.launch { pager.animateScrollToPage(index,animationSpec=tween(330)) }
    }

    // The NavController itself keeps the ordinary task-switching back stack.
    // Only fall back to the last branch if it starts on the list (cold start or
    // manufacturer process recreation), and do not re-navigate over a restored route.
    LaunchedEffect(navController) {
        if (incomingLink != null) return@LaunchedEffect
        val savedBranch = workSession.lastBranch() ?: return@LaunchedEffect
        if (navController.currentDestination?.route == Destination.BranchList.route && pager.settledPage==0) {
            navController.navigate(
                Destination.BranchPreview.createRoute(savedBranch.first, savedBranch.second)
            ) { launchSingleTop = true }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Destination.BranchList.route,
        enterTransition={ fadeIn(tween(260))+slideInHorizontally(tween(300)){it/10} },
        exitTransition={ fadeOut(tween(200))+slideOutHorizontally(tween(260)){-it/14} },
        popEnterTransition={ fadeIn(tween(260))+slideInHorizontally(tween(300)){-it/10} },
        popExitTransition={ fadeOut(tween(200))+slideOutHorizontally(tween(260)){it/14} }
    ) {
        composable(Destination.BranchList.route) {
            val branches:BranchListViewModel=viewModel(factory=BranchListViewModel.provideFactory(
                branchRepository=container.branchRepository,settingsRepository=container.settingsRepository,
                context=context.applicationContext))
            val settings:SettingsViewModel=viewModel(factory=SettingsViewModel.provideFactory(
                settingsRepository=container.settingsRepository,photoRepository=container.photoRepository,
                branchRepository=container.branchRepository))
            val branchQuery by branches.dashboardSearchText.collectAsStateWithLifecycle()
            val headerState by branches.uiState.collectAsStateWithLifecycle()
            var galleryQuery by rememberSaveable { mutableStateOf("") }
            val activePage=pager.currentPage
            var lastSearchPage by rememberSaveable { mutableIntStateOf(0) }
            SideEffect { if(activePage<=1)lastSearchPage=activePage }
            val searchPage=if(activePage<=1)activePage else lastSearchPage
            val searchVisible=activePage<=1&&!locked
            val fabVisible=activePage<=2&&!locked&&!imeVisible
            BackHandler(enabled=pager.settledPage!=0&&!locked&&!imeVisible){selectTab("branch_list")}
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).statusBarsPadding()) {
                if(!imeVisible) GalleryRibbonHeader(
                    dark=MaterialTheme.colorScheme.background.luminance()<.35f,
                    syncing=headerState.isSyncing,onSync=branches::syncBranches,
                    onSettings={selectTab("settings")},
                    onAddBranch={if(!locked&&!pager.isScrollInProgress)navController.navigate(Destination.AddBranch.route)},
                    enabled=!locked&&!pager.isScrollInProgress,lastSyncAt=headerState.lastSyncAt
                )
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    HorizontalPager(state=pager,modifier=Modifier.fillMaxSize(),
                        beyondViewportPageCount=1,userScrollEnabled=!locked&&!imeVisible,
                        flingBehavior=PagerDefaults.flingBehavior(pager,pagerSnapDistance=PagerSnapDistance.atMost(1)),
                        key={tabs[it]}) { page ->
                        CompositionLocalProvider(LocalDashboardEmbedded provides true,
                            LocalDashboardPageActive provides (pager.settledPage==page && route==Destination.BranchList.route),
                            LocalDashboardGuard provides registerGuard) {
                            when(page) {
                                0 -> BranchListScreen(viewModel=branches,
                                    onOpenSettings={selectTab("settings")},onTab=::selectTab,
                                    onExpired={if(!locked){galleryQuery="";expiredRequest++;selectTab("all_photos")}},
                                    onPreviewPhoto={a,b,id->navController.navigate(Destination.PhotoViewer.createRoute(a,b,id))},
                                    onAddBranch={navController.navigate(Destination.AddBranch.route)},
                                    onOpenBranch={a,b->workSession.rememberBranch(a,b);navController.navigate(Destination.BranchPreview.createRoute(a,b))})
                                1 -> DashboardAllPhotos(query=galleryQuery,onPhoto={id->navController.navigate(Destination.GlobalPhoto.createRoute(id))},
                                    expiredRequest=expiredRequest)
                                2 -> PendingScreen()
                                3 -> SettingsScreen(viewModel=settings,onBack={selectTab("branch_list")})
                            }
                        }
                    }
                    SharedCaptureFab(visible=fabVisible,onCapture={
                        if(!pager.isScrollInProgress&&!locked&&navController.currentDestination?.route==Destination.BranchList.route)
                            navController.navigate(Destination.PendingCamera.route)
                    },modifier=Modifier.align(Alignment.BottomEnd).padding(end=12.dp,bottom=12.dp))
                }
                SharedDashboardSearch(visible=searchVisible,value=if(searchPage==0)branchQuery else galleryQuery,
                    onValueChange={value->
                        if(searchVisible) {
                            if(searchPage==0)branches.updateSearch(value) else galleryQuery=value
                        }
                    },keyboardVisible=imeVisible)
                if(!imeVisible) DashboardNavigation(tabs[activePage],::selectTab)
            }
        }

        composable(Destination.AddBranch.route) {
            val viewModel: AddBranchViewModel = viewModel(
                factory = AddBranchViewModel.provideFactory(container.branchRepository)
            )
            AddBranchScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onBranchSaved = { account, branchCode ->
                    workSession.rememberBranch(account, branchCode)
                    navController.navigate(
                        Destination.BranchPreview.createRoute(account, branchCode)
                    ) {
                        popUpTo(Destination.BranchList.route)
                    }
                }
            )
        }

        composable(
            route = Destination.BranchPreview.route,
            arguments = listOf(
                navArgument("account") { type = NavType.StringType },
                navArgument("branchCode") { type = NavType.StringType }
            )
        ) { entry ->
            val account = entry.arguments?.getString("account").orEmpty()
            val branchCode = entry.arguments?.getString("branchCode").orEmpty()
            val capturedTempPath = entry.savedStateHandle
                .getStateFlow<String?>("captured_path", null)
                .collectAsStateWithLifecycle()
                .value
            val capturedMirrorHorizontally = entry.savedStateHandle
                .getStateFlow("captured_mirror_horizontally", false)
                .collectAsStateWithLifecycle()
                .value
            val viewModel: BranchPreviewViewModel = viewModel(
                factory = BranchPreviewViewModel.provideFactory(
                    branchRepository = container.branchRepository,
                    photoRepository = container.photoRepository,
                    workManagerContext = context.applicationContext,
                    account = account,
                    branchCode = branchCode
                )
            )
            BackHandler {
                workSession.clearBranch()
                navController.popBackStack()
            }
            val captureStatus = container.captureController.queue.status.collectAsStateWithLifecycle().value
            val quickCapture by entry.savedStateHandle.getStateFlow("quick_capture",false).collectAsStateWithLifecycle()
            val reportExternalReady=remember(account,branchCode){
                { ready:Boolean ->
                    val key=account to branchCode
                    if(ready)readyBranch=key else if(readyBranch==key)readyBranch=null
                }
            }
            BranchPreviewScreen(
                viewModel = viewModel,
                onExternalReady=reportExternalReady,
                onMergeBranch={
                    navController.navigate(Destination.BranchMerge.createRoute(account,branchCode)) { launchSingleTop=true }
                },
                captureStatus = captureStatus,
                quickCapture = quickCapture,
                onQuickCaptureConsumed = { entry.savedStateHandle["quick_capture"]=false },
                onRetryCaptures = container.captureController.queue::retry,
                onBack = {
                    workSession.clearBranch()
                    navController.popBackStack()
                },
                onOpenPhoto = { photoId ->
                    navController.navigate(
                        Destination.PhotoViewer.createRoute(account, branchCode, photoId)
                    )
                },
                onOpenCamera = {
                    navController.navigate(Destination.CapturePhoto.createRoute(account, branchCode))
                },
                capturedTempPath = capturedTempPath,
                capturedMirrorHorizontally = capturedMirrorHorizontally,
                onCapturedPathConsumed = {
                    entry.savedStateHandle["captured_path"] = null
                    entry.savedStateHandle["captured_mirror_horizontally"] = false
                }
            )
        }

        composable(Destination.BranchMerge.route,arguments=listOf(
            navArgument("account"){type=NavType.StringType},
            navArgument("branchCode"){type=NavType.StringType}
        )) { mergeEntry ->
            com.branchphotovault.ui.screens.BranchMergeScreen(
                account=mergeEntry.arguments?.getString("account").orEmpty(),
                branchCode=mergeEntry.arguments?.getString("branchCode").orEmpty(),
                onBack={navController.popBackStack()},
                onMerged={a,b->
                    workSession.rememberBranch(a,b)
                    navController.navigate(Destination.BranchPreview.createRoute(a,b)){
                        popUpTo(Destination.BranchList.route){inclusive=false}
                        launchSingleTop=true
                    }
                }
            )
        }

        composable(
            route = Destination.PhotoViewer.route,
            arguments = listOf(
                navArgument("account") { type = NavType.StringType },
                navArgument("branchCode") { type = NavType.StringType },
                navArgument("photoId") { type = NavType.StringType }
            )
        ) { entry ->
            val account = entry.arguments?.getString("account").orEmpty()
            val branchCode = entry.arguments?.getString("branchCode").orEmpty()
            val photoId = entry.arguments?.getString("photoId").orEmpty()
            val viewModel: PhotoViewerViewModel = viewModel(
                factory = PhotoViewerViewModel.provideFactory(
                    photoRepository = container.photoRepository,
                    account = account,
                    branchCode = branchCode,
                    initialPhotoId = photoId
                )
            )
            PhotoViewerScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Destination.CapturePhoto.route,
            arguments = listOf(
                navArgument("account") { type = NavType.StringType },
                navArgument("branchCode") { type = NavType.StringType }
            )
        ) { entry ->
            val account = entry.arguments?.getString("account").orEmpty()
            val branchCode = entry.arguments?.getString("branchCode").orEmpty()
            // Snapshot branch metadata while the camera is open. The immutable route
            // arguments are always authoritative even if the lookup is still pending.
            val branchSnapshot = androidx.compose.runtime.produceState<com.branchphotovault.data.local.BranchEntity?>(
                initialValue = null, account, branchCode
            ) {
                value = container.photoRepository.getBranch(account, branchCode)
            }
            CapturePhotoScreen(
                account = account,
                branchCode = branchCode,
                onBack = { navController.popBackStack() },
                onCaptured = { tempPath, _ ->
                    container.captureController.submit(java.io.File(tempPath), account, branchCode,
                        snapshot = branchSnapshot.value)
                }
            )
        }

        composable(Destination.AllPhotos.route) {
            LaunchedEffect(Unit){pager.scrollToPage(1);navController.popBackStack(Destination.BranchList.route,false)}
        }
        composable(Destination.GlobalPhoto.route,arguments=listOf(navArgument("photoId"){type=NavType.StringType})) { e ->
            val id=e.arguments?.getString("photoId").orEmpty()
            val vm:PhotoViewerViewModel=viewModel(factory=PhotoViewerViewModel.provideFactory(container.photoRepository,"","",id,global=true))
            PhotoViewerScreen(vm,onBack={navController.popBackStack()})
        }
        composable(Destination.Pending.route) {
            LaunchedEffect(Unit){pager.scrollToPage(2);navController.popBackStack(Destination.BranchList.route,false)}
        }
        composable(Destination.PendingCamera.route) {
            CapturePhotoScreen(
                account=com.branchphotovault.data.repository.PendingPhotoRepository.SOURCE_ACCOUNT,
                branchCode=com.branchphotovault.data.repository.PendingPhotoRepository.SOURCE_CODE,
                continuous=false,
                onBack={
                    navController.popBackStack()
                    scope.launch { pager.scrollToPage(2) }
                },
                onCaptured={path,_->container.captureController.submitPending(java.io.File(path))}
            )
        }
        composable(Destination.Sync.route) {
            LaunchedEffect(Unit){pager.scrollToPage(0);navController.popBackStack(Destination.BranchList.route,false)}
        }
        composable(Destination.Settings.route) {
            LaunchedEffect(Unit){pager.scrollToPage(3);navController.popBackStack(Destination.BranchList.route,false)}
        }
    }
}
