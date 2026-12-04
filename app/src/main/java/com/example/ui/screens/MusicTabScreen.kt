package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.MusicTrackArtworkTile
import com.example.ui.components.MusicVinylVisualizerHero
import com.example.ui.components.NeonMusicSeekBar
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.components.VeloNeonButton
import com.example.ui.components.VeloNeonIconButton
import com.example.ui.components.VeloNeonSecondaryButton
import com.example.ui.components.VeloPrimaryGradientBrush
import com.example.ui.components.VeloSpecularRimBrush
import com.example.ui.theme.LocalBottomNavClearance
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.LocalSong
import com.example.util.MediaMuxerHelper
import com.example.util.MusicSortOption
import com.example.util.PermissionHelper
import com.example.util.formatTrackMillis
import com.example.util.loadDeduplicatedSongs
import com.example.viewmodel.DownloadViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

private enum class RepeatMode { OFF, ALL, ONE }

@Composable
fun MusicTabScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val allDownloads by viewModel.allDownloads.collectAsState()

    val completedAudioDownloads = remember(allDownloads) {
        allDownloads.filter {
            it.status == "COMPLETED" && (it.mediaType == "Audio" || it.mimeType.startsWith("audio/"))
        }
    }

    var rawSongs by remember { mutableStateOf<List<LocalSong>>(emptyList()) }
    var sortOption by remember { mutableStateOf(MusicSortOption.NEWEST) }
    var isScanning by remember { mutableStateOf(false) }
    var showAllMusicOverlay by remember { mutableStateOf(false) }
    var showOptionsDialog by remember { mutableStateOf(false) }
    var detailSong by remember { mutableStateOf<LocalSong?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    // Playback state
    var activeSongKey by remember { mutableStateOf<String?>(null) }
    var playTriggerToken by remember { mutableIntStateOf(0) }
    var queuedNextKey by remember { mutableStateOf<String?>(null) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(RepeatMode.OFF) }

    var isPrepared by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }
    var isDraggingSeek by remember { mutableStateOf(false) }
    var sliderFraction by remember { mutableFloatStateOf(0f) }

    val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }

    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val songs = remember(rawSongs, sortOption) {
        when (sortOption) {
            MusicSortOption.TITLE_ASC -> rawSongs.sortedBy { it.title.lowercase() }
            MusicSortOption.NEWEST -> rawSongs.sortedByDescending { it.dateModified }
            MusicSortOption.DURATION_DESC -> rawSongs.sortedByDescending { it.duration }
        }
    }

    val activeIndex = remember(songs, activeSongKey) {
        if (activeSongKey == null) -1 else songs.indexOfFirst { it.uniqueKey == activeSongKey }
    }
    val activeSong = remember(songs, activeIndex) { songs.getOrNull(activeIndex) }

    fun reloadSongs(showToast: Boolean = false) {
        scope.launch {
            isScanning = true
            val scanned = withContext(Dispatchers.IO) {
                loadDeduplicatedSongs(
                    context = context,
                    hasMediaPermission = hasPermission,
                    appAudioDownloads = completedAudioDownloads
                )
            }
            rawSongs = scanned
            if (activeSongKey != null && scanned.none { it.uniqueKey == activeSongKey }) {
                activeSongKey = null
                isPlaying = false
                isPrepared = false
                currentPositionMs = 0L
                totalDurationMs = 0L
                sliderFraction = 0f
            }
            isScanning = false
            if (showToast) {
                Toast.makeText(context, "Synced ${scanned.size} unique tracks", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        reloadSongs(showToast = granted)
    }

    val requestAudioPermission = {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        permissionLauncher.launch(perm)
    }

    val downloadSignature = remember(completedAudioDownloads) {
        completedAudioDownloads.joinToString(",") { "${it.id}:${it.galleryUri}:${it.filePath}" }
    }
    LaunchedEffect(hasPermission, downloadSignature) {
        isScanning = true
        rawSongs = withContext(Dispatchers.IO) {
            loadDeduplicatedSongs(
                context = context,
                hasMediaPermission = hasPermission,
                appAudioDownloads = completedAudioDownloads
            )
        }
        isScanning = false
    }

    fun selectAndPlay(song: LocalSong) {
        activeSongKey = song.uniqueKey
        playTriggerToken += 1
    }

    fun skipToNext(fromCompletion: Boolean = false) {
        if (songs.isEmpty()) return
        val queued = queuedNextKey
        if (queued != null) {
            queuedNextKey = null
            songs.firstOrNull { it.uniqueKey == queued }?.let {
                selectAndPlay(it)
                return
            }
        }
        if (fromCompletion && repeatMode == RepeatMode.ONE && activeSong != null) {
            val mp = mediaPlayerRef.value
            if (mp != null && isPrepared) {
                runCatching {
                    mp.seekTo(0)
                    mp.start()
                    isPlaying = true
                    currentPositionMs = 0L
                    sliderFraction = 0f
                }
                return
            }
        }
        val nextIdx = when {
            shuffleEnabled && songs.size > 1 -> {
                var candidate = Random.nextInt(songs.size)
                if (candidate == activeIndex) candidate = (candidate + 1) % songs.size
                candidate
            }
            activeIndex in 0 until songs.lastIndex -> activeIndex + 1
            repeatMode == RepeatMode.ALL || !fromCompletion -> 0
            else -> -1
        }
        if (nextIdx >= 0) {
            selectAndPlay(songs[nextIdx])
        } else {
            isPlaying = false
            sliderFraction = 0f
            currentPositionMs = 0L
        }
    }

    fun skipToPrevious() {
        if (songs.isEmpty()) return
        val mp = mediaPlayerRef.value
        if (mp != null && isPrepared && currentPositionMs > 3000L) {
            runCatching {
                mp.seekTo(0)
                currentPositionMs = 0L
                sliderFraction = 0f
            }
            return
        }
        val prevIdx = when {
            activeIndex > 0 -> activeIndex - 1
            else -> songs.lastIndex
        }
        selectAndPlay(songs[prevIdx])
    }

    fun openExternal(song: LocalSong) {
        val opened = MediaMuxerHelper.openInExternalPlayerOrGallery(
            context = context,
            galleryUri = song.uri.toString(),
            filePath = song.filePath,
            mimeType = song.mimeType.ifBlank { "audio/*" }
        )
        if (!opened) {
            Toast.makeText(context, "No external music player installed", Toast.LENGTH_SHORT).show()
        }
    }

    val latestSkipNext by rememberUpdatedState(newValue = { skipToNext(fromCompletion = true) })

    // Async MediaPlayer lifecycle with 3-stage scoped-storage fallback
    DisposableEffect(activeSong?.uniqueKey, playTriggerToken) {
        val song = activeSong
        if (song == null) {
            isPrepared = false
            isPlaying = false
            playbackError = null
            currentPositionMs = 0L
            totalDurationMs = 0L
            sliderFraction = 0f
            return@DisposableEffect onDispose { }
        }

        var isDisposed = false
        var pfd: ParcelFileDescriptor? = null
        val handler = Handler(Looper.getMainLooper())
        isPrepared = false
        isPlaying = false
        playbackError = null
        currentPositionMs = 0L
        totalDurationMs = song.duration.coerceAtLeast(0L)
        sliderFraction = 0f

        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setOnPreparedListener { player ->
                if (!isDisposed) {
                    isPrepared = true
                    playbackError = null
                    val d = if (player.duration > 0) player.duration.toLong() else song.duration
                    totalDurationMs = d.coerceAtLeast(1L)
                    runCatching {
                        player.start()
                        isPlaying = true
                    }.onFailure { isPlaying = false }
                }
            }
            setOnCompletionListener {
                if (!isDisposed) {
                    latestSkipNext()
                }
            }
            setOnErrorListener { _, _, _ ->
                if (!isDisposed) {
                    isPrepared = false
                    isPlaying = false
                    playbackError = "Unsupported audio format — tap Open"
                }
                true
            }
        }
        mediaPlayerRef.value = mp

        val attached = run {
            val viaUri = runCatching { mp.setDataSource(context, song.uri) }.isSuccess
            if (viaUri) return@run true
            runCatching { mp.reset() }

            val viaPfd = runCatching {
                pfd = context.contentResolver.openFileDescriptor(song.uri, "r")
                val fd = pfd?.fileDescriptor ?: error("No FD")
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                mp.setDataSource(fd)
            }.isSuccess
            if (viaPfd) return@run true
            runCatching { mp.reset() }

            if (song.filePath.isNotBlank() && File(song.filePath).canRead()) {
                runCatching {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    mp.setDataSource(song.filePath)
                }.isSuccess
            } else {
                false
            }
        }

        if (attached) {
            runCatching { mp.prepareAsync() }.onFailure {
                playbackError = "Unable to decode audio file"
            }
        } else {
            playbackError = "Audio file is unavailable or moved"
        }

        val ticker = object : Runnable {
            override fun run() {
                if (!isDisposed && isPrepared && !isDraggingSeek) {
                    runCatching {
                        if (mp.isPlaying) {
                            val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                            val dur = totalDurationMs.coerceAtLeast(1L)
                            currentPositionMs = pos
                            sliderFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        }
                    }
                }
                if (!isDisposed) {
                    handler.postDelayed(this, 300L)
                }
            }
        }
        handler.post(ticker)

        onDispose {
            isDisposed = true
            isPrepared = false
            handler.removeCallbacksAndMessages(null)
            mediaPlayerRef.value = null
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
            runCatching { pfd?.close() }
        }
    }

    val previewSongs = remember(songs) { songs.take(6) }

    val bottomNavClearance = LocalBottomNavClearance.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("music_tab_screen")
    ) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 14.dp + bottomNavClearance),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Top Brand Header matching reference ("Link to Video / Downloader" + circular Settings icon)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    BrandPlayOrbitLogo(modifier = Modifier.size(60.dp))

                    Column {
                        Text(
                            text = buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        color = velo.textPrimary,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 25.sp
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
                                        fontSize = 25.sp
                                    )
                                ) {
                                    append("Video")
                                }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Downloader",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.2.sp,
                            color = velo.textPrimary.copy(alpha = 0.92f),
                            maxLines = 1
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(46.dp)
                        .shadow(
                            elevation = if (velo.isDark) 12.dp else 6.dp,
                            shape = CircleShape,
                            ambientColor = NeonVioletBright.copy(alpha = 0.55f),
                            spotColor = NeonVioletBright.copy(alpha = 0.55f)
                        )
                        .clip(CircleShape)
                        .background(
                            if (velo.isDark) Color(0xFF1A0B33).copy(alpha = 0.88f)
                            else velo.card.copy(alpha = 0.95f)
                        )
                        .border(
                            width = 1.25.dp,
                            brush = Brush.linearGradient(
                                listOf(Color(0xFF9E4BFF), Color(0xFF6A11FF))
                            ),
                            shape = CircleShape
                        )
                        .clickable { showOptionsDialog = true }
                        .testTag("music_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Music player options",
                        tint = velo.textPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 2. Hero 3D Metallic Purple Vinyl Disc + Neon Equalizer Bars + Floating Notes
            MusicVinylVisualizerHero(
                isPlaying = isPlaying,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
            )

            Spacer(modifier = Modifier.height(2.dp))

            // 3. Track Title & Subtitle ("Music Player" / "Play Your Favorite Music" when idle)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = activeSong?.title ?: "Music Player",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    letterSpacing = 0.2.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        playbackError != null -> playbackError ?: ""
                        activeSong == null -> "Play Your Favorite Music"
                        !isPrepared -> "Loading audio..."
                        else -> activeSong.displaySubtitle
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal,
                    color = if (playbackError != null) velo.error else velo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (playbackError != null && activeSong != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    VeloNeonButton(
                        text = "Open in External Player",
                        icon = Icons.Rounded.OpenInNew,
                        minHeight = 40.dp,
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        glowElevation = 8.dp,
                        onClick = { openExternal(activeSong) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 4. Glowing Neon Seek Bar & Timestamps (00:00 ... 00:00)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
            ) {
                NeonMusicSeekBar(
                    progress = sliderFraction,
                    enabled = activeSong != null && isPrepared,
                    onSeekChange = { frac ->
                        isDraggingSeek = true
                        sliderFraction = frac
                        currentPositionMs = (frac * totalDurationMs).toLong()
                    },
                    onSeekFinished = { frac ->
                        val mp = mediaPlayerRef.value
                        if (mp != null && isPrepared) {
                            val targetMs = (frac * totalDurationMs).toInt().coerceIn(0, totalDurationMs.toInt().coerceAtLeast(0))
                            runCatching {
                                mp.seekTo(targetMs)
                                currentPositionMs = targetMs.toLong()
                            }
                        }
                        isDraggingSeek = false
                    },
                    modifier = Modifier.testTag("music_seek_bar")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatTrackMillis(currentPositionMs),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = velo.textPrimary.copy(alpha = 0.88f)
                    )
                    Text(
                        text = formatTrackMillis(totalDurationMs),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = velo.textPrimary.copy(alpha = 0.88f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 5. Five-button Transport Controls: Shuffle | Prev | Glowing Play/Pause | Next | Repeat
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TransportSmallButton(
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = "Toggle shuffle",
                    isActive = shuffleEnabled,
                    tint = if (shuffleEnabled) NeonMagentaBright else velo.textPrimary.copy(alpha = 0.88f),
                    testTag = "music_shuffle_button",
                    onClick = {
                        shuffleEnabled = !shuffleEnabled
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        Toast.makeText(
                            context,
                            if (shuffleEnabled) "Shuffle ON" else "Shuffle OFF",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )

                TransportSmallButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    iconSizeDp = 31,
                    tint = velo.textPrimary,
                    testTag = "music_prev_button",
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        skipToPrevious()
                    }
                )

                GlowingCenterPlayButton(
                    isPlaying = isPlaying,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val mp = mediaPlayerRef.value
                        when {
                            activeSong == null -> {
                                if (songs.isNotEmpty()) {
                                    selectAndPlay(songs.first())
                                } else if (!hasPermission) {
                                    requestAudioPermission()
                                } else {
                                    reloadSongs(showToast = true)
                                }
                            }
                            mp != null && isPrepared -> {
                                runCatching {
                                    if (mp.isPlaying) {
                                        mp.pause()
                                        isPlaying = false
                                    } else {
                                        mp.start()
                                        isPlaying = true
                                    }
                                }
                            }
                            playbackError != null -> selectAndPlay(activeSong)
                        }
                    }
                )

                TransportSmallButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    iconSizeDp = 31,
                    tint = velo.textPrimary,
                    testTag = "music_next_button",
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        skipToNext(fromCompletion = false)
                    }
                )

                TransportSmallButton(
                    icon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Cycle repeat mode",
                    isActive = repeatMode != RepeatMode.OFF,
                    tint = if (repeatMode != RepeatMode.OFF) NeonMagentaBright else velo.textPrimary.copy(alpha = 0.88f),
                    testTag = "music_repeat_button",
                    onClick = {
                        repeatMode = when (repeatMode) {
                            RepeatMode.OFF -> RepeatMode.ALL
                            RepeatMode.ALL -> RepeatMode.ONE
                            RepeatMode.ONE -> RepeatMode.OFF
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val label = when (repeatMode) {
                            RepeatMode.OFF -> "Repeat OFF"
                            RepeatMode.ALL -> "Repeat All"
                            RepeatMode.ONE -> "Repeat One"
                        }
                        Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 6. "Your Music" Rounded Glassmorphism Panel
            val cardShape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .shadow(
                        elevation = if (velo.isDark) 18.dp else 10.dp,
                        shape = cardShape,
                        ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.35f else 0.16f),
                        spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.35f else 0.16f)
                    )
                    .clip(cardShape)
                    .background(
                        if (velo.isDark) {
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF14082B).copy(alpha = 0.90f),
                                    Color(0xFF0A0318).copy(alpha = 0.94f)
                                )
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(
                                    velo.card.copy(alpha = 0.97f),
                                    velo.elevated.copy(alpha = 0.95f)
                                )
                            )
                        }
                    )
                    .border(
                        width = 1.2.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFD98BFF).copy(alpha = if (velo.isDark) 0.72f else 0.55f),
                                Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.48f else 0.38f),
                                Color(0xFF9D26FF).copy(alpha = if (velo.isDark) 0.62f else 0.45f)
                            )
                        ),
                        shape = cardShape
                    )
                    .drawBehind {
                        // Subtle top-center luminous reflection matching the reference card rim
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    NeonMagentaBright.copy(alpha = if (velo.isDark) 0.22f else 0.08f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.5f, 0f),
                                radius = size.width * 0.48f
                            ),
                            center = Offset(size.width * 0.5f, 0f),
                            radius = size.width * 0.48f
                        )
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header: "Your Music" + glowing "See All ->" purple pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Your Music",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = velo.textPrimary,
                            letterSpacing = 0.15.sp
                        )

                        SeeAllPillButton(
                            onClick = { showAllMusicOverlay = true },
                            modifier = Modifier.testTag("music_see_all_button")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (!hasPermission) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(velo.elevated.copy(alpha = 0.65f))
                                .border(1.dp, velo.border.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LibraryMusic,
                                contentDescription = null,
                                tint = NeonMagentaBright,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sync Device Audio",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = velo.textPrimary
                                )
                                Text(
                                    text = "Allow audio access to list your unique songs.",
                                    fontSize = 11.5.sp,
                                    color = velo.textSecondary
                                )
                            }
                            VeloNeonButton(
                                text = "Allow",
                                fontSize = 12.sp,
                                minHeight = 40.dp,
                                horizontalPadding = 14.dp,
                                glowElevation = 8.dp,
                                modifier = Modifier.testTag("music_grant_access_button"),
                                onClick = requestAudioPermission
                            )
                        }
                        if (previewSongs.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    when {
                        isScanning && songs.isEmpty() -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    color = NeonMagentaBright,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Syncing unique tracks...",
                                    fontSize = 13.5.sp,
                                    color = velo.textSecondary
                                )
                            }
                        }

                        previewSongs.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "No music tracks found yet",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = velo.textPrimary
                                )
                                Text(
                                    text = "Downloaded audio & songs on your device will appear here automatically without duplicates.",
                                    fontSize = 12.sp,
                                    color = velo.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                                VeloNeonButton(
                                    text = "Rescan Music",
                                    icon = Icons.Rounded.Refresh,
                                    minHeight = 44.dp,
                                    fontSize = 13.sp,
                                    horizontalPadding = 16.dp,
                                    glowElevation = 10.dp,
                                    modifier = Modifier.testTag("music_refresh_button"),
                                    onClick = { reloadSongs(showToast = true) }
                                )
                            }
                        }

                        else -> {
                            previewSongs.forEachIndexed { idx, song ->
                                val isCurrent = activeSong?.uniqueKey == song.uniqueKey
                                YourMusicTrackRow(
                                    song = song,
                                    isCurrent = isCurrent,
                                    isActivelyPlaying = isCurrent && isPlaying,
                                    onClick = {
                                        if (isCurrent && isPrepared) {
                                            val mp = mediaPlayerRef.value
                                            runCatching {
                                                if (mp?.isPlaying == true) {
                                                    mp.pause()
                                                    isPlaying = false
                                                } else {
                                                    mp?.start()
                                                    isPlaying = true
                                                }
                                            }
                                        } else {
                                            selectAndPlay(song)
                                        }
                                    },
                                    onPlayNext = {
                                        queuedNextKey = song.uniqueKey
                                        Toast.makeText(context, "Queued next: ${song.title}", Toast.LENGTH_SHORT).show()
                                    },
                                    onOpenExternal = { openExternal(song) },
                                    onShowDetails = { detailSong = song }
                                )
                                if (idx < previewSongs.lastIndex) {
                                    HorizontalDivider(
                                        color = Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.24f else 0.16f),
                                        thickness = 0.75.dp,
                                        modifier = Modifier.padding(start = 66.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-Screen "See All" Library Overlay (inside Music tab content area — bottom nav stays untouched!)
        AnimatedVisibility(
            visible = showAllMusicOverlay,
            enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut()
        ) {
            AllMusicLibraryOverlay(
                songs = songs,
                activeSongKey = activeSong?.uniqueKey,
                isPlaying = isPlaying,
                searchQuery = searchQuery,
                sortOption = sortOption,
                onSearchChange = { searchQuery = it },
                onSortChange = { sortOption = it },
                onRefresh = { reloadSongs(showToast = true) },
                onSelectSong = { song ->
                    selectAndPlay(song)
                    showAllMusicOverlay = false
                },
                onPlayNext = { song ->
                    queuedNextKey = song.uniqueKey
                    Toast.makeText(context, "Queued next: ${song.title}", Toast.LENGTH_SHORT).show()
                },
                onOpenExternal = { openExternal(it) },
                onShowDetails = { detailSong = it },
                onClose = {
                    showAllMusicOverlay = false
                    searchQuery = ""
                }
            )
        }

        if (showOptionsDialog) {
            MusicOptionsDialog(
                trackCount = songs.size,
                sortOption = sortOption,
                onSortChange = { sortOption = it },
                onRescan = {
                    showOptionsDialog = false
                    reloadSongs(showToast = true)
                },
                onOpenSearch = {
                    showOptionsDialog = false
                    showAllMusicOverlay = true
                },
                onOpenPermissions = {
                    showOptionsDialog = false
                    if (!hasPermission) requestAudioPermission()
                    else PermissionHelper.openAppSettings(context)
                },
                onDismiss = { showOptionsDialog = false }
            )
        }

        detailSong?.let { song ->
            AlertDialog(
                onDismissRequest = { detailSong = null },
                containerColor = velo.surface,
                title = {
                    Text(
                        text = song.title,
                        fontWeight = FontWeight.Bold,
                        color = velo.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Artist: ${song.cleanArtist}", color = velo.textSecondary, fontSize = 13.sp)
                        Text("Format: ${song.formatTag} (${song.mimeType})", color = velo.textSecondary, fontSize = 13.sp)
                        if (song.duration > 0L) {
                            Text("Duration: ${formatTrackMillis(song.duration)}", color = velo.textSecondary, fontSize = 13.sp)
                        }
                        if (song.size > 0L) {
                            Text("Size: ${MediaMuxerHelper.formatByteSize(song.size)}", color = velo.textSecondary, fontSize = 13.sp)
                        }
                        if (song.filePath.isNotBlank()) {
                            Text(
                                text = "Path: ${song.filePath}",
                                color = velo.textSecondary.copy(alpha = 0.8f),
                                fontSize = 11.5.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                confirmButton = {
                    VeloNeonButton(
                        text = "Play Now",
                        icon = Icons.Rounded.PlayArrow,
                        minHeight = 44.dp,
                        fontSize = 13.sp,
                        onClick = {
                            selectAndPlay(song)
                            detailSong = null
                        }
                    )
                },
                dismissButton = {
                    VeloNeonSecondaryButton(
                        text = "Close",
                        tint = velo.textSecondary,
                        minHeight = 44.dp,
                        fontSize = 13.sp,
                        onClick = { detailSong = null }
                    )
                }
            )
        }
    }
}

@Composable
private fun TransportSmallButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    testTag: String,
    iconSizeDp: Int = 24,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "transport_scale"
    )

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = NeonMagentaBright, bounded = true),
                onClick = onClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSizeDp.dp)
            )
            if (isActive) {
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(NeonMagentaBright)
                )
            }
        }
    }
}

