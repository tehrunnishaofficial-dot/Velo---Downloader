package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.network.MediaFormatOption
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.viewmodel.DownloadViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatSelectionBottomSheet(
    viewModel: DownloadViewModel,
    onDismiss: () -> Unit,
    onFormatSelected: () -> Unit
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val metadata by viewModel.parsedVideoMetadata.collectAsState()
    val isLoading by viewModel.isLoadingStreamDetails.collectAsState()
    val metadataError by viewModel.metadataError.collectAsState()
    val autoSaveToGallery by viewModel.autoSaveToGallery.collectAsState()
    var hasSelectedFormat by remember(metadata?.sourceUrl) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = velo.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 44.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(listOf(NeonMagentaBright, NeonVioletBright))
                    )
            )
        },
        modifier = Modifier.testTag("format_selection_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Select Download Quality",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close quality selector",
                        tint = velo.textSecondary
                    )
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                color = velo.accentPrimary,
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = "Extracting real stream formats & file sizes...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = velo.textSecondary
                            )
                        }
                    }
                }

                metadataError != null -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = velo.card,
                        border = BorderStroke(1.dp, velo.error.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Extraction error",
                                tint = velo.error,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Unable to Extract Real Streams",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = velo.textPrimary
                            )
                            Text(
                                text = metadataError ?: "Unknown error",
                                style = MaterialTheme.typography.bodySmall,
                                color = velo.textSecondary
                            )
                            VeloNeonButton(
                                text = "Retry Link Analysis",
                                icon = Icons.Default.Refresh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("retry_extract_button"),
                                onClick = { viewModel.retryLastAnalysis() }
                            )
                        }
                    }
                }

                metadata != null -> {
                    val data = metadata!!

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = velo.card,
                        border = BorderStroke(1.dp, velo.border.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 84.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(velo.elevated),
                                contentAlignment = Alignment.Center
                            ) {
                                if (data.thumbnailUrl.isNotEmpty()) {
                                    AsyncImage(
                                        model = data.thumbnailUrl,
                                        contentDescription = "Media thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (data.mediaType == "Audio") Icons.Default.MusicNote else Icons.Default.Videocam,
                                        contentDescription = null,
                                        tint = velo.accentPrimary
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = data.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = velo.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                val prefix = if (data.isShort) "Short • " else ""
                                Text(
                                    text = "${prefix}Duration: ${data.duration} • ${data.formats.size} formats",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = velo.accentPrimary
                                )
                            }
                        }
                    }

                    val videoOptions = data.formats.filter { it.fileType == "Video" }
                    val audioOptions = data.formats.filter { it.fileType == "Audio" }
                    val showAudioFirst = data.mediaType.equals("Audio", ignoreCase = true)

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 390.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showAudioFirst && audioOptions.isNotEmpty()) {
                            item {
                                Text(
                                    text = if (autoSaveToGallery) {
                                        "Audio Formats (Auto-saves to Music)"
                                    } else {
                                        "Audio Formats (Saves inside App only)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = velo.accentSecondary,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                )
                            }
                            itemsIndexed(audioOptions) { index, option ->
                                FormatOptionRow(
                                    option = option,
                                    testTagName = "format_option_audio_$index"
                                ) {
                                    if (!hasSelectedFormat) {
                                        hasSelectedFormat = true
                                        viewModel.startDownload(context, option)
                                        onFormatSelected()
                                    }
                                }
                            }
                        }

                        if (videoOptions.isNotEmpty()) {
                            item {
                                Text(
                                    text = if (autoSaveToGallery) {
                                        "Video Formats (Auto-saves to Gallery)"
                                    } else {
                                        "Video Formats (Saves inside App only)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = velo.accentPrimary,
                                    modifier = Modifier.padding(
                                        top = if (showAudioFirst && audioOptions.isNotEmpty()) 10.dp else 4.dp,
                                        bottom = 2.dp
                                    )
                                )
                            }
                            itemsIndexed(videoOptions) { index, option ->
                                FormatOptionRow(
                                    option = option,
                                    testTagName = "format_option_video_$index"
                                ) {
                                    if (!hasSelectedFormat) {
                                        hasSelectedFormat = true
                                        viewModel.startDownload(context, option)
                                        onFormatSelected()
                                    }
                                }
                            }
                        }

                        if (!showAudioFirst && audioOptions.isNotEmpty()) {
                            item {
                                Text(
                                    text = if (autoSaveToGallery) {
                                        "Audio Formats (Auto-saves to Music)"
                                    } else {
                                        "Audio Formats (Saves inside App only)"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = velo.accentSecondary,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                                )
                            }
                            itemsIndexed(audioOptions) { index, option ->
                                FormatOptionRow(
                                    option = option,
                                    testTagName = "format_option_audio_$index"
                                ) {
                                    if (!hasSelectedFormat) {
                                        hasSelectedFormat = true
                                        viewModel.startDownload(context, option)
                                        onFormatSelected()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun FormatOptionRow(
    option: MediaFormatOption,
    testTagName: String,
    onClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    val isVideo = option.fileType == "Video"
    val accentColor = if (isVideo) velo.accentPrimary else velo.accentSecondary

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .testTag(testTagName),
        color = velo.card,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.48f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = velo.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${option.ext.uppercase()} • ${option.sizeLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = velo.textSecondary
                        )
                        if (isVideo && !option.isCombined) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = velo.accentSecondary.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "Auto-Mux Audio",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = velo.accentSecondary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        } else if (!isVideo && option.audioStreamUrl == VideoStreamExtractor.EXTRACT_AUDIO_FROM_VIDEO_MARKER) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = velo.accentSecondary.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "Auto-Extract Audio",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = velo.accentSecondary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            VeloNeonButton(
                text = "Get",
                icon = Icons.Default.Download,
                minHeight = 40.dp,
                fontSize = 12.sp,
                horizontalPadding = 12.dp,
                glowElevation = 8.dp,
                onClick = onClick
            )
        }
    }
}
