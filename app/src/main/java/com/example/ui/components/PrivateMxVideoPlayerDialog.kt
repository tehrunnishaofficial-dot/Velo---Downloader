package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MxAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Crop"),
    STRETCH("Stretch"),
    WIDE_16_9("16:9");

    fun next(): MxAspectMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

private enum class MxGestureMode {
    NONE,
    SEEK,
    BRIGHTNESS,
    VOLUME
}

private val MX_PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Full-screen MX Player–style video/audio player strictly isolated for Velo's Private Vault.
 *
 * Security & privacy guarantees:
 * - Always starts with SOUND OFF (`setVolume(0f, 0f)`) every time the vault opens, a video opens,
 *   tracks change, or the app resumes from background.
 * - Unmuting ALWAYS requires confirming [PrivateSoundWarningDialog] ("Continue").
 * - Applies `FLAG_SECURE` to block screenshots and Android Recents previews.
 * - Plays directly via `FileDescriptor` so opaque `.vlt` vault files play seamlessly with zero
 *   public export/share/external-player options.
 */
@Composable
fun PrivateMxVideoPlayerDialog(
    playlist: List<DownloadEntity>,
    initialIndex: Int,
    vaultSessionId: Int,
    onDismiss: () -> Unit
) {
    if (playlist.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val context = LocalContext.current
    val activity = remember(context) { context.findHostingActivity() }
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var currentIndex by remember(playlist.size, initialIndex, vaultSessionId) {
        mutableIntStateOf(initialIndex.coerceIn(0, playlist.lastIndex))
    }
    val currentItem = playlist[currentIndex.coerceIn(0, playlist.lastIndex)]
    val isVideoItem = currentItem.mediaType.equals("Video", ignoreCase = true) ||
        currentItem.mimeType.startsWith("video/", ignoreCase = true)
    val isShortItem = currentItem.isShort || VideoStreamExtractor.isShortUrl(currentItem.sourceUrl)

    // Restore device screen orientation cleanly when exiting player
    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            activity?.requestedOrientation = prevOrientation
        }
    }

    var isLandscape by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        val dialogView = LocalView.current
        val dialogWindow: Window? = remember(dialogView) {
            (dialogView.parent as? DialogWindowProvider)?.window
        }

        // Enforce FLAG_SECURE + keep screen on + immersive full-screen system bars
        DisposableEffect(dialogWindow) {
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = dialogWindow?.let { WindowCompat.getInsetsController(it, dialogView) }
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())

            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        // MANDATORY DEFAULT-MUTE: resets to FALSE on every vault session AND every video change!
        var isSoundEnabled by remember(currentItem.id, vaultSessionId) { mutableStateOf(false) }
        var showSoundWarningDialog by remember(currentItem.id, vaultSessionId) { mutableStateOf(false) }

        // Playback state
        var isPrepared by remember(currentItem.id, vaultSessionId) { mutableStateOf(false) }
        var isPlaying by remember(currentItem.id, vaultSessionId) { mutableStateOf(false) }
        var isBuffering by remember(currentItem.id, vaultSessionId) { mutableStateOf(true) }
        var playbackError by remember(currentItem.id, vaultSessionId) { mutableStateOf<String?>(null) }
        var currentPositionMs by remember(currentItem.id, vaultSessionId) { mutableLongStateOf(0L) }
        var totalDurationMs by remember(currentItem.id, vaultSessionId) { mutableLongStateOf(0L) }
        var isLooping by remember(currentItem.id, vaultSessionId) { mutableStateOf(isShortItem) }
        var playbackSpeed by remember(currentItem.id, vaultSessionId) { mutableFloatStateOf(1.0f) }
        var aspectMode by remember(currentItem.id, vaultSessionId) { mutableStateOf(MxAspectMode.FIT) }
        var videoWidth by remember(currentItem.id, vaultSessionId) { mutableIntStateOf(0) }
        var videoHeight by remember(currentItem.id, vaultSessionId) { mutableIntStateOf(0) }

        // Controls & overlay visibility
        var showControls by remember { mutableStateOf(true) }
        var isScreenLocked by remember { mutableStateOf(false) }
        var showUnlockHint by remember { mutableStateOf(false) }
        var showSpeedMenu by remember { mutableStateOf(false) }
        var controlsTick by remember { mutableIntStateOf(0) }

        // Seekbar drag state
        var isScrubbingSlider by remember { mutableStateOf(false) }
        var sliderFraction by remember(currentItem.id, vaultSessionId) { mutableFloatStateOf(0f) }

        // MX Player gesture HUD states
        var activeGestureMode by remember { mutableStateOf(MxGestureMode.NONE) }
        var gestureSeekTargetMs by remember { mutableLongStateOf(0L) }
        var gestureSeekDeltaMs by remember { mutableLongStateOf(0L) }
        var brightnessLevel by remember {
            mutableFloatStateOf(
                (dialogWindow?.attributes?.screenBrightness?.takeIf { it in 0f..1f } ?: 0.55f)
            )
        }
        var volumePercent by remember {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            mutableFloatStateOf(curVol.toFloat() / maxVol.toFloat())
        }
        var doubleTapFeedback by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // isForward to seconds
        var transientPillText by remember { mutableStateOf<String?>(null) }

        // Active references for imperative MediaPlayer / TextureView updates
        val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }
        val textureViewRef = remember { mutableStateOf<TextureView?>(null) }
        val surfaceRef = remember { mutableStateOf<Surface?>(null) }

        fun bumpControlsAutoHide() {
            controlsTick++
        }

        fun flashPill(message: String) {
            transientPillText = message
        }

        fun applySpeedIfPlaying(mp: MediaPlayer, speed: Float) {
            runCatching {
                val params = mp.playbackParams
                params.speed = speed
                mp.playbackParams = params
            }
        }

        fun seekPlayerTo(targetMs: Long) {
            val mp = mediaPlayerRef.value ?: return
            if (!isPrepared) return
            val clamped = targetMs.coerceIn(0L, totalDurationMs.coerceAtLeast(1L))
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    mp.seekTo(clamped, MediaPlayer.SEEK_CLOSEST)
                } else {
                    mp.seekTo(clamped.toInt())
                }
                currentPositionMs = clamped
                if (totalDurationMs > 0L) {
                    sliderFraction = (clamped.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                }
            }
        }

        fun togglePlayPause() {
            val mp = mediaPlayerRef.value ?: return
            if (!isPrepared) return
            runCatching {
                if (mp.isPlaying) {
                    mp.pause()
                    isPlaying = false
                    showControls = true
                } else {
                    // Always enforce mute state before resuming!
                    val gain = if (isSoundEnabled) 1f else 0f
                    mp.setVolume(gain, gain)
                    mp.start()
                    if (abs(playbackSpeed - 1.0f) > 0.01f) {
                        applySpeedIfPlaying(mp, playbackSpeed)
                    }
                    isPlaying = true
                    bumpControlsAutoHide()
                }
            }
        }

        fun skipBy(deltaMs: Long) {
            if (!isPrepared) return
            val base = mediaPlayerRef.value?.let { runCatching { it.currentPosition.toLong() }.getOrNull() }
                ?: currentPositionMs
            seekPlayerTo(base + deltaMs)
            doubleTapFeedback = (deltaMs > 0L) to abs(deltaMs / 1000L).toInt()
            bumpControlsAutoHide()
        }

        fun requestSoundToggle() {
            if (isSoundEnabled) {
                isSoundEnabled = false
                mediaPlayerRef.value?.let { runCatching { it.setVolume(0f, 0f) } }
                flashPill("Sound Off")
            } else {
                showSoundWarningDialog = true
            }
            bumpControlsAutoHide()
        }

        fun confirmEnableSound() {
            showSoundWarningDialog = false
            isSoundEnabled = true
            mediaPlayerRef.value?.let { runCatching { it.setVolume(1f, 1f) } }
            val curSysVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (curSysVol == 0) {
                flashPill("Sound On (Raise device volume)")
            } else {
                flashPill("Sound On")
            }
            bumpControlsAutoHide()
        }

        // Re-apply aspect ratio transform whenever size or aspect mode changes
        LaunchedEffect(videoWidth, videoHeight, aspectMode, isLandscape) {
            val tv = textureViewRef.value
            if (tv != null && videoWidth > 0 && videoHeight > 0 && tv.width > 0 && tv.height > 0) {
                applyTextureAspectTransform(tv, videoWidth, videoHeight, aspectMode)
            }
        }

        // Enforce volume state continuously
        LaunchedEffect(isSoundEnabled, isPrepared) {
            val mp = mediaPlayerRef.value ?: return@LaunchedEffect
            val gain = if (isSoundEnabled) 1f else 0f
            runCatching { mp.setVolume(gain, gain) }
        }

        // Enforce looping toggle
        LaunchedEffect(isLooping, isPrepared) {
            val mp = mediaPlayerRef.value ?: return@LaunchedEffect
            runCatching { mp.isLooping = isLooping }
        }

        // Pause & RE-MUTE immediately whenever the app leaves foreground!
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                    isSoundEnabled = false
                    showSoundWarningDialog = false
                    mediaPlayerRef.value?.let { mp ->
                        runCatching {
                            mp.setVolume(0f, 0f)
                            if (mp.isPlaying) {
                                mp.pause()
                                isPlaying = false
                            }
                        }
                    }
                    showControls = true
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // Build & manage MediaPlayer for the current private file
        DisposableEffect(currentItem.id, currentItem.filePath, vaultSessionId) {
            var disposed = false
            var fis: FileInputStream? = null
            val mp = MediaPlayer()
            mediaPlayerRef.value = mp

            isPrepared = false
            isPlaying = false
            isBuffering = true
            playbackError = null
            currentPositionMs = 0L
            totalDurationMs = 0L
            sliderFraction = 0f

            val bound = runCatching {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(
                            if (isVideoItem) AudioAttributes.CONTENT_TYPE_MOVIE
                            else AudioAttributes.CONTENT_TYPE_MUSIC
                        )
                        .build()
                )
                // Always start muted even BEFORE prepareAsync
                mp.setVolume(0f, 0f)

                val localFile = if (currentItem.filePath.isNotBlank()) File(currentItem.filePath) else null
                when {
                    localFile != null && localFile.exists() && localFile.canRead() && localFile.length() > 0L -> {
                        fis = FileInputStream(localFile)
                        mp.setDataSource(fis!!.fd)
                        true
                    }
                    currentItem.galleryUri.startsWith("content://") -> {
                        mp.setDataSource(context, Uri.parse(currentItem.galleryUri))
                        true
                    }
                    else -> false
                }
            }.getOrDefault(false)

            if (bound) {
                surfaceRef.value?.let { surf ->
                    if (surf.isValid) runCatching { mp.setSurface(surf) }
                }
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    if (!disposed && w > 0 && h > 0) {
                        videoWidth = w
                        videoHeight = h
                        textureViewRef.value?.let { tv ->
                            if (tv.width > 0 && tv.height > 0) {
                                applyTextureAspectTransform(tv, w, h, aspectMode)
                            }
                        }
                    }
                }
                mp.setOnPreparedListener { readyMp ->
                    if (!disposed) {
                        // CRITICAL: Apply 0f volume BEFORE start() so ZERO audio leaks!
                        readyMp.setVolume(0f, 0f)
                        readyMp.isLooping = isLooping
                        totalDurationMs = readyMp.duration.toLong().coerceAtLeast(1L)
                        if (readyMp.videoWidth > 0 && readyMp.videoHeight > 0) {
                            videoWidth = readyMp.videoWidth
                            videoHeight = readyMp.videoHeight
                            textureViewRef.value?.let { tv ->
                                if (tv.width > 0 && tv.height > 0) {
                                    applyTextureAspectTransform(tv, readyMp.videoWidth, readyMp.videoHeight, aspectMode)
                                }
                            }
                        }
                        isPrepared = true
                        isBuffering = false
                        runCatching {
                            readyMp.start()
                            isPlaying = true
                            if (abs(playbackSpeed - 1.0f) > 0.01f) {
                                applySpeedIfPlaying(readyMp, playbackSpeed)
                            }
                        }
                        bumpControlsAutoHide()
                    }
                }
                mp.setOnCompletionListener {
                    if (!disposed && !isLooping) {
                        isPlaying = false
                        currentPositionMs = totalDurationMs
                        sliderFraction = 1f
                        showControls = true
                    }
                }
                mp.setOnInfoListener { _, what, _ ->
                    if (!disposed) {
                        when (what) {
                            MediaPlayer.MEDIA_INFO_BUFFERING_START -> isBuffering = true
                            MediaPlayer.MEDIA_INFO_BUFFERING_END,
                            MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> isBuffering = false
                        }
                    }
                    false
                }
                mp.setOnErrorListener { _, _, _ ->
                    if (!disposed) {
                        isBuffering = false
                        isPlaying = false
                        playbackError = "Unable to decode this private video format."
                    }
                    true
                }
                runCatching { mp.prepareAsync() }.onFailure {
                    isBuffering = false
                    playbackError = "Could not open private file."
                }
            } else {
                isBuffering = false
                playbackError = "Private file is missing on device storage."
            }

            onDispose {
                disposed = true
                if (mediaPlayerRef.value === mp) mediaPlayerRef.value = null
                runCatching { mp.setSurface(null) }
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
                runCatching { fis?.close() }
            }
        }

        // Smooth 200ms position updater
        LaunchedEffect(currentItem.id, vaultSessionId, isPrepared) {
            while (isPrepared) {
                if (!isScrubbingSlider && activeGestureMode != MxGestureMode.SEEK) {
                    val mp = mediaPlayerRef.value
                    if (mp != null) {
                        runCatching {
                            val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                            val dur = mp.duration.toLong().coerceAtLeast(totalDurationMs).coerceAtLeast(1L)
                            currentPositionMs = pos
                            totalDurationMs = dur
                            sliderFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                            isPlaying = mp.isPlaying
                        }
                    }
                }
                delay(200L)
            }
        }

        // Auto-hide controls after 3.5 seconds while playing
        LaunchedEffect(showControls, isPlaying, controlsTick, showSoundWarningDialog, showSpeedMenu, isScrubbingSlider) {
            if (showControls && isPlaying && !showSoundWarningDialog && !showSpeedMenu && !isScrubbingSlider && !isScreenLocked) {
                delay(3500L)
                showControls = false
            }
        }

        // Clear double-tap visual feedback
        LaunchedEffect(doubleTapFeedback) {
            if (doubleTapFeedback != null) {
                delay(650L)
                doubleTapFeedback = null
            }
        }

        // Clear brief pill message
        LaunchedEffect(transientPillText) {
            if (transientPillText != null) {
                delay(1400L)
                transientPillText = null
            }
        }

        // Auto-hide screen-lock hint
        LaunchedEffect(showUnlockHint) {
            if (showUnlockHint) {
                delay(2400L)
                showUnlockHint = false
            }
        }

        BackHandler {
            when {
                showSoundWarningDialog -> showSoundWarningDialog = false
                showSpeedMenu -> showSpeedMenu = false
                isScreenLocked -> showUnlockHint = true
                else -> onDismiss()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("private_mx_player_root")
        ) {
            // 1. Video Surface (TextureView) or Private Audio Visualizer Backdrop
            if (isVideoItem && playbackError == null) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            keepScreenOn = true
                            textureViewRef.value = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                    val surf = Surface(st)
                                    surfaceRef.value?.release()
                                    surfaceRef.value = surf
                                    mediaPlayerRef.value?.let { mp ->
                                        runCatching { mp.setSurface(surf) }
                                    }
                                    if (videoWidth > 0 && videoHeight > 0 && width > 0 && height > 0) {
                                        applyTextureAspectTransform(this@apply, videoWidth, videoHeight, aspectMode)
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                    if (videoWidth > 0 && videoHeight > 0 && width > 0 && height > 0) {
                                        applyTextureAspectTransform(this@apply, videoWidth, videoHeight, aspectMode)
                                    }
                                }

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    mediaPlayerRef.value?.let { mp ->
                                        runCatching { mp.setSurface(null) }
                                    }
                                    surfaceRef.value?.release()
                                    surfaceRef.value = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (!isVideoItem && playbackError == null) {
                // Sleek private audio card
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF280D4F), Color(0xFF0A0414), Color.Black)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(136.dp)
                                .shadow(24.dp, CircleShape, ambientColor = NeonMagentaBright, spotColor = NeonPurpleDeep)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isSoundEnabled) Icons.Rounded.MusicNote else Icons.Rounded.VolumeOff,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(60.dp)
                            )
                        }
                        Text(
                            text = currentItem.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isSoundEnabled) "Private Audio • Sound On" else "Private Audio • Muted by default",
                            color = if (isSoundEnabled) NeonVioletBright else Color(0xFFFFB74D),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 2. MX Player Gesture Layer (Single tap, double tap -10s/+10s, horizontal scroll seek, vertical brightness/volume)
            val currentDurationState by rememberUpdatedState(totalDurationMs)
            val currentPosState by rememberUpdatedState(currentPositionMs)
            val isPreparedState by rememberUpdatedState(isPrepared)
            val isSoundEnabledState by rememberUpdatedState(isSoundEnabled)
            val isLockedState by rememberUpdatedState(isScreenLocked)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(currentItem.id, vaultSessionId) {
                        detectTapGestures(
                            onTap = {
                                if (isLockedState) {
                                    showUnlockHint = !showUnlockHint
                                } else {
                                    showControls = !showControls
                                    showSpeedMenu = false
                                    if (showControls) bumpControlsAutoHide()
                                }
                            },
                            onDoubleTap = { offset ->
                                if (isLockedState || !isPreparedState) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val frac = offset.x / w
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                when {
                                    frac < 0.35f -> skipBy(-10_000L)
                                    frac > 0.65f -> skipBy(10_000L)
                                    else -> togglePlayPause()
                                }
                            }
                        )
                    }
                    .pointerInput(currentItem.id, vaultSessionId) {
                        val touchSlop = viewConfiguration.touchSlop.coerceAtLeast(18f)
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (isLockedState) return@awaitEachGesture

                            val startX = down.position.x
                            val startY = down.position.y
                            val widthPx = size.width.toFloat().coerceAtLeast(1f)
                            val heightPx = size.height.toFloat().coerceAtLeast(1f)
                            val isLeftSide = startX < widthPx * 0.5f

                            var mode = MxGestureMode.NONE
                            val startPosMs = currentPosState
                            val durMs = currentDurationState.coerceAtLeast(1L)
                            val startBrightness = brightnessLevel
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val startVolFrac = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol.toFloat()
                            var warningPromptedThisDrag = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (mode == MxGestureMode.SEEK && isPreparedState) {
                                        seekPlayerTo(gestureSeekTargetMs)
                                    }
                                    activeGestureMode = MxGestureMode.NONE
                                    break
                                }

                                val dx = change.position.x - startX
                                val dy = change.position.y - startY

                                if (mode == MxGestureMode.NONE) {
                                    if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.25f) {
                                        if (isPreparedState) {
                                            mode = MxGestureMode.SEEK
                                            activeGestureMode = MxGestureMode.SEEK
                                            gestureSeekDeltaMs = 0L
                                            gestureSeekTargetMs = startPosMs
                                            change.consume()
                                        }
                                    } else if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.25f) {
                                        mode = if (isLeftSide) MxGestureMode.BRIGHTNESS else MxGestureMode.VOLUME
                                        if (mode == MxGestureMode.VOLUME && !isSoundEnabledState) {
                                            // NEVER unmute silently on swipe-up — require the warning dialog!
                                            if (dy < 0f && !warningPromptedThisDrag) {
                                                warningPromptedThisDrag = true
                                                showSoundWarningDialog = true
                                                flashPill("Confirm warning to turn sound ON")
                                            }
                                        } else {
                                            activeGestureMode = mode
                                        }
                                        change.consume()
                                    }
                                } else {
                                    when (mode) {
                                        MxGestureMode.SEEK -> {
                                            val fullSwipeSpanMs = minOf(maxOf(durMs, 15_000L), 180_000L)
                                            val delta = ((dx / widthPx) * fullSwipeSpanMs).toLong()
                                            val target = (startPosMs + delta).coerceIn(0L, durMs)
                                            gestureSeekTargetMs = target
                                            gestureSeekDeltaMs = target - startPosMs
                                            sliderFraction = (target.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                                            change.consume()
                                        }
                                        MxGestureMode.BRIGHTNESS -> {
                                            val delta = -(dy / (heightPx * 0.65f))
                                            val next = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                            brightnessLevel = next
                                            dialogWindow?.let { win ->
                                                val lp = win.attributes
                                                lp.screenBrightness = next
                                                win.attributes = lp
                                            }
                                            change.consume()
                                        }
                                        MxGestureMode.VOLUME -> {
                                            if (!isSoundEnabledState) {
                                                if (dy < -touchSlop && !warningPromptedThisDrag) {
                                                    warningPromptedThisDrag = true
                                                    showSoundWarningDialog = true
                                                    flashPill("Confirm warning to turn sound ON")
                                                }
                                            } else {
                                                val delta = -(dy / (heightPx * 0.65f))
                                                val nextFrac = (startVolFrac + delta).coerceIn(0f, 1f)
                                                volumePercent = nextFrac
                                                val nextStep = (nextFrac * maxVol).roundToInt().coerceIn(0, maxVol)
                                                runCatching {
                                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextStep, 0)
                                                }
                                            }
                                            change.consume()
                                        }
                                        MxGestureMode.NONE -> Unit
                                    }
                                }
                            }
                        }
                    }
            )

            // 3. Loading / Error states
            if (isBuffering && playbackError == null) {
                CircularProgressIndicator(
                    color = NeonMagentaBright,
                    strokeWidth = 3.dp,
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                )
            }

            playbackError?.let { err ->
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF1A0A2E).copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, NeonMagentaBright.copy(alpha = 0.6f))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(22.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = NeonMagentaBright,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = err,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        VeloNeonButton(
                            text = "Close",
                            onClick = onDismiss,
                            minHeight = 44.dp
                        )
                    }
                }
            }

            // 4. Double-Tap Skip Indicators (Left / Right)
            AnimatedVisibility(
                visible = doubleTapFeedback != null && doubleTapFeedback?.first == false,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 36.dp)
            ) {
                MxSkipPulseBadge(
                    icon = Icons.Rounded.FastRewind,
                    label = "-${doubleTapFeedback?.second ?: 10}s"
                )
            }
            AnimatedVisibility(
                visible = doubleTapFeedback != null && doubleTapFeedback?.first == true,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 36.dp)
            ) {
                MxSkipPulseBadge(
                    icon = Icons.Rounded.FastForward,
                    label = "+${doubleTapFeedback?.second ?: 10}s"
                )
            }

            // 5. MX Player Gesture HUDs (Horizontal Seek / Left Brightness / Right Volume)
            AnimatedVisibility(
                visible = activeGestureMode == MxGestureMode.SEEK,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, NeonMagentaBright.copy(alpha = 0.65f))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        val sign = if (gestureSeekDeltaMs >= 0L) "+" else "-"
                        Text(
                            text = "$sign${formatPlayerDuration(abs(gestureSeekDeltaMs))}",
                            color = NeonMagentaBright,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "${formatPlayerDuration(gestureSeekTargetMs)} / ${formatPlayerDuration(totalDurationMs)}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Box(
                            modifier = Modifier
                                .width(150.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            val pct = if (totalDurationMs > 0L) {
                                (gestureSeekTargetMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(pct)
                                    .fillMaxHeight()
                                    .background(VeloPrimaryGradientBrush)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = activeGestureMode == MxGestureMode.BRIGHTNESS,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 28.dp)
            ) {
                MxVerticalMeterHud(
                    icon = Icons.Rounded.Brightness6,
                    label = "${(brightnessLevel * 100).roundToInt()}%",
                    fraction = brightnessLevel,
                    accent = Color(0xFFFFD54F)
                )
            }

            AnimatedVisibility(
                visible = activeGestureMode == MxGestureMode.VOLUME && isSoundEnabled,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 28.dp)
            ) {
                MxVerticalMeterHud(
                    icon = if (volumePercent <= 0.01f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    label = "${(volumePercent * 100).roundToInt()}%",
                    fraction = volumePercent,
                    accent = NeonMagentaBright
                )
            }

            // Transient status pill (aspect ratio / speed / sound status)
            AnimatedVisibility(
                visible = transientPillText != null && activeGestureMode == MxGestureMode.NONE,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 74.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, NeonVioletBright.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = transientPillText.orEmpty(),
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }

            // 6. Always-accessible subtle floating MUTED pill when controls are hidden (so user can tap to unmute anytime)
            AnimatedVisibility(
                visible = !showControls && !isScreenLocked && !isSoundEnabled && playbackError == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 14.dp, end = 14.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { requestSoundToggle() }
                        .testTag("private_player_floating_mute_pill"),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                    border = BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.75f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VolumeOff,
                            contentDescription = "Sound is off, tap to turn on",
                            tint = Color(0xFFFFB74D),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.vault_sound_muted_badge),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 7. Main MX Player Top + Center + Bottom Controls Overlay
            AnimatedVisibility(
                visible = showControls && !isScreenLocked && playbackError == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Top Gradient Header Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.84f), Color.Transparent)
                                )
                            )
                            .statusBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("private_player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Private Vault",
                                tint = Color.White
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = NeonMagentaBright,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = currentItem.title,
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (playlist.size > 1) {
                                    "Private Vault • ${currentIndex + 1} / ${playlist.size}"
                                } else {
                                    stringResource(R.string.vault_player_default_mute_note)
                                },
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Dedicated Sound ON / OFF Button with Mandatory Warning Dialog!
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(24.dp))
                                .clickable { requestSoundToggle() }
                                .testTag("private_player_sound_toggle_button"),
                            shape = RoundedCornerShape(24.dp),
                            color = if (isSoundEnabled) {
                                NeonMagentaBright.copy(alpha = 0.90f)
                            } else {
                                Color(0xFF1F1035).copy(alpha = 0.92f)
                            },
                            border = BorderStroke(
                                width = 1.2.dp,
                                color = if (isSoundEnabled) Color.White.copy(alpha = 0.65f) else Color(0xFFFFB74D)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSoundEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                    contentDescription = if (isSoundEnabled) "Mute sound" else "Turn sound on",
                                    tint = if (isSoundEnabled) Color.White else Color(0xFFFFB74D),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (isSoundEnabled) R.string.vault_sound_on_badge else R.string.vault_sound_muted_badge
                                    ),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    // Center MX Player Transport Controls (Prev | -10s | Play/Pause | +10s | Next)
                    if (activeGestureMode == MxGestureMode.NONE) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (playlist.size > 1) {
                                MxRoundIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous private video",
                                    enabled = currentIndex > 0,
                                    size = 48.dp,
                                    onClick = {
                                        if (currentIndex > 0) {
                                            currentIndex--
                                            isSoundEnabled = false
                                            flashPill("Sound reset to OFF")
                                        }
                                    },
                                    testTag = "private_player_prev_button"
                                )
                            }

                            MxRoundIconButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                size = 50.dp,
                                onClick = { skipBy(-10_000L) },
                                testTag = "private_player_rewind_button"
                            )

                            // Center glowing Play / Pause button
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .shadow(
                                        elevation = 18.dp,
                                        shape = CircleShape,
                                        ambientColor = NeonMagentaBright.copy(alpha = 0.8f),
                                        spotColor = NeonPurpleDeep.copy(alpha = 0.8f)
                                    )
                                    .clip(CircleShape)
                                    .background(VeloPrimaryGradientBrush)
                                    .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                                    .clickable { togglePlayPause() }
                                    .testTag("private_player_play_pause_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause video" else "Play video",
                                    tint = Color.White,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            MxRoundIconButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                size = 50.dp,
                                onClick = { skipBy(10_000L) },
                                testTag = "private_player_forward_button"
                            )

                            if (playlist.size > 1) {
                                MxRoundIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Next private video",
                                    enabled = currentIndex < playlist.lastIndex,
                                    size = 48.dp,
                                    onClick = {
                                        if (currentIndex < playlist.lastIndex) {
                                            currentIndex++
                                            isSoundEnabled = false
                                            flashPill("Sound reset to OFF")
                                        }
                                    },
                                    testTag = "private_player_next_button"
                                )
                            }
                        }
                    }

                    // Bottom Gradient Scrubber & MX Utility Row
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                )
                            )
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Subtle muted notice inside scrubber bar when sound is off
                        if (!isSoundEnabled) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFFFB74D).copy(alpha = 0.14f))
                                    .border(0.8.dp, Color(0xFFFFB74D).copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .clickable { requestSoundToggle() }
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VolumeOff,
                                    contentDescription = null,
                                    tint = Color(0xFFFFB74D),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Muted • Swipe horizontally to seek • Tap to unmute",
                                    color = Color(0xFFFFE0B2),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Time labels + interactive Seekbar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val displayPos = if (isScrubbingSlider) {
                                (sliderFraction * totalDurationMs).toLong()
                            } else {
                                currentPositionMs
                            }
                            Text(
                                text = formatPlayerDuration(displayPos),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.widthIn(min = 42.dp)
                            )

                            Slider(
                                value = sliderFraction.coerceIn(0f, 1f),
                                enabled = isPrepared,
                                onValueChange = { frac ->
                                    isScrubbingSlider = true
                                    sliderFraction = frac
                                    bumpControlsAutoHide()
                                },
                                onValueChangeFinished = {
                                    val target = (sliderFraction * totalDurationMs).toLong()
                                    seekPlayerTo(target)
                                    isScrubbingSlider = false
                                    bumpControlsAutoHide()
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = NeonMagentaBright,
                                    activeTrackColor = NeonMagentaBright,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                                    disabledThumbColor = Color.Gray,
                                    disabledActiveTrackColor = Color.Gray
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("private_player_seekbar")
                            )

                            Text(
                                text = formatPlayerDuration(totalDurationMs),
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.End,
                                modifier = Modifier.widthIn(min = 42.dp)
                            )
                        }

                        // MX Utility Controls Row: Lock | Speed | Loop | Aspect Fit | Rotate
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MxUtilityChip(
                                icon = Icons.Rounded.LockOpen,
                                label = "Lock",
                                onClick = {
                                    isScreenLocked = true
                                    showControls = false
                                    showUnlockHint = true
                                },
                                testTag = "private_player_lock_button"
                            )

                            Box {
                                MxUtilityChip(
                                    icon = Icons.Rounded.Speed,
                                    label = formatSpeedLabel(playbackSpeed),
                                    highlighted = abs(playbackSpeed - 1.0f) > 0.01f,
                                    onClick = {
                                        showSpeedMenu = !showSpeedMenu
                                        bumpControlsAutoHide()
                                    },
                                    testTag = "private_player_speed_button"
                                )
                                DropdownMenu(
                                    expanded = showSpeedMenu,
                                    onDismissRequest = { showSpeedMenu = false },
                                    containerColor = Color(0xFF190A30)
                                ) {
                                    MX_PLAYBACK_SPEEDS.forEach { spd ->
                                        val selected = abs(spd - playbackSpeed) < 0.01f
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = formatSpeedLabel(spd),
                                                    color = if (selected) NeonMagentaBright else Color.White,
                                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                                                )
                                            },
                                            onClick = {
                                                playbackSpeed = spd
                                                showSpeedMenu = false
                                                val mp = mediaPlayerRef.value
                                                if (mp != null && isPrepared && isPlaying) {
                                                    applySpeedIfPlaying(mp, spd)
                                                }
                                                flashPill("Speed: ${formatSpeedLabel(spd)}")
                                                bumpControlsAutoHide()
                                            }
                                        )
                                    }
                                }
                            }

                            MxUtilityChip(
                                icon = Icons.Rounded.Repeat,
                                label = if (isLooping) "Loop On" else "Loop",
                                highlighted = isLooping,
                                onClick = {
                                    isLooping = !isLooping
                                    flashPill(if (isLooping) "Loop On" else "Loop Off")
                                    bumpControlsAutoHide()
                                },
                                testTag = "private_player_loop_button"
                            )

                            if (isVideoItem) {
                                MxUtilityChip(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = aspectMode.label,
                                    highlighted = aspectMode != MxAspectMode.FIT,
                                    onClick = {
                                        aspectMode = aspectMode.next()
                                        flashPill("Screen: ${aspectMode.label}")
                                        bumpControlsAutoHide()
                                    },
                                    testTag = "private_player_aspect_button"
                                )

                                MxUtilityChip(
                                    icon = Icons.Rounded.ScreenRotation,
                                    label = if (isLandscape) "Portrait" else "Rotate",
                                    highlighted = isLandscape,
                                    onClick = {
                                        isLandscape = !isLandscape
                                        activity?.requestedOrientation = if (isLandscape) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        }
                                        bumpControlsAutoHide()
                                    },
                                    testTag = "private_player_rotate_button"
                                )
                            }
                        }
                    }
                }
            }

            // 8. Screen-Lock Floating Unlock Padlock (MX Player style)
            AnimatedVisibility(
                visible = isScreenLocked && showUnlockHint,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 20.dp, bottom = 28.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable {
                            isScreenLocked = false
                            showUnlockHint = false
                            showControls = true
                            bumpControlsAutoHide()
                        }
                        .testTag("private_player_unlock_button"),
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF1A0B33).copy(alpha = 0.9f),
                    border = BorderStroke(1.3.dp, NeonMagentaBright)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Unlock player controls",
                            tint = NeonMagentaBright,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Tap to Unlock",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 9. Mandatory Sound-ON Warning Confirmation Dialog
            if (showSoundWarningDialog) {
                PrivateSoundWarningDialog(
                    onConfirmContinue = { confirmEnableSound() },
                    onCancel = { showSoundWarningDialog = false }
                )
            }
        }
    }
}

