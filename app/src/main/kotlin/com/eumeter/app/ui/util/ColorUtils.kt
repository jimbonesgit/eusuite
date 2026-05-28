package com.eumeter.app.ui.util

import androidx.compose.ui.graphics.Color
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.ui.theme.AmberGlow
import com.eumeter.app.ui.theme.BackgroundDeep
import com.eumeter.app.ui.theme.BoolFalseDefault
import com.eumeter.app.ui.theme.OnSurfaceWarm
import kotlin.math.pow
import org.json.JSONObject

/**
 * Shared colour preset list used by both the panel-edit sheet and the metric
 * detail/create screens.
 *
 * `null` represents "default — no override". The remaining entries are hex
 * codes matching the original preset palette so existing user selections
 * continue to map to the same swatch.
 */
val COLOUR_PRESETS: List<String?> = listOf(
    null,        // default — no override
    "#D4860A",   // amber
    "#8FD46A",   // green
    "#5B8FD4",   // blue
    "#D45B8F",   // pink
    "#8F5BD4",   // purple
    "#D4D45B",   // yellow
    "#D4555B",   // red
)

/**
 * Parse a `#RRGGBB` or `RRGGBB` hex string into a [Color], or return null if
 * it can't be parsed (or the input is null/blank).
 *
 * Behaviour-equivalent to the open-coded `try { Color(android.graphics.Color
 * .parseColor(hex)) } catch (_: Exception) { ... }` pattern that previously
 * appeared in 8 places.
 */
fun parseColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    return try {
        val normalised = if (hex.startsWith("#")) hex else "#$hex"
        Color(android.graphics.Color.parseColor(normalised))
    } catch (_: Exception) {
        null
    }
}

/** Same as [parseColorOrNull] but falls back to [default] on failure. */
fun parseColorOrDefault(hex: String?, default: Color): Color =
    parseColorOrNull(hex) ?: default

// ── Two-slot colour model (docs/design-system/COLOUR.md) ────────────────────
//
// Every metric exposes exactly two colour slots:
//   complete   — shown when the metric's goal is met (defaults to amber)
//   incomplete — shown when there is a goal and it is not met
//                (defaults to warm grey)
//
// Metrics without a goal use the complete colour unconditionally — it is the
// metric's identity colour, not a "you've won" state.

/** Complete-slot colour for this metric, with the default amber fallback. */
fun Metric.completeColor(): Color = parseColorOrDefault(completeColorHex, AmberGlow)

/** Incomplete-slot colour for this metric, with the default warm-grey fallback. */
fun Metric.incompleteColor(): Color = parseColorOrDefault(incompleteColorHex, BoolFalseDefault)

/**
 * Active colour for the metric given a `goalMet` flag.
 *
 * Callers that have no goal concept (or no goal configured) should pass
 * `goalMet = true` — the complete colour is the metric's identity colour.
 */
fun Metric.activeColor(goalMet: Boolean): Color =
    if (goalMet) completeColor() else incompleteColor()

/** Display label for this metric on the home screen.
 *  Returns the `displayName` from config JSON when set, otherwise [name]. */
fun Metric.label(): String =
    try { JSONObject(config ?: "{}").optString("displayName", "").takeIf { it.isNotBlank() } ?: name }
    catch (_: Exception) { name }

/**
 * Returns the appropriate text colour for overlaying [background].
 *
 * The threshold (0.385) is deliberately higher than the WCAG equal-contrast
 * split (0.179) so that the default complete colour (AmberGlow, luminance ≈ 0.31)
 * returns the same warm off-white as the default incomplete colour
 * (BoolFalseDefault, luminance ≈ 0.047).  Text therefore stays consistent
 * during the incomplete→complete animation for the default palette and only
 * switches to a dark warm tone for clearly-light user-picked colours (e.g. the
 * green or yellow presets, luminance > 0.38).
 */
fun contrastingContentColor(background: Color): Color {
    fun linearise(c: Float) =
        if (c <= 0.04045f) c / 12.92f
        else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    val lum = 0.2126f * linearise(background.red) +
              0.7152f * linearise(background.green) +
              0.0722f * linearise(background.blue)
    return if (lum < 0.385f) OnSurfaceWarm else BackgroundDeep
}
