package com.eumeter.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.eumeter.look.EuPalette

// ── Warm bioluminescent dark theme ──
//
// THE palette for eumeter, on every platform. The family's shared colours
// live in eu-look's EuPalette (2026-11-18: they had been copied into five
// apps); eumeter's names below point at them, and eumeter's own extras
// (arc anchors, boolean states, goal colours) stay here.

// Backgrounds — dark warm GREY, not near-black. Pitch black under off-white
// text is the harshest contrast a screen can show; Obsidian, VS Code and
// every editor people live in for hours sit a few steps up from black and a
// few down from white (Jim, 2026-09-22: eye strain for power users).
// The lift is small — the palette stays warm and dark, just not absolute.
val BackgroundDeep    = com.eumeter.look.EuPalette.BackgroundDeep
val SurfaceDark       = com.eumeter.look.EuPalette.SurfaceDark
val SurfaceElevated   = com.eumeter.look.EuPalette.SurfaceElevated
val SurfaceOverlay    = com.eumeter.look.EuPalette.SurfaceOverlay

// Primary accent — warm amber/bioluminescent gold
val AmberGlow         = com.eumeter.look.EuPalette.AmberGlow
val AmberGlowDim      = com.eumeter.look.EuPalette.AmberGlowDim
val GoldBright        = com.eumeter.look.EuPalette.GoldBright

// Pulse arc gradient anchors — warm only, no blue
val ArcLow            = Color(0xFFB84A12)   // deep amber-red
val ArcMid            = Color(0xFFD4A017)   // warm gold
val ArcHigh           = com.eumeter.look.EuPalette.ArcHigh   // bright amber-yellow

// Text
val OnSurfaceWarm     = com.eumeter.look.EuPalette.OnSurfaceWarm   // warm off-white
val OnSurfaceMuted    = com.eumeter.look.EuPalette.OnSurfaceMuted   // secondary warm muted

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
    val LightUnlit = EuPalette.LightTop
}

// Goal satisfied
val GoalSatisfied     = Color(0xFF8FD46A)   // warm bioluminescent green
val GoalProgress      = AmberGlow

// Error / warning
val WarmError         = com.eumeter.look.EuPalette.WarmError
val WarmWarning       = EuPalette.AmberGlow

// Outline
val OutlineSubtle     = com.eumeter.look.EuPalette.OutlineSubtle

// Logo / brand gradient — warm orange-red → amber-yellow
val LogoOrange        = com.eumeter.look.EuPalette.LogoOrange
val LogoAmber         = com.eumeter.look.EuPalette.LogoAmber
