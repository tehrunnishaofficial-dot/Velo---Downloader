package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NavGlassInactiveTint
import com.example.ui.theme.NavGlassLightModeMid
import com.example.ui.theme.NavGlassLightModeTop
import com.example.ui.theme.NavGlassObsidianBottom
import com.example.ui.theme.NavGlassObsidianMid
import com.example.ui.theme.NavGlassObsidianTop
import com.example.ui.theme.NavGlassPillBottomRight
import com.example.ui.theme.NavGlassPillMidHigh
import com.example.ui.theme.NavGlassPillMidLow
import com.example.ui.theme.NavGlassPillTopLeft
import com.example.ui.theme.NavGlassRimLavender
import com.example.ui.theme.NavGlassRimMagenta
import com.example.ui.theme.NavGlassRimViolet
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import kotlin.math.abs

@Immutable
data class GlassNavItem(
    val route: String,
    val title: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

/**
 * Compact futuristic glassmorphism capsule bottom navigation bar featuring:
 * - Deep black-violet glass core with curved double-bevel acrylic edge reflections
 * - Neon violet-magenta rim border with localized specular starlight glints
 * - Delicate vertical translucent neon dividers between tab slots
 * - Smooth spring-gliding glossy 3D glowing purple-magenta pill behind the active tab
 */
@Composable
fun NeonGlassBottomBar(
    items: List<GlassNavItem>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val velo = LocalVeloColors.current
    val haptic = LocalHapticFeedback.current
    val safeSelectedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val capsuleShape = RoundedCornerShape(50)

    val animatedIndex by animateFloatAsState(
        targetValue = safeSelectedIndex.toFloat(),
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = 360f
        ),
        label = "glass_nav_pill_index"
    )

    val baseDockBrush = remember(velo.isDark) {
        if (velo.isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to NavGlassObsidianTop.copy(alpha = 0.94f),
                    0.34f to NavGlassObsidianMid.copy(alpha = 0.96f),
                    0.70f to NavGlassObsidianMid.copy(alpha = 0.96f),
                    1.0f to NavGlassObsidianBottom.copy(alpha = 0.95f)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to NavGlassLightModeTop.copy(alpha = 0.96f),
                    0.45f to NavGlassLightModeMid.copy(alpha = 0.98f),
                    1.0f to NavGlassLightModeTop.copy(alpha = 0.96f)
                )
            )
        }
    }

    val barHeight = 66.dp
    val innerInset = 5.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 500.dp)
            .height(barHeight)
            .drawBehind {
                drawOuterCapsuleAmbientGlow(
                    activeIndex = animatedIndex,
                    tabCount = items.size,
                    isDark = velo.isDark
                )
            }
            .drawWithContent {
                drawContent()
                drawOuterNeonRimAndGlints(
                    activeIndex = animatedIndex,
                    tabCount = items.size
                )
            }
            .testTag("bottom_nav_bar")
    ) {
        // Clipped deep obsidian-purple frosted glass body
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(capsuleShape)
                .background(baseDockBrush)
                .drawBehind {
                    drawInnerGlassDepth(
                        activeIndex = animatedIndex,
                        tabCount = items.size
                    )
                }
                .padding(innerInset)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val tabCount = items.size
                val slotWidth = maxWidth / tabCount
                val pillOffset = slotWidth * animatedIndex

                // Subtle vertical translucent neon dividers between slots
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val slotPx = size.width / tabCount
                            val dividerHalfHeight = size.height * 0.25f
                            val centerY = size.height * 0.5f
                            val pillCenterPx = (animatedIndex + 0.5f) * slotPx
                            val pillHalfPx = slotPx * 0.48f

                            for (i in 1 until tabCount) {
                                val x = slotPx * i
                                // Fade only if the gliding pill physically sweeps over this divider
                                val dist = abs(x - pillCenterPx)
                                val visibility = ((dist - (pillHalfPx * 0.72f)) / (pillHalfPx * 0.28f))
                                    .coerceIn(0f, 1f)
                                if (visibility <= 0.02f) continue

                                val startY = centerY - dividerHalfHeight
                                val endY = centerY + dividerHalfHeight

                                // Soft halo behind divider
                                drawLine(
                                    brush = Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            0.5f to NavGlassRimViolet.copy(alpha = 0.24f * visibility),
                                            1.0f to Color.Transparent
                                        ),
                                        startY = startY,
                                        endY = endY
                                    ),
                                    start = Offset(x, startY),
                                    end = Offset(x, endY),
                                    strokeWidth = 3.2.dp.toPx()
                                )

                                // Crisp hairline neon divider
                                drawLine(
                                    brush = Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color.Transparent,
                                            0.25f to NavGlassRimViolet.copy(alpha = 0.42f * visibility),
                                            0.50f to NavGlassRimLavender.copy(alpha = 0.72f * visibility),
                                            0.75f to NavGlassRimViolet.copy(alpha = 0.42f * visibility),
                                            1.0f to Color.Transparent
                                        ),
                                        startY = startY,
                                        endY = endY
                                    ),
                                    start = Offset(x, startY),
                                    end = Offset(x, endY),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        }
                )

                // Gliding glossy 3D glowing purple-magenta capsule pill
                Box(
                    modifier = Modifier
                        .offset(x = pillOffset)
                        .width(slotWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp, vertical = 0.5.dp)
                        .drawBehind {
                            // Ambient purple-magenta bloom spilled onto inner glass
                            val r = size.height / 2f
                            drawRoundRect(
                                color = NavGlassRimMagenta.copy(alpha = 0.16f),
                                topLeft = Offset(-3.dp.toPx(), -2.dp.toPx()),
                                size = Size(size.width + 6.dp.toPx(), size.height + 4.dp.toPx()),
                                cornerRadius = CornerRadius(r + 3.dp.toPx(), r + 3.dp.toPx()),
                                style = Stroke(width = 6.dp.toPx())
                            )
                            drawRoundRect(
                                color = NavGlassRimViolet.copy(alpha = 0.24f),
                                topLeft = Offset(-1.5.dp.toPx(), -1.dp.toPx()),
                                size = Size(size.width + 3.dp.toPx(), size.height + 2.dp.toPx()),
                                cornerRadius = CornerRadius(r + 1.5.dp.toPx(), r + 1.5.dp.toPx()),
                                style = Stroke(width = 2.5.dp.toPx())
                            )
                        }
                        .drawWithContent {
                            drawContent()
                            drawGlossyActivePillRimAndSparkle()
                        }
                        .clip(capsuleShape)
                        .drawBehind {
                            drawGlossyActivePillBody()
                        }
                )

                // Interactive 4-tab row: Home, Music, File, Me
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, item ->
                        val isSelected = safeSelectedIndex == index
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()

                        val pressScale by animateFloatAsState(
                            targetValue = when {
                                isPressed -> 0.92f
                                isSelected -> 1.03f
                                else -> 1f
                            },
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "glass_nav_scale_${item.route}"
                        )

                        val tintColor by animateColorAsState(
                            targetValue = if (isSelected) Color.White else NavGlassInactiveTint,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "glass_nav_tint_${item.route}"
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .minimumInteractiveComponentSize()
                                .clip(capsuleShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = ripple(
                                        color = if (isSelected) Color.White else NavGlassRimLavender,
                                        bounded = true
                                    ),
                                    onClick = {
                                        if (!isSelected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelectIndex(index)
                                        }
                                    }
                                )
                                .testTag("nav_item_${item.route}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier.scale(pressScale),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    modifier = Modifier.drawBehind {
                                        if (isSelected) {
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.24f),
                                                        Color.Transparent
                                                    ),
                                                    radius = size.maxDimension * 0.95f
                                                )
                                            )
                                        }
                                    },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item.badgeCount > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge(
                                                    containerColor = if (isSelected) Color.White else NeonMagentaBright,
                                                    contentColor = if (isSelected) NeonPurpleDeep else Color.White
                                                ) {
                                                    Text(
                                                        text = if (item.badgeCount > 9) "9+" else "${item.badgeCount}",
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 9.5.sp
                                                    )
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = item.icon,
                                                contentDescription = item.title,
                                                tint = tintColor,
                                                modifier = Modifier.size(23.dp)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = item.title,
                                            tint = tintColor,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(2.dp))

                                Text(
                                    text = item.title,
                                    fontSize = 11.5.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    letterSpacing = if (isSelected) 0.2.sp else 0.1.sp,
                                    color = tintColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawOuterCapsuleAmbientGlow(
    activeIndex: Float,
    tabCount: Int,
    isDark: Boolean
) {
    val radius = size.height / 2f
    val corner = CornerRadius(radius, radius)
    val glowMult = if (isDark) 1.0f else 0.55f

    // Multi-pass soft violet outer bloom around capsule perimeter
    val strokePasses = listOf(
        Triple(18.dp.toPx(), NavGlassRimViolet, 0.055f * glowMult),
        Triple(11.dp.toPx(), NavGlassRimViolet, 0.10f * glowMult),
        Triple(6.dp.toPx(), NavGlassRimMagenta, 0.14f * glowMult),
        Triple(2.8.dp.toPx(), NavGlassRimLavender, 0.18f * glowMult)
    )
    for ((strokePx, color, alpha) in strokePasses) {
        drawRoundRect(
            color = color.copy(alpha = alpha),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = corner,
            style = Stroke(width = strokePx)
        )
    }

    // Subtle elevation drop shadow on light backgrounds for crisp detachment
    if (!isDark) {
        drawRoundRect(
            color = Color(0xFF1A0736).copy(alpha = 0.20f),
            topLeft = Offset(0f, 5.dp.toPx()),
            size = size,
            cornerRadius = corner
        )
    }

    // Moving optical purple aura aligned behind the active tab
    val slotWidth = size.width / tabCount
    val activeCenterX = (activeIndex + 0.5f) * slotWidth
    withTransform({
        scale(scaleX = 1.45f, scaleY = 0.85f, pivot = Offset(activeCenterX, size.height * 0.5f))
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NavGlassRimMagenta.copy(alpha = 0.28f * glowMult),
                    NavGlassRimViolet.copy(alpha = 0.14f * glowMult),
                    Color.Transparent
                ),
                center = Offset(activeCenterX, size.height * 0.5f),
                radius = size.height * 0.92f
            ),
            center = Offset(activeCenterX, size.height * 0.5f),
            radius = size.height * 0.92f
        )
    }

    // Soft bottom-center magenta horizon glow matching reference
    val bottomCenter = Offset(size.width * 0.5f, size.height)
    withTransform({
        scale(scaleX = 2.8f, scaleY = 0.42f, pivot = bottomCenter)
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NavGlassRimMagenta.copy(alpha = 0.34f * glowMult),
                    NavGlassRimViolet.copy(alpha = 0.15f * glowMult),
                    Color.Transparent
                ),
                center = bottomCenter,
                radius = size.height * 0.52f
            ),
            center = bottomCenter,
            radius = size.height * 0.52f
        )
    }
}

