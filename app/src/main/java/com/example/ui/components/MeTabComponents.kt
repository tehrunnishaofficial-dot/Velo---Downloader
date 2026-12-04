package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright

data class MeDownloadStats(
    val completedCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val freeStorageBytes: Long? = null,
    val isReady: Boolean = false
)

/**
 * Glassmorphism profile identity and live download statistics card for the Me tab.
 * Displays only genuine app data (no fake usernames, account badges, or fabricated metrics).
 */
@Composable
fun MeProfileStatsCard(
    stats: MeDownloadStats,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val shape = RoundedCornerShape(26.dp)

    val cardFillBrush = if (velo.isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1E0B3A).copy(alpha = 0.88f),
                Color(0xFF100523).copy(alpha = 0.92f),
                Color(0xFF170830).copy(alpha = 0.94f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                velo.card.copy(alpha = 0.98f),
                velo.elevated.copy(alpha = 0.82f)
            )
        )
    }

    val cardBorderBrush = if (velo.isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFFAE52FF).copy(alpha = 0.72f),
                NeonVioletBright.copy(alpha = 0.60f),
                NeonMagentaBright.copy(alpha = 0.85f),
                Color(0xFF8B2CFF).copy(alpha = 0.78f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                velo.border,
                velo.accentPrimary.copy(alpha = 0.45f),
                velo.accentSecondary.copy(alpha = 0.55f)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("me_profile_stats_card")
            .shadow(
                elevation = if (velo.isDark) 18.dp else 8.dp,
                shape = shape,
                ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.55f else 0.22f),
                spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.45f else 0.18f)
            )
            .clip(shape)
            .background(cardFillBrush)
            .drawBehind {
                if (velo.isDark) {
                    // Ambient magenta-violet bloom behind avatar
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                NeonMagentaBright.copy(alpha = 0.22f),
                                NeonVioletBright.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.19f, size.height * 0.34f),
                            radius = size.width * 0.38f
                        ),
                        center = Offset(size.width * 0.19f, size.height * 0.34f),
                        radius = size.width * 0.38f
                    )
                    // Subtle top specular highlight along edge
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.32f),
                                NeonMagentaBright.copy(alpha = 0.35f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(size.width * 0.08f, 0f),
                        size = Size(size.width * 0.84f, 1.5.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    // Subtle bottom ambient rim glow
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                NeonMagentaBright.copy(alpha = 0.24f),
                                NeonVioletBright.copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(size.width * 0.06f, size.height - 2.dp.toPx()),
                        size = Size(size.width * 0.88f, 2.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
            .border(width = 1.25.dp, brush = cardBorderBrush, shape = shape)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Identity Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DefaultNeonAvatar(modifier = Modifier.size(72.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = velo.textPrimary,
                        letterSpacing = 0.1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.me_tagline),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (velo.isDark) Color(0xFFD5C8F0) else velo.textSecondary,
                        letterSpacing = 0.25.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Horizontal luminous hairline divider
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(0.9.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                NeonVioletBright.copy(alpha = if (velo.isDark) 0.52f else 0.28f),
                                NeonMagentaBright.copy(alpha = if (velo.isDark) 0.62f else 0.32f),
                                NeonVioletBright.copy(alpha = if (velo.isDark) 0.52f else 0.28f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // Live Download Statistics Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MeStatColumn(
                    icon = Icons.Rounded.Download,
                    value = if (stats.isReady) stats.completedCount.toString() else "—",
                    label = stringResource(R.string.me_stat_downloads),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("me_stat_downloads")
                )

                NeonStatVerticalDivider()

                MeStatColumn(
                    icon = Icons.Rounded.PlayArrow,
                    value = if (stats.isReady) formatCompactBytes(stats.totalSizeBytes) else "—",
                    label = stringResource(R.string.me_stat_total_size),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("me_stat_total_size")
                )

                if (stats.freeStorageBytes != null) {
                    NeonStatVerticalDivider()

                    MeStatColumn(
                        icon = Icons.Rounded.Storage,
                        value = formatCompactBytes(stats.freeStorageBytes),
                        label = stringResource(R.string.me_stat_free_space),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("me_stat_free_space")
                    )
                }
            }
        }
    }
}

@Composable
private fun DefaultNeonAvatar(modifier: Modifier = Modifier) {
    val velo = LocalVeloColors.current
    val ringBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFFFE5FF),
            NeonMagentaBright,
            NeonVioletBright,
            Color(0xFFFF5AF8)
        )
    )
    val orbBrush = if (velo.isDark) {
        Brush.radialGradient(
            colors = listOf(
                Color(0xFF421A7D),
                Color(0xFF1F0A42),
                Color(0xFF0D041E)
            )
        )
    } else {
        Brush.radialGradient(
            colors = listOf(
                Color(0xFFF3E4FF),
                Color(0xFFD9BEFF)
            )
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (velo.isDark) 16.dp else 6.dp,
                shape = CircleShape,
                ambientColor = NeonMagentaBright.copy(alpha = 0.78f),
                spotColor = NeonMagentaBright.copy(alpha = 0.78f)
            )
            .clip(CircleShape)
            .background(orbBrush)
            .border(width = 2.4.dp, brush = ringBrush, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        // Subtle glossy top crescent
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (velo.isDark) 0.16f else 0.35f),
                            Color.Transparent,
                            Color.Transparent
                        )
                    )
                )
        )
        Icon(
            imageVector = Icons.Rounded.Person,
            contentDescription = stringResource(R.string.me_default_avatar_cd),
            tint = if (velo.isDark) Color(0xFFF1E6FF) else velo.accentSecondary,
            modifier = Modifier.size(38.dp)
        )
    }
}

