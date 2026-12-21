package com.eumeter.app.ui.theme

import com.eumeter.look.EuPalette
import com.eumeter.ui.theme.*
import com.eumeter.ui.DismissHandler
import com.eumeter.ui.LocalDismissHandler
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ColorScheme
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
    // EVERY ROLE MATERIAL DRAWS ON, WARM (2026-11-16). Material puts menus
    // on surfaceContainer, dialogs on surfaceContainerHigh, sheets on
    // surfaceContainerLow; left unset those were its stock bluish greys (a
    // #2B2A33 dialog on the warm ground). The steps are the palette's own,
    // the same the desktop theme and the family theme (EuFamilyTheme) use.
    // The roles that follow the theme colour are filled in com.eumeter.ui.theme.accentRoles.
    surfaceDim              = BackgroundDeep,
    surfaceBright           = SurfaceOverlay,
    surfaceContainerLowest  = BackgroundDeep,
    surfaceContainerLow     = SurfaceDark,
    surfaceContainer        = SurfaceElevated,
    surfaceContainerHigh    = SurfaceOverlay,
    surfaceContainerHighest = SurfaceOverlay,
    inverseSurface          = OnSurfaceWarm,
    inverseOnSurface        = BackgroundDeep,
    outlineVariant          = OutlineSubtle,
    errorContainer          = Color(0xFF3A1A14),
    onErrorContainer        = Color(0xFFF2B8AA),
    scrim                   = Color.Black,
)

private val LightColorScheme = lightColorScheme(
    primary             = AmberGlowDim,
    onPrimary           = OnSurfaceWarm,
    background          = EuPalette.LightPage,
    onBackground        = EuPalette.LightInk,
    surface             = Color(0xFFEDE5D8),
    onSurface           = EuPalette.LightInk,
    error               = WarmError,
    // The same roles in the light look: warm paper, a step darker each,
    // never Material's lilac greys (values as in EuFamilyTheme.light).
    primaryContainer        = GoldBright,
    onPrimaryContainer      = EuPalette.LightInk,
    secondary               = AmberGlow,
    onSecondary             = BackgroundDeep,
    surfaceVariant          = EuPalette.LightTop,
    onSurfaceVariant        = Color(0xFF5E544A),
    surfaceDim              = Color(0xFFE0D6C6),
    surfaceBright           = EuPalette.LightPage,
    surfaceContainerLowest  = Color(0xFFFBF7F1),
    surfaceContainerLow     = EuPalette.LightPage,
    surfaceContainer        = Color(0xFFF1EADF),
    surfaceContainerHigh    = Color(0xFFEBE3D5),
    surfaceContainerHighest = EuPalette.LightTop,
    inverseSurface          = SurfaceOverlay,
    inverseOnSurface        = OnSurfaceWarm,
    outline                 = Color(0xFF8A7D6E),
    outlineVariant          = Color(0xFFD3C8B6),
    onError                 = OnSurfaceWarm,
    errorContainer          = Color(0xFFF2B8AA),
    onErrorContainer        = Color(0xFF3A1A14),
    scrim                   = Color.Black,
)

@Composable
fun EumeterTheme(
    /** Every caller passes the stored choice (Settings › Appearance, dark unless changed); unpassed = dark (FAMILY_UI §19). */
    darkTheme: Boolean = true,
    /** The chosen theme colour (Settings › Appearance); null = the standard amber. */
    accentHex: String? = null,
    content: @Composable () -> Unit,
) {
    val base = if (darkTheme) DarkColorScheme else LightColorScheme
    // A tile with no colour of its own follows the theme (TileGround): the
    // dark value is the one it always had; light takes a step of its paper.
    val unlit = if (darkTheme) BoolFalseDefault else TileGround.LightUnlit
    if (TileGround.unlit != unlit) TileGround.unlit = unlit
    MaterialTheme(
        // The grounds follow the day and the seasons (eu-look EuTide;
        // Settings › Appearance, on by default); accent and text never do.
        colorScheme = com.eumeter.ui.theme.accentRoles(com.eumeter.ui.theme.withAccent(com.eumeter.look.EuTide.follow(base, darkTheme), accentHex), darkTheme),
        typography  = EumeterTypography,
        shapes      = EumeterShapes,
    ) {
        // The shared surface asks to be dismissed; the PLATFORM decides what
        // "back out of this" means. On a phone that is the system back
        // gesture — which is what the panel overlays always used directly,
        // before they were shared. Desktop provides Escape for the same
        // intent. Without this provider the shared default is a no-op, and
        // back-to-cancel would quietly stop working on the slider overlay.
        // Sheets in windows of their own (Material's ModalBottomSheet) pick their bar icons from the
        // look chosen here, not the phone's mode (eu-look EuBarsFollow).
        com.eumeter.look.EuBarsFollow(darkTheme) {
            CompositionLocalProvider(
                LocalDismissHandler provides AndroidBackDismissHandler,
                content = content,
            )
        }
    }
}

/** Bridges the shared [DismissHandler] contract onto Android's back gesture. */
private val AndroidBackDismissHandler = DismissHandler { enabled, onDismiss ->
    BackHandler(enabled = enabled, onBack = onDismiss)
}