private fun DrawScope.drawInnerGlassDepth(
    activeIndex: Float,
    tabCount: Int
) {
    val h = size.height
    val w = size.width

    // Curved glass tube inner violet glow on right & left rounded end-caps
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                NavGlassRimViolet.copy(alpha = 0.32f),
                NavGlassRimViolet.copy(alpha = 0.08f),
                Color.Transparent
            ),
            center = Offset(w * 0.97f, h * 0.5f),
            radius = h * 0.95f
        ),
        center = Offset(w * 0.97f, h * 0.5f),
        radius = h * 0.95f
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                NavGlassRimViolet.copy(alpha = 0.28f),
                NavGlassRimViolet.copy(alpha = 0.06f),
                Color.Transparent
            ),
            center = Offset(w * 0.03f, h * 0.5f),
            radius = h * 0.95f
        ),
        center = Offset(w * 0.03f, h * 0.5f),
        radius = h * 0.95f
    )

    // Soft top-edge & bottom-edge internal violet reflection
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to NavGlassRimLavender.copy(alpha = 0.11f),
                0.22f to Color.Transparent,
                0.78f to Color.Transparent,
                1.0f to NavGlassRimViolet.copy(alpha = 0.16f)
            )
        )
    )

    // Active tab soft ambient light bleed across surrounding dark glass
    val slotWidth = w / tabCount
    val activeCenterX = (activeIndex + 0.5f) * slotWidth
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                NavGlassPillMidLow.copy(alpha = 0.26f),
                Color.Transparent
            ),
            center = Offset(activeCenterX, h * 0.5f),
            radius = slotWidth * 0.85f
        ),
        center = Offset(activeCenterX, h * 0.5f),
        radius = slotWidth * 0.85f
    )

    // Subtle recessed inner bevel stroke (double-layered acrylic glass thickness)
    val bevelInset = 2.6.dp.toPx()
    val innerRadius = (h - bevelInset * 2f) / 2f
    drawRoundRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to NavGlassRimLavender.copy(alpha = 0.22f),
                0.35f to Color.White.copy(alpha = 0.05f),
                0.65f to Color.Black.copy(alpha = 0.42f),
                1.0f to NavGlassRimMagenta.copy(alpha = 0.28f)
            )
        ),
        topLeft = Offset(bevelInset, bevelInset),
        size = Size(w - bevelInset * 2f, h - bevelInset * 2f),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = 0.9.dp.toPx())
    )
}

