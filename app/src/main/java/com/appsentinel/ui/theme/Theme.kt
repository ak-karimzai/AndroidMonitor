package com.appsentinel.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Chart roles. Foreground = categorical slot 1 (blue), background = slot 2 (orange): a validated
 * colour-blind-safe adjacent pair on both the light (#FFFFFF) and dark (#191919) card surfaces.
 * Orange always means "while you weren't using it" across every chart in the app.
 * Status colours are reserved for risk levels and always ship with an icon + label.
 */
@Immutable
data class VizColors(
    val foreground: Color,
    val background: Color,
    val grid: Color,
    val axisText: Color,
    val track: Color,
    val good: Color,
    val warning: Color,
    val serious: Color,
    val critical: Color,
)

private val LightViz = VizColors(
    foreground = Color(0xFF257DE0),
    background = Color(0xFFF47230),
    grid = Color(0xFFE6E6E6),
    axisText = Color(0xFF666666),
    track = Color(0xFFEFEFEF),
    good = Color(0xFF0AAC23),
    warning = Color(0xFFFBB315),
    serious = Color(0xFFF18A59),
    critical = Color(0xFFDC3C3D),
)

private val DarkViz = VizColors(
    foreground = Color(0xFF338CED),
    background = Color(0xFFE76624),
    grid = Color(0xFF333333),
    axisText = Color(0xFF9C9C9C),
    track = Color(0xFF383838),
    good = Color(0xFF0AAC23),
    warning = Color(0xFFFBB315),
    serious = Color(0xFFF18A59),
    critical = Color(0xFFDC3C3D),
)

val LocalViz = staticCompositionLocalOf { LightViz }

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2370CD),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCE3FD),
    onPrimaryContainer = Color(0xFF0E3D7E),
    secondaryContainer = Color(0xFFDCEBFC),
    onSecondaryContainer = Color(0xFF0E3D7E),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF191919),
    surface = Color.White,
    onSurface = Color(0xFF191919),
    surfaceVariant = Color(0xFFF0F1F3),
    onSurfaceVariant = Color(0xFF666666),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF3F4F6),
    surfaceContainerHighest = Color(0xFFECEDF0),
    outline = Color(0xFFB8B8B8),
    outlineVariant = Color(0xFFE3E3E3),
    error = Color(0xFFDC3C3D),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6AABF1),
    onPrimary = Color(0xFF0E3D7E),
    primaryContainer = Color(0xFF1757AC),
    onPrimaryContainer = Color(0xFFCCE3FD),
    secondaryContainer = Color(0xFF1B3A5E),
    onSecondaryContainer = Color(0xFFCCE3FD),
    background = Color(0xFF111111),
    onBackground = Color(0xFFEFEFEF),
    surface = Color(0xFF191919),
    onSurface = Color(0xFFEFEFEF),
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFF9C9C9C),
    surfaceContainerLowest = Color(0xFF111111),
    surfaceContainerLow = Color(0xFF191919),
    surfaceContainer = Color(0xFF191919),
    surfaceContainerHigh = Color(0xFF222222),
    surfaceContainerHighest = Color(0xFF2A2A2A),
    outline = Color(0xFF5A5A5A),
    outlineVariant = Color(0xFF333333),
    error = Color(0xFFEB6263),
)

@Composable
fun SentinelTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalViz provides if (dark) DarkViz else LightViz) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
    }
}
