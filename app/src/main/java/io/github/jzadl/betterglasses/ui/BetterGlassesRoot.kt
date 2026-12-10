package io.github.jzadl.betterglasses.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.jzadl.betterglasses.ui.screens.DevicesScreen
import io.github.jzadl.betterglasses.ui.screens.GlassesScreen
import io.github.jzadl.betterglasses.ui.screens.HomeScreen
import io.github.jzadl.betterglasses.ui.screens.LiveScreen
import io.github.jzadl.betterglasses.ui.screens.MediaScreen
import io.github.jzadl.betterglasses.ui.screens.OnboardingScreen
import io.github.jzadl.betterglasses.ui.screens.PlayerScreen
import io.github.jzadl.betterglasses.ui.screens.SettingsScreen
import java.io.File

private data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home),
    Tab("devices", "Devices", Icons.Outlined.Devices),
    Tab("glasses", "Glasses", Icons.Outlined.Visibility),
    Tab("media", "Media", Icons.Outlined.Collections),
    Tab("settings", "Settings", Icons.Outlined.Settings),
)

@Composable
fun BetterGlassesRoot(
    viewModel: MainViewModel,
    state: MainUiState,
) {
    val context = LocalContext.current
    var permissionTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionTick += 1 }
    val missing = remember(permissionTick) { missingPermissions(context) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissionTick += 1 }
    val requestPermissions: () -> Unit = {
        val required = requiredPermissions()
        if (required.isNotEmpty()) launcher.launch(required.toTypedArray())
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> snackbar.showSnackbar(message.text) }
    }
    LaunchedEffect(viewModel) {
        viewModel.shareRequests.collect { file -> shareDiagnostics(context, file) }
    }

    if (!state.settings.onboardingDone) {
        OnboardingScreen(
            missingPermissions = missing,
            onGrantPermissions = requestPermissions,
            onFinish = viewModel::finishOnboarding,
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    val showBottomBar = tabs.any { it.route == route }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        val selected = backStackEntry?.destination?.route == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navController.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        ) {
            composable("home") {
                HomeScreen(
                    state = state,
                    missingPermissions = missing,
                    onGrantPermissions = requestPermissions,
                    onConnectLast = viewModel::connectLast,
                    onOpenDevices = { navController.navigateToTab("devices") },
                    onOpenLive = { navController.navigate("live") },
                    onOpenMedia = { navController.navigateToTab("media") },
                    onTakePhoto = viewModel::takePhoto,
                    onToggleRecording = viewModel::toggleVideoRecording,
                    onRefresh = viewModel::refreshInfo,
                )
            }

            composable("devices") {
                DevicesScreen(
                    state = state,
                    missingPermissions = missing,
                    onGrantPermissions = requestPermissions,
                    onStartScan = viewModel::startScan,
                    onStopScan = viewModel::stopScan,
                    onConnect = { device -> viewModel.connect(device.address, device.name) },
                    onConnectBonded = { device -> viewModel.connect(device.address, device.name) },
                    onPair = viewModel::pair,
                    onCancelPairing = viewModel::cancelPairing,
                    onClearPairing = viewModel::clearPairingState,
                    onSelectOutput = viewModel::selectAudioOutput,
                    onClearOutput = viewModel::clearAudioOutput,
                    onDiscoverP2p = viewModel::discoverP2p,
                    onConnectP2p = viewModel::connectP2p,
                    onRemoveP2pGroup = viewModel::removeP2pGroup,
                )
            }

            composable("glasses") {
                GlassesScreen(
                    state = state,
                    missingPermissions = missing,
                    onGrantPermissions = requestPermissions,
                    onConnectLast = viewModel::connectLast,
                    onOpenDevices = { navController.navigateToTab("devices") },
                    onSetVolume = viewModel::setVolume,
                    onSetResolution = viewModel::setResolution,
                    onSetVideoLimit = viewModel::setVideoLimit,
                    onSetAudioLimit = viewModel::setAudioLimit,
                    onTakePhoto = viewModel::takePhoto,
                    onToggleRecording = viewModel::toggleVideoRecording,
                    onRefresh = viewModel::refreshInfo,
                )
            }

            composable("media") {
                MediaScreen(
                    state = state,
                    missingPermissions = missing,
                    onGrantPermissions = requestPermissions,
                    onOpenDevices = { navController.navigateToTab("devices") },
                    onStartSession = viewModel::startMediaSession,
                    onEndSession = viewModel::endMediaSession,
                    onRefreshCatalogue = viewModel::refreshCatalogue,
                    onDownload = viewModel::download,
                    onDownloadAll = viewModel::downloadAll,
                    onCancelTransfer = viewModel::cancelTransfer,
                    onRefreshLibrary = viewModel::refreshLibrary,
                    onPlay = { entry ->
                        viewModel.playMedia(entry)
                        navController.navigate("player")
                    },
                    onDelete = viewModel::deleteMedia,
                    onAutoSyncCheck = viewModel::maybeAutoSync,
                )
            }

            composable("settings") {
                SettingsScreen(
                    state = state,
                    missingPermissions = missing,
                    onGrantPermissions = requestPermissions,
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetDynamicColor = viewModel::setDynamicColor,
                    onSetQuality = viewModel::setStreamQuality,
                    onSetSyncInterval = viewModel::setMediaSyncInterval,
                    onSetDeleteAfterSync = viewModel::setDeleteAfterSync,
                    onSyncNow = viewModel::syncNow,
                    onExportDiagnostics = viewModel::exportDiagnostics,
                    onResetOnboarding = viewModel::resetOnboarding,
                    onForgetDevice = viewModel::forgetDevice,
                    onDisconnect = viewModel::disconnect,
                )
            }

            composable("live") {
                LiveScreen(
                    state = state,
                    onBack = { navController.popBackStack() },
                    onStart = viewModel::startLive,
                    onStop = viewModel::stopLive,
                    onReport = viewModel::reportMessage,
                )
            }

            composable("player") {
                PlayerScreen(
                    entry = state.nowPlaying,
                    onBack = {
                        viewModel.stopPlayback()
                        navController.popBackStack()
                    },
                )
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

private fun shareDiagnostics(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Better Glasses diagnostics")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(intent, "Share diagnostics")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
