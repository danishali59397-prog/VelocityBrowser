package com.velocity.browser.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ColorContainerCyan = androidx.compose.ui.graphics.Color(0xFF0A2B36)

private val VelocityColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OledBlack,
    primaryContainer = ColorContainerCyan,
    onPrimaryContainer = ElectricCyan,
    secondary = CyanMuted,
    onSecondary = OledBlack,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = IncognitoPurple,
    background = OledBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = CrimsonError,
    onError = OledBlack
)

@Composable
fun VelocityTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VelocityColorScheme,
        typography = VelocityTypography,
        content = content
    )
}
