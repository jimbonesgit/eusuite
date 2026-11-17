package com.eumeter.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// ── Warm bioluminescent dark theme ──
//
// THE palette for eumeter, on every platform. Ported verbatim from the
// Android app's ui/theme/Color.kt — the values were already identical on
// desktop, but living in two files they were free to drift. One file now.

// Backgrounds — dark warm GREY, not near-black. Pitch black under off-white
// text is the harshest contrast a screen can show; Obsidian, VS Code and
// every editor people live in for hours sit a few steps up from black and a
// few down from white (Jim, 2026-09-22: eye strain for power users).
// The lift is small — the palette stays warm and dark, just not absolute.
val BackgroundDeep    = Color(0xFF14110E)
val SurfaceDark       = Color(0xFF1C1815)
val SurfaceElevated   = Color(0xFF262119)
val SurfaceOverlay    = Color(0xFF2E2820)

// Primary accent — warm amber/bioluminescent gold
val AmberGlow         = Color(0xFFD4860A)
val AmberGlowDim      = Color(0xFF8A5500)
val GoldBright        = Color(0xFFE8B84B)

// Pulse arc gradient anchors — warm only, no blue
val ArcLow            = Color(0xFFB84A12)   // deep amber-red
val ArcMid            = Color(0xFFD4A017)   // warm gold
val ArcHigh           = Color(0xFFFDD835)   // bright amber-yellow

// Text
val OnSurfaceWarm     = Color(0xFFE4DACD)   // warm off-white
val OnSurfaceMuted    = Color(0xFF9A8878)   // secondary warm muted

// Boolean states
val BoolFalseDefault  = Color(0xFF3A3530)   // warm grey
val BoolTrueDefault   = AmberGlow

/**
 * THE GROUND OF A TILE WITH NO COLOUR OF ITS OWN (an unlit metric, a drawer
 * not yet satisfied, a spacer or widget nobody coloured). In the dark theme
 * — the app's own look, and the only one on the desktop — it is
 * [BoolFalseDefault], as it always was. The phone's light theme sets it to
 * a step of its warm paper, so the home is not dark tiles on a light page
 * (Jim, 2026-11-17: dark first; light is kept coherent, not polished).
 * A tile with a chosen colour never reads this; the text over any ground
 * is picked by `contrastingContentColor`, which already turns dark on a
 * light one.
 *
 * Snapshot state, set by the theme: the many plain (non-composable) colour
 * helpers that fall back to it are read during composition, so tiles
 * repaint when the theme is switched.
 */
object TileGround {
    var unlit: Color by androidx.compose.runtime.mutableStateOf(BoolFalseDefault)
    /** The light theme's step: the page is #F5EFE6, this is two steps down. */
    val LightUnlit = Color(0xFFE6DCCB)
}

// Goal satisfied
val GoalSatisfied     = Color(0xFF8FD46A)   // warm bioluminescent green
val GoalProgress      = AmberGlow

// Error / warning
val WarmError         = Color(0xFFCF4A35)
val WarmWarning       = Color(0xFFD4860A)

// Outline
val OutlineSubtle     = Color(0xFF332C26)

// Logo / brand gradient — warm orange-red → amber-yellow
val LogoOrange        = Color(0xFFfd5f3a)
val LogoAmber         = Color(0xFFfbb82e)
