package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val CineDarkColorScheme = darkColorScheme(
    primary = CineAmber,
    onPrimary = CineObsidian,
    primaryContainer = CineAmberMuted,
    onPrimaryContainer = CineAmber,
    secondary = CineCyan,
    onSecondary = CineObsidian,
    secondaryContainer = CineCyanMuted,
    onSecondaryContainer = CineCyan,
    tertiary = CineCrimson,
    onTertiary = CineWhite,
    tertiaryContainer = CineCrimsonMuted,
    onTertiaryContainer = CineCrimson,
    background = CineObsidian,
    onBackground = CineWhite,
    surface = CineSurface,
    onSurface = CineWhite,
    surfaceVariant = CineSurfaceElevated,
    onSurfaceVariant = CineSilver,
    outline = CineBorder,
    outlineVariant = CineSurfaceHighlight,
    error = CineCrimson,
    onError = CineWhite
)

private val CineShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CineFlowTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CineDarkColorScheme,
        typography = CineTypography,
        shapes = CineShapes,
        content = content
    )
}
