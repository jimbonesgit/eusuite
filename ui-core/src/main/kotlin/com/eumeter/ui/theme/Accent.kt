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
fun accentRoles(s: ColorScheme, dark: Boolean): ColorScheme {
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

private fun lerp(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)