@Composable
fun PrivateSoundWarningDialog(
    onConfirmContinue: () -> Unit,
    onCancel: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("private_sound_warning_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(
                width = 1.4.dp,
                brush = Brush.linearGradient(
                    listOf(Color(0xFFFFB74D), NeonMagentaBright, NeonPurpleDeep)
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .shadow(
                            elevation = 14.dp,
                            shape = CircleShape,
                            ambientColor = Color(0xFFFFB74D).copy(alpha = 0.5f),
                            spotColor = NeonMagentaBright.copy(alpha = 0.5f)
                        )
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFFF9800), NeonMagentaBright))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = "Sound warning",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.vault_sound_warning_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = stringResource(R.string.vault_sound_warning_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = velo.textSecondary,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VeloNeonSecondaryButton(
                        text = stringResource(R.string.vault_sound_warning_cancel),
                        onClick = onCancel,
                        tint = velo.textSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("private_sound_warning_cancel_button")
                    )

                    VeloNeonButton(
                        text = stringResource(R.string.vault_sound_warning_continue),
                        icon = Icons.Rounded.VolumeUp,
                        onClick = onConfirmContinue,
                        fontSize = 13.5.sp,
                        horizontalPadding = 12.dp,
                        glowElevation = 12.dp,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("private_sound_warning_continue_button")
                    )
                }
            }
        }
    }
}

