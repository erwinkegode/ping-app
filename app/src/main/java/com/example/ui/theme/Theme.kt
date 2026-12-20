package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val PingLightColorScheme = lightColorScheme(
    primary = PingTeal,
    onPrimary = Color.White,
    primaryContainer = PingMintContainer,
    onPrimaryContainer = PingOnMintContainer,
    secondary = PingTealDark,
    onSecondary = Color.White,
    secondaryContainer = PingMintSoft,
    onSecondaryContainer = PingOnMintContainer,
    tertiary = PingOnlineGreen,
    onTertiary = Color.White,
    background = PingBackground,
    onBackground = PingInk,
    surface = PingSurface,
    onSurface = PingInk,
    surfaceVariant = PingSurfaceVariant,
    onSurfaceVariant = PingInkMuted,
    outline = PingOutline,
    outlineVariant = PingOutlineSubtle,
    error = PingErrorRed,
    onError = Color.White,
    errorContainer = PingErrorContainer,
    onErrorContainer = PingOnErrorContainer
)

private val PingShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PingTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = PingLightColorScheme,
        typography = PingTypography,
        shapes = PingShapes,
        content = content
    )
}
