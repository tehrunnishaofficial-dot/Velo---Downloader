package com.example.ui.components

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import kotlin.math.abs

enum class FileCategoryTab(
    val label: String,
    val icon: ImageVector
) {
    ALL_FILES("All Files", CleanFolderIcon),
    VIDEOS("Videos", Icons.Rounded.PlayArrow),
    DOWNLOADS("Downloads", Icons.Rounded.Download),
    OTHERS("Others", Icons.Rounded.GridView)
}

enum class FileSortMode(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    NAME_ASC("Name A–Z"),
    SIZE_DESC("Largest"),
    SIZE_ASC("Smallest")
}

enum class FileStatusFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    ACTIVE("Active / Paused"),
    SHORTS("Shorts Only")
}

/**
 * 4-segment futuristic glassmorphism capsule bar for the File tab:
 * All Files | Videos | Downloads | Others
 */
@Composable
fun FileCategoryCapsuleBar(
    selectedTab: FileCategoryTab,
    activeDownloadCount: Int,
    onSelectTab: (FileCategoryTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val haptic = LocalHapticFeedback.current
    val tabs = remember { FileCategoryTab.entries }
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val shape = RoundedCornerShape(50)

    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
        label = "file_cat_slide"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .shadow(
                elevation = if (velo.isDark) 16.dp else 8.dp,
                shape = shape,
                ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.42f else 0.18f),
                spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.42f else 0.18f)
            )
            .clip(shape)
            .background(
                if (velo.isDark) {
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF15082E).copy(alpha = 0.94f),
                            Color(0xFF070213).copy(alpha = 0.97f),
                            Color(0xFF120628).copy(alpha = 0.95f)
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFFFFFFFF).copy(alpha = 0.97f),
                            Color(0xFFF3E9FF).copy(alpha = 0.96f)
                        )
                    )
                }
            )
            .border(
                width = 1.25.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        Color(0xFFE58CFF).copy(alpha = if (velo.isDark) 0.85f else 0.6f),
                        Color(0xFF8B3DFF).copy(alpha = if (velo.isDark) 0.72f else 0.45f),
                        Color(0xFFD96BFF).copy(alpha = if (velo.isDark) 0.80f else 0.55f),
                        Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.78f else 0.5f)
                    )
                ),
                shape = shape
            )
            .padding(3.5.dp)
            .testTag("file_category_bar")
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val slotWidth = maxWidth / tabs.size
            val pillOffset = slotWidth * animatedIndex

            // Subtle vertical translucent neon dividers between slots
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val slotPx = size.width / tabs.size
                        val pillCenter = (animatedIndex + 0.5f) * slotPx
                        val pillHalf = slotPx * 0.48f
                        val cy = size.height * 0.5f
                        val halfH = size.height * 0.30f

                        for (i in 1 until tabs.size) {
                            val x = slotPx * i
                            val dist = abs(x - pillCenter)
                            val vis = ((dist - pillHalf * 0.75f) / (pillHalf * 0.25f)).coerceIn(0f, 1f)
                            if (vis <= 0.02f) continue
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0xFF9E4BFF).copy(alpha = (if (velo.isDark) 0.55f else 0.32f) * vis),
                                        Color.Transparent
                                    ),
                                    startY = cy - halfH,
                                    endY = cy + halfH
                                ),
                                start = Offset(x, cy - halfH),
                                end = Offset(x, cy + halfH),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
            )

            // Glossy glowing purple-magenta sliding active pill
            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .drawWithContent {
                        drawContent()
                        val s = 1.15.dp.toPx()
                        val r = (size.height - s) / 2f
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.78f),
                                    Color(0xFFF09BFF).copy(alpha = 0.55f),
                                    Color(0xFF8B2CF5).copy(alpha = 0.42f),
                                    Color(0xFFFF88FB).copy(alpha = 0.72f)
                                )
                            ),
                            topLeft = Offset(s / 2f, s / 2f),
                            size = Size(size.width - s, size.height - s),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = s)
                        )
                    }
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            colorStops = arrayOf(
                                0.00f to Color(0xFFF65CFF),
                                0.32f to Color(0xFFBE2BFF),
                                0.72f to Color(0xFF7B19FF),
                                1.00f to Color(0xFF5312EB)
                            )
                        )
                    )
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White.copy(alpha = 0.38f), Color.Transparent),
                                center = Offset(size.width * 0.30f, size.height * 0.14f),
                                radius = size.height * 0.65f
                            ),
                            center = Offset(size.width * 0.30f, size.height * 0.14f),
                            radius = size.height * 0.65f
                        )
                    }
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val isSelected = selectedIndex == idx
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (pressed) 0.93f else 1f,
                        label = "file_tab_scale_$idx"
                    )
                    val tint by animateColorAsState(
                        targetValue = when {
                            isSelected -> Color.White
                            velo.isDark -> Color(0xFFDCD5F2)
                            else -> velo.textSecondary
                        },
                        label = "file_tab_tint_$idx"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .minimumInteractiveComponentSize()
                            .clip(shape)
                            .clickable(
                                interactionSource = interaction,
                                indication = ripple(color = if (isSelected) Color.White else NeonMagentaBright),
                                onClick = {
                                    if (!isSelected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTab(tab)
                                    }
                                }
                            )
                            .testTag("downloads_filter_${tab.label}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier.scale(scale),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = tint,
                                    modifier = Modifier.size(21.dp)
                                )
                                if (tab == FileCategoryTab.DOWNLOADS && activeDownloadCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = 4.dp, y = (-2).dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color.White else NeonMagentaBright)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = tint,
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

/**
 * Dynamic "No Files Found!" empty state shown ONLY when the active file list is genuinely empty.
 * Draws the glowing 3D neon purple layered folder, orbital ring, white play triangle, pedestal, and sparkles.
 */
@Composable
fun FileEmptyFolderState(
    isFiltered: Boolean,
    categoryLabel: String,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val infinite = rememberInfiniteTransition(label = "empty_folder_anim")
    val floatY by infinite.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "folder_float"
    )
    val twinkle by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sparkle_twinkle"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 16.dp)
            .testTag("file_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Glowing 3D Neon Folder with Orbit Ring + Pedestal + Sparkles
        Box(
            modifier = Modifier
                .size(width = 250.dp, height = 166.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val fy = h * 0.45f + floatY.dp.toPx()

                // Ambient violet-magenta aura behind folder
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeonMagentaBright.copy(alpha = if (velo.isDark) 0.28f else 0.16f),
                            NeonVioletBright.copy(alpha = if (velo.isDark) 0.16f else 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(cx, fy),
                        radius = w * 0.44f
                    ),
                    center = Offset(cx, fy),
                    radius = w * 0.44f
                )

                // Soft glowing ripple pedestal beneath folder
                val pedY = h * 0.80f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF7B2CFF).copy(alpha = if (velo.isDark) 0.34f else 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(cx, pedY),
                        radius = w * 0.46f
                    ),
                    topLeft = Offset(cx - w * 0.44f, pedY - 14.dp.toPx()),
                    size = Size(w * 0.88f, 28.dp.toPx())
                )
                drawOval(
                    color = Color(0xFF9E4BFF).copy(alpha = 0.25f),
                    topLeft = Offset(cx - w * 0.36f, pedY - 10.dp.toPx()),
                    size = Size(w * 0.72f, 20.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawOval(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF5312EB), Color(0xFFC026D3), Color(0xFF6A11FF))
                    ),
                    topLeft = Offset(cx - 56.dp.toPx(), pedY - 6.dp.toPx()),
                    size = Size(112.dp.toPx(), 13.dp.toPx())
                )
                drawOval(
                    color = Color(0xFFF3B8FF).copy(alpha = 0.72f),
                    topLeft = Offset(cx - 56.dp.toPx(), pedY - 6.dp.toPx()),
                    size = Size(112.dp.toPx(), 13.dp.toPx()),
                    style = Stroke(width = 1.1.dp.toPx())
                )

                // Back half of tilted neon orbital ring
                val ringOffsetY = 4.dp.toPx()
                withTransform({
                    rotate(degrees = -16f, pivot = Offset(cx, fy + ringOffsetY))
                }) {
                    val ringW = 158.dp.toPx()
                    val ringH = 44.dp.toPx()
                    drawArc(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFF4CF8).copy(alpha = 0.8f),
                                Color(0xFF7B2CFF).copy(alpha = 0.55f),
                                Color(0xFFD946EF).copy(alpha = 0.8f)
                            )
                        ),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - ringW / 2f, fy - ringH / 2f + 4.dp.toPx()),
                        size = Size(ringW, ringH),
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Back-left pink-magenta folder flap
                val folderW = 86.dp.toPx()
                val folderH = 68.dp.toPx()
                val fl = cx - folderW / 2f - 4.dp.toPx()
                val ft = fy - folderH / 2f - 4.dp.toPx()
                val backFolder = Path().apply {
                    moveTo(fl, ft + 14.dp.toPx())
                    quadraticTo(fl, ft, fl + 12.dp.toPx(), ft)
                    lineTo(fl + 31.dp.toPx(), ft)
                    quadraticTo(fl + 38.dp.toPx(), ft, fl + 42.dp.toPx(), ft + 8.dp.toPx())
                    lineTo(fl + folderW - 10.dp.toPx(), ft + 8.dp.toPx())
                    quadraticTo(fl + folderW, ft + 8.dp.toPx(), fl + folderW, ft + 18.dp.toPx())
                    lineTo(fl + folderW, ft + folderH - 8.dp.toPx())
                    quadraticTo(fl + folderW, ft + folderH, fl + folderW - 10.dp.toPx(), ft + folderH)
                    lineTo(fl + 10.dp.toPx(), ft + folderH)
                    quadraticTo(fl, ft + folderH, fl, ft + folderH - 10.dp.toPx())
                    close()
                }
                drawPath(
                    path = backFolder,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFFF52FA), Color(0xFFB32BFF), Color(0xFF6A11FF)),
                        start = Offset(fl, ft),
                        end = Offset(fl + folderW, ft + folderH)
                    )
                )
                drawPath(
                    path = backFolder,
                    color = Color.White.copy(alpha = 0.55f),
                    style = Stroke(width = 1.dp.toPx())
                )

                // Front translucent 3D glowing purple folder plate
                val ffl = cx - folderW / 2f + 4.dp.toPx()
                val fft = fy - folderH / 2f + 8.dp.toPx()
                val frontH = folderH - 6.dp.toPx()
                val frontFolder = Path().apply {
                    moveTo(ffl, fft + 10.dp.toPx())
                    quadraticTo(ffl, fft, ffl + 10.dp.toPx(), fft)
                    lineTo(ffl + 26.dp.toPx(), fft)
                    quadraticTo(ffl + 32.dp.toPx(), fft, ffl + 36.dp.toPx(), fft + 5.dp.toPx())
                    lineTo(ffl + folderW - 10.dp.toPx(), fft + 5.dp.toPx())
                    quadraticTo(ffl + folderW, fft + 5.dp.toPx(), ffl + folderW, fft + 15.dp.toPx())
                    lineTo(ffl + folderW - 3.dp.toPx(), fft + frontH - 8.dp.toPx())
                    quadraticTo(ffl + folderW - 4.dp.toPx(), fft + frontH, ffl + folderW - 14.dp.toPx(), fft + frontH)
                    lineTo(ffl + 10.dp.toPx(), fft + frontH)
                    quadraticTo(ffl, fft + frontH, ffl, fft + frontH - 10.dp.toPx())
                    close()
                }
                drawPath(
                    path = frontFolder,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFDE4CFF).copy(alpha = 0.94f),
                            Color(0xFF932BFF).copy(alpha = 0.95f),
                            Color(0xFF5318FF).copy(alpha = 0.96f)
                        ),
                        start = Offset(ffl, fft),
                        end = Offset(ffl + folderW, fft + frontH)
                    )
                )
                drawPath(
                    path = frontFolder,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.78f), Color(0xFFE08BFF).copy(alpha = 0.45f)),
                        startY = fft,
                        endY = fft + frontH
                    ),
                    style = Stroke(width = 1.25.dp.toPx())
                )

                // White rounded play triangle centered on front folder
                val pcx = ffl + folderW * 0.50f
                val pcy = fft + frontH * 0.54f
                val playTri = Path().apply {
                    moveTo(pcx - 9.dp.toPx(), pcy - 12.dp.toPx())
                    lineTo(pcx + 12.dp.toPx(), pcy)
                    lineTo(pcx - 9.dp.toPx(), pcy + 12.dp.toPx())
                    close()
                }
                drawPath(playTri, color = Color.White)

                // Front half of tilted glowing magenta-lavender orbital ring crossing in front
                withTransform({
                    rotate(degrees = -16f, pivot = Offset(cx, fy + ringOffsetY))
                }) {
                    val ringW = 158.dp.toPx()
                    val ringH = 44.dp.toPx()
                    // Glow halo
                    drawArc(
                        color = NeonMagentaBright.copy(alpha = 0.36f),
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - ringW / 2f, fy - ringH / 2f + 4.dp.toPx()),
                        size = Size(ringW, ringH),
                        style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // Sharp luminous ribbon arc
                    drawArc(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFF6BF8),
                                Color(0xFFFFFFFF),
                                Color(0xFFE86CFF),
                                Color(0xFFFF4CF8)
                            )
                        ),
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - ringW / 2f, fy - ringH / 2f + 4.dp.toPx()),
                        size = Size(ringW, ringH),
                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Twinkling 4-point starlight sparkles matching reference
                drawFourPointSparkle(
                    center = Offset(cx + 38.dp.toPx(), fy - 42.dp.toPx()),
                    radius = 7.dp.toPx(),
                    alpha = twinkle
                )
                drawFourPointSparkle(
                    center = Offset(cx + 88.dp.toPx(), fy + 10.dp.toPx()),
                    radius = 6.5.dp.toPx(),
                    alpha = 1.35f - twinkle * 0.6f
                )
                drawFourPointSparkle(
                    center = Offset(cx - 88.dp.toPx(), fy + 8.dp.toPx()),
                    radius = 4.8.dp.toPx(),
                    alpha = twinkle * 0.85f
                )
                drawCircle(
                    color = Color(0xFFF5B8FF).copy(alpha = 0.65f * twinkle),
                    radius = 1.8.dp.toPx(),
                    center = Offset(cx - 56.dp.toPx(), fy - 24.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFFF5B8FF).copy(alpha = 0.65f * (1.2f - twinkle * 0.5f)),
                    radius = 1.6.dp.toPx(),
                    center = Offset(cx + 68.dp.toPx(), fy - 18.dp.toPx())
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = velo.textPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 24.sp
                    )
                ) {
                    append("No Files ")
                }
                withStyle(
                    SpanStyle(
                        brush = Brush.horizontalGradient(
                            colors = listOf(NeonMagentaBright, Color(0xFFC538FF))
                        ),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 24.sp
                    )
                ) {
                    append("Found!")
                }
            },
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (isFiltered) {
                "No files match your search or filter.\nTry clearing filters to view all files."
            } else if (categoryLabel == FileCategoryTab.OTHERS.label) {
                "Download some audio or other files\nand find them here!"
            } else {
                "Download some videos\nand find them here!"
            },
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            color = velo.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(18.dp))

        VeloNeonButton(
            text = if (isFiltered) "Clear Filters" else "Download Now",
            icon = if (isFiltered) Icons.Rounded.FilterAltOff else Icons.Rounded.Download,
            onClick = onPrimaryAction,
            minHeight = 52.dp,
            fontSize = 16.sp,
            horizontalPadding = 28.dp,
            glowElevation = 18.dp,
            modifier = Modifier
                .widthIn(min = 216.dp)
                .testTag("file_empty_cta_button")
        )
    }
}