@Composable
private fun GlowingCenterPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "center_play_scale"
    )

    Box(
        modifier = Modifier
            .size(68.dp)
            .scale(scale)
            .drawBehind {
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to NeonMagentaBright.copy(alpha = 0.62f),
                            0.55f to NeonVioletBright.copy(alpha = 0.34f),
                            1.00f to Color.Transparent
                        ),
                        center = c,
                        radius = size.minDimension * 0.88f
                    ),
                    center = c,
                    radius = size.minDimension * 0.88f
                )
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.00f to Color(0xFFF34EFF),
                        0.36f to Color(0xFFAB2BFF),
                        0.76f to Color(0xFF7018FF),
                        1.00f to Color(0xFF5212E8)
                    ),
                    start = Offset.Zero,
                    end = Offset(200f, 200f)
                )
            )
            .drawBehind {
                // Glossy top-left dome reflection
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(size.width * 0.34f, size.height * 0.22f),
                        radius = size.minDimension * 0.48f
                    )
                )
            }
            .border(
                width = 1.4.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.72f),
                        Color(0xFFE08BFF).copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.25f)
                    )
                ),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = Color.White),
                onClick = onClick
            )
            .testTag("music_play_pause_button"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (isPlaying) "Pause" else "Play",
            tint = Color.White,
            modifier = Modifier
                .size(if (isPlaying) 34.dp else 38.dp)
                .offset(x = if (isPlaying) 0.dp else 2.dp)
        )
    }
}