@Composable
private fun MeStatColumn(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (velo.isDark) Color(0xFFE7DCFF) else velo.accentSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = value,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = velo.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = velo.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NeonStatVerticalDivider() {
    val velo = LocalVeloColors.current
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(42.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        NeonMagentaBright.copy(alpha = if (velo.isDark) 0.55f else 0.30f),
                        NeonVioletBright.copy(alpha = if (velo.isDark) 0.65f else 0.35f),
                        Color.Transparent
                    )
                )
            )
    )
}

/**
 * Individual rounded glassmorphism settings card matching the reference layout.
 */
@Composable
fun MeSettingCardRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: @Composable () -> Unit
) {
    val velo = LocalVeloColors.current
    val shape = RoundedCornerShape(18.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "me_row_scale"
    )

    val rowBackground = if (velo.isDark) {
        Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF170830).copy(alpha = 0.88f),
                Color(0xFF0E0421).copy(alpha = 0.90f),
                Color(0xFF180834).copy(alpha = 0.88f)
            )
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                velo.card.copy(alpha = 0.98f),
                velo.elevated.copy(alpha = 0.55f)
            )
        )
    }

    val rowBorder = if (velo.isDark) {
        Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF9F4DFF).copy(alpha = 0.72f),
                NeonMagentaBright.copy(alpha = 0.52f),
                NeonVioletBright.copy(alpha = 0.68f),
                Color(0xFFD946EF).copy(alpha = 0.58f)
            )
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                velo.border,
                velo.accentPrimary.copy(alpha = 0.35f),
                velo.border
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .defaultMinSize(minHeight = 66.dp)
            .shadow(
                elevation = if (velo.isDark) 8.dp else 3.dp,
                shape = shape,
                ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.32f else 0.12f),
                spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.22f else 0.10f)
            )
            .clip(shape)
            .background(rowBackground)
            .drawBehind {
                if (velo.isDark) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.22f),
                                NeonMagentaBright.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(size.width * 0.10f, 0f),
                        size = Size(size.width * 0.80f, 1.dp.toPx()),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                }
            }
            .border(width = 1.1.dp, brush = rowBorder, shape = shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = if (velo.isDark) NeonMagentaBright else velo.accentSecondary),
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (velo.isDark) Color(0xFFEBE2FF) else velo.accentSecondary,
                modifier = Modifier.size(25.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    color = velo.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            trailingContent()
        }
    }
}

/**
 * Reference-styled capsule selector pill showing the active theme ("Purple" / "Light") + dropdown arrow.
 */
@Composable
fun MeThemeSelectorPill(
    isDarkTheme: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val outerShape = RoundedCornerShape(50)
    val label = if (isDarkTheme) {
        stringResource(R.string.me_theme_purple_short)
    } else {
        stringResource(R.string.me_theme_light_short)
    }

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(outerShape)
            .background(
                if (velo.isDark) Color(0xFF14072B).copy(alpha = 0.92f)
                else velo.elevated
            )
            .border(
                width = 1.dp,
                color = if (velo.isDark) NeonVioletBright.copy(alpha = 0.72f) else velo.border,
                shape = outerShape
            )
            .clickable(onClick = onClick)
            .padding(start = 2.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .height(28.dp)
                .clip(outerShape)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            NeonMagentaBright,
                            NeonVioletBright,
                            NeonPurpleDeep
                        )
                    )
                )
                .border(0.7.dp, Color.White.copy(alpha = 0.35f), outerShape)
                .padding(horizontal = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1
            )
        }
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (velo.isDark) Color(0xFFE7DCFF) else velo.textPrimary,
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * Reference-styled vibrant glowing magenta-purple capsule toggle switch.
 */
@Composable
fun MeNeonToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val trackWidth = 56.dp
    val trackHeight = 31.dp
    val thumbSize = 25.dp
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) trackWidth - thumbSize - 3.dp else 3.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "me_switch_offset"
    )
    val inactiveColor by animateColorAsState(
        targetValue = if (velo.isDark) Color(0xFF281648) else Color(0xFFDAD0EE),
        label = "me_switch_inactive"
    )
    val shape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(trackWidth)
                .height(trackHeight)
                .shadow(
                    elevation = if (checked && velo.isDark) 10.dp else 0.dp,
                    shape = shape,
                    ambientColor = NeonMagentaBright.copy(alpha = 0.75f),
                    spotColor = NeonMagentaBright.copy(alpha = 0.75f)
                )
                .clip(shape)
                .then(
                    if (checked) {
                        Modifier.background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFFFF3DF8),
                                    Color(0xFFA824FF),
                                    Color(0xFF6B14FF)
                                )
                            )
                        )
                    } else {
                        Modifier.background(inactiveColor)
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (checked) Color.White.copy(alpha = 0.42f) else velo.border.copy(alpha = 0.55f),
                    shape = shape
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(thumbSize)
                    .shadow(elevation = 4.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

fun formatCompactBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1_073_741_824L -> String.format("%.1f GB", safe / 1_073_741_824.0)
        safe >= 1_048_576L -> String.format("%.1f MB", safe / 1_048_576.0)
        safe >= 1_024L -> String.format("%.0f KB", safe / 1_024.0)
        else -> "$safe B"
    }
}