@Composable
private fun MxRoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (enabled) 0.56f else 0.28f))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = if (enabled) 0.32f else 0.12f),
                shape = CircleShape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(size * 0.54f)
        )
    }
}

@Composable
private fun MxUtilityChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) NeonMagentaBright.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) NeonMagentaBright else Color.White,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = if (highlighted) NeonMagentaBright else Color.White.copy(alpha = 0.88f),
            fontSize = 10.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MxSkipPulseBadge(
    icon: ImageVector,
    label: String
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.72f),
        border = BorderStroke(1.2.dp, NeonMagentaBright.copy(alpha = 0.8f)),
        modifier = Modifier.size(82.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = label,
                color = NeonMagentaBright,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun MxVerticalMeterHud(
    icon: ImageVector,
    label: String,
    fraction: Float,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Black.copy(alpha = 0.76f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height(110.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction.coerceIn(0f, 1f))
                        .clip(RoundedCornerShape(4.dp))
                        .background(accent)
                )
            }
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun applyTextureAspectTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    mode: MxAspectMode
) {
    val viewW = textureView.width.toFloat()
    val viewH = textureView.height.toFloat()
    if (viewW <= 0f || viewH <= 0f || videoWidth <= 0 || videoHeight <= 0) return

    val viewRatio = viewW / viewH
    val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()

    val (scaleX, scaleY) = when (mode) {
        MxAspectMode.STRETCH -> 1f to 1f
        MxAspectMode.FIT -> {
            if (videoRatio > viewRatio) 1f to (viewRatio / videoRatio)
            else (videoRatio / viewRatio) to 1f
        }
        MxAspectMode.FILL -> {
            if (videoRatio > viewRatio) (videoRatio / viewRatio) to 1f
            else 1f to (viewRatio / videoRatio)
        }
        MxAspectMode.WIDE_16_9 -> {
            val targetRatio = 16f / 9f
            if (targetRatio > viewRatio) 1f to (viewRatio / targetRatio)
            else (targetRatio / viewRatio) to 1f
        }
    }

    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
    textureView.setTransform(matrix)
}

private fun formatPlayerDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) String.format("%d:%02d:%02d", hrs, mins, secs)
    else String.format("%02d:%02d", mins, secs)
}

private fun formatSpeedLabel(speed: Float): String {
    return when {
        abs(speed - 1.0f) < 0.01f -> "1x"
        abs(speed - 2.0f) < 0.01f -> "2x"
        abs(speed - 0.5f) < 0.01f -> "0.5x"
        abs(speed - 1.5f) < 0.01f -> "1.5x"
        else -> "${speed}x"
    }
}

private tailrec fun Context.findHostingActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostingActivity()
    else -> null
}