private fun DrawScope.drawOuterNeonRimAndGlints(
    activeIndex: Float,
    tabCount: Int
) {
    val w = size.width
    val h = size.height
    val strokePx = 1.35.dp.toPx()
    val halfStroke = strokePx / 2f
    val cornerRadius = (h - strokePx) / 2f

    // Crisp outer neon violet-lavender-magenta border
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.00f to NavGlassRimLavender.copy(alpha = 0.92f),
                0.14f to NavGlassRimMagenta.copy(alpha = 0.85f),
                0.34f to NavGlassRimViolet.copy(alpha = 0.78f),
                0.50f to NavGlassRimLavender.copy(alpha = 0.92f),
                0.68f to NavGlassRimViolet.copy(alpha = 0.78f),
                0.88f to NavGlassRimMagenta.copy(alpha = 0.82f),
                1.00f to NavGlassRimLavender.copy(alpha = 0.92f)
            )
        ),
        topLeft = Offset(halfStroke, halfStroke),
        size = Size(w - strokePx, h - strokePx),
        cornerRadius = CornerRadius(cornerRadius, cornerRadius),
        style = Stroke(width = strokePx)
    )

    // Crisp curved bright crescent highlights on far left & far right edges
    val arcSize = Size(h - strokePx, h - strokePx)
    val arcBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to Color.Transparent,
            0.25f to NavGlassRimLavender.copy(alpha = 0.45f),
            0.50f to Color.White.copy(alpha = 0.82f),
            0.75f to NavGlassRimMagenta.copy(alpha = 0.5f),
            1.0f to Color.Transparent
        )
    )
    drawArc(
        brush = arcBrush,
        startAngle = 128f,
        sweepAngle = 104f,
        useCenter = false,
        topLeft = Offset(halfStroke, halfStroke),
        size = arcSize,
        style = Stroke(width = 1.5.dp.toPx())
    )
    drawArc(
        brush = arcBrush,
        startAngle = -52f,
        sweepAngle = 104f,
        useCenter = false,
        topLeft = Offset(w - h + halfStroke, halfStroke),
        size = arcSize,
        style = Stroke(width = 1.5.dp.toPx())
    )

    // Razor specular highlight across the top straight edge
    val edgeMargin = h * 0.48f
    drawLine(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.22f to Color.White.copy(alpha = 0.55f),
                0.50f to Color.White.copy(alpha = 0.78f),
                0.80f to NavGlassRimLavender.copy(alpha = 0.58f),
                1.0f to Color.Transparent
            ),
            startX = edgeMargin,
            endX = w - edgeMargin
        ),
        start = Offset(edgeMargin, halfStroke),
        end = Offset(w - edgeMargin, halfStroke),
        strokeWidth = 1.dp.toPx()
    )

    // Razor luminous magenta glow across bottom straight edge
    drawLine(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.28f to NavGlassRimMagenta.copy(alpha = 0.55f),
                0.50f to Color.White.copy(alpha = 0.92f),
                0.72f to NavGlassRimMagenta.copy(alpha = 0.55f),
                1.0f to Color.Transparent
            ),
            startX = edgeMargin,
            endX = w - edgeMargin
        ),
        start = Offset(edgeMargin, h - halfStroke),
        end = Offset(w - edgeMargin, h - halfStroke),
        strokeWidth = 1.3.dp.toPx()
    )

    // Iconic bottom-center pinpoint specular starlight flare
    drawPinpointGlint(
        center = Offset(w * 0.5f, h - halfStroke),
        radiusX = 34.dp.toPx(),
        radiusY = 5.5.dp.toPx(),
        intensity = 0.95f
    )

    // Subtle moving top-rim glint aligned with the active pill
    val slotWidth = w / tabCount
    val activeTopX = ((activeIndex + 0.5f) * slotWidth).coerceIn(edgeMargin, w - edgeMargin)
    drawPinpointGlint(
        center = Offset(activeTopX, halfStroke),
        radiusX = 28.dp.toPx(),
        radiusY = 4.2.dp.toPx(),
        intensity = 0.75f
    )
}

