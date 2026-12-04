package com.example.ui.screens

import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.components.VeloNeonButton
import com.example.ui.components.VeloNeonIconButton
import com.example.ui.components.VeloPrimaryGradientBrush
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
            .shadow(
                elevation = if (velo.isDark) 12.dp else 7.dp,
                shape = RoundedCornerShape(18.dp),
                ambientColor = statusColor.copy(alpha = if (velo.isDark) 0.36f else 0.18f),
                spotColor = statusColor.copy(alpha = if (velo.isDark) 0.36f else 0.18f)
            )
            .testTag("active_download_card_${download.id}"),
        shape = RoundedCornerShape(18.dp),
        color = velo.card.copy(alpha = if (velo.isDark) 0.94f else 0.98f),
        border = BorderStroke(
            width = 1.2.dp,
            brush = if (isPaused) {
                Brush.horizontalGradient(listOf(statusColor.copy(alpha = 0.7f), velo.border.copy(alpha = 0.5f)))
            } else {
                VeloPrimaryGradientBrush
            }
        )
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
                    VeloNeonIconButton(
                        icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPaused) "Resume download" else "Pause download",
                        onClick = { if (isPaused) onResume() else onPause() },
                        size = 40.dp,
                        iconSize = 20.dp,
                        filled = true,
                        modifier = Modifier.testTag("pause_resume_button_${download.id}")
                    )
                }

                VeloNeonIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Cancel download",
                    onClick = onCancel,
                    size = 40.dp,
                    iconSize = 18.dp,
                    isDanger = true,
                    filled = false,
                    modifier = Modifier.testTag("cancel_button_${download.id}")
                )
            }

            if (isMerging || (isQueued && download.progress == 0) || (download.totalSize <= 0L && download.progress == 0 && !isPaused)) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = NeonMagentaBright,
                    trackColor = velo.elevated
                )
            } else {
                val targetFraction = (download.progress / 100f).coerceIn(0f, 1f)
                val animatedFraction by animateFloatAsState(
                    targetValue = targetFraction,
                    animationSpec = tween(durationMillis = 220),
                    label = "dl_progress_${download.id}"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(velo.elevated)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (isPaused) {
                                    Brush.horizontalGradient(listOf(Color(0xFFE69128), Color(0xFFFF8A65)))
                                } else {
                                    VeloPrimaryGradientBrush
                                }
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
    onSaveToGallery: () -> Unit = {},
    onRename: () -> Unit = {},
    onShare: () -> Unit = {},
    onDurationResolved: (String) -> Unit = {},
    onOpenInGallery: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    var expandedMenu by remember { mutableStateOf(false) }

    val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)
    val isFailed = download.status == "FAILED"
    val isCancelled = download.status == "CANCELLED"
    val isCompleted = download.status == "COMPLETED"
    val isInGallery = remember(download.galleryUri) {
        MediaMuxerHelper.isSavedInPublicMediaStore(download.galleryUri)
    }

    val extLower = remember(download.filePath, download.mimeType, isVideo) {
        val fromPath = download.filePath.substringAfterLast(".", "").lowercase()
        when {
            fromPath in listOf("mp4", "mkv", "webm", "mov", "3gp", "mp3", "m4a", "opus", "ogg", "wav", "flac") -> fromPath
            download.mimeType.contains("webm", ignoreCase = true) -> "webm"
            download.mimeType.contains("mpeg", ignoreCase = true) -> "mp3"
            download.mimeType.contains("ogg", ignoreCase = true) -> "ogg"
            download.mimeType.contains("mp4", ignoreCase = true) -> if (isVideo) "mp4" else "m4a"
            else -> if (isVideo) "mp4" else "m4a"
        }
    }

    val displayFileName = remember(download.title, extLower) {
        val base = download.title.trim().ifBlank { "Downloaded File" }
        val knownExts = listOf(".mp4", ".mkv", ".webm", ".mov", ".mp3", ".m4a", ".opus", ".ogg", ".wav", ".flac")
        if (knownExts.any { base.endsWith(it, ignoreCase = true) }) base else "$base.$extLower"
    }

    // Resolve accurate real byte size asynchronously from File or ContentResolver
    var resolvedSizeBytes by remember(download.id, download.filePath, download.galleryUri, download.totalSize, download.downloadedSize) {
        val initial = when {
            download.downloadedSize > 0L -> download.downloadedSize
            download.totalSize > 0L -> download.totalSize
            else -> 0L
        }
        mutableLongStateOf(initial)
    }
    LaunchedEffect(download.id, download.filePath, download.galleryUri, isCompleted) {
        if (isCompleted) {
            val actual = withContext(Dispatchers.IO) {
                MediaMuxerHelper.resolveActualFileSize(
                    context = context,
                    galleryUri = download.galleryUri,
                    filePath = download.filePath,
                    fallbackBytes = resolvedSizeBytes
                )
            }
            if (actual > 0L) resolvedSizeBytes = actual
        }
    }

    // Resolve real duration asynchronously via MediaMetadataRetriever if missing or "--:--"
    var resolvedDuration by remember(download.id, download.duration) {
        val clean = download.duration.trim().takeIf { it.isNotBlank() && it != "--:--" && it != "00:00" }
        mutableStateOf(clean)
    }
    LaunchedEffect(download.id, download.filePath, download.galleryUri, isCompleted) {
        if (isCompleted && resolvedDuration == null) {
            val extracted = withContext(Dispatchers.IO) {
                MediaMuxerHelper.extractFormattedDuration(
                    context = context,
                    galleryUri = download.galleryUri,
                    filePath = download.filePath
                )
            }
            if (!extracted.isNullOrBlank()) {
                resolvedDuration = extracted
                onDurationResolved(extracted)
            }
        }
    }

    // Extract local video frame thumbnail if thumbnailUrl is missing (e.g., direct Chrome MP4 links)
    var localFrameBitmap by remember(download.id, download.thumbnailUrl) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(download.id, download.thumbnailUrl, download.filePath, download.galleryUri, isCompleted, isVideo) {
        if (isCompleted && isVideo && download.thumbnailUrl.isBlank() && localFrameBitmap == null) {
            localFrameBitmap = withContext(Dispatchers.IO) {
                MediaMuxerHelper.extractVideoFrameBitmap(
                    context = context,
                    galleryUri = download.galleryUri,
                    filePath = download.filePath
                )
            }
        }
    }

    val cardShape = RoundedCornerShape(18.dp)
    val borderBrush = if (isFailed) {
        Brush.horizontalGradient(listOf(velo.error.copy(alpha = 0.78f), velo.error.copy(alpha = 0.42f)))
    } else {
        Brush.horizontalGradient(
            listOf(
                Color(0xFFC85CFF).copy(alpha = if (velo.isDark) 0.85f else 0.55f),
                Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.70f else 0.42f),
                Color(0xFFE56BFF).copy(alpha = if (velo.isDark) 0.82f else 0.52f),
                Color(0xFF8C33FF).copy(alpha = if (velo.isDark) 0.78f else 0.48f)
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (velo.isDark) 10.dp else 5.dp,
                shape = cardShape,
                ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.34f else 0.14f),
                spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.30f else 0.14f)
            )
            .clip(cardShape)
            .background(
                if (velo.isDark) {
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFF130728).copy(alpha = 0.94f),
                            Color(0xFF0A0318).copy(alpha = 0.96f),
                            Color(0xFF14072A).copy(alpha = 0.94f)
                        )
                    )
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            velo.card.copy(alpha = 0.98f),
                            velo.elevated.copy(alpha = 0.94f)
                        )
                    )
                }
            )
            .border(width = 1.2.dp, brush = borderBrush, shape = cardShape)
            .drawBehind {
                // Soft top specular light glint matching reference cards
                if (velo.isDark && !isFailed) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color(0xFFF5B8FF).copy(alpha = 0.38f),
                                Color.Transparent
                            ),
                            startX = size.width * 0.45f,
                            endX = size.width * 0.92f
                        ),
                        start = Offset(size.width * 0.45f, 1.dp.toPx()),
                        end = Offset(size.width * 0.92f, 1.dp.toPx()),
                        strokeWidth = 1.1.dp.toPx()
                    )
                }
            }
            .combinedClickable(
                enabled = isCompleted,
                onClick = onPlay,
                onLongClick = onLongPress
            )
            .padding(start = 7.dp, end = 4.dp, top = 7.dp, bottom = 7.dp)
            .testTag("download_item_card_${download.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left rounded video/audio thumbnail matching reference proportions
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 58.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(velo.elevated)
                    .border(
                        width = 0.9.dp,
                        color = Color(0xFFB366FF).copy(alpha = 0.55f),
                        shape = RoundedCornerShape(11.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    download.thumbnailUrl.isNotEmpty() -> {
                        AsyncImage(
                            model = download.thumbnailUrl,
                            contentDescription = "Thumbnail for $displayFileName",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    localFrameBitmap != null -> {
                        Image(
                            bitmap = localFrameBitmap!!.asImageBitmap(),
                            contentDescription = "Thumbnail for $displayFileName",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF331166), Color(0xFF14062E))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    isShort -> Icons.Rounded.Bolt
                                    isVideo -> Icons.Rounded.Videocam
                                    else -> Icons.Rounded.MusicNote
                                },
                                contentDescription = null,
                                tint = NeonMagentaBright,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }

                if (isShort) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(NeonMagentaBright.copy(alpha = 0.92f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "SHORT",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                }
            }

            // Middle: filename + real size & duration row
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = displayFileName,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = velo.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isFailed || isCancelled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = if (isFailed) velo.error.copy(alpha = 0.18f) else velo.elevated,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (isFailed) "Failed" else "Cancelled",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isFailed) velo.error else velo.textSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (isFailed && download.errorMessage.isNotBlank()) {
                            Text(
                                text = download.errorMessage,
                                fontSize = 11.sp,
                                color = velo.error.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color(0xFFD2C6EC).copy(alpha = if (velo.isDark) 0.92f else 0.78f),
                            modifier = Modifier.size(16.dp)
                        )
                        val sizeStr = if (resolvedSizeBytes > 0L) {
                            MediaMuxerHelper.formatByteSize(resolvedSizeBytes)
                        } else {
                            download.formatLabel.substringBefore(" ")
                        }
                        val metaText = buildList {
                            add(sizeStr)
                            resolvedDuration?.let { add(it) }
                            if (!isInGallery) add("App")
                        }.joinToString("  •  ")
                        Text(
                            text = metaText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            color = velo.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Right: Circular neon-ring Play button (or Retry) + Three-dot menu
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                if (isCompleted) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            NeonMagentaBright.copy(alpha = if (velo.isDark) 0.45f else 0.22f),
                                            Color.Transparent
                                        ),
                                        radius = size.minDimension * 0.78f
                                    )
                                )
                            }
                            .clip(CircleShape)
                            .background(
                                if (velo.isDark) Color(0xFF1B0936).copy(alpha = 0.9f)
                                else velo.surface
                            )
                            .border(
                                width = 1.8.dp,
                                brush = Brush.linearGradient(
                                    listOf(Color(0xFFFF46FA), Color(0xFFA82EFF), Color(0xFFFF38F8))
                                ),
                                shape = CircleShape
                            )
                            .clickable(onClick = onPlay)
                            .testTag("play_button_${download.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play $displayFileName",
                            tint = if (velo.isDark) Color.White else NeonPurpleDeep,
                            modifier = Modifier
                                .size(22.dp)
                                .offset(x = 1.dp)
                        )
                    }
                } else {
                    VeloNeonIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Retry download",
                        onClick = onRetry,
                        size = 40.dp,
                        iconSize = 20.dp,
                        filled = true,
                        modifier = Modifier.testTag("retry_button_${download.id}")
                    )
                }

                Box {
                    IconButton(
                        onClick = { expandedMenu = true },
                        modifier = Modifier
                            .size(36.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("more_options_${download.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Options for $displayFileName",
                            tint = velo.textPrimary.copy(alpha = 0.9f),
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = expandedMenu,
                        onDismissRequest = { expandedMenu = false },
                        containerColor = velo.surface
                    ) {
                        if (isCompleted) {
                            DropdownMenuItem(
                                text = { Text("Play", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = velo.accentPrimary) },
                                onClick = {
                                    expandedMenu = false
                                    onPlay()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (isVideo) "Open with Player" else "Open in Music App",
                                        color = velo.textPrimary
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, tint = velo.accentSecondary) },
                                onClick = {
                                    expandedMenu = false
                                    onOpenInGallery()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share", color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Share, null, tint = velo.accentSecondary) },
                                onClick = {
                                    expandedMenu = false
                                    onShare()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rename", color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null, tint = velo.textPrimary) },
                                onClick = {
                                    expandedMenu = false
                                    onRename()
                                }
                            )
                            if (!isInGallery) {
                                DropdownMenuItem(
                                    text = { Text("Save to Gallery", fontWeight = FontWeight.Bold, color = velo.success) },
                                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null, tint = velo.success) },
                                    onClick = {
                                        expandedMenu = false
                                        onSaveToGallery()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Hide to Private Vault", fontWeight = FontWeight.Bold, color = NeonMagentaBright) },
                                leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = NeonMagentaBright) },
                                onClick = {
                                    expandedMenu = false
                                    onHideToVault()
                                }
                            )
                            HorizontalDivider(color = velo.border.copy(alpha = 0.25f))
                        } else {
                            DropdownMenuItem(
                                text = { Text("Retry Download", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = velo.accentPrimary) },
                                onClick = {
                                    expandedMenu = false
                                    onRetry()
                                }
                            )
                            HorizontalDivider(color = velo.border.copy(alpha = 0.25f))
                        }
                        DropdownMenuItem(
                            text = { Text("Delete Permanently", color = velo.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = velo.error) },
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

                if (!mediaItem.isPrivate) {
                    val isInGallery = remember(mediaItem.galleryUri) {
                        MediaMuxerHelper.isSavedInPublicMediaStore(mediaItem.galleryUri)
                    }
                    VeloNeonButton(
                        text = if (isInGallery) "Gallery" else "Open",
                        icon = Icons.Default.OpenInNew,
                        onClick = onOpenInGallery,
                        minHeight = 48.dp,
                        fontSize = 13.sp,
                        horizontalPadding = 14.dp,
                        glowElevation = 10.dp
                    )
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
    var isPrepared by remember(mediaItem.id) { mutableStateOf(false) }
    var isPlaying by remember(mediaItem.id) { mutableStateOf(false) }
    var playbackError by remember(mediaItem.id) { mutableStateOf<String?>(null) }
    var currentPosition by remember(mediaItem.id) { mutableStateOf(0) }
    var totalDuration by remember(mediaItem.id) { mutableStateOf(1) }
    var isDraggingSlider by remember(mediaItem.id) { mutableStateOf(false) }
    var sliderValue by remember(mediaItem.id) { mutableStateOf(0f) }

    val mediaPlayer = remember(mediaItem.id) { MediaPlayer() }
    val handler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(mediaItem.id, mediaItem.galleryUri, mediaItem.filePath) {
        var activePfd: ParcelFileDescriptor? = null
        var isDisposed = false

        fun tryBindDataSource(): Boolean {
            val contentUri = if (mediaItem.galleryUri.startsWith("content://")) {
                runCatching { Uri.parse(mediaItem.galleryUri) }.getOrNull()
            } else null

            // Stage 1: Content URI directly
            if (contentUri != null) {
                val ok = runCatching {
                    mediaPlayer.reset()
                    mediaPlayer.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    mediaPlayer.setDataSource(context, contentUri)
                }.isSuccess
                if (ok) return true

                // Stage 2: ParcelFileDescriptor fallback
                val pfdOk = runCatching {
                    activePfd?.close()
                    activePfd = context.contentResolver.openFileDescriptor(contentUri, "r")
                    val fd = activePfd?.fileDescriptor ?: error("Null FD")
                    mediaPlayer.reset()
                    mediaPlayer.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    mediaPlayer.setDataSource(fd)
                }.isSuccess
                if (pfdOk) return true
            }

            // Stage 3: Direct file path fallback
            val file = if (mediaItem.filePath.isNotBlank()) File(mediaItem.filePath) else null
            if (file != null && file.exists() && file.canRead() && file.length() > 0L) {
                val fileOk = runCatching {
                    mediaPlayer.reset()
                    mediaPlayer.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    mediaPlayer.setDataSource(file.absolutePath)
                }.isSuccess
                if (fileOk) return true
            }

            return false
        }

        if (tryBindDataSource()) {
            mediaPlayer.setOnPreparedListener { mp ->
                if (!isDisposed) {
                    isPrepared = true
                    playbackError = null
                    totalDuration = if (mp.duration > 0) mp.duration else 1
                    runCatching {
                        mp.start()
                        isPlaying = true
                    }
                }
            }
            mediaPlayer.setOnCompletionListener {
                if (!isDisposed) {
                    isPlaying = false
                    currentPosition = 0
                    sliderValue = 0f
                }
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                if (!isDisposed) {
                    isPrepared = false
                    isPlaying = false
                    playbackError = "Unsupported audio codec — try external player"
                }
                true
            }
            runCatching {
                mediaPlayer.prepareAsync()
            }.onFailure {
                isPrepared = false
                isPlaying = false
                playbackError = "Could not load audio file"
            }
        } else {
            playbackError = "Audio file not accessible on device"
        }

        val runnable = object : Runnable {
            override fun run() {
                if (!isDisposed && isPrepared && !isDraggingSlider) {
                    runCatching {
                        if (mediaPlayer.isPlaying) {
                            currentPosition = mediaPlayer.currentPosition
                            sliderValue = (currentPosition.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                        }
                    }
                }
                if (!isDisposed) {
                    handler.postDelayed(this, 400)
                }
            }
        }
        handler.post(runnable)

        onDispose {
            isDisposed = true
            isPrepared = false
            handler.removeCallbacksAndMessages(null)
            runCatching {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
            }
            runCatching { mediaPlayer.release() }
            runCatching { activePfd?.close() }
        }
    }

    val shape = RoundedCornerShape(24.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .shadow(
                elevation = if (velo.isDark) 18.dp else 12.dp,
                shape = shape,
                ambientColor = NeonMagentaBright.copy(alpha = 0.45f),
                spotColor = NeonVioletBright.copy(alpha = 0.45f)
            ),
        shape = shape,
        color = velo.surface.copy(alpha = 0.97f),
        border = BorderStroke(1.3.dp, VeloPrimaryGradientBrush)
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
                            .background(VeloPrimaryGradientBrush),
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
                            text = when {
                                playbackError != null -> playbackError ?: ""
                                !isPrepared -> "Loading audio..."
                                isPlaying -> "Now Playing • Audio"
                                else -> "Paused • Audio"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (playbackError != null) velo.error else velo.accentPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (playbackError != null) {
                        VeloNeonButton(
                            text = "Open",
                            icon = Icons.Default.OpenInNew,
                            minHeight = 40.dp,
                            fontSize = 12.sp,
                            horizontalPadding = 12.dp,
                            glowElevation = 8.dp,
                            onClick = {
                                val ok = MediaMuxerHelper.openInExternalPlayerOrGallery(
                                    context = context,
                                    galleryUri = mediaItem.galleryUri,
                                    filePath = mediaItem.filePath,
                                    mimeType = mediaItem.mimeType
                                )
                                if (!ok) {
                                    Toast.makeText(context, "No external audio app found", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    } else {
                        VeloNeonIconButton(
                            icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause audio" else "Play audio",
                            size = 42.dp,
                            iconSize = 22.dp,
                            filled = true,
                            onClick = {
                                if (!isPrepared) return@VeloNeonIconButton
                                runCatching {
                                    if (mediaPlayer.isPlaying) {
                                        mediaPlayer.pause()
                                        isPlaying = false
                                    } else {
                                        mediaPlayer.start()
                                        isPlaying = true
                                    }
                                }
                            }
                        )
                    }

                    VeloNeonIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close audio player",
                        size = 40.dp,
                        iconSize = 18.dp,
                        filled = false,
                        onClick = onClose
                    )
                }
            }

            if (playbackError == null) {
                Slider(
                    value = sliderValue,
                    enabled = isPrepared,
                    onValueChange = {
                        isDraggingSlider = true
                        sliderValue = it
                    },
                    onValueChangeFinished = {
                        if (isPrepared) {
                            val seekTo = (sliderValue * totalDuration).toInt()
                            runCatching {
                                mediaPlayer.seekTo(seekTo)
                                currentPosition = seekTo
                            }
                        }
                        isDraggingSlider = false
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = NeonMagentaBright,
                        activeTrackColor = NeonMagentaBright,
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
}

private fun formatMillisDuration(millis: Int): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
