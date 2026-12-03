package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadManagerScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val allDownloads by viewModel.allDownloads.collectAsState()

    val categories = listOf("All", "Active", "Shorts", "Video", "Music", "Completed")
    var selectedCategoryIndex by remember { mutableStateOf(0) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var activeAudioPlayback by remember { mutableStateOf<DownloadEntity?>(null) }
    var activeVideoPlayback by remember { mutableStateOf<DownloadEntity?>(null) }

    var permissionSummary by remember { mutableStateOf(PermissionHelper.getPermissionStatus(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionSummary = PermissionHelper.getPermissionStatus(context)
        if (permissionSummary.allGranted) {
            Toast.makeText(context, "Storage & notification permissions granted", Toast.LENGTH_SHORT).show()
        }
    }

    val filteredDownloads = remember(allDownloads, selectedCategoryIndex, searchQuery) {
        allDownloads.filter { item ->
            val isActive = item.status in listOf("QUEUED", "DOWNLOADING", "PAUSED", "MERGING")
            val isCompleted = item.status == "COMPLETED"
            val isVideo = item.mediaType == "Video" || item.mimeType.startsWith("video/")
            val isAudio = item.mediaType == "Audio" || item.mimeType.startsWith("audio/")
            val isShort = (item.isShort || VideoStreamExtractor.isShortUrl(item.sourceUrl)) && isVideo

            val matchesCategory = when (selectedCategoryIndex) {
                1 -> isActive
                2 -> isShort
                3 -> isVideo
                4 -> isAudio
                5 -> isCompleted
                else -> true
            }
            val matchesSearch = if (searchQuery.isBlank()) {
                true
            } else {
                item.title.contains(searchQuery, ignoreCase = true) ||
                    item.formatLabel.contains(searchQuery, ignoreCase = true)
            }
            matchesCategory && matchesSearch
        }
    }

    val activeItems = remember(filteredDownloads) {
        filteredDownloads.filter { it.status in listOf("QUEUED", "DOWNLOADING", "PAUSED", "MERGING") }
    }
    val finishedItems = remember(filteredDownloads) {
        filteredDownloads.filter { it.status !in listOf("QUEUED", "DOWNLOADING", "PAUSED", "MERGING") }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("download_manager_screen")
    ) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Seamless Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSearchActive) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(velo.card.copy(alpha = 0.94f))
                            .border(
                                width = 1.2.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(velo.border, NeonMagentaBright)
                                ),
                                shape = RoundedCornerShape(26.dp)
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = velo.accentPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search downloads...",
                                        color = velo.textSecondary.copy(alpha = 0.8f),
                                        fontSize = 14.sp
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = velo.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(NeonMagentaBright),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("downloads_search_input")
                                )
                            }
                            IconButton(
                                onClick = {
                                    isSearchActive = false
                                    searchQuery = ""
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close search",
                                    tint = velo.textSecondary
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Download Manager",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(listOf(NeonMagentaBright, NeonPurpleDeep))
                                )
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${filteredDownloads.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { isSearchActive = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("downloads_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search downloads",
                                tint = velo.textPrimary
                            )
                        }
                        if (allDownloads.isNotEmpty()) {
                            IconButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("downloads_clear_all_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = "Clear all downloads",
                                    tint = velo.error
                                )
                            }
                        }
                    }
                }
            }

            // Permission Banner when storage or notification permissions are missing
            if (!permissionSummary.allGranted) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = velo.card.copy(alpha = 0.94f),
                    border = BorderStroke(
                        1.dp,
                        Brush.horizontalGradient(listOf(NeonMagentaBright.copy(alpha = 0.7f), velo.border))
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(velo.accentPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = velo.accentPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Storage & Notification Access",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = velo.textPrimary
                            )
                            Text(
                                text = "Allow permissions so downloads save to Gallery & show live progress.",
                                style = MaterialTheme.typography.labelSmall,
                                color = velo.textSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(NeonMagentaBright, NeonPurpleDeep))
                                )
                                .clickable {
                                    val req = permissionSummary.missingPermissions.toTypedArray()
                                    if (req.isNotEmpty()) {
                                        permissionLauncher.launch(req)
                                    } else {
                                        PermissionHelper.openAppSettings(context)
                                    }
                                }
                                .padding(horizontal = 16.dp)
                                .testTag("downloads_grant_permissions_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Allow",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            // Neon Pill Category Filter Chips (All, Active, Shorts, Video, Music, Completed)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(categories) { index, title ->
                    val isSelected = selectedCategoryIndex == index
                    val chipScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.02f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "chip_scale_$title"
                    )
                    val icon = when (index) {
                        1 -> Icons.Default.Downloading
                        2 -> Icons.Default.Bolt
                        3 -> Icons.Default.Videocam
                        4 -> Icons.Default.MusicNote
                        5 -> Icons.Default.CheckCircle
                        else -> Icons.Default.Download
                    }

                    val chipModifier = if (isSelected) {
                        Modifier
                            .scale(chipScale)
                            .heightIn(min = 48.dp)
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(24.dp),
                                ambientColor = NeonMagentaBright.copy(alpha = 0.65f),
                                spotColor = NeonMagentaBright.copy(alpha = 0.65f)
                            )
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(NeonMagentaBright, NeonVioletBright, NeonPurpleDeep)
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(24.dp))
                    } else {
                        Modifier
                            .scale(chipScale)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(velo.card.copy(alpha = 0.92f))
                            .border(1.dp, velo.border.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                    }

                    Box(
                        modifier = chipModifier
                            .clickable { selectedCategoryIndex = index }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("downloads_filter_$title"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (isSelected) Color.White else velo.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = title,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else velo.textSecondary
                            )
                        }
                    }
                }
            }

            if (filteredDownloads.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(32.dp)
                    ) {
                        val isShortsTab = selectedCategoryIndex == 2
                        Box(
                            modifier = Modifier
                                .size(86.dp)
                                .shadow(
                                    elevation = 14.dp,
                                    shape = CircleShape,
                                    ambientColor = NeonVioletBright.copy(alpha = 0.4f),
                                    spotColor = NeonMagentaBright.copy(alpha = 0.4f)
                                )
                                .clip(CircleShape)
                                .background(velo.card)
                                .border(
                                    1.2.dp,
                                    Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep)),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isShortsTab) Icons.Default.Bolt else Icons.Default.Download,
                                contentDescription = "No downloads",
                                modifier = Modifier.size(42.dp),
                                tint = velo.accentPrimary
                            )
                        }
                        Text(
                            text = if (isShortsTab) "No downloaded Shorts yet" else "No downloads yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = if (isShortsTab) {
                                "Paste any YouTube Shorts, Reels, or TikTok link on Home to download vertical Shorts directly to Gallery."
                            } else {
                                "Paste any video or audio link on the Home tab to see real formats, real MB sizes, pause/resume controls, and direct Gallery saving."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = velo.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = if (activeAudioPlayback != null) 144.dp else 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeItems.isNotEmpty()) {
                        item(key = "header_active") {
                            Text(
                                text = "Active & Paused (${activeItems.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = velo.accentPrimary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )
                        }
                        items(activeItems, key = { "active_${it.id}" }) { download ->
                            Box(modifier = Modifier.animateItem()) {
                                ActiveDownloadCard(
                                    download = download,
                                    onPause = { viewModel.pauseDownload(download.id) },
                                    onResume = { viewModel.resumeDownload(download.id) },
                                    onCancel = { viewModel.cancelDownload(download.id) }
                                )
                            }
                        }
                    }

                    if (finishedItems.isNotEmpty()) {
                        item(key = "header_finished") {
                            Text(
                                text = "Completed & History (${finishedItems.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = velo.textSecondary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        items(finishedItems, key = { "done_${it.id}" }) { download ->
                            Box(modifier = Modifier.animateItem()) {
                                CompletedOrFailedDownloadCard(
                                    download = download,
                                    onPlay = {
                                        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
                                        if (isVideo) {
                                            activeAudioPlayback = null
                                            activeVideoPlayback = download
                                        } else {
                                            activeVideoPlayback = null
                                            activeAudioPlayback = download
                                        }
                                    },
                                    onOpenInGallery = {
                                        val opened = MediaMuxerHelper.openInExternalPlayerOrGallery(
                                            context = context,
                                            galleryUri = download.galleryUri,
                                            filePath = download.filePath,
                                            mimeType = download.mimeType
                                        )
                                        if (!opened) {
                                            Toast.makeText(context, "No external app found to open this file", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onRetry = { viewModel.retryDownload(download.id) },
                                    onDelete = {
                                        if (activeAudioPlayback?.id == download.id) activeAudioPlayback = null
                                        if (activeVideoPlayback?.id == download.id) activeVideoPlayback = null
                                        viewModel.deleteDownload(download)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = activeAudioPlayback != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            activeAudioPlayback?.let { audioItem ->
                FloatingAudioPlayer(
                    mediaItem = audioItem,
                    onClose = { activeAudioPlayback = null }
                )
            }
        }

        activeVideoPlayback?.let { videoItem ->
            InAppVideoPlayerDialog(
                mediaItem = videoItem,
                onOpenInGallery = {
                    MediaMuxerHelper.openInExternalPlayerOrGallery(
                        context = context,
                        galleryUri = videoItem.galleryUri,
                        filePath = videoItem.filePath,
                        mimeType = videoItem.mimeType
                    )
                },
                onDismiss = { activeVideoPlayback = null }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = velo.surface,
                title = { Text("Clear All Downloads", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                text = {
                    Text(
                        "Are you sure you want to remove all downloads and saved media files?",
                        color = velo.textSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            activeAudioPlayback = null
                            activeVideoPlayback = null
                            viewModel.clearAllDownloads()
                            showDeleteConfirm = false
                            Toast.makeText(context, "All downloads cleared", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = velo.error)
                    ) {
                        Text("Delete All", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel", color = velo.textSecondary)
                    }
                }
            )
        }
    }
}
