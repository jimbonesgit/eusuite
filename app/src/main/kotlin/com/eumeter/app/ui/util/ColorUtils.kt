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
 * Default colours for NEW rooms, assigned in sequence (1st room gets the 1st,
 * and so on, wrapping). Hues are deliberately DISTINCT from [COLOUR_PRESETS]
 * so a room never accidentally twins a default metric colour — unpicky users
 * get visual distinction for free; picky ones change it in room settings.
 */
val ROOM_COLOUR_SEQUENCE: List<String> = listOf(
    "#3AA6A0",   // teal
    "#6B7ED9",   // indigo
    "#C97BAF",   // orchid
    "#8FBF4D",   // olive-lime
    "#D99A5B",   // clay
    "#5BB8D4",   // sky
    "#B85BD4",   // violet
    "#7BC9A4",   // sea green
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

/** Display label for this metric, used everywhere a metric name is shown to the user.
 *  Returns the user-set `displayName` from config JSON when present, otherwise the
 *  metric [name] with any internal de-duplication suffix stripped (see
 *  [stripDedupeSuffix]). */
fun Metric.label(): String {
    val custom = try {
        JSONObject(config ?: "{}").optString("displayName", "").takeIf { it.isNotBlank() }
    } catch (_: Exception) { null }
    return custom ?: name.stripDedupeSuffix(id)
}

/**
 * The 14→15 schema migration appended " (<rowId>)" to duplicate metric names so a
 * unique index could be added. That suffix is an internal artefact the user never
 * typed and which confuses people ("where did this number come from?"), so it is
 * hidden from display.
 *
 * To avoid clobbering a parenthetical the user *did* type, we only strip when the
 * number inside the parentheses equals this metric's own row id — the exact value
 * the migration used. A user-typed "Round (3)" is left intact unless 3 happens to be
 * its row id, which is astronomically unlikely for any real label.
 */
private fun String.stripDedupeSuffix(id: Long): String {
    if (id <= 0) return this
    val match = Regex("""^(.*?)\s+\((\d+)\)$""").find(this) ?: return this
    return if (match.groupValues[2].toLongOrNull() == id) match.groupValues[1] else this
}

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
