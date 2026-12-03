package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ObsidianNeonWavesBackground(modifier: Modifier = Modifier) {
    val velo = LocalVeloColors.current
    val isDark = velo.isDark
    val waveAlphaScale = if (isDark) 1f else 0.45f

    val infiniteTransition = rememberInfiniteTransition(label = "bg_waves")
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_drift"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val dy = sin(drift) * (h * 0.015f)
        val dx = cos(drift) * (w * 0.02f)

        // Base Canvas (Deep Obsidian in Dark Mode, Soft Pearl-Lavender in Light Mode)
        drawRect(color = velo.background)

        // Top-left ambient neon purple glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonVioletBright.copy(alpha = 0.28f * waveAlphaScale),
                    NeonPurpleDeep.copy(alpha = 0.12f * waveAlphaScale),
                    Color.Transparent
                ),
                center = Offset(w * 0.12f, h * 0.10f),
                radius = w * 0.65f
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.12f, h * 0.10f)
        )

        // Sweeping Top-Left Ribbon Wave
        val topLeftWave = Path().apply {
            moveTo(-w * 0.1f, -h * 0.05f)
            cubicTo(
                w * 0.18f + dx, h * 0.08f,
                -w * 0.05f, h * 0.28f + dy,
                w * 0.22f, h * 0.44f
            )
            cubicTo(
                -w * 0.02f, h * 0.30f - dy,
                -w * 0.06f, h * 0.12f,
                w * 0.36f, -h * 0.04f
            )
            close()
        }
        drawPath(
            path = topLeftWave,
            brush = Brush.linearGradient(
                colors = listOf(
                    NeonMagentaBright.copy(alpha = 0.32f * waveAlphaScale),
                    NeonVioletBright.copy(alpha = 0.22f * waveAlphaScale),
                    NeonPurpleDeep.copy(alpha = 0.06f * waveAlphaScale)
                ),
                start = Offset(0f, 0f),
                end = Offset(w * 0.35f, h * 0.45f)
            )
        )

        // Mid-right sweeping ribbon behind phone
        val midRightWave = Path().apply {
            moveTo(w * 1.1f, h * 0.16f + dy)
            cubicTo(
                w * 0.72f + dx, h * 0.24f,
                w * 0.75f, h * 0.48f,
                w * 1.12f, h * 0.56f - dy
            )
            lineTo(w * 1.15f, h * 0.25f)
            close()
        }
        drawPath(
            path = midRightWave,
            brush = Brush.linearGradient(
                colors = listOf(
                    NeonPurpleDeep.copy(alpha = 0.08f * waveAlphaScale),
                    NeonVioletBright.copy(alpha = 0.28f * waveAlphaScale),
                    NeonMagentaBright.copy(alpha = 0.22f * waveAlphaScale)
                ),
                start = Offset(w * 0.7f, h * 0.2f),
                end = Offset(w, h * 0.55f)
            )
        )

        // Center-Hero Neon Glow Pool
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonMagentaBright.copy(alpha = 0.24f * waveAlphaScale),
                    NeonVioletBright.copy(alpha = 0.15f * waveAlphaScale),
                    Color.Transparent
                ),
                center = Offset(w * 0.50f, h * 0.38f),
                radius = w * 0.62f
            ),
            radius = w * 0.62f,
            center = Offset(w * 0.50f, h * 0.38f)
        )

        // Bottom Horizon Ribbon above Navigation Pill
        val bottomWave = Path().apply {
            moveTo(-w * 0.05f, h * 0.86f + dy * 0.6f)
            cubicTo(
                w * 0.28f, h * 0.80f - dy * 0.5f,
                w * 0.68f, h * 0.90f + dy * 0.5f,
                w * 1.08f, h * 0.82f
            )
            lineTo(w * 1.08f, h * 1.05f)
            lineTo(-w * 0.05f, h * 1.05f)
            close()
        }
        drawPath(
            path = bottomWave,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    NeonPurpleDeep.copy(alpha = 0.18f * waveAlphaScale),
                    NeonVioletBright.copy(alpha = 0.34f * waveAlphaScale),
                    NeonMagentaBright.copy(alpha = 0.28f * waveAlphaScale)
                )
            )
        )

        // Bottom subtle glow line
        drawPath(
            path = Path().apply {
                moveTo(-w * 0.05f, h * 0.86f + dy * 0.6f)
                cubicTo(
                    w * 0.28f, h * 0.80f - dy * 0.5f,
                    w * 0.68f, h * 0.90f + dy * 0.5f,
                    w * 1.08f, h * 0.82f
                )
            },
            brush = Brush.horizontalGradient(
                colors = listOf(
                    NeonVioletBright.copy(alpha = 0.25f * waveAlphaScale),
                    NeonMagentaBright.copy(alpha = 0.65f * waveAlphaScale),
                    NeonVioletBright.copy(alpha = 0.35f * waveAlphaScale)
                )
            ),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun BrandPlayOrbitLogo(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "brand_logo")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_pulse"
    )

    Box(
        modifier = modifier.size(64.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonMagentaBright.copy(alpha = 0.34f * pulse),
                        NeonVioletBright.copy(alpha = 0.14f * pulse),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.minDimension * 0.62f
                ),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width / 2f, size.height / 2f)
            )
        }

        Image(
            painter = painterResource(id = R.drawable.ic_brand_logo),
            contentDescription = "App Brand Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(2.dp)
                .scale(pulse)
        )
    }
}

