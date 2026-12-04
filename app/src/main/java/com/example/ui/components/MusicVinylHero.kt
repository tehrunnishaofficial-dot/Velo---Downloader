package com.example.ui.components

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Centerpiece glowing 3D metallic brushed-purple vinyl record flanked by symmetric
 * neon magenta-purple equalizer soundwave bars and floating luminous music notes.
 */
@Composable
fun MusicVinylVisualizerHero(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val infiniteTransition = rememberInfiniteTransition(label = "music_vinyl_hero")

    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "eq_wave_phase"
    )

    val noteFloat by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floating_notes"
    )

    val rimPulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vinyl_rim_pulse"
    )

    // Smooth continuous rotation that pauses in place without snapping back
    var discAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            var lastNanos = withFrameNanos { it }
            while (isPlaying) {
                val now = withFrameNanos { it }
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastNanos = now
                discAngle = (discAngle + dt * 28f) % 360f
            }
        }
    }

    // Reference waveform silhouette profile (inner-near-disc -> outer edge dots)
    val baseProfile = remember {
        floatArrayOf(
            0.34f, 0.56f, 0.44f, 0.72f, 0.96f, 0.62f, 0.80f,
            0.36f, 0.28f, 0.16f, 0.24f, 0.13f, 0.08f, 0.04f
        )
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        // 1. Background neon soundwave equalizer bars extending symmetrically left & right
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w * 0.5f
            val centerY = h * 0.5f
            val discRadius = (minOf(h * 0.44f, w * 0.265f))

            // Soft wide ambient violet haze behind the entire visualizer
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonVioletBright.copy(alpha = if (velo.isDark) 0.34f * rimPulse else 0.18f),
                        NeonMagentaBright.copy(alpha = if (velo.isDark) 0.14f else 0.07f),
                        Color.Transparent
                    ),
                    center = Offset(centerX, centerY),
                    radius = discRadius * 1.95f
                ),
                center = Offset(centerX, centerY),
                radius = discRadius * 1.95f
            )

            // Equalizer bars on both sides
            val startOffset = discRadius * 0.98f
            val availableSide = (centerX - startOffset - 4.dp.toPx()).coerceAtLeast(24.dp.toPx())
            val barCount = baseProfile.size
            val step = availableSide / barCount
            val maxHalfHeight = discRadius * 0.62f
            val coreWidth = (step * 0.40f).coerceIn(1.6.dp.toPx(), 3.2.dp.toPx())

            for (i in 0 until barCount) {
                val base = baseProfile[i]
                val dynamicMod = if (isPlaying) {
                    val f1 = sin(wavePhase * 2f - i * 0.65f)
                    val f2 = sin(wavePhase * 3f + i * 1.15f)
                    (0.76f + 0.36f * (0.6f * f1 + 0.4f * f2)).coerceIn(0.32f, 1.24f)
                } else {
                    1f + 0.06f * sin(wavePhase - i * 0.45f)
                }
                val halfBar = (base * dynamicMod * maxHalfHeight).coerceAtLeast(1.8.dp.toPx())
                val edgeFade = (1f - (i.toFloat() / barCount) * 0.48f).coerceIn(0.35f, 1f)

                val leftX = centerX - startOffset - (i + 0.35f) * step
                val rightX = centerX + startOffset + (i + 0.35f) * step

                listOf(leftX, rightX).forEach { x ->
                    val topY = centerY - halfBar
                    val botY = centerY + halfBar
                    if (halfBar <= 3.dp.toPx()) {
                        drawCircle(
                            color = NeonMagentaBright.copy(alpha = 0.55f * edgeFade),
                            radius = coreWidth * 0.6f,
                            center = Offset(x, centerY)
                        )
                    } else {
                        // Soft optical bloom behind bar
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    NeonVioletBright.copy(alpha = 0.28f * edgeFade),
                                    NeonMagentaBright.copy(alpha = 0.42f * edgeFade),
                                    NeonVioletBright.copy(alpha = 0.28f * edgeFade),
                                    Color.Transparent
                                ),
                                startY = topY - 4.dp.toPx(),
                                endY = botY + 4.dp.toPx()
                            ),
                            start = Offset(x, topY),
                            end = Offset(x, botY),
                            strokeWidth = coreWidth * 2.8f,
                            cap = StrokeCap.Round
                        )
                        // Sharp glowing vertical equalizer bar
                        drawLine(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color(0xFF7B2CFF).copy(alpha = 0.85f * edgeFade),
                                    0.24f to Color(0xFFD946EF).copy(alpha = 0.95f * edgeFade),
                                    0.50f to Color(0xFFFF9BFF).copy(alpha = 0.98f * edgeFade),
                                    0.76f to Color(0xFFD946EF).copy(alpha = 0.95f * edgeFade),
                                    1.00f to Color(0xFF6A11FF).copy(alpha = 0.85f * edgeFade)
                                ),
                                startY = topY,
                                endY = botY
                            ),
                            start = Offset(x, topY),
                            end = Offset(x, botY),
                            strokeWidth = coreWidth,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }

        // 2. Three floating glowing neon music notes positioned to match reference image
        FloatingNeonNote(
            icon = BeamedMusicNoteIcon,
            sizeDp = 28,
            tint = Color(0xFFE056FF),
            tiltDeg = -5f,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 44.dp)
                .offset(y = noteFloat.dp)
        )
        FloatingNeonNote(
            icon = BeamedMusicNoteIcon,
            sizeDp = 27,
            tint = Color(0xFFD34DFF),
            tiltDeg = -4f,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 14.dp, start = 36.dp)
                .offset(y = (-noteFloat * 0.85f).dp)
        )
        FloatingNeonNote(
            icon = Icons.Rounded.MusicNote,
            sizeDp = 29,
            tint = Color(0xFFC042FF),
            tiltDeg = 6f,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 16.dp, end = 34.dp)
                .offset(y = (noteFloat * 0.7f).dp)
        )

        // 3. Center 3D Anisotropic Brushed-Purple Vinyl Disc + Rotating Brand Orbit Hub
        val discSize = 188.dp
        Box(
            modifier = Modifier.size(discSize + 20.dp),
            contentAlignment = Alignment.Center
        ) {
            // Static outer double-halo & metallic anisotropic sheen (light source stays diagonal!)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = discSize.toPx() / 2f

                // Outer soft ambient purple ring shadow/halo
                drawCircle(
                    color = NeonVioletBright.copy(alpha = 0.24f * rimPulse),
                    radius = r + 10.dp.toPx(),
                    center = c,
                    style = Stroke(width = 1.4.dp.toPx())
                )
                drawCircle(
                    color = NeonMagentaBright.copy(alpha = 0.14f * rimPulse),
                    radius = r + 4.dp.toPx(),
                    center = c,
                    style = Stroke(width = 12.dp.toPx())
                )

                // Deep dark vinyl disc base
                drawCircle(
                    color = Color(0xFF06020F),
                    radius = r,
                    center = c
                )

                // Classic conical anisotropic metallic vinyl reflection (top-left & bottom-right bright purple rays)
                drawCircle(
                    brush = Brush.sweepGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFF1A0738),
                            0.08f to Color(0xFF6B21E8),
                            0.14f to Color(0xFFD8B4FE),
                            0.18f to Color(0xFF9E3DFF),
                            0.25f to Color(0xFF1B073A),
                            0.36f to Color(0xFF06020F),
                            0.46f to Color(0xFF130529),
                            0.57f to Color(0xFF641FE0),
                            0.63f to Color(0xFFECD1FF),
                            0.67f to Color(0xFFB44CFF),
                            0.74f to Color(0xFF230A4A),
                            0.86f to Color(0xFF06020E),
                            1.00f to Color(0xFF1A0738)
                        ),
                        center = c
                    ),
                    radius = r * 0.985f,
                    center = c
                )

                // Subtle radial vignette giving recessed concave vinyl depth
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFF06020E),
                            0.42f to Color(0xFF06020E).copy(alpha = 0.85f),
                            0.50f to Color.Transparent,
                            0.86f to Color.Transparent,
                            1.00f to Color(0xFF090218).copy(alpha = 0.65f)
                        ),
                        center = c,
                        radius = r
                    ),
                    radius = r,
                    center = c
                )

                // Concentric micro-grooves across the vinyl playing surface
                val innerGroove = r * 0.48f
                val outerGroove = r * 0.96f
                val grooveCount = 24
                for (g in 0 until grooveCount) {
                    val frac = g.toFloat() / grooveCount
                    val gr = innerGroove + (outerGroove - innerGroove) * frac
                    val isAccent = g % 3 == 0
                    drawCircle(
                        color = if (isAccent) {
                            Color.White.copy(alpha = 0.085f)
                        } else {
                            Color.Black.copy(alpha = 0.42f)
                        },
                        radius = gr,
                        center = c,
                        style = Stroke(width = if (isAccent) 0.65.dp.toPx() else 0.85.dp.toPx())
                    )
                }

                // Bright luminous neon outer rim ring
                drawCircle(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFFFFFFFF),
                            0.18f to Color(0xFFF5A3FF),
                            0.45f to Color(0xFF8B2CF5),
                            0.72f to Color(0xFFD946EF),
                            1.00f to Color(0xFFFFFFFF)
                        ),
                        start = Offset(c.x - r, c.y - r),
                        end = Offset(c.x + r, c.y + r)
                    ),
                    radius = r,
                    center = c,
                    style = Stroke(width = 2.6.dp.toPx())
                )

                // Inner dark bezel ring around center label hub
                val hubR = r * 0.445f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF280B54),
                            Color(0xFF0E0422),
                            Color(0xFF05010E)
                        ),
                        center = c,
                        radius = hubR
                    ),
                    radius = hubR,
                    center = c
                )
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFE6B8FF).copy(alpha = 0.85f),
                            NeonVioletBright.copy(alpha = 0.65f),
                            NeonMagentaBright.copy(alpha = 0.8f)
                        ),
                        start = Offset(c.x - hubR, c.y - hubR),
                        end = Offset(c.x + hubR, c.y + hubR)
                    ),
                    radius = hubR,
                    center = c,
                    style = Stroke(width = 1.25.dp.toPx())
                )
            }

            // Rotating center brand orbit logo inside the vinyl hub
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .graphicsLayer { rotationZ = discAngle }
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    NeonMagentaBright.copy(alpha = 0.30f),
                                    Color.Transparent
                                ),
                                radius = size.minDimension * 0.58f
                            )
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_brand_logo),
                    contentDescription = "Music Player Disc Logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(56.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingNeonNote(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    sizeDp: Int,
    tint: Color,
    tiltDeg: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size((sizeDp + 12).dp)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            tint.copy(alpha = 0.34f),
                            Color.Transparent
                        ),
                        radius = size.minDimension * 0.62f
                    )
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(sizeDp.dp)
                .rotate(tiltDeg)
        )
    }
}

