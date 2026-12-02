package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.FormatSelectionBottomSheet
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
    object MyFiles : AppTab("my_files", "My Files", Icons.Filled.FileDownload, Icons.Outlined.FileDownload)
    object Me : AppTab("me", "Me", Icons.Filled.Person, Icons.Outlined.Person)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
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
    ) {
        // Permissions handled cleanly in PermissionHelper checks across screens
    }

    // If an external intent is received, bypass splash immediately
    LaunchedEffect(sharedUrl, isBottomSheetVisible) {
        if (sharedUrl != null || isBottomSheetVisible) {
            showSplash = false
        }
    }

    // Splash timeout of 1.5 seconds for cold start
    LaunchedEffect(Unit) {
        delay(1500)
        showSplash = false
    }

    // Request storage & notification runtime permissions right after splash dismisses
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
        Scaffold(
            modifier = modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    modifier = Modifier.testTag("bottom_nav_bar")
                ) {
                    val tabs = listOf(
                        AppTab.Home,
                        AppTab.Music,
                        AppTab.MyFiles,
                        AppTab.Me
                    )
                    tabs.forEach { tab ->
                        val isSelected = selectedTab == tab
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { selectedTab = tab },
                            icon = {
                                if (tab == AppTab.MyFiles && activeDownloadCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text("$activeDownloadCount")
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) tab.activeIcon else tab.inactiveIcon,
                                            contentDescription = tab.title
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = if (isSelected) tab.activeIcon else tab.inactiveIcon,
                                        contentDescription = tab.title
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = tab.title,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            modifier = Modifier.testTag("nav_item_${tab.route}")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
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
    var loadingProgress by remember { mutableStateOf(0f) }

    val infiniteTransition = rememberInfiniteTransition(label = "disc_spin")
    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin_angle"
    )

    LaunchedEffect(Unit) {
        val steps = 30
        for (i in 1..steps) {
            delay(35)
            loadingProgress = i.toFloat() / steps.toFloat()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Box(
            modifier = Modifier.size(300.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 160.dp, height = 260.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFFFFF0F2))
                    .border(5.dp, Color(0xFF263238), RoundedCornerShape(24.dp))
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 72.dp)
                        .size(width = 124.dp, height = 30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(Color.White)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = Color(0xFFE57373),
                        modifier = Modifier
                            .size(16.dp)
                            .align(Alignment.CenterEnd)
                            .padding(end = 6.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, Color(0xFFECEFF1), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Velo",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0084FF)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDownward,
                                contentDescription = null,
                                tint = Color(0xFF0084FF),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 48.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFFECEFF1))
                        .align(Alignment.CenterStart)
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth(loadingProgress)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFF90CAF9), Color(0xFF0084FF))
                            )
                        )
                        .align(Alignment.CenterStart)
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(20.dp)
                        .rotate(rotationAngle)
                        .background(Color(0xFF263238), CircleShape)
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(Color(0xFF0084FF), CircleShape)
                    )
                }
            }

            Text(
                text = "Starting up...",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray,
                fontWeight = FontWeight.SemiBold
            )
        }

        Row(
            modifier = Modifier.padding(bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF0084FF)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowDownward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = "Velo",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = Color(0xFF212121)
            )
        }
    }
}
