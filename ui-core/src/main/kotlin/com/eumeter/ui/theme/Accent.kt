package com.eumeter.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.parseColorOrNull

/**
 * THE THEME COLOUR (2026-09-15): the standard amber, or one the person
 * chose in Settings. Home is then treated exactly as a room of that colour
 * is — the accent everywhere the amber was, new metrics starting in it —
 * except the top bar, which draws in surface tones and never took the
 * accent. One function, both platforms: the scheme with its primary slots
 * re-coloured, everything else untouched.
 */
fun withAccent(base: ColorScheme, accentHex: String?): ColorScheme {
    val accent = parseColorOrNull(accentHex) ?: return base
    val dim = lerp(accent, Color.Black, 0.45f)
    val bright = lerp(accent, Color.White, 0.55f)
    return base.copy(
        primary = accent,
        onPrimary = contrastingContentColor(accent),
        primaryContainer = dim,
        onPrimaryContainer = bright,
        secondary = bright,
        onSecondary = contrastingContentColor(bright),
    )
}

private fun lerp(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)
