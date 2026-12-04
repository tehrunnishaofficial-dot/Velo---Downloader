package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonErrorRed
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright

val VeloPrimaryGradientBrush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFFFF42FA),
        NeonMagentaBright,
        NeonVioletBright,
        NeonPurpleDeep
    )
)

val VeloDangerGradientBrush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xFFFF3B6B),
        NeonErrorRed,
        Color(0xFFB91C4A)
    )
)

val VeloSpecularRimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.48f),
        Color.White.copy(alpha = 0.08f)
    )
)

/**
 * Primary CTA pill button matching the Home screen's signature glowing "Download Now" button.
 */
@Composable
fun VeloNeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    isDanger: Boolean = false,
    minHeight: Dp = 48.dp,
    fontSize: TextUnit = 14.sp,
    horizontalPadding: Dp = 18.dp,
    glowElevation: Dp = 14.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "velo_btn_scale"
    )
    val glowColor = if (isDanger) NeonErrorRed else NeonMagentaBright
    val fillBrush = if (isDanger) VeloDangerGradientBrush else VeloPrimaryGradientBrush
    val shape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.55f)
            .shadow(
                elevation = if (enabled) glowElevation else 0.dp,
                shape = shape,
                ambientColor = glowColor.copy(alpha = 0.75f),
                spotColor = glowColor.copy(alpha = 0.75f)
            )
            .clip(shape)
            .background(fillBrush)
            .border(width = 1.1.dp, brush = VeloSpecularRimBrush, shape = shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size((fontSize.value + 4f).dp)
                )
            }
            Text(
                text = text,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Secondary glass capsule button matching the Home screen's neon-bordered link input aesthetic.
 */
@Composable
fun VeloNeonSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color? = null,
    minHeight: Dp = 48.dp,
    fontSize: TextUnit = 14.sp,
    horizontalPadding: Dp = 16.dp
) {
    val velo = LocalVeloColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "velo_sec_btn_scale"
    )
    val contentTint = tint ?: velo.textPrimary
    val shape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .heightIn(min = minHeight)
            .scale(scale)
            .clip(shape)
            .background(velo.elevated.copy(alpha = if (velo.isDark) 0.85f else 0.92f))
            .border(
                width = 1.1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        velo.border.copy(alpha = 0.7f),
                        NeonMagentaBright.copy(alpha = 0.65f),
                        NeonPurpleDeep.copy(alpha = 0.7f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = NeonMagentaBright),
                onClick = onClick
            )
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                color = contentTint,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Circular neon gradient icon button matching the Home CTA styling.
 */
@Composable
fun VeloNeonIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    isDanger: Boolean = false,
    filled: Boolean = true
) {
    val velo = LocalVeloColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "velo_icon_btn_scale"
    )
    val glowColor = if (isDanger) NeonErrorRed else NeonMagentaBright

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .scale(scale)
            .then(
                if (filled) {
                    Modifier
                        .shadow(
                            elevation = 10.dp,
                            shape = CircleShape,
                            ambientColor = glowColor.copy(alpha = 0.65f),
                            spotColor = glowColor.copy(alpha = 0.65f)
                        )
                        .clip(CircleShape)
                        .background(if (isDanger) VeloDangerGradientBrush else VeloPrimaryGradientBrush)
                        .border(1.dp, VeloSpecularRimBrush, CircleShape)
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(velo.elevated.copy(alpha = 0.9f))
                        .border(
                            1.dp,
                            if (isDanger) NeonErrorRed.copy(alpha = 0.55f) else velo.border.copy(alpha = 0.65f),
                            CircleShape
                        )
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = if (filled) Color.White else NeonMagentaBright),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                filled -> Color.White
                isDanger -> velo.error
                else -> velo.accentPrimary
            },
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Custom glowing neon pill switch matching the Home screen gradient DNA.
 */
@Composable
fun VeloNeonSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 3.dp,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "velo_switch_offset"
    )
    val borderTint by animateColorAsState(
        targetValue = if (checked) Color.White.copy(alpha = 0.45f) else velo.border.copy(alpha = 0.6f),
        label = "velo_switch_border"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .width(54.dp)
            .height(32.dp)
            .then(
                if (checked) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(16.dp),
                        ambientColor = NeonMagentaBright.copy(alpha = 0.7f),
                        spotColor = NeonMagentaBright.copy(alpha = 0.7f)
                    )
                } else Modifier
            )
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (checked) VeloPrimaryGradientBrush
                else Brush.horizontalGradient(listOf(velo.elevated, velo.elevated))
            )
            .border(1.dp, borderTint, RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) }
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(25.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(if (checked) Color.White else velo.textSecondary.copy(alpha = 0.85f))
        )
    }
}

/**
 * Shared glass card matching the Home screen's neon gradient border and ambient glow.
 */
@Composable
fun VeloNeonCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    highlightBorder: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val velo = LocalVeloColors.current
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier.then(
            if (highlightBorder) {
                Modifier.shadow(
                    elevation = if (velo.isDark) 16.dp else 10.dp,
                    shape = shape,
                    ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.42f else 0.22f),
                    spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.42f else 0.22f)
                )
            } else {
                Modifier.shadow(
                    elevation = if (velo.isDark) 8.dp else 5.dp,
                    shape = shape,
                    ambientColor = NeonVioletBright.copy(alpha = if (velo.isDark) 0.22f else 0.12f),
                    spotColor = NeonMagentaBright.copy(alpha = if (velo.isDark) 0.22f else 0.12f)
                )
            }
        ),
        shape = shape,
        color = velo.card.copy(alpha = if (velo.isDark) 0.94f else 0.97f),
        border = BorderStroke(
            width = if (highlightBorder) 1.3.dp else 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    if (highlightBorder) NeonMagentaBright else velo.border.copy(alpha = 0.65f),
                    NeonVioletBright.copy(alpha = if (highlightBorder) 0.85f else 0.45f),
                    if (highlightBorder) NeonPurpleDeep else velo.border.copy(alpha = 0.65f)
                )
            )
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}