private fun DrawScope.drawFourPointSparkle(
    center: Offset,
    radius: Float,
    alpha: Float
) {
    val a = alpha.coerceIn(0f, 1f)
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x, center.y, center.x + radius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + radius)
        quadraticTo(center.x, center.y, center.x - radius, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - radius)
        close()
    }
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(NeonMagentaBright.copy(alpha = 0.45f * a), Color.Transparent),
            center = center,
            radius = radius * 1.9f
        ),
        center = center,
        radius = radius * 1.9f
    )
    drawPath(path = path, color = Color(0xFFFFD6FF).copy(alpha = a))
}

@Composable
fun RenameFileDialog(
    currentTitle: String,
    extensionLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    var text by remember(currentTitle) { mutableStateOf(currentTitle) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rename_file_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(1.25.dp, VeloPrimaryGradientBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(VeloPrimaryGradientBrush),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DriveFileRenameOutline,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Rename File",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = "Extension .$extensionLabel will be preserved",
                            fontSize = 12.sp,
                            color = velo.textSecondary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(velo.elevated)
                        .border(1.2.dp, NeonMagentaBright.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            error = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = velo.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(NeonMagentaBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rename_file_input")
                    )
                }

                if (error != null) {
                    Text(text = error ?: "", color = velo.error, fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VeloNeonSecondaryButton(
                        text = "Cancel",
                        tint = velo.textSecondary,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    VeloNeonButton(
                        text = "Save",
                        icon = Icons.Rounded.Check,
                        onClick = {
                            val trimmed = text.trim()
                            if (trimmed.isBlank()) {
                                error = "Please enter a valid filename."
                            } else {
                                onConfirm(trimmed)
                            }
                        },
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("rename_file_confirm")
                    )
                }
            }
        }
    }
}

@Composable
fun FileFilterSortDialog(
    sortMode: FileSortMode,
    statusFilter: FileStatusFilter,
    onSelectSort: (FileSortMode) -> Unit,
    onSelectStatus: (FileStatusFilter) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("file_filter_sort_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(1.25.dp, VeloPrimaryGradientBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Sort & Filter",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = velo.textPrimary
                    )
                    VeloNeonIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close sort and filter",
                        size = 38.dp,
                        iconSize = 18.dp,
                        filled = false,
                        onClick = onDismiss
                    )
                }

                Text(
                    text = "Sort By",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.accentPrimary
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FileSortMode.entries.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { mode ->
                                val selected = mode == sortMode
                                DialogFilterPill(
                                    label = mode.label,
                                    selected = selected,
                                    onClick = { onSelectSort(mode) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Text(
                    text = "Filter By",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.accentPrimary
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FileStatusFilter.entries.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { st ->
                                DialogFilterPill(
                                    label = st.label,
                                    selected = st == statusFilter,
                                    onClick = { onSelectStatus(st) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VeloNeonSecondaryButton(
                        text = "Reset",
                        tint = velo.textSecondary,
                        onClick = {
                            onReset()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    VeloNeonButton(
                        text = "Apply",
                        icon = Icons.Rounded.Check,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1.2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(
                if (selected) VeloPrimaryGradientBrush
                else Brush.horizontalGradient(listOf(velo.elevated, velo.elevated))
            )
            .border(
                width = 1.dp,
                brush = if (selected) VeloSpecularRimBrush
                else Brush.horizontalGradient(listOf(velo.border.copy(alpha = 0.5f), velo.border.copy(alpha = 0.5f))),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else velo.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
fun FileQuickDownloadDialog(
    onSubmitUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var urlInput by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("file_quick_download_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(1.25.dp, VeloPrimaryGradientBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Paste Video Link",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )
                Text(
                    text = "Paste any video or audio URL to choose a real format and start downloading.",
                    fontSize = 12.5.sp,
                    color = velo.textSecondary
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(velo.elevated)
                        .border(1.2.dp, NeonMagentaBright.copy(alpha = 0.7f), RoundedCornerShape(26.dp))
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        tint = velo.accentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (urlInput.isEmpty()) {
                            Text(
                                text = "https://...",
                                color = velo.textSecondary.copy(alpha = 0.75f),
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = velo.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(NeonMagentaBright),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    VeloNeonButton(
                        text = "Paste",
                        minHeight = 40.dp,
                        fontSize = 12.sp,
                        horizontalPadding = 12.dp,
                        glowElevation = 6.dp,
                        onClick = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isNotEmpty()) {
                                urlInput = clip
                            } else {
                                Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VeloNeonSecondaryButton(
                        text = "Cancel",
                        tint = velo.textSecondary,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    VeloNeonButton(
                        text = "Analyze Link",
                        icon = Icons.Rounded.Download,
                        onClick = {
                            val normalized = VideoStreamExtractor.normalizeUrl(urlInput.trim())
                            if (normalized != null) {
                                onDismiss()
                                onSubmitUrl(normalized)
                            } else {
                                Toast.makeText(context, "Enter a valid video URL", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1.3f)
                    )
                }
            }
        }
    }
}

@Composable
fun FileManagerOptionsDialog(
    totalFiles: Int,
    hasFiles: Boolean,
    allPermissionsGranted: Boolean,
    onOpenPrivateVault: () -> Unit,
    onOpenPermissions: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(1.25.dp, VeloPrimaryGradientBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "File Options",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = "$totalFiles file${if (totalFiles == 1) "" else "s"} in library",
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

                VeloNeonButton(
                    text = "Open Private Vault",
                    icon = Icons.Rounded.Lock,
                    onClick = {
                        onDismiss()
                        onOpenPrivateVault()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                VeloNeonSecondaryButton(
                    text = if (allPermissionsGranted) "Storage Permissions (Granted)" else "Grant Storage Permissions",
                    icon = Icons.Rounded.Security,
                    tint = velo.textPrimary,
                    onClick = {
                        onDismiss()
                        onOpenPermissions()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (hasFiles) {
                    VeloNeonButton(
                        text = "Clear All Downloads",
                        icon = Icons.Rounded.DeleteSweep,
                        isDanger = true,
                        onClick = {
                            onDismiss()
                            onClearAll()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("downloads_clear_all_button")
                    )
                }
            }
        }
    }
}
