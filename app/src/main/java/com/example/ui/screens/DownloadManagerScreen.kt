package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.DownloadEntity
import com.example.util.MediaMuxerHelper
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadManagerScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allDownloads by viewModel.allDownloads.collectAsState()

    val categories = listOf("All", "Active", "Completed", "Video", "Music")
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

            val matchesCategory = when (selectedCategoryIndex) {
                1 -> isActive
                2 -> isCompleted
                3 -> isVideo
                4 -> isAudio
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
            .background(MaterialTheme.colorScheme.background)
            .testTag("download_manager_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top App Bar Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSearchActive) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .testTag("downloads_search_input"),
                        placeholder = { Text("Search downloads...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    isSearchActive = false
                                    searchQuery = ""
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close search")
                            }
                        },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Download Manager",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "${filteredDownloads.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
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
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            // Permission Banner when storage or notification permissions are missing
            if (!permissionSummary.allGranted) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Storage & Notification Access",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Allow permissions so downloads save to Gallery & show live progress.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                val req = permissionSummary.missingPermissions.toTypedArray()
                                if (req.isNotEmpty()) {
                                    permissionLauncher.launch(req)
                                } else {
                                    PermissionHelper.openAppSettings(context)
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("downloads_grant_permissions_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }

            // Category Filter Chips
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(categories) { index, title ->
                    val isSelected = selectedCategoryIndex == index
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedCategoryIndex = index },
                        label = {
                            Text(
                                text = title,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        leadingIcon = {
                            val icon = when (index) {
                                1 -> Icons.Default.Downloading
                                2 -> Icons.Default.CheckCircle
                                3 -> Icons.Default.Videocam
                                4 -> Icons.Default.MusicNote
                                else -> Icons.Default.Folder
                            }
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("downloads_filter_$title"),
                        shape = RoundedCornerShape(20.dp)
                    )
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
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "No downloads",
                            modifier = Modifier.size(72.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        )
                        Text(
                            text = "No downloads yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Paste any video or audio link on the Home tab to see real formats, real MB sizes, pause/resume controls, and direct Gallery saving.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = if (activeAudioPlayback != null) 136.dp else 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (activeItems.isNotEmpty()) {
                        item(key = "header_active") {
                            Text(
                                text = "Active & Paused (${activeItems.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )
                        }
                        items(activeItems, key = { "active_${it.id}" }) { download ->
                            ActiveDownloadCard(
                                download = download,
                                onPause = { viewModel.pauseDownload(download.id) },
                                onResume = { viewModel.resumeDownload(download.id) },
                                onCancel = { viewModel.cancelDownload(download.id) }
                            )
                        }
                    }

                    if (finishedItems.isNotEmpty()) {
                        item(key = "header_finished") {
                            Text(
                                text = "Completed & History (${finishedItems.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        items(finishedItems, key = { "done_${it.id}" }) { download ->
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

        // Floating Audio Player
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

        // Video Player Dialog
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

        // Clear All Confirmation
        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Clear All Downloads", fontWeight = FontWeight.Bold) },
                text = { Text("Are you sure you want to remove all downloads and saved media files?") },
                confirmButton = {
                    Button(
                        onClick = {
                            activeAudioPlayback = null
                            activeVideoPlayback = null
                            viewModel.clearAllDownloads()
                            showDeleteConfirm = false
                            Toast.makeText(context, "All downloads cleared", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Delete All")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}