/**
 * Sleek glowing neon magenta-violet seek bar with glowing white circular thumb.
 */
@Composable
fun NeonMusicSeekBar(
    progress: Float,
    enabled: Boolean,
    onSeekChange: (Float) -> Unit,
    onSeekFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val clamped = progress.coerceIn(0f, 1f)
    var latestProgress by remember { mutableFloatStateOf(clamped) }
    LaunchedEffect(clamped) { latestProgress = clamped }

    val inactiveColor = if (velo.isDark) {
        Color.White.copy(alpha = 0.19f)
    } else {
        velo.border.copy(alpha = 0.35f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    latestProgress = frac
                    onSeekChange(frac)
                    onSeekFinished(frac)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestProgress = frac
                        onSeekChange(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestProgress = frac
                        onSeekChange(frac)
                    },
                    onDragEnd = { onSeekFinished(latestProgress) },
                    onDragCancel = { onSeekFinished(latestProgress) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
        ) {
            val trackH = 4.6.dp.toPx()
            val cy = size.height / 2f
            val thumbR = 6.dp.toPx()
            val usableW = (size.width - thumbR * 2f).coerceAtLeast(1f)
            val startX = thumbR
            val endX = size.width - thumbR
            val thumbX = startX + usableW * clamped

            // Inactive background track
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(startX, cy - trackH / 2f),
                size = Size(endX - startX, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
            )

            // Active glowing neon gradient track
            val activeW = (thumbX - startX).coerceAtLeast(trackH)
            if (clamped > 0.002f) {
                drawRoundRect(
                    color = NeonMagentaBright.copy(alpha = 0.32f),
                    topLeft = Offset(startX, cy - trackH * 1.15f),
                    size = Size(activeW, trackH * 2.3f),
                    cornerRadius = CornerRadius(trackH, trackH)
                )
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFFFF6BF8),
                            NeonMagentaBright,
                            NeonVioletBright
                        ),
                        startX = startX,
                        endX = thumbX.coerceAtLeast(startX + 10f)
                    ),
                    topLeft = Offset(startX, cy - trackH / 2f),
                    size = Size(activeW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                )
            }

            // Soft radial magenta-white optical bloom behind thumb
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.00f to Color.White.copy(alpha = 0.85f),
                        0.38f to NeonMagentaBright.copy(alpha = 0.52f),
                        0.72f to NeonVioletBright.copy(alpha = 0.18f),
                        1.00f to Color.Transparent
                    ),
                    center = Offset(thumbX, cy),
                    radius = thumbR * 2.7f
                ),
                center = Offset(thumbX, cy),
                radius = thumbR * 2.7f
            )

            // Pure white glowing thumb dot
            drawCircle(
                color = Color.White,
                radius = thumbR,
                center = Offset(thumbX, cy)
            )
        }
    }
}

