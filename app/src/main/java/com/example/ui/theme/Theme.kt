package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class VeloThemeColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val card: Color,
    val elevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val error: Color,
    val success: Color
)

private val DarkVeloColors = VeloThemeColors(
    isDark = true,
    background = NeonObsidianBg,
    surface = NeonObsidianSurface,
    card = NeonObsidianCard,
    elevated = NeonObsidianElevated,
    border = NeonVioletBorder,
    textPrimary = NeonTextPrimary,
    textSecondary = NeonTextSecondary,
    accentPrimary = NeonMagentaBright,
    accentSecondary = NeonVioletBright,
    error = NeonErrorRed,
    success = NeonSuccessGreen
)

private val LightVeloColors = VeloThemeColors(
    isDark = false,
    background = LightPearlBg,
    surface = LightPearlSurface,
    card = LightPearlCard,
    elevated = LightPearlElevated,
    border = LightVioletBorder,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    accentPrimary = LightMagentaAccent,
    accentSecondary = LightVioletAccent,
    error = LightErrorRed,
    success = LightSuccessGreen
)

val LocalVeloColors = staticCompositionLocalOf { DarkVeloColors }
val LocalBottomNavClearance = compositionLocalOf { 0.dp }

private val NeonObsidianColorScheme = darkColorScheme(
    primary = NeonMagentaBright,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1366),
    onPrimaryContainer = Color(0xFFF6D6FF),
    secondary = NeonVioletBright,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF26124A),
    onSecondaryContainer = Color(0xFFE3CCFF),
    tertiary = Color(0xFFFF52DF),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF47114F),
    onTertiaryContainer = Color(0xFFFFD6F9),
    background = NeonObsidianBg,
    onBackground = NeonTextPrimary,
    surface = NeonObsidianSurface,
    onSurface = NeonTextPrimary,
    surfaceVariant = NeonObsidianElevated,
    onSurfaceVariant = NeonTextSecondary,
    surfaceContainer = NeonObsidianCard,
    surfaceContainerLow = NeonObsidianSurface,
    outline = NeonVioletBorder.copy(alpha = 0.55f),
    outlineVariant = Color(0xFF2D1952),
    error = NeonErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFF4F1327),
    onErrorContainer = Color(0xFFFFD6DE)
)

private val PearlLavenderColorScheme = lightColorScheme(
    primary = LightMagentaAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF9DEFF),
    onPrimaryContainer = Color(0xFF4B0059),
    secondary = LightVioletAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE0FF),
    onSecondaryContainer = Color(0xFF33006E),
    tertiary = Color(0xFFE039E0),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFD8FA),
    onTertiaryContainer = Color(0xFF4A0047),
    background = LightPearlBg,
    onBackground = LightTextPrimary,
    surface = LightPearlSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightPearlElevated,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainer = LightPearlCard,
    surfaceContainerLow = LightPearlSurface,
    outline = LightVioletBorder,
    outlineVariant = Color(0xFFE4D6FF),
    error = LightErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFFFFD9DF),
    onErrorContainer = Color(0xFF5C0015)
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) NeonObsidianColorScheme else PearlLavenderColorScheme
    val veloColors = if (darkTheme) DarkVeloColors else LightVeloColors

    CompositionLocalProvider(LocalVeloColors provides veloColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
