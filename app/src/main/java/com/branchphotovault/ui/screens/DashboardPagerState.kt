package com.branchphotovault.ui.screens

import androidx.compose.runtime.*

internal val LocalDashboardEmbedded=staticCompositionLocalOf { false }
internal val LocalDashboardPageActive=staticCompositionLocalOf { true }
internal val LocalDashboardGuard=staticCompositionLocalOf<(Any,Boolean)->Unit> { {_,_->} }

@Composable
internal fun DashboardSwipeGuard(blocked:Boolean) {
    val active=LocalDashboardPageActive.current
    val register=LocalDashboardGuard.current
    val token=remember { Any() }
    DisposableEffect(register,token,active,blocked) {
        register(token,active&&blocked)
        onDispose { register(token,false) }
    }
}
