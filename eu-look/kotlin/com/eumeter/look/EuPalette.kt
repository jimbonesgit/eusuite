package com.eumeter.look

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * THE FAMILY'S COLOURS, once. eumeter's palette (eumeter is the family's
 * visual model, docs/FAMILY_UI.md): warm dark grey grounds, never black;
 * amber for what can be pressed; warm off-white text.
 *
 * Until 2026-11-18 these values were copied "value for value" into eumeter's
 * ui-core Color.kt, the family theme, eusafe's theme, eusync's EuColors and
 * eumessages' theme. Each now reads them from here; the ROLES each app gives
 * them (which colour outlines a field, which marks a selection) stay each
 * theme's own decision.
 *
 * The logo's orange → amber is for the MARK only (Jim, 2026-11-17: leading
 * with the orange was unasked drift, "too red").
 */
object EuPalette {
    // grounds — dark warm GREY, not near-black (Jim, 2026-09-22: eye strain)
    val BackgroundDeep = Color(0xFF14110E)
    val SurfaceDark = Color(0xFF1C1815)
    val SurfaceElevated = Color(0xFF262119)
    val SurfaceOverlay = Color(0xFF2E2820)

    // the accent — warm amber
    val AmberGlow = Color(0xFFD4860A)
    val AmberGlowDim = Color(0xFF8A5500)
    val GoldBright = Color(0xFFE8B84B)
    val ArcHigh = Color(0xFFFDD835)

    // text
    val OnSurfaceWarm = Color(0xFFE4DACD)
    val OnSurfaceMuted = Color(0xFF9A8878)

    val OutlineSubtle = Color(0xFF332C26)
    val WarmError = Color(0xFFCF4A35)

    // the light look's paper
    val LightPage = Color(0xFFF5EFE6)
    val LightTop = Color(0xFFE6DCCB)
    val LightInk = Color(0xFF1A130A)

    // the mark
    val LogoOrange = Color(0xFFFD5F3A)
    val LogoAmber = Color(0xFFFBB82E)
    val BrandBrush: Brush get() = Brush.horizontalGradient(listOf(LogoOrange, LogoAmber))
}
