package com.example.ui.screens

import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import java.io.File

@Composable
fun ActiveDownloadCard(
    download: DownloadEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val velo = LocalVeloColors.current
    val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)
    val isPaused = download.status == "PAUSED"
    val isMerging = download.status == "MERGING"
    val isQueued = download.status == "QUEUED"

    val statusColor = when (download.status) {
        "PAUSED" -> Color(0xFFE69128)
        "MERGING" -> velo.accentSecondary
        "QUEUED" -> velo.textSecondary
        else -> velo.accentPrimary
    }

    val statusText = when (download.status) {
        "PAUSED" -> "Paused"
        "MERGING" -> "Merging Audio"
        "QUEUED" -> "Queued"
        else -> "Downloading"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .testTag("active_download_card_${download.id}"),
        shape = RoundedCornerShape(18.dp),
        color = velo.card.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isShort -> Icons.Default.Bolt
                            isVideo -> Icons.Default.Videocam
                            else -> Icons.Default.MusicNote
                        },
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = download.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = velo.textPrimary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = download.formatLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = velo.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isMerging) {
                    IconButton(
                        onClick = { if (isPaused) onResume() else onPause() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(velo.elevated)
                            .testTag("pause_resume_button_${download.id}")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Resume download" else "Pause download",
                            tint = velo.accentPrimary
                        )
                    }
                }

                IconButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("cancel_button_${download.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel download",
                        tint = velo.error
                    )
                }
            }

            if (isMerging || (isQueued && download.progress == 0) || (download.totalSize <= 0L && download.progress == 0 && !isPaused)) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = statusColor,
                    trackColor = velo.elevated
                )
            } else {
                val progressFraction = (download.progress / 100f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(velo.elevated)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = if (isPaused) {
                                        listOf(Color(0xFFE69128), Color(0xFFFF8A65))
                                    } else {
                                        listOf(NeonPurpleDeep, NeonVioletBright, NeonMagentaBright)
                                    }
                                )
                            )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val downloadedText = if (download.downloadedSize > 0L) {
                    MediaMuxerHelper.formatByteSize(download.downloadedSize)
                } else {
                    "0 KB"
                }
                val totalText = if (download.totalSize > 0L) {
                    MediaMuxerHelper.formatByteSize(download.totalSize)
                } else {
                    "Measuring..."
                }

                Text(
                    text = "$downloadedText / $totalText (${download.progress}%)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor
                )

                val rightLabel = when {
                    isPaused -> "Paused • Resume ready"
                    download.speedText.isNotBlank() -> download.speedText
                    else -> ""
                }
                if (rightLabel.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PauseCircle else Icons.Default.Speed,
                            contentDescription = null,
                            tint = if (isPaused) Color(0xFFE69128) else velo.accentSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = rightLabel,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isPaused) Color(0xFFE69128) else velo.accentSecondary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompletedOrFailedDownloadCard(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onLongPress: () -> Unit = {},
    onHideToVault: () -> Unit = {},
    onOpenInGallery: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val velo = LocalVeloColors.current
    var expandedMenu by remember { mutableStateOf(false) }
    val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)
    val isFailed = download.status == "FAILED"
    val isCancelled = download.status == "CANCELLED"
    val isCompleted = download.status == "COMPLETED"

    val sizeBytes = remember(download.filePath, download.totalSize, download.downloadedSize) {
        val f = if (download.filePath.isNotBlank()) File(download.filePath) else null
        when {
            f != null && f.exists() && f.length() > 0L -> f.length()
            download.downloadedSize > 0L -> download.downloadedSize
            download.totalSize > 0L -> download.totalSize
            else -> 0L
        }
    }

    val borderColor = if (isFailed) velo.error.copy(alpha = 0.6f) else velo.border.copy(alpha = 0.55f)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                enabled = isCompleted,
                onClick = { onPlay() },
                onLongClick = { onLongPress() }
            )
            .testTag("download_item_card_${download.id}"),
        shape = RoundedCornerShape(18.dp),
        color = velo.card.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Thumbnail
            Box(
                modifier = Modifier.size(width = 76.dp, height = 58.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (!isVideo) {
                    VinylDisc(
                        modifier = Modifier
                            .size(50.dp)
                            .align(Alignment.CenterEnd)
                            .offset(x = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(width = if (isVideo) 76.dp else 58.dp, height = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(velo.elevated)
                        .border(0.8.dp, velo.border.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (download.thumbnailUrl.isNotEmpty()) {
                        AsyncImage(
                            model = download.thumbnailUrl,
                            contentDescription = "Media thumbnail",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                isShort -> Icons.Default.Bolt
                                isVideo -> Icons.Default.VideoLibrary
                                else -> Icons.Default.MusicNote
                            },
                            contentDescription = null,
                            tint = velo.accentPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    if (isCompleted) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            NeonMagentaBright.copy(alpha = 0.88f),
                                            NeonPurpleDeep.copy(alpha = 0.88f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (isShort) {
                        Surface(
                            color = NeonMagentaBright,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = "SHORT",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            // Title, Badges & Metadata
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = velo.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(5.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val badgeBg = when {
                        isFailed -> velo.error.copy(alpha = 0.16f)
                        isCancelled -> velo.elevated
                        isShort -> velo.accentPrimary.copy(alpha = 0.16f)
                        isVideo -> velo.accentSecondary.copy(alpha = 0.16f)
                        else -> velo.success.copy(alpha = 0.16f)
                    }
                    val badgeFg = when {
                        isFailed -> velo.error
                        isCancelled -> velo.textSecondary
                        isShort -> velo.accentPrimary
                        isVideo -> velo.accentSecondary
                        else -> velo.success
                    }
                    val badgeLabel = when {
                        isFailed -> "Failed"
                        isCancelled -> "Cancelled"
                        isShort -> "Shorts • Gallery"
                        isVideo -> "Gallery"
                        else -> "Music"
                    }

                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }

                    val ext = download.mimeType.substringAfter("/", if (isVideo) "MP4" else "M4A").uppercase()
                    val sizeText = if (sizeBytes > 0L) MediaMuxerHelper.formatByteSize(sizeBytes) else download.formatLabel
                    Text(
                        text = "$sizeText • $ext",
                        style = MaterialTheme.typography.labelSmall,
                        color = velo.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isFailed && download.errorMessage.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = download.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = velo.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isFailed || isCancelled) {
                    IconButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(velo.elevated)
                            .testTag("retry_button_${download.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Retry download",
                            tint = velo.accentPrimary
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { expandedMenu = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("more_options_${download.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "File options",
                            tint = velo.textSecondary
                        )
                    }

                    DropdownMenu(
                        expanded = expandedMenu,
                        onDismissRequest = { expandedMenu = false },
                        containerColor = velo.surface
                    ) {
                        if (isCompleted) {
                            DropdownMenuItem(
                                text = { Text("Play Full Screen", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = velo.accentPrimary) },
                                onClick = {
                                    expandedMenu = false
                                    onPlay()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Hide to Private Vault", fontWeight = FontWeight.Bold, color = NeonMagentaBright) },
                                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = NeonMagentaBright) },
                                onClick = {
                                    expandedMenu = false
                                    onHideToVault()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (isVideo) "Open in Gallery / Player" else "Open in Music Player",
                                        color = velo.textPrimary
                                    )
                                },
                                leadingIcon = { Icon(Icons.Default.OpenInNew, contentDescription = null, tint = velo.accentSecondary) },
                                onClick = {
                                    expandedMenu = false
                                    onOpenInGallery()
                                }
                            )
                            HorizontalDivider(color = velo.border.copy(alpha = 0.25f))
                        } else {
                            DropdownMenuItem(
                                text = { Text("Retry download", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, tint = velo.accentPrimary) },
                                onClick = {
                                    expandedMenu = false
                                    onRetry()
                                }
                            )
                            HorizontalDivider(color = velo.border.copy(alpha = 0.25f))
                        }
                        DropdownMenuItem(
                            text = { Text("Delete permanently", color = velo.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = velo.error) },
                            onClick = {
                                expandedMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VinylDisc(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val radius = size.width / 2f
        drawCircle(color = Color(0xFF1A0C30), radius = radius)
        for (i in 1..4) {
            drawCircle(
                color = NeonVioletBright.copy(alpha = 0.25f),
                radius = radius * (1f - (i * 0.15f)),
                style = Stroke(width = 1.dp.toPx())
            )
        }
        drawCircle(color = NeonMagentaBright, radius = radius * 0.34f)
    }
}

@Composable
fun InAppVideoPlayerDialog(
    mediaItem: DownloadEntity,
    onOpenInGallery: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val playableUri = remember(mediaItem.galleryUri, mediaItem.filePath) {
        when {
            mediaItem.galleryUri.startsWith("content://") -> Uri.parse(mediaItem.galleryUri)
            mediaItem.filePath.isNotBlank() && File(mediaItem.filePath).exists() -> Uri.fromFile(File(mediaItem.filePath))
            else -> null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (playableUri != null) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(playableUri)
                            setOnPreparedListener { mp ->
                                mp.isLooping = mediaItem.isShort
                                start()
                            }
                            setOnErrorListener { _, _, _ ->
                                Toast.makeText(context, "Unable to play inside app, try Open in Gallery", Toast.LENGTH_SHORT).show()
                                false
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .align(Alignment.Center)
                )
            } else {
                Text(
                    text = "Video file not found on device storage.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close fullscreen player",
                        tint = Color.White
                    )
                }

                Text(
                    text = mediaItem.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )

                TextButton(
                    onClick = onOpenInGallery,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = null,
                        tint = NeonMagentaBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Gallery", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun FloatingAudioPlayer(
    mediaItem: DownloadEntity,
    onClose: () -> Unit
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableStateOf(0) }
    var totalDuration by remember { mutableStateOf(1) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableStateOf(0f) }

    val mediaPlayer = remember { MediaPlayer() }
    val handler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(mediaItem.id) {
        try {
            val uri = when {
                mediaItem.galleryUri.startsWith("content://") -> Uri.parse(mediaItem.galleryUri)
                mediaItem.filePath.isNotBlank() && File(mediaItem.filePath).exists() -> Uri.fromFile(File(mediaItem.filePath))
                else -> null
            }
            if (uri != null) {
                mediaPlayer.reset()
                mediaPlayer.setDataSource(context, uri)
                mediaPlayer.prepare()
                totalDuration = if (mediaPlayer.duration > 0) mediaPlayer.duration else 1
                mediaPlayer.start()
                isPlaying = true
            } else {
                Toast.makeText(context, "Audio file not accessible", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Cannot play audio format", Toast.LENGTH_SHORT).show()
        }

        val runnable = object : Runnable {
            override fun run() {
                try {
                    if (mediaPlayer.isPlaying && !isDraggingSlider) {
                        currentPosition = mediaPlayer.currentPosition
                        sliderValue = (currentPosition.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                    }
                } catch (_: Exception) {
                }
                handler.postDelayed(this, 500)
            }
        }
        handler.post(runnable)

        onDispose {
            handler.removeCallbacksAndMessages(null)
            try {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            } catch (_: Exception) {
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        shape = RoundedCornerShape(22.dp),
        color = velo.surface.copy(alpha = 0.97f),
        border = BorderStroke(
            1.2.dp,
            Brush.horizontalGradient(listOf(NeonMagentaBright, velo.border, NeonPurpleDeep))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mediaItem.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = velo.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Now Playing • Audio",
                            style = MaterialTheme.typography.labelSmall,
                            color = velo.accentPrimary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (mediaPlayer.isPlaying) {
                                mediaPlayer.pause()
                                isPlaying = false
                            } else {
                                mediaPlayer.start()
                                isPlaying = true
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                            contentDescription = "Play or pause",
                            tint = velo.accentPrimary,
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close audio player",
                            tint = velo.textSecondary
                        )
                    }
                }
            }

            Slider(
                value = sliderValue,
                onValueChange = {
                    isDraggingSlider = true
                    sliderValue = it
                },
                onValueChangeFinished = {
                    val seekTo = (sliderValue * totalDuration).toInt()
                    mediaPlayer.seekTo(seekTo)
                    currentPosition = seekTo
                    isDraggingSlider = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = velo.accentPrimary,
                    activeTrackColor = velo.accentPrimary,
                    inactiveTrackColor = velo.elevated
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatMillisDuration(currentPosition),
                    style = MaterialTheme.typography.labelSmall,
                    color = velo.textSecondary
                )
                Text(
                    text = formatMillisDuration(totalDuration),
                    style = MaterialTheme.typography.labelSmall,
                    color = velo.textSecondary
                )
            }
        }
    }
}

private fun formatMillisDuration(millis: Int): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