@Composable
private fun SeeAllPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = NeonMagentaBright.copy(alpha = 0.65f),
                spotColor = NeonVioletBright.copy(alpha = 0.65f)
            )
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFFD938FF),
                        Color(0xFF9E26FF),
                        Color(0xFF6A16FF)
                    )
                )
            )
            .border(1.dp, VeloSpecularRimBrush, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "See All",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "See all music",
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun YourMusicTrackRow(
    song: LocalSong,
    isCurrent: Boolean,
    isActivelyPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onOpenExternal: () -> Unit,
    onShowDetails: () -> Unit
) {
    val velo = LocalVeloColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) NeonMagentaBright.copy(alpha = if (velo.isDark) 0.11f else 0.08f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 2.dp)
            .testTag("music_song_row_${song.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        MusicTrackArtworkTile(
            albumArtUri = song.albumArtUri,
            seed = song.id,
            isPlayingCurrent = isActivelyPlaying
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                fontSize = 15.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isCurrent) velo.accentPrimary else velo.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = song.displaySubtitle,
                fontSize = 12.5.sp,
                color = velo.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (song.duration > 0L) {
            Text(
                text = formatTrackMillis(song.duration),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) velo.accentPrimary else velo.textPrimary.copy(alpha = 0.82f)
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(36.dp)
                    .minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options for ${song.title}",
                    tint = velo.textPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = velo.surface
            ) {
                DropdownMenuItem(
                    text = { Text("Play Now", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = velo.accentPrimary) },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Play Next", color = velo.textPrimary) },
                    leadingIcon = { Icon(Icons.Rounded.QueueMusic, null, tint = velo.accentSecondary) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Open in External Player", color = velo.textPrimary) },
                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, tint = velo.accentSecondary) },
                    onClick = {
                        menuExpanded = false
                        onOpenExternal()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Track Info", color = velo.textSecondary) },
                    leadingIcon = { Icon(Icons.Rounded.Info, null, tint = velo.textSecondary) },
                    onClick = {
                        menuExpanded = false
                        onShowDetails()
                    }
                )
            }
        }
    }
}