@Composable
fun AnimatedNeonPhoneHero(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "hero_phone")

    val floatY by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float_y"
    )

    val arrowBob by infiniteTransition.animateFloat(
        initialValue = -4f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "arrow_bob"
    )

    val glowPulse by infiniteTransition.animateFloat(
        initialValue = 0.75f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    val starTwinkleA by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "star_a"
    )

    val starTwinkleB by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "star_b"
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f + floatY.dp.toPx()

            val phoneW = (minOf(w, h) * 0.48f).coerceAtLeast(120.dp.toPx())
            val phoneH = phoneW * 1.72f
            val ringW = phoneW * 1.92f
            val ringH = phoneW * 0.62f

            // Radiant neon floor reflection beneath the phone
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        NeonMagentaBright.copy(alpha = 0.48f * glowPulse),
                        NeonVioletBright.copy(alpha = 0.26f * glowPulse),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy + phoneH * 0.46f),
                    radius = phoneW * 1.15f
                ),
                topLeft = Offset(cx - phoneW * 0.95f, cy + phoneH * 0.30f),
                size = Size(phoneW * 1.9f, phoneH * 0.34f)
            )

            // Back half of the 3D Neon Orbit Ring (behind the tilted phone)
            rotate(degrees = -16f, pivot = Offset(cx, cy + phoneH * 0.04f)) {
                drawArc(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            NeonVioletBright.copy(alpha = 0.65f),
                            NeonMagentaBright.copy(alpha = 0.9f),
                            NeonPurpleDeep.copy(alpha = 0.6f)
                        )
                    ),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - ringW / 2f, cy + phoneH * 0.04f - ringH / 2f),
                    size = Size(ringW, ringH),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Tilted 3D Phone Body + Screen + Video Card + Bouncing Download Arrow
            withTransform({
                rotate(degrees = 11f, pivot = Offset(cx, cy))
            }) {
                val left = cx - phoneW / 2f
                val top = cy - phoneH / 2f
                val corner = 26.dp.toPx()

                // Soft outer bloom around phone frame
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            NeonMagentaBright.copy(alpha = 0.38f * glowPulse),
                            NeonVioletBright.copy(alpha = 0.32f * glowPulse)
                        )
                    ),
                    topLeft = Offset(left - 5.dp.toPx(), top - 5.dp.toPx()),
                    size = Size(phoneW + 10.dp.toPx(), phoneH + 10.dp.toPx()),
                    cornerRadius = CornerRadius(corner + 4.dp.toPx()),
                    style = Stroke(width = 6.dp.toPx())
                )

                // 3D Right Side Bezel Depth
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFDF9BFF), NeonMagentaBright, NeonPurpleDeep)
                    ),
                    topLeft = Offset(left + 5.dp.toPx(), top + 2.dp.toPx()),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(corner)
                )

                // Main Phone Screen Chassis
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF190A33), Color(0xFF0A0416), Color(0xFF1A0736))
                    ),
                    topLeft = Offset(left, top),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(corner)
                )

                // Inner Screen Subtle Radial Glow
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeonMagentaBright.copy(alpha = 0.24f),
                            NeonVioletBright.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy + phoneH * 0.1f),
                        radius = phoneH * 0.55f
                    ),
                    topLeft = Offset(left + 4.dp.toPx(), top + 4.dp.toPx()),
                    size = Size(phoneW - 8.dp.toPx(), phoneH - 8.dp.toPx()),
                    cornerRadius = CornerRadius(corner - 3.dp.toPx())
                )

                // Crisp Neon Rim Outline
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFFFB0FF),
                            NeonMagentaBright,
                            NeonVioletBright,
                            Color(0xFFFF9BFF)
                        ),
                        start = Offset(left, top),
                        end = Offset(left + phoneW, top + phoneH)
                    ),
                    topLeft = Offset(left, top),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(corner),
                    style = Stroke(width = 2.4.dp.toPx())
                )

                // Top Notch & Speaker Pill
                drawRoundRect(
                    color = Color(0xFF2B1650),
                    topLeft = Offset(cx - phoneW * 0.16f, top + 9.dp.toPx()),
                    size = Size(phoneW * 0.32f, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )

                // Inner Video Card inside Phone Screen
                val cardW = phoneW * 0.68f
                val cardH = cardW * 0.64f
                val cardLeft = cx - cardW / 2f
                val cardTop = top + phoneH * 0.19f
                val cardCorner = 15.dp.toPx()

                // Video card glow
                drawRoundRect(
                    color = NeonMagentaBright.copy(alpha = 0.30f * glowPulse),
                    topLeft = Offset(cardLeft - 3.dp.toPx(), cardTop - 3.dp.toPx()),
                    size = Size(cardW + 6.dp.toPx(), cardH + 6.dp.toPx()),
                    cornerRadius = CornerRadius(cardCorner + 2.dp.toPx())
                )

                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(NeonMagentaBright, NeonVioletBright, NeonPurpleDeep),
                        start = Offset(cardLeft, cardTop),
                        end = Offset(cardLeft + cardW, cardTop + cardH)
                    ),
                    topLeft = Offset(cardLeft, cardTop),
                    size = Size(cardW, cardH),
                    cornerRadius = CornerRadius(cardCorner)
                )

                // White Play Triangle inside Video Card
                val triSize = cardH * 0.44f
                val cardCenterX = cx
                val cardCenterY = cardTop + cardH / 2f
                val playPath = Path().apply {
                    moveTo(cardCenterX - triSize * 0.38f, cardCenterY - triSize * 0.52f)
                    lineTo(cardCenterX + triSize * 0.56f, cardCenterY)
                    lineTo(cardCenterX - triSize * 0.38f, cardCenterY + triSize * 0.52f)
                    close()
                }
                drawPath(path = playPath, color = Color.White)

                // Bouncing White Download Arrow inside Phone Screen
                val arrowCenterY = top + phoneH * 0.62f + arrowBob.dp.toPx()
                val shaftW = phoneW * 0.12f
                val shaftH = phoneH * 0.13f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.32f), Color.Transparent),
                        center = Offset(cx, arrowCenterY),
                        radius = phoneW * 0.25f
                    ),
                    radius = phoneW * 0.25f,
                    center = Offset(cx, arrowCenterY)
                )

                val arrowPath = Path().apply {
                    moveTo(cx - shaftW / 2f, arrowCenterY - shaftH * 0.85f)
                    lineTo(cx + shaftW / 2f, arrowCenterY - shaftH * 0.85f)
                    lineTo(cx + shaftW / 2f, arrowCenterY - shaftH * 0.05f)
                    lineTo(cx + shaftW * 1.45f, arrowCenterY - shaftH * 0.05f)
                    lineTo(cx, arrowCenterY + shaftH * 0.68f)
                    lineTo(cx - shaftW * 1.45f, arrowCenterY - shaftH * 0.05f)
                    lineTo(cx - shaftW / 2f, arrowCenterY - shaftH * 0.05f)
                    close()
                }
                drawPath(path = arrowPath, color = Color.White)

                // Glowing U-Shaped Download Tray at bottom of phone screen
                val trayW = phoneW * 0.54f
                val trayH = phoneH * 0.12f
                val trayLeft = cx - trayW / 2f
                val trayTop = top + phoneH * 0.67f
                val trayPath = Path().apply {
                    moveTo(trayLeft, trayTop)
                    lineTo(trayLeft, trayTop + trayH - 10.dp.toPx())
                    quadraticTo(trayLeft, trayTop + trayH, trayLeft + 10.dp.toPx(), trayTop + trayH)
                    lineTo(trayLeft + trayW - 10.dp.toPx(), trayTop + trayH)
                    quadraticTo(trayLeft + trayW, trayTop + trayH, trayLeft + trayW, trayTop + trayH - 10.dp.toPx())
                    lineTo(trayLeft + trayW, trayTop)
                }
                drawPath(
                    path = trayPath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFF7B4DFF), NeonMagentaBright, Color(0xFFFF8BFF))
                    ),
                    style = Stroke(
                        width = 8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // Front half of the 3D Neon Orbit Ring (sweeping IN FRONT of the tilted phone)
            rotate(degrees = -16f, pivot = Offset(cx, cy + phoneH * 0.04f)) {
                val rectTopLeft = Offset(cx - ringW / 2f, cy + phoneH * 0.04f - ringH / 2f)
                val arcSize = Size(ringW, ringH)

                drawArc(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            NeonVioletBright.copy(alpha = 0.25f),
                            NeonMagentaBright.copy(alpha = 0.55f * glowPulse),
                            Color(0xFFFFB5FF).copy(alpha = 0.45f * glowPulse)
                        )
                    ),
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = rectTopLeft,
                    size = arcSize,
                    style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                )

                drawArc(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFFB366FF),
                            NeonMagentaBright,
                            Color(0xFFFFC8FF)
                        )
                    ),
                    startAngle = 2f,
                    sweepAngle = 176f,
                    useCenter = false,
                    topLeft = rectTopLeft,
                    size = arcSize,
                    style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Twinkling 4-Point Neon Sparkle Stars surrounding the Hero Phone
            drawFourPointStar(
                center = Offset(cx - phoneW * 0.88f, cy - phoneH * 0.26f),
                radius = 12.dp.toPx() * starTwinkleA,
                color = Color(0xFFFFB3FF).copy(alpha = 0.92f * starTwinkleA)
            )
            drawFourPointStar(
                center = Offset(cx - phoneW * 1.05f, cy - phoneH * 0.11f),
                radius = 7.dp.toPx() * starTwinkleB,
                color = Color(0xFFE07CFF).copy(alpha = 0.85f * starTwinkleB)
            )
            drawFourPointStar(
                center = Offset(cx - phoneW * 0.88f, cy + phoneH * 0.34f),
                radius = 9.dp.toPx() * starTwinkleB,
                color = Color(0xFFFF9BFF).copy(alpha = 0.88f * starTwinkleB)
            )
            drawFourPointStar(
                center = Offset(cx + phoneW * 0.98f, cy + phoneH * 0.14f),
                radius = 12.dp.toPx() * starTwinkleA,
                color = Color(0xFFFF9EFF).copy(alpha = 0.90f * starTwinkleA)
            )
            drawFourPointStar(
                center = Offset(cx + phoneW * 0.80f, cy + phoneH * 0.31f),
                radius = 7.dp.toPx() * starTwinkleB,
                color = Color(0xFFD67CFF).copy(alpha = 0.82f * starTwinkleB)
            )
        }
    }
}

private fun DrawScope.drawFourPointStar(
    center: Offset,
    radius: Float,
    color: Color
) {
    val inner = radius * 0.22f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + inner * 0.4f, center.y - inner * 0.4f, center.x + radius, center.y)
        quadraticTo(center.x + inner * 0.4f, center.y + inner * 0.4f, center.x, center.y + radius)
        quadraticTo(center.x - inner * 0.4f, center.y + inner * 0.4f, center.x - radius, center.y)
        quadraticTo(center.x - inner * 0.4f, center.y - inner * 0.4f, center.x, center.y - radius)
        close()
    }
    drawPath(path = path, color = color)
}