private fun DrawScope.drawGlossyActivePillBody() {
    val w = size.width
    val h = size.height

    // Base rich diagonal neon magenta -> orchid -> electric violet -> deep royal purple fill
    drawRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to NavGlassPillTopLeft,
                0.28f to NavGlassPillMidHigh,
                0.68f to NavGlassPillMidLow,
                1.00f to NavGlassPillBottomRight
            ),
            start = Offset(w * 0.06f, 0f),
            end = Offset(w * 0.94f, h)
        )
    )

    // Upper-left luminous 3D glass dome specular sheen
    val topLeftPivot = Offset(w * 0.28f, h * 0.10f)
    withTransform({
        scale(scaleX = 1.45f, scaleY = 0.82f, pivot = topLeftPivot)
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = 0.52f),
                    0.34f to NavGlassRimLavender.copy(alpha = 0.26f),
                    0.70f to NavGlassPillTopLeft.copy(alpha = 0.08f),
                    1.00f to Color.Transparent
                ),
                center = topLeftPivot,
                radius = h * 0.72f
            ),
            center = topLeftPivot,
            radius = h * 0.72f
        )
    }

    // Soft curved acrylic reflection band along the upper dome edge
    drawOval(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.30f),
                Color.White.copy(alpha = 0.04f),
                Color.Transparent
            ),
            startY = 0f,
            endY = h * 0.50f
        ),
        topLeft = Offset(w * 0.06f, -h * 0.14f),
        size = Size(w * 0.88f, h * 0.56f)
    )

    // Subtle deep bottom-right shadow curvature for 3D pillowed volume
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF280694).copy(alpha = 0.42f),
                Color.Transparent
            ),
            center = Offset(w * 0.92f, h * 0.88f),
            radius = h * 0.92f
        ),
        center = Offset(w * 0.92f, h * 0.88f),
        radius = h * 0.92f
    )

    // Soft magenta bounce along bottom curve of active pill
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.76f to Color.Transparent,
                1.00f to NavGlassRimMagenta.copy(alpha = 0.36f)
            )
        )
    )
}

