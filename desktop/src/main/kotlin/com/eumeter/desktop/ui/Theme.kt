package com.eumeter.desktop.ui

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Mirrors app/src/main/kotlin/com/eumeter/app/ui/theme/Color.kt exactly —
// the desktop should feel like the same instrument, not a port.
val BackgroundDeep = Color(0xFF0D0A08)
val SurfaceDark = Color(0xFF161210)
val SurfaceElevated = Color(0xFF1E1916)
val SurfaceOverlay = Color(0xFF252018)
val AmberGlow = Color(0xFFD4860A)
val AmberGlowDim = Color(0xFF8A5500)
val GoldBright = Color(0xFFE8B84B)
val ArcLow = Color(0xFFB84A12)
val ArcMid = Color(0xFFD4A017)
val ArcHigh = Color(0xFFFDD835)
val OnSurfaceWarm = Color(0xFFF2E8DC)
val OnSurfaceMuted = Color(0xFF9A8878)
val GoalSatisfied = Color(0xFF8FD46A)
val WarmError = Color(0xFFCF4A35)
val OutlineSubtle = Color(0xFF2A2420)

private val EumeterColors = darkColorScheme(
    primary = AmberGlow,
    onPrimary = BackgroundDeep,
    secondary = GoldBright,
    onSecondary = BackgroundDeep,
    background = BackgroundDeep,
    onBackground = OnSurfaceWarm,
    surface = SurfaceDark,
    onSurface = OnSurfaceWarm,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = OnSurfaceMuted,
    surfaceContainer = SurfaceElevated,
    surfaceContainerHigh = SurfaceOverlay,
    error = WarmError,
    onError = OnSurfaceWarm,
    outline = OutlineSubtle,
    outlineVariant = OutlineSubtle,
)

@Composable
fun EumeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = EumeterColors) {
        CompositionLocalProvider(
            LocalScrollbarStyle provides defaultScrollbarStyle().copy(
                unhoverColor = OutlineSubtle.copy(alpha = 0.9f),
                hoverColor = AmberGlowDim,
            ),
            content = content,
        )
    }
}
