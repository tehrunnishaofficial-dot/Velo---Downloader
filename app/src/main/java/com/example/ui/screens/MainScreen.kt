package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.BeamedMusicNoteIcon
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.CleanFolderIcon
import com.example.ui.components.FormatSelectionBottomSheet
import com.example.ui.components.GlassNavItem
import com.example.ui.components.NeonGlassBottomBar
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.components.VeloPrimaryGradientBrush
import com.example.ui.theme.LocalBottomNavClearance
import com.example.ui.theme.LocalVeloColors
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel
import kotlinx.coroutines.delay

sealed class AppTab(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    object Home : AppTab("home", "Home", Icons.Rounded.Home)
    object Music : AppTab("music", "Music", BeamedMusicNoteIcon)
    object MyFiles : AppTab("my_files", "File", CleanFolderIcon)
    object Me : AppTab("me", "Me", Icons.Rounded.Person)
}

@Composable
fun MainScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf<AppTab>(AppTab.Home) }
    val isBottomSheetVisible by viewModel.isBottomSheetVisible.collectAsState()
    val sharedUrl by viewModel.sharedUrl.collectAsState()
    val allDownloads by viewModel.allDownloads.collectAsState()
    var showSplash by remember { mutableStateOf(true) }
    var permissionRequestedOnLaunch by remember { mutableStateOf(false) }

    val activeDownloadCount = remember(allDownloads) {
        allDownloads.count { it.status in listOf("QUEUED", "DOWNLOADING", "PAUSED", "MERGING") }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(sharedUrl, isBottomSheetVisible) {
        if (sharedUrl != null || isBottomSheetVisible) {
            showSplash = false
        }
    }

    LaunchedEffect(Unit) {
        delay(650)
        showSplash = false
    }

    LaunchedEffect(showSplash) {
        if (!showSplash && !permissionRequestedOnLaunch) {
            permissionRequestedOnLaunch = true
            val status = PermissionHelper.getPermissionStatus(context)
            if (!status.allGranted && status.missingPermissions.isNotEmpty()) {
                permissionLauncher.launch(status.missingPermissions.toTypedArray())
            }
        }
    }

    if (showSplash) {
        SplashScreen()
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(velo.background)
        ) {
            val bottomContentPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 86.dp

            CompositionLocalProvider(LocalBottomNavClearance provides bottomContentPadding) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (selectedTab) {
                        AppTab.Home -> {
                            HomeTabScreen(
                                viewModel = viewModel,
                                onNavigateToMyFiles = { selectedTab = AppTab.MyFiles },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        AppTab.Music -> {
                            MusicTabScreen(
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        AppTab.MyFiles -> {
                            DownloadManagerScreen(
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        AppTab.Me -> {
                            MeTabScreen(
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            val tabs = remember {
                listOf(AppTab.Home, AppTab.Music, AppTab.MyFiles, AppTab.Me)
            }
            val navItems = remember(activeDownloadCount) {
                tabs.map { tab ->
                    GlassNavItem(
                        route = tab.route,
                        title = tab.title,
                        icon = tab.icon,
                        badgeCount = if (tab == AppTab.MyFiles) activeDownloadCount else 0
                    )
                }
            }
            NeonGlassBottomBar(
                items = navItems,
                selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
                onSelectIndex = { idx -> selectedTab = tabs[idx] },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }

    if (isBottomSheetVisible) {
        FormatSelectionBottomSheet(
            viewModel = viewModel,
            onDismiss = { viewModel.setBottomSheetVisible(false) },
            onFormatSelected = {
                selectedTab = AppTab.MyFiles
            }
        )
    }
}

@Composable
fun SplashScreen() {
    val velo = LocalVeloColors.current
    var loadingProgress by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        val steps = 16
        for (i in 1..steps) {
            delay(30)
            loadingProgress = i.toFloat() / steps.toFloat()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BrandPlayOrbitLogo(modifier = Modifier.size(104.dp))

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Link to Video",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = velo.textPrimary
            )
            Text(
                text = "Downloader",
                style = MaterialTheme.typography.titleMedium,
                color = velo.textSecondary
            )

            Spacer(modifier = Modifier.height(32.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(velo.textPrimary.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(loadingProgress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(VeloPrimaryGradientBrush)
                )
            }
        }
    }
}