/**
 * Rounded-square track album artwork tile that loads real album covers via Coil and falls back
 * to rich curated neon artwork tiles matching the Music tab reference aesthetic.
 */
@Composable
fun MusicTrackArtworkTile(
    albumArtUri: Uri?,
    seed: Long,
    isPlayingCurrent: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val variant = (abs(seed) % 3L).toInt()
    val borderBrush = if (isPlayingCurrent) {
        Brush.linearGradient(listOf(Color(0xFFFF6BF8), NeonMagentaBright, NeonVioletBright))
    } else {
        Brush.linearGradient(
            listOf(
                Color(0xFF9E4BFF).copy(alpha = 0.72f),
                Color(0xFF4F2BFF).copy(alpha = 0.55f)
            )
        )
    }

    Box(
        modifier = modifier
            .size(52.dp)
            .clip(shape)
            .border(width = if (isPlayingCurrent) 1.5.dp else 1.dp, brush = borderBrush, shape = shape),
        contentAlignment = Alignment.Center
    ) {
        if (albumArtUri != null) {
            SubcomposeAsyncImage(
                model = albumArtUri,
                contentDescription = "Track artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = { ProceduralNeonArtwork(variant = variant) },
                loading = { ProceduralNeonArtwork(variant = variant) }
            )
        } else {
            ProceduralNeonArtwork(variant = variant)
        }

        if (isPlayingCurrent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF1A0636).copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(VeloPrimaryGradientBrush),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Playing",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProceduralNeonArtwork(variant: Int) {
    when (variant) {
        0 -> {
            // Twilight neon purple synthwave mountains silhouette
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF5D2BFF), Color(0xFFB53EFF), Color(0xFFFF64F2))
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFFE5FF).copy(alpha = 0.7f), Color.Transparent),
                        center = Offset(w * 0.5f, h * 0.42f),
                        radius = w * 0.42f
                    ),
                    center = Offset(w * 0.5f, h * 0.42f),
                    radius = w * 0.42f
                )
                val backHill = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, h * 0.64f)
                    lineTo(w * 0.28f, h * 0.48f)
                    lineTo(w * 0.55f, h * 0.68f)
                    lineTo(w * 0.82f, h * 0.46f)
                    lineTo(w, h * 0.60f)
                    lineTo(w, h)
                    close()
                }
                drawPath(backHill, color = Color(0xFF3E1488))
                val frontHill = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, h * 0.78f)
                    lineTo(w * 0.36f, h * 0.65f)
                    lineTo(w * 0.68f, h * 0.80f)
                    lineTo(w, h * 0.70f)
                    lineTo(w, h)
                    close()
                }
                drawPath(frontHill, color = Color(0xFF14052E))
            }
        }
        1 -> {
            // Glowing electric neon blue-violet music note on midnight canvas
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF141E5C), Color(0xFF07061C))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF60A5FA).copy(alpha = 0.65f), Color.Transparent),
                                    radius = size.minDimension * 0.62f
                                )
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = BeamedMusicNoteIcon,
                        contentDescription = null,
                        tint = Color(0xFFC4E2FF),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
        else -> {
            // Warm neon sunset horizon over reflective purple water
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color(0xFF541D8C),
                            0.42f to Color(0xFFE94B9F),
                            0.64f to Color(0xFFFFB26B),
                            1.00f to Color(0xFF1E083E)
                        )
                    )
                )
                drawCircle(
                    color = Color(0xFFFFEEAA),
                    radius = w * 0.21f,
                    center = Offset(w * 0.38f, h * 0.56f)
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF42126F).copy(alpha = 0.65f), Color(0xFF130429))
                    ),
                    topLeft = Offset(0f, h * 0.64f),
                    size = Size(w, h * 0.36f)
                )
                drawLine(
                    color = Color(0xFFFFD699).copy(alpha = 0.72f),
                    start = Offset(w * 0.20f, h * 0.73f),
                    end = Offset(w * 0.56f, h * 0.73f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFFFA9D6).copy(alpha = 0.6f),
                    start = Offset(w * 0.27f, h * 0.82f),
                    end = Offset(w * 0.50f, h * 0.82f),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
