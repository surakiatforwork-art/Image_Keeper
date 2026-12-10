package com.branchphotovault.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.navigation.compose.currentBackStackEntryAsState
import com.branchphotovault.ui.screens.DashboardAllPhotos
import com.branchphotovault.ui.screens.DashboardSync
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

@Composable
fun BranchPhotoVaultNavHost(incomingLink: String? = null, onLinkConsumed: () -> Unit = {}) {
    val navController = rememberNavController()
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val workSession = remember(context) { BranchWorkSession(context) }

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    var linkMessage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // Do not interrupt a camera, import, viewer or active branch with an external request.
    LaunchedEffect(incomingLink,route) {
        val raw = incomingLink ?: return@LaunchedEffect
        if (route == null) return@LaunchedEffect
        if (route != Destination.BranchList.route) {
            linkMessage = "กลับไปหน้าสาขาก่อน แล้วเปิดลิงก์อีกครั้ง เพื่อไม่รบกวนงานที่กำลังทำ"
            onLinkConsumed()
            return@LaunchedEffect
        }
        val request = com.branchphotovault.integration.StoreContextLink.parse(raw)
        val branch = request?.let { container.photoRepository.getBranch(it.key.account,it.key.branchCode) }
        if (navController.currentDestination?.route != Destination.BranchList.route) return@LaunchedEffect
        if (branch == null) {
            linkMessage = "ไม่พบสาขาที่ตรงกับลิงก์ กรุณาตรวจสอบรหัสหรือรีเฟรชรายการสาขา"
        } else {
            linkMessage = null
            workSession.rememberBranch(branch.account,branch.branchCode)
            navController.navigate(Destination.BranchPreview.createRoute(branch.account,branch.branchCode)) { launchSingleTop=true }
        }
        onLinkConsumed()
    }
    linkMessage?.let { message ->
        androidx.compose.material3.AlertDialog(onDismissRequest={linkMessage=null;onLinkConsumed()},
            title={androidx.compose.material3.Text("เปิดสาขาจากลิงก์")},
            text={androidx.compose.material3.Text(message)},
            confirmButton={androidx.compose.material3.TextButton(onClick={linkMessage=null;onLinkConsumed()}) { androidx.compose.material3.Text("ตกลง") }})
    }
    fun selectTab(target:String) {
        if (route==target) return
        workSession.clearBranch()
        navController.navigate(target) {
            popUpTo(Destination.BranchList.route) { saveState=true }
            launchSingleTop=true
            restoreState=true
        }
    }

    // The NavController itself keeps the ordinary task-switching back stack.
    // Only fall back to the last branch if it starts on the list (cold start or
    // manufacturer process recreation), and do not re-navigate over a restored route.
    LaunchedEffect(navController) {
        if (incomingLink != null) return@LaunchedEffect
        val savedBranch = workSession.lastBranch() ?: return@LaunchedEffect
        if (navController.currentDestination?.route == Destination.BranchList.route) {
            navController.navigate(
                Destination.BranchPreview.createRoute(savedBranch.first, savedBranch.second)
            ) { launchSingleTop = true }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Destination.BranchList.route
    ) {
        composable(Destination.BranchList.route) {
            val viewModel: BranchListViewModel = viewModel(
                factory = BranchListViewModel.provideFactory(
                    branchRepository = container.branchRepository,
                    settingsRepository = container.settingsRepository,
                    context = context.applicationContext
                )
            )
            BranchListScreen(
                viewModel = viewModel,
                onOpenSettings = { selectTab(Destination.Settings.route) },
                onTab = ::selectTab,
                onPreviewPhoto = { a,b,id -> navController.navigate(Destination.PhotoViewer.createRoute(a,b,id)) },
                onQuickCapture = { a,b ->
                    workSession.rememberBranch(a,b)
                    navController.navigate(Destination.BranchPreview.createRoute(a,b))
                    navController.currentBackStackEntry?.savedStateHandle?.set("quick_capture",true)
                },
                onAddBranch = { navController.navigate(Destination.AddBranch.route) },
                onOpenBranch = { account, branchCode ->
                    workSession.rememberBranch(account, branchCode)
                    navController.navigate(Destination.BranchPreview.createRoute(account, branchCode))
                }
            )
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
            BranchPreviewScreen(
                viewModel = viewModel,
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
            DashboardAllPhotos(onTab=::selectTab,onPhoto={ a,b,id ->
                navController.navigate(Destination.PhotoViewer.createRoute(a,b,id))
            },onBranch={a,b ->
                workSession.rememberBranch(a,b)
                navController.navigate(Destination.BranchPreview.createRoute(a,b))
            })
        }
        composable(Destination.Sync.route) {
            DashboardSync(onTab=::selectTab)
        }
        composable(Destination.Settings.route) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.provideFactory(
                    settingsRepository = container.settingsRepository,
                    photoRepository = container.photoRepository,
                    branchRepository = container.branchRepository
                )
            )
            SettingsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                bottomBar = { DashboardNavigation(Destination.Settings.route,::selectTab) }
            )
        }
    }
}
