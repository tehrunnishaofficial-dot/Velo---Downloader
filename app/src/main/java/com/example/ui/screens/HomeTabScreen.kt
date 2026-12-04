package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.network.VideoStreamExtractor
import com.example.ui.components.AnimatedNeonPhoneHero
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.theme.LocalBottomNavClearance
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.viewmodel.DownloadViewModel
import com.example.viewmodel.FeedItem

@Composable
fun HomeTabScreen(
    viewModel: DownloadViewModel,
    onNavigateToMyFiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val clipboardManager = LocalClipboardManager.current

    var inputQuery by remember { mutableStateOf("") }
    val isLoadingMetadata by viewModel.isLoadingStreamDetails.collectAsState()
    val isSearchingVideos by viewModel.isSearchingVideos.collectAsState()
    val videoFeed by viewModel.videoFeed.collectAsState()
    val videoSearchError by viewModel.videoSearchError.collectAsState()

    val ctaInteraction = remember { MutableInteractionSource() }
    val ctaPressed by ctaInteraction.collectIsPressedAsState()
    val ctaPressScale by animateFloatAsState(
        targetValue = if (ctaPressed) 0.96f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cta_press"
    )

    val pasteInteraction = remember { MutableInteractionSource() }
    val pastePressed by pasteInteraction.collectIsPressedAsState()
    val pasteScale by animateFloatAsState(
        targetValue = if (pastePressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "paste_press"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "cta_glow")
    val glowPulse by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.022f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    val looksLikeUrl: (String) -> Boolean = { raw ->
        val t = raw.trim().lowercase()
        t.contains("http://") ||
            t.contains("https://") ||
            t.contains("youtube.com") ||
            t.contains("youtu.be") ||
            t.contains("soundcloud.com") ||
            t.contains("bandcamp.com") ||
            t.contains("spotify.com") ||
            t.contains("jiosaavn.com") ||
            t.contains("drive.google.com") ||
            t.contains("dropbox.com") ||
            t.contains("instagram.com") ||
            t.contains("tiktok.com") ||
            t.contains("facebook.com") ||
            t.contains("fb.watch") ||
            t.contains("x.com/") ||
            t.contains("twitter.com/") ||
            (t.contains(".") && !t.contains(" "))
    }

    val submitInput: () -> Unit = {
        focusManager.clearFocus()
        val trimmed = inputQuery.trim()
        if (trimmed.isEmpty()) {
            val clipText = clipboardManager.getText()?.text?.trim().orEmpty()
            val clipUrl = if (looksLikeUrl(clipText)) VideoStreamExtractor.normalizeUrl(clipText) else null
            if (clipUrl != null) {
                inputQuery = clipUrl
                viewModel.fetchVideoMetadata(clipUrl)
            } else {
                Toast.makeText(context, "Paste a video link first", Toast.LENGTH_SHORT).show()
            }
        } else if (looksLikeUrl(trimmed)) {
            val normalized = VideoStreamExtractor.normalizeUrl(trimmed)
            if (normalized != null) {
                inputQuery = normalized
                viewModel.fetchVideoMetadata(normalized)
            } else {
                Toast.makeText(context, "Please enter a valid video or audio URL", Toast.LENGTH_SHORT).show()
            }
        } else {
            viewModel.searchRealTimeYouTube(trimmed, shortsOnly = false)
        }
    }

    val bottomNavClearance = LocalBottomNavClearance.current

    Box(modifier = modifier.fillMaxSize()) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 18.dp, bottom = 24.dp + bottomNavClearance),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Brand Row matching reference layout ("Link to Video" / "Downloader")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                BrandPlayOrbitLogo()

                Column {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    color = velo.textPrimary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 27.sp
                                )
                            ) {
                                append("Link to ")
                            }
                            withStyle(
                                SpanStyle(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(NeonMagentaBright, Color(0xFFC538FF))
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 27.sp
                                )
                            ) {
                                append("Video")
                            }
                        },
                        maxLines = 1
                    )
                    Text(
                        text = "Downloader",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.2.sp
                        ),
                        color = velo.textPrimary.copy(alpha = 0.92f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            AnimatedNeonPhoneHero(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(275.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Glass Capsule Link Input Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .shadow(
                        elevation = if (velo.isDark) 16.dp else 10.dp,
                        shape = RoundedCornerShape(32.dp),
                        ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.45f else 0.25f),
                        spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.45f else 0.25f)
                    )
                    .clip(RoundedCornerShape(32.dp))
                    .background(velo.card.copy(alpha = if (velo.isDark) 0.92f else 0.97f))
                    .border(
                        width = 1.5.dp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                velo.border.copy(alpha = 0.85f),
                                NeonMagentaBright.copy(alpha = 0.8f),
                                NeonPurpleDeep.copy(alpha = 0.85f)
                            )
                        ),
                        shape = RoundedCornerShape(32.dp)
                    )
                    .padding(start = 18.dp, end = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = "Video Link",
                        tint = velo.textPrimary.copy(alpha = 0.9f),
                        modifier = Modifier.size(24.dp)
                    )

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (inputQuery.isEmpty()) {
                            Text(
                                text = "Paste your video link here...",
                                color = velo.textSecondary.copy(alpha = 0.85f),
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = inputQuery,
                            onValueChange = { inputQuery = it },
                            enabled = !isLoadingMetadata,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = velo.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(NeonMagentaBright),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { submitInput() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_url_input")
                        )
                    }

                    if (inputQuery.isNotEmpty() && !isLoadingMetadata) {
                        IconButton(
                            onClick = {
                                inputQuery = ""
                                viewModel.clearVideoSearch()
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear link",
                                tint = velo.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .scale(pasteScale)
                            .height(48.dp)
                            .shadow(
                                elevation = 10.dp,
                                shape = RoundedCornerShape(24.dp),
                                ambientColor = NeonMagentaBright,
                                spotColor = NeonMagentaBright
                            )
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        NeonMagentaBright,
                                        NeonVioletBright,
                                        NeonPurpleDeep
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.28f),
                                shape = RoundedCornerShape(24.dp)
                            )
                            .clickable(
                                interactionSource = pasteInteraction,
                                indication = ripple(color = Color.White),
                                enabled = !isLoadingMetadata
                            ) {
                                val clip = clipboardManager.getText()?.text?.trim()
                                if (!clip.isNullOrEmpty()) {
                                    inputQuery = clip
                                    Toast.makeText(context, "Link pasted", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(horizontal = 16.dp)
                            .testTag("home_paste_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Paste",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Primary Glowing Gradient Pill CTA ("Download Now")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .scale(if (isLoadingMetadata) ctaPressScale else ctaPressScale * glowPulse)
                    .shadow(
                        elevation = 20.dp,
                        shape = RoundedCornerShape(30.dp),
                        ambientColor = NeonMagentaBright.copy(alpha = 0.8f),
                        spotColor = NeonMagentaBright.copy(alpha = 0.8f)
                    )
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFFFF42FA),
                                NeonMagentaBright,
                                NeonVioletBright,
                                NeonPurpleDeep
                            )
                        )
                    )
                    .border(
                        width = 1.2.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.45f),
                                Color.White.copy(alpha = 0.08f)
                            )
                        ),
                        shape = RoundedCornerShape(30.dp)
                    )
                    .clickable(
                        interactionSource = ctaInteraction,
                        indication = ripple(color = Color.White),
                        enabled = !isLoadingMetadata && !isSearchingVideos,
                        onClick = submitInput
                    )
                    .testTag("home_download_button"),
                contentAlignment = Alignment.Center
            ) {
                Crossfade(
                    targetState = isLoadingMetadata || isSearchingVideos,
                    label = "cta_loading_crossfade"
                ) { loading ->
                    if (loading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.4.dp,
                                color = Color.White
                            )
                            Text(
                                text = if (isSearchingVideos) "Searching..." else "Analyzing Real Formats...",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Download Now",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Download Now",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                letterSpacing = 0.3.sp
                            )
                        }
                    }
                }
            }

            if (videoSearchError != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = velo.card.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, velo.border.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = videoSearchError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = velo.textSecondary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            if (videoFeed.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Search Results (${videoFeed.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = velo.textPrimary
                    )
                    videoFeed.forEach { item ->
                        SearchVideoResultCard(
                            item = item,
                            onClick = { viewModel.selectFeedItemForDownload(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchVideoResultCard(
    item: FeedItem,
    onClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = velo.card.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, velo.border.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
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
                    .size(width = 106.dp, height = 64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(velo.elevated)
            ) {
                if (item.thumbnailUrl.isNotEmpty()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (item.isShort) {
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
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                if (item.duration.isNotBlank() && item.duration != "--:--") {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = item.duration,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = velo.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = listOf(item.channel, item.views).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = velo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Download ${item.title}",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