private fun DrawScope.drawGlossyActivePillRimAndSparkle() {
    val w = size.width
    val h = size.height
    val strokePx = 1.2.dp.toPx()
    val half = strokePx / 2f
    val corner = (h - strokePx) / 2f

    // Crisp frosted white-to-magenta-to-lavender glass rim around active pill
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.86f),
                0.28f to NavGlassRimLavender.copy(alpha = 0.65f),
                0.62f to NavGlassRimViolet.copy(alpha = 0.45f),
                0.86f to NavGlassRimMagenta.copy(alpha = 0.78f),
                1.00f to Color.White.copy(alpha = 0.58f)
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        ),
        topLeft = Offset(half, half),
        size = Size(w - strokePx, h - strokePx),
        cornerRadius = CornerRadius(corner, corner),
        style = Stroke(width = strokePx)
    )

    // Bottom-center bright pinpoint specular flare matching the reference active pill
    drawPinpointGlint(
        center = Offset(w * 0.54f, h - half),
        radiusX = 20.dp.toPx(),
        radiusY = 3.8.dp.toPx(),
        intensity = 0.92f
    )
}

private fun DrawScope.drawPinpointGlint(
    center: Offset,
    radiusX: Float,
    radiusY: Float,
    intensity: Float
) {
    withTransform({
        scale(
            scaleX = 1f,
            scaleY = (radiusY / radiusX).coerceAtLeast(0.05f),
            pivot = center
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to Color.White.copy(alpha = intensity),
                    0.22f to Color(0xFFFCD6FF).copy(alpha = intensity * 0.72f),
                    0.55f to NavGlassRimMagenta.copy(alpha = intensity * 0.30f),
                    1.00f to Color.Transparent
                ),
                center = center,
                radius = radiusX
            ),
            center = center,
            radius = radiusX
        )
    }
}

