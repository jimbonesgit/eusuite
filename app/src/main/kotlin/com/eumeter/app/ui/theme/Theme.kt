package com.eumeter.app.ui.theme

import com.eumeter.ui.theme.*
import com.eumeter.ui.DismissHandler
import com.eumeter.ui.LocalDismissHandler
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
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
    /** The chosen theme colour (Settings › Appearance); null = the standard amber. */
    accentHex: String? = null,
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = com.eumeter.ui.theme.withAccent(base, accentHex),
        typography  = EumeterTypography,
        shapes      = EumeterShapes,
    ) {
        // The shared surface asks to be dismissed; the PLATFORM decides what
        // "back out of this" means. On a phone that is the system back
        // gesture — which is what the panel overlays always used directly,
        // before they were shared. Desktop provides Escape for the same
        // intent. Without this provider the shared default is a no-op, and
        // back-to-cancel would quietly stop working on the slider overlay.
        CompositionLocalProvider(
            LocalDismissHandler provides AndroidBackDismissHandler,
            content = content,
        )
    }
}

/** Bridges the shared [DismissHandler] contract onto Android's back gesture. */
private val AndroidBackDismissHandler = DismissHandler { enabled, onDismiss ->
    BackHandler(enabled = enabled, onBack = onDismiss)
}
