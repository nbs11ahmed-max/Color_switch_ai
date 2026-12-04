package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.MainViewModel
import com.example.ui.screens.ArenaScreen
import com.example.ui.screens.AutoPilotScreen
import com.example.ui.screens.CalibrationScreen
import com.example.ui.theme.ColorPilotTheme
import com.example.ui.theme.CyanSwitch
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

const val ROUTE_ARENA = "arena"
const val ROUTE_AUTOPILOT = "autopilot"
const val ROUTE_CALIBRATION = "calibration"

private data class NavTab(
    val route: String,
    val labelAr: String,
    val labelEn: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            ColorPilotTheme {
                ColorPilotApp()
            }
        }
    }
}

@Composable
fun ColorPilotApp(viewModel: MainViewModel = viewModel()) {
    val arenaState by viewModel.arenaState.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val calibration by viewModel.calibration.collectAsStateWithLifecycle()
    val isAccessibilityConnected by viewModel.isAccessibilityConnected.collectAsStateWithLifecycle()
    val isScreenCaptureActive by viewModel.isScreenCaptureActive.collectAsStateWithLifecycle()
    val isAutoPilotActive by viewModel.isAutoPilotActive.collectAsStateWithLifecycle()
    val showOverlayReticles by viewModel.showOverlayReticles.collectAsStateWithLifecycle()
    val liveScreenTelemetry by viewModel.liveScreenTelemetry.collectAsStateWithLifecycle()

    val isArabic = stats.isArabic
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_AUTOPILOT

    val tabs = listOf(
        NavTab(
            route = ROUTE_AUTOPILOT,
            labelAr = "فوق لعبتك",
            labelEn = "Overlay Bot",
            selectedIcon = Icons.Filled.Radar,
            unselectedIcon = Icons.Outlined.Radar,
            testTag = "nav_autopilot"
        ),
        NavTab(
            route = ROUTE_CALIBRATION,
            labelAr = "المعايرة",
            labelEn = "Calibrate",
            selectedIcon = Icons.Filled.Tune,
            unselectedIcon = Icons.Outlined.Tune,
            testTag = "nav_calibration"
        ),
        NavTab(
            route = ROUTE_ARENA,
            labelAr = "مختبر التجربة",
            labelEn = "Demo Lab",
            selectedIcon = Icons.Filled.AutoAwesome,
            unselectedIcon = Icons.Outlined.AutoAwesome,
            testTag = "nav_arena"
        )
    )

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = ObsidianBg,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            contentColor = TextPrimary
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = if (isArabic) tab.labelAr else tab.labelEn
                                        )
                                    },
                                    label = {
                                        Text(if (isArabic) tab.labelAr else tab.labelEn)
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = CyanSwitch,
                                        selectedTextColor = CyanSwitch,
                                        indicatorColor = ObsidianSurfaceHigh,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    ),
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = ObsidianSurface,
                            contentColor = TextPrimary
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = if (isArabic) tab.labelAr else tab.labelEn
                                        )
                                    },
                                    label = {
                                        Text(if (isArabic) tab.labelAr else tab.labelEn)
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = CyanSwitch,
                                        selectedTextColor = CyanSwitch,
                                        indicatorColor = ObsidianSurfaceHigh,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    ),
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_AUTOPILOT,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(ROUTE_AUTOPILOT) {
                                AutoPilotScreen(
                                    stats = stats,
                                    calibration = calibration,
                                    isAccessibilityConnected = isAccessibilityConnected,
                                    isScreenCaptureActive = isScreenCaptureActive,
                                    isAutoPilotActive = isAutoPilotActive,
                                    showOverlayReticles = showOverlayReticles,
                                    liveTelemetry = liveScreenTelemetry,
                                    onToggleAutoPilot = viewModel::toggleServiceAutoPilot,
                                    onToggleReticles = viewModel::toggleOverlayReticles,
                                    onUpdateCalibration = viewModel::updateCalibration,
                                    onToggleLanguage = viewModel::toggleLanguage
                                )
                            }
                            composable(ROUTE_CALIBRATION) {
                                CalibrationScreen(
                                    stats = stats,
                                    calibration = calibration,
                                    onUpdateCalibration = viewModel::updateCalibration,
                                    onResetCalibration = viewModel::resetCalibration
                                )
                            }
                            composable(ROUTE_ARENA) {
                                ArenaScreen(
                                    arenaState = arenaState,
                                    stats = stats,
                                    calibration = calibration,
                                    onStepFrame = viewModel::stepArena,
                                    onManualTap = viewModel::manualTapArena,
                                    onToggleAi = viewModel::toggleArenaAi,
                                    onCycleSpeed = viewModel::cycleArenaSpeed,
                                    onTogglePause = viewModel::toggleArenaPause,
                                    onReset = viewModel::resetArena,
                                    onToggleOverlay = { show ->
                                        viewModel.updateCalibration(calibration.copy(showVisionOverlay = show))
                                    },
                                    onToggleLanguage = viewModel::toggleLanguage
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