/**
 * Clean filled double beamed eighth-note vector icon matching the reference navigation bar.
 */
val BeamedMusicNoteIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "BeamedMusicNote",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Stems & slanted top beam
        path(fill = SolidColor(Color.White)) {
            moveTo(8.5f, 6.7f)
            quadTo(8.5f, 5.5f, 9.7f, 5.25f)
            lineTo(18.6f, 3.55f)
            quadTo(19.8f, 3.32f, 19.8f, 4.55f)
            lineTo(19.8f, 15.9f)
            lineTo(17.9f, 15.9f)
            lineTo(17.9f, 7.95f)
            lineTo(10.4f, 9.35f)
            lineTo(10.4f, 17.6f)
            lineTo(8.5f, 17.6f)
            close()
        }
        // Left oval notehead (centered at 7.2, 17.6; flush with stem at x = 10.4)
        path(fill = SolidColor(Color.White)) {
            val cx = 7.2f
            val cy = 17.6f
            val rx = 3.2f
            val ry = 2.65f
            val kx = rx * 0.55228f
            val ky = ry * 0.55228f
            moveTo(cx, cy - ry)
            curveTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
            curveTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
            curveTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
            curveTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
            close()
        }
        // Right oval notehead (centered at 16.6, 15.9; flush with stem at x = 19.8)
        path(fill = SolidColor(Color.White)) {
            val cx = 16.6f
            val cy = 15.9f
            val rx = 3.2f
            val ry = 2.65f
            val kx = rx * 0.55228f
            val ky = ry * 0.55228f
            moveTo(cx, cy - ry)
            curveTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
            curveTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
            curveTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
            curveTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
            close()
        }
    }.build()
}

/**
 * Clean filled rounded folder icon with subtle top seam matching the reference navigation bar.
 */
val CleanFolderIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CleanFolder",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Upper tab & back flap
        path(fill = SolidColor(Color.White)) {
            moveTo(2.8f, 8.3f)
            lineTo(2.8f, 6.4f)
            quadTo(2.8f, 4.6f, 4.6f, 4.6f)
            lineTo(8.9f, 4.6f)
            quadTo(9.8f, 4.6f, 10.4f, 5.2f)
            lineTo(11.6f, 6.4f)
            quadTo(12.0f, 6.8f, 12.6f, 6.8f)
            lineTo(19.4f, 6.8f)
            quadTo(21.2f, 6.8f, 21.2f, 8.3f)
            close()
        }
        // Front rounded folder body separated by crisp seam
        path(fill = SolidColor(Color.White)) {
            moveTo(3.9f, 9.6f)
            lineTo(20.1f, 9.6f)
            quadTo(21.2f, 9.6f, 21.2f, 10.7f)
            lineTo(21.2f, 16.8f)
            quadTo(21.2f, 19.2f, 18.8f, 19.2f)
            lineTo(5.2f, 19.2f)
            quadTo(2.8f, 19.2f, 2.8f, 16.8f)
            lineTo(2.8f, 10.7f)
            quadTo(2.8f, 9.6f, 3.9f, 9.6f)
            close()
        }
    }.build()
}
