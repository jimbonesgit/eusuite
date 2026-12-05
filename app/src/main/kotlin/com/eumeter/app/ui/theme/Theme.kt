package com.eumeter.app.ui.theme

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
    // The roles that follow the theme colour are filled in [accentRoles].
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
    background          = Color(0xFFF5EFE6),
    onBackground        = Color(0xFF1A130A),
    surface             = Color(0xFFEDE5D8),
    onSurface           = Color(0xFF1A130A),
    error               = WarmError,
    // The same roles in the light look: warm paper, a step darker each,
    // never Material's lilac greys (values as in EuFamilyTheme.light).
    primaryContainer        = GoldBright,
    onPrimaryContainer      = Color(0xFF1A130A),
    secondary               = AmberGlow,
    onSecondary             = BackgroundDeep,
    surfaceVariant          = Color(0xFFE6DCCB),
    onSurfaceVariant        = Color(0xFF5E544A),
    surfaceDim              = Color(0xFFE0D6C6),
    surfaceBright           = Color(0xFFF5EFE6),
    surfaceContainerLowest  = Color(0xFFFBF7F1),
    surfaceContainerLow     = Color(0xFFF5EFE6),
    surfaceContainer        = Color(0xFFF1EADF),
    surfaceContainerHigh    = Color(0xFFEBE3D5),
    surfaceContainerHighest = Color(0xFFE6DCCB),
    inverseSurface          = SurfaceOverlay,
    inverseOnSurface        = OnSurfaceWarm,
    outline                 = Color(0xFF8A7D6E),
    outlineVariant          = Color(0xFFD3C8B6),
    onError                 = OnSurfaceWarm,
    errorContainer          = Color(0xFFF2B8AA),
    onErrorContainer        = Color(0xFF3A1A14),
    scrim                   = Color.Black,
)

/**
 * The roles Material left at stock, derived from the scheme after
 * [withAccent] has re-coloured its primary slots. They were Material's
 * stock purples: the selected segment and the tonal buttons a purple-grey
 * (#4A4458). Nothing the theme already set is touched.
 *
 * TONAL IS NEUTRAL (2026-11-17). For a day (ccfc703, 2026-11-16) the
 * tonal container was the top surface step with 28% of the accent mixed
 * in — #5C421A with the amber: a dark saturated orange, which reads as
 * rust, on every tonal button, selected chip and segment and on the edit
 * pills. Nobody asked for the accent there, and Jim found the app
 * "looking so red". The accent is for what is primary (filled buttons,
 * switches, the caret, links); "tonal" and "selected" are a quiet step
 * up from the surface, as they always were — only warm now, not purple:
 * the top surface step lifted a little toward the text colour, so it
 * still reads on every ground a dialog or page has.
 *
 * TERTIARY IS LEFT AS IT WAS (Material's pink): screens use it on purpose
 * as "the other colour" — drop ghosts, log badges, room-only marks — and
 * folding it into the amber would make those read as the accent.
 */
internal fun accentRoles(s: ColorScheme, dark: Boolean): ColorScheme {
    fun mix(a: Color, b: Color, t: Float) = Color(
        red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
    )
    return s.copy(
        surfaceTint          = s.primary,
        secondaryContainer   = mix(s.surfaceContainerHighest, s.onSurface, 0.12f),
        onSecondaryContainer = s.onSurface,
        inversePrimary       = if (dark) s.primaryContainer else mix(s.primary, Color.White, 0.35f),
    )
}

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
        colorScheme = accentRoles(com.eumeter.ui.theme.withAccent(com.eumeter.look.EuTide.follow(base, darkTheme), accentHex), darkTheme),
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
