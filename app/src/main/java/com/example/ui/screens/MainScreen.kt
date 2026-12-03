package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.FormatSelectionBottomSheet
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBorder
import com.example.ui.theme.NeonVioletBright
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel
import kotlinx.coroutines.delay

sealed class AppTab(
    val route: String,
    val title: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
) {
    object Home : AppTab("home", "Home", Icons.Filled.Home, Icons.Outlined.Home)
    object Music : AppTab("music", "Music", Icons.Filled.MusicNote, Icons.Outlined.MusicNote)
    object MyFiles : AppTab("my_files", "File", Icons.Filled.Download, Icons.Outlined.Download)
    object Me : AppTab("me", "Me", Icons.Filled.Person, Icons.Outlined.Person)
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
        delay(1000)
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
            val bottomContentPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 88.dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomContentPadding)
            ) {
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

            NeonFloatingBottomBar(
                selectedTab = selectedTab,
                activeDownloadCount = activeDownloadCount,
                onSelectTab = { selectedTab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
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
private fun NeonFloatingBottomBar(
    selectedTab: AppTab,
    activeDownloadCount: Int,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val tabs = listOf(
        AppTab.Home,
        AppTab.Music,
        AppTab.MyFiles,
        AppTab.Me
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .shadow(
                elevation = if (velo.isDark) 20.dp else 14.dp,
                shape = RoundedCornerShape(34.dp),
                ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.55f else 0.25f),
                spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.55f else 0.25f)
            )
            .clip(RoundedCornerShape(34.dp))
            .background(velo.surface.copy(alpha = 0.96f))
            .border(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        NeonMagentaBright.copy(alpha = if (velo.isDark) 0.7f else 0.45f),
                        velo.border.copy(alpha = 0.6f),
                        NeonPurpleDeep.copy(alpha = if (velo.isDark) 0.7f else 0.45f)
                    )
                ),
                shape = RoundedCornerShape(34.dp)
            )
            .padding(4.dp)
            .testTag("bottom_nav_bar")
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val isSelected = selectedTab == tab
                val scale by animateFloatAsState(
                    targetValue = if (isSelected) 1.0f else 0.95f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "tab_scale_${tab.route}"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) Color.White else velo.textSecondary,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "tab_color_${tab.route}"
                )

                val itemModifier = if (isSelected) {
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .scale(scale)
                        .shadow(
                            elevation = 12.dp,
                            shape = RoundedCornerShape(30.dp),
                            ambientColor = NeonMagentaBright.copy(alpha = 0.7f),
                            spotColor = NeonMagentaBright.copy(alpha = 0.7f)
                        )
                        .clip(RoundedCornerShape(30.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    NeonMagentaBright,
                                    NeonVioletBright,
                                    NeonPurpleDeep
                                )
                            )
                        )
                        .border(
                            width = 0.8.dp,
                            color = Color.White.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(30.dp)
                        )
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .scale(scale)
                        .clip(RoundedCornerShape(30.dp))
                }

                Box(
                    modifier = itemModifier
                        .minimumInteractiveComponentSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = NeonMagentaBright),
                            onClick = { onSelectTab(tab) }
                        )
                        .testTag("nav_item_${tab.route}"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (tab == AppTab.MyFiles && activeDownloadCount > 0) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = NeonMagentaBright,
                                        contentColor = Color.White
                                    ) {
                                        Text("$activeDownloadCount")
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSelected) tab.activeIcon else tab.inactiveIcon,
                                    contentDescription = tab.title,
                                    tint = contentColor,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        } else {
                            Icon(
                                imageVector = if (isSelected) tab.activeIcon else tab.inactiveIcon,
                                contentDescription = tab.title,
                                tint = contentColor,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tab.title,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SplashScreen() {
    val velo = LocalVeloColors.current
    var loadingProgress by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        val steps = 20
        for (i in 1..steps) {
            delay(35)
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
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(NeonVioletBright, NeonMagentaBright)
                            )
                        )
                )
            }
        }
    }
}
