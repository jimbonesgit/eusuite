package com.eumeter.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Warm bioluminescent dark theme. Light scheme intentionally warm-tinted for consistency.
// Exact hex values are provisional — confirmed direction only; palette will be finalised in
// the design-system phase. Reference: docs/design-system/DESIGN_SYSTEM.md

private val DarkColorScheme = darkColorScheme(
    primary             = AmberGlow,
    onPrimary           = BackgroundDeep,
    primaryContainer    = AmberGlowDim,
    onPrimaryContainer  = GoldBright,
    secondary           = ArcHigh,
    onSecondary         = BackgroundDeep,
    background          = BackgroundDeep,
    onBackground        = OnSurfaceWarm,
    surface             = SurfaceDark,
    onSurface           = OnSurfaceWarm,
    surfaceVariant      = SurfaceElevated,
    onSurfaceVariant    = OnSurfaceMuted,
    outline             = OutlineSubtle,
    error               = WarmError,
    onError             = OnSurfaceWarm,
)

private val LightColorScheme = lightColorScheme(
    primary             = AmberGlowDim,
    onPrimary           = OnSurfaceWarm,
    background          = Color(0xFFF5EFE6),
    onBackground        = Color(0xFF1A130A),
    surface             = Color(0xFFEDE5D8),
    onSurface           = Color(0xFF1A130A),
    error               = WarmError,
)

@Composable
fun EumeterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography  = EumeterTypography,
        shapes      = EumeterShapes,
        content     = content,
    )
}
