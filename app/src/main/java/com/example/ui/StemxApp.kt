package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AnalysisScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import kotlinx.serialization.Serializable

@Serializable object StudioRoute
@Serializable object AnalysisRoute
@Serializable object ModelsRoute
@Serializable object HistoryRoute

private data class NavTab(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_TABS = listOf(
    NavTab(StudioRoute, "Studio", Icons.Filled.GraphicEq, Icons.Outlined.GraphicEq, "nav_studio"),
    NavTab(AnalysisRoute, "Theory", Icons.Filled.MusicNote, Icons.Outlined.MusicNote, "nav_analysis"),
    NavTab(ModelsRoute, "Models", Icons.Filled.Hub, Icons.Outlined.Hub, "nav_models"),
    NavTab(HistoryRoute, "History", Icons.Filled.History, Icons.Outlined.History, "nav_history")
)

@Composable
fun StemxApp(viewModel: StemxViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val studioState by viewModel.studioState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val projects by viewModel.projectHistory.collectAsStateWithLifecycle()
    val interruptedProject by viewModel.interruptedProject.collectAsStateWithLifecycle()
    val modelPacks by viewModel.modelPacks.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            viewModel.importAndSeparateAudio(uri)
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importOfflineModelPack(uri)
        }
    }

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val useRail = maxWidth >= 780.dp

        Scaffold(
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = ConsoleSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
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
                        containerColor = ConsoleSurface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanPrimary,
                                    selectedTextColor = CyanPrimary,
                                    indicatorColor = CyanPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = StudioRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<StudioRoute> {
                        StudioScreen(
                            studioState = studioState,
                            playbackState = playbackState,
                            settings = settings,
                            interruptedProject = interruptedProject,
                            onImportAudioClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            onResumeInterrupted = { viewModel.resumeInterruptedProject(it) },
                            onCancelSeparation = { viewModel.cancelSeparation() },
                            onSelectQuality = { viewModel.setQuality(it) },
                            onTogglePlayPause = { viewModel.togglePlayPause() },
                            onSeekFraction = { viewModel.seekToFraction(it) },
                            onToggleCompareMix = { viewModel.setCompareOriginalMix(it) },
                            onMasterVolumeChange = { viewModel.setMasterVolume(it) },
                            onStemVolumeChange = { idx, v -> viewModel.setStemVolume(idx, v) },
                            onToggleStemMute = { viewModel.toggleStemMute(it) },
                            onToggleStemSolo = { viewModel.toggleStemSolo(it) },
                            onExportStems = { stems, bd, sr -> viewModel.exportStems(stems, bd, sr) },
                            onChangeBitDepth = { viewModel.setExportBitDepth(it) },
                            onChangePreserveSampleRate = { viewModel.setPreserveSampleRate(it) },
                            onDownloadApkClick = { viewModel.exportAppApk() },
                            onDismissBanner = { viewModel.dismissBanners() }
                        )
                    }
                    composable<AnalysisRoute> {
                        AnalysisScreen(
                            project = studioState.activeProject,
                            onAdjustBpm = { viewModel.updateManualBpm(it) },
                            onResetBpm = { viewModel.resetManualBpm() },
                            onTapTempo = { viewModel.registerTapTempo() }
                        )
                    }
                    composable<ModelsRoute> {
                        ModelsScreen(
                            modelPacks = modelPacks,
                            settings = settings,
                            isImporting = studioState.isImportingModel,
                            isExportingApk = studioState.isExporting,
                            statusMessage = studioState.statusBanner ?: studioState.errorBanner,
                            onImportModelPackClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                            onDownloadApkClick = { viewModel.exportAppApk() },
                            onActivateForVocals = { viewModel.activatePackForVocals(it) },
                            onActivateForFullStems = { viewModel.activatePackForFullStems(it) },
                            onDeletePack = { viewModel.deleteModelPack(it) },
                            onSelectExecutionProvider = { viewModel.setExecutionProvider(it) },
                            onChangeThreads = { viewModel.setInferenceThreads(it) }
                        )
                    }
                    composable<HistoryRoute> {
                        HistoryScreen(
                            projects = projects,
                            onOpenProject = {
                                viewModel.loadProjectFromHistory(it)
                                navigateTo(StudioRoute)
                            },
                            onResumeProject = {
                                viewModel.resumeInterruptedProject(it)
                                navigateTo(StudioRoute)
                            },
                            onDeleteProject = { viewModel.deleteProject(it) }
                        )
                    }
                }
            }
        }
    }
}
