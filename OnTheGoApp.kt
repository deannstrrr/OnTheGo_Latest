package com.onthego.qc.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.onthego.qc.guidance.GuidanceSession
import com.onthego.qc.core.designsystem.LocalPhotoSource
import com.onthego.qc.core.designsystem.PhotoSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.onthego.qc.presentation.commute.CommuteViewModel
import com.onthego.qc.presentation.screens.HomeScreen
import com.onthego.qc.presentation.screens.LabsScreen
import com.onthego.qc.presentation.screens.LogoMark
import com.onthego.qc.presentation.screens.NavigationScreen
import com.onthego.qc.presentation.screens.OnboardingScreen
import com.onthego.qc.presentation.screens.ReferencePhotosScreen
import com.onthego.qc.presentation.screens.ResultsScreen
import com.onthego.qc.presentation.screens.RouteDetailScreen
import com.onthego.qc.presentation.screens.SettingsScreen
import com.onthego.qc.presentation.screens.TransitScreen
import com.onthego.qc.presentation.screens.TripsScreen

private object Routes {
    const val HOME = "home"
    const val TRIPS = "trips"
    const val SETTINGS = "settings"
    const val RESULTS = "results"
    const val DETAIL = "detail"
    const val GUIDANCE = "guidance"
    const val LABS = "labs"
    const val DIRECTORY = "directory"
    const val PHOTOS = "photos"
}

private data class TopLevel(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val topLevel = listOf(
    TopLevel(Routes.HOME, "Explore", Icons.Outlined.Explore, Icons.Filled.Explore),
    TopLevel(Routes.TRIPS, "Trips", Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks),
    TopLevel(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/** Width at which layouts switch to two panes and a navigation rail. */
private val WideBreakpoint = 720.dp

@Composable
fun OnTheGoApp(vm: CommuteViewModel = viewModel()) {
    if (!vm.onboarded) {
        OnboardingScreen(vm)
        return
    }
    CompositionLocalProvider(LocalPhotoSource provides PhotoSource(vm.photos, vm.photoToken)) {
        AppShell(vm)
    }
}

@Composable
private fun AppShell(vm: CommuteViewModel) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val showChrome = current in topLevel.map { it.route } || current == null
    // Opened from the trip notification, or relaunched while guidance runs in the background.
    val openRequest by GuidanceSession.openRequests.collectAsState()
    val trip by GuidanceSession.state.collectAsState()
    androidx.compose.runtime.LaunchedEffect(openRequest) {
        if (openRequest > 0 && GuidanceSession.active && current != Routes.GUIDANCE) nav.navigate(Routes.GUIDANCE) { launchSingleTop = true }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WideBreakpoint
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                if (showChrome) {
                    NavigationRail(Modifier.statusBarsPadding(), header = { LogoMark(36.dp) }) {
                        topLevel.forEach { item ->
                            NavigationRailItem(
                                selected = current == item.route,
                                onClick = { nav.navigateTopLevel(item.route) },
                                icon = { Icon(if (current == item.route) item.selectedIcon else item.icon, null) },
                                label = { Text(item.label) },
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    AppNavHost(nav, vm, wide = true)
                    if (trip != null && current != Routes.GUIDANCE) TripInProgressBar(trip!!) { nav.navigate(Routes.GUIDANCE) { launchSingleTop = true } }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                bottomBar = {
                    if (showChrome) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        topLevel.forEach { item ->
                            NavigationBarItem(
                                selected = current == item.route,
                                onClick = { nav.navigateTopLevel(item.route) },
                                icon = { Icon(if (current == item.route) item.selectedIcon else item.icon, null) },
                                label = { Text(item.label) },
                            )
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.padding(padding)) {
                    AppNavHost(nav, vm, wide = false)
                    if (trip != null && current != Routes.GUIDANCE) TripInProgressBar(trip!!) { nav.navigate(Routes.GUIDANCE) { launchSingleTop = true } }
                }
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun AppNavHost(nav: NavHostController, vm: CommuteViewModel, wide: Boolean) {
    NavHost(nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(vm, wide, onFindRoutes = { nav.navigate(Routes.RESULTS) { launchSingleTop = true } })
        }
        composable(Routes.RESULTS) {
            ResultsScreen(
                vm, wide,
                onBack = { nav.popBackStack() },
                onOpenRoute = { option -> vm.selectedId = option.id; nav.navigate(Routes.DETAIL) },
                onStartNavigation = { nav.navigate(Routes.GUIDANCE) },
            )
        }
        composable(Routes.DETAIL) {
            RouteDetailScreen(vm, onBack = { nav.popBackStack() }, onStartNavigation = { nav.navigate(Routes.GUIDANCE) })
        }
        composable(Routes.GUIDANCE) {
            NavigationScreen(onClose = { nav.popBackStack() }, onEnd = { vm.endNavigation(); nav.popBackStack() })
        }
        composable(Routes.TRIPS) { TripsScreen(onPlan = { nav.navigateTopLevel(Routes.HOME) }) }
        composable(Routes.SETTINGS) { SettingsScreen(vm, onOpenLabs = { nav.navigate(Routes.LABS) }, onOpenPhotos = { nav.navigate(Routes.PHOTOS) }) }
        composable(Routes.PHOTOS) { ReferencePhotosScreen(vm, onBack = { nav.popBackStack() }) }
        composable(Routes.LABS) { LabsScreen(vm, onBack = { nav.popBackStack() }, onOpenDirectory = { nav.navigate(Routes.DIRECTORY) }) }
        composable(Routes.DIRECTORY) { TransitScreen(onBack = { nav.popBackStack() }) }
    }
}

/** Shown while background guidance runs and the guidance screen is closed. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TripInProgressBar(trip: com.onthego.qc.guidance.GuidanceUiState, onOpen: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onOpen,
        modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).statusBarsPadding().padding(12.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 6.dp,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Trip to ${trip.trip.campus.title} in progress", style = MaterialTheme.typography.labelLarge)
            Text(trip.snapshot.step?.instruction ?: "Tap to open guidance", style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}
