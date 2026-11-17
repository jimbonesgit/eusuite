package com.eumeter.widgetkit

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A WIDGET'S TONES: its background, its accent (the glyph, the graph's
 * line, what can be tapped) and its text — as ARGB. The defaults are the
 * family's: the warm dark surface, amber, warm off-white. Plain Kotlin (no
 * Android), so the rules below are tested on the JVM.
 */
data class WidgetTones(
    val background: Int = DEFAULT_BACKGROUND,
    val accent: Int = DEFAULT_ACCENT,
    val text: Int = DEFAULT_TEXT,
) {
    /** The quiet lines (a title, a detail): the text tone, held back. */
    val muted: Int get() = withAlpha(text, 0.68f)

    /** Kept as three hex words, e.g. "FF1C1815,FFD4860A,FFE4DACD". */
    fun encode(): String = listOf(background, accent, text).joinToString(",") { "%08X".format(it) }

    companion object {
        const val DEFAULT_BACKGROUND = 0xFF1C1815.toInt()
        const val DEFAULT_ACCENT = 0xFFD4860A.toInt()
        const val DEFAULT_TEXT = 0xFFE4DACD.toInt()

        /** What [encode] wrote; anything unreadable gives the defaults, never a crash. */
        fun decode(s: String?): WidgetTones {
            val p = s?.split(',')?.mapNotNull { it.trim().toLongOrNull(16)?.toInt() } ?: return WidgetTones()
            return if (p.size == 3) WidgetTones(p[0], p[1], p[2]) else WidgetTones()
        }
    }
}

/** The swatches each slot offers before anything custom. Accent = eumeter's own preset colours (COLOUR_PRESETS). */
object TonePresets {
    val background = listOf("#1C1815", "#14110E", "#0D0A08", "#2A221C", "#1B2A33", "#1E2A1E", "#2A1E2A", "#E4DACD")
    val accent = listOf("#D4860A", "#8FD46A", "#5B8FD4", "#D45B8F", "#8F5BD4", "#D4D45B", "#D4555B", "#E4DACD")
    val text = listOf("#E4DACD", "#FFFFFF", "#B8AC9F", "#F6B73C", "#14110E")
}

/** "#RGB", "RRGGBB", "#rrggbb" → "#RRGGBB"; null when it is not a colour. */
fun normaliseHex(raw: String?): String? {
    val s = raw?.trim()?.removePrefix("#")?.uppercase() ?: return null
    if (s.isEmpty() || !s.all { it in '0'..'9' || it in 'A'..'F' }) return null
    return when (s.length) {
        3 -> "#" + s.map { "$it$it" }.joinToString("")
        6 -> "#$s"
        else -> null
    }
}

/** "#RRGGBB" → opaque ARGB; null when it is not a colour. */
fun hexToArgb(hex: String?): Int? = normaliseHex(hex)?.substring(1)?.toInt(16)?.or(0xFF000000.toInt())

/** ARGB → "#RRGGBB" (the alpha is not part of a colour's name). */
fun argbToHex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

fun withAlpha(argb: Int, alpha: Float): Int =
    (argb and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24)

fun alphaOf(argb: Int): Float = (argb ushr 24) / 255f

/** Hue 0–360, saturation and lightness 0–1 → opaque ARGB. */
fun hslToArgb(h: Float, s: Float, l: Float): Int {
    val c = (1 - abs(2 * l - 1)) * s
    val hp = ((h % 360 + 360) % 360) / 60f
    val x = c * (1 - abs(hp % 2 - 1))
    val (r, g, b) = when (hp.toInt()) {
        0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
    }
    val m = l - c / 2
    fun ch(v: Float) = ((v + m) * 255).roundToInt().coerceIn(0, 255)
    return 0xFF000000.toInt() or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** Perceived lightness 0–1 (for choosing a tick that shows on a swatch). */
fun luminance(argb: Int): Float {
    val r = (argb shr 16 and 0xFF) / 255f; val g = (argb shr 8 and 0xFF) / 255f; val b = (argb and 0xFF) / 255f
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

/**
 * THE SIZE A WIDGET IS DRAWN FOR, in dp. eumeter's grid cell is about 45dp
 * (eight columns), a launcher's about 70–90 (four): the same widget has to
 * read at one eumeter cell and at a launcher's 4×2.
 */
data class WidgetSize(val w: Int, val h: Int) {
    /** One cell or so: room for a glyph and a short value, nothing else. */
    val tile: Boolean get() = w < 96 && h < 120 || h < 36 || w < 60
    /** One short row: a single line of text beside the value. */
    val short: Boolean get() = h < 70
    /** Room for a second block under the first (a graph, rows). */
    val tall: Boolean get() = h >= 110
    val wide: Boolean get() = w >= 180
    /** How many list rows fit under a title line. */
    fun rows(max: Int = 4): Int = ((h - 16 - 18) / 24).coerceIn(0, max)
    /** Is there height for the one line under the value? (Title 16 + value row 30 + the line 16 + edges 16; lower, it would be sliced through.) */
    val detailFits: Boolean get() = !tile && h >= 80
}

/**
 * The dp the sentence beside the value has, on a face [w] dp wide: what is
 * left of the width after the edges (12 + 12), the glyph (30 + 8) when there
 * is one, the value ([valueDp] wide; 0 = none) and the sentence's own 10 dp gap.
 */
fun sideRoom(w: Int, glyph: Boolean, valueDp: Float): Float = w - 24f - (if (glyph) 38f else 0f) - valueDp - 10f

/**
 * How many lines the sentence beside the value may take: two where the face
 * has the height — but only if its longest word fits the column, since a
 * word wider than its column is broken in the middle; else one line, which
 * ends in an ellipsis.
 */
fun sideLines(short: Boolean, roomDp: Float, longestWordDp: Float): Int = if (short || longestWordDp > roomDp) 1 else 2