@Composable
private fun AllMusicLibraryOverlay(
    songs: List<LocalSong>,
    activeSongKey: String?,
    isPlaying: Boolean,
    searchQuery: String,
    sortOption: MusicSortOption,
    onSearchChange: (String) -> Unit,
    onSortChange: (MusicSortOption) -> Unit,
    onRefresh: () -> Unit,
    onSelectSong: (LocalSong) -> Unit,
    onPlayNext: (LocalSong) -> Unit,
    onOpenExternal: (LocalSong) -> Unit,
    onShowDetails: (LocalSong) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    val velo = LocalVeloColors.current
    val filtered = remember(songs, searchQuery) {
        if (searchQuery.isBlank()) songs
        else songs.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.cleanArtist.contains(searchQuery, ignoreCase = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VeloNeonIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Music Player",
                        size = 42.dp,
                        iconSize = 20.dp,
                        filled = false,
                        onClick = onClose
                    )
                    Text(
                        text = "Your Music",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = velo.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(VeloPrimaryGradientBrush)
                            .padding(horizontal = 9.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${filtered.size}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                VeloNeonIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Rescan music library",
                    size = 42.dp,
                    iconSize = 20.dp,
                    filled = true,
                    onClick = onRefresh
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Glowing search pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(velo.card.copy(alpha = 0.94f))
                    .border(
                        width = 1.3.dp,
                        brush = Brush.horizontalGradient(
                            listOf(velo.border, NeonMagentaBright, NeonPurpleDeep)
                        ),
                        shape = RoundedCornerShape(26.dp)
                    )
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = velo.accentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search songs or artists...",
                                color = velo.textSecondary,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = velo.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(NeonMagentaBright),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_search_field")
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Close, "Clear search", tint = velo.textSecondary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Sort chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MusicSortOption.entries.forEach { option ->
                    val selected = option == sortOption
                    val chipShape = RoundedCornerShape(50)
                    Box(
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .clip(chipShape)
                            .background(
                                if (selected) VeloPrimaryGradientBrush
                                else Brush.horizontalGradient(listOf(velo.card, velo.card))
                            )
                            .border(
                                width = 1.dp,
                                brush = if (selected) VeloSpecularRimBrush
                                else Brush.horizontalGradient(listOf(velo.border.copy(alpha = 0.55f), velo.border.copy(alpha = 0.55f))),
                                shape = chipShape
                            )
                            .clickable { onSortChange(option) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = option.label,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else velo.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "No matching tracks" else "No audio tracks found",
                        color = velo.textSecondary,
                        fontSize = 14.sp
                    )
                }
            } else {
                val overlayBottomClearance = LocalBottomNavClearance.current
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 14.dp + overlayBottomClearance)
                ) {
                    itemsIndexed(filtered, key = { _, s -> s.uniqueKey }) { idx, song ->
                        val isCurrent = activeSongKey == song.uniqueKey
                        YourMusicTrackRow(
                            song = song,
                            isCurrent = isCurrent,
                            isActivelyPlaying = isCurrent && isPlaying,
                            onClick = { onSelectSong(song) },
                            onPlayNext = { onPlayNext(song) },
                            onOpenExternal = { onOpenExternal(song) },
                            onShowDetails = { onShowDetails(song) }
                        )
                        if (idx < filtered.lastIndex) {
                            HorizontalDivider(
                                color = Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.22f else 0.14f),
                                thickness = 0.7.dp,
                                modifier = Modifier.padding(start = 66.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicOptionsDialog(
    trackCount: Int,
    sortOption: MusicSortOption,
    onSortChange: (MusicSortOption) -> Unit,
    onRescan: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPermissions: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(1.2.dp, VeloPrimaryGradientBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "Music Options",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = "$trackCount unique auto-synced tracks",
                            fontSize = 12.sp,
                            color = velo.textSecondary
                        )
                    }
                    VeloNeonIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close options",
                        size = 38.dp,
                        iconSize = 18.dp,
                        filled = false,
                        onClick = onDismiss
                    )
                }

                Text(
                    text = "Sort Library By",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.accentPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MusicSortOption.entries.forEach { option ->
                        val selected = option == sortOption
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) VeloPrimaryGradientBrush
                                    else Brush.horizontalGradient(listOf(velo.elevated, velo.elevated))
                                )
                                .border(
                                    1.dp,
                                    if (selected) Color.White.copy(alpha = 0.45f) else velo.border.copy(alpha = 0.45f),
                                    RoundedCornerShape(50)
                                )
                                .clickable { onSortChange(option) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else velo.textSecondary
                            )
                        }
                    }
                }

                VeloNeonButton(
                    text = "Rescan & Deduplicate Audio",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRescan,
                    modifier = Modifier.fillMaxWidth()
                )

                VeloNeonSecondaryButton(
                    text = "Search All Tracks",
                    icon = Icons.Rounded.Search,
                    onClick = onOpenSearch,
                    modifier = Modifier.fillMaxWidth()
                )

                VeloNeonSecondaryButton(
                    text = "Audio Storage Permission",
                    icon = Icons.Rounded.Security,
                    tint = velo.textSecondary,
                    onClick = onOpenPermissions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
