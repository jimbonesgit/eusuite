package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color

/**
 * THE DIFF COLOUR GRAMMAR every code tool already taught people — one
 * definition, used by the phone and the desktop pickers alike, so the two
 * apps can never colour the same change differently (Jim: "so many apps
 * do it well for code tracking, we can do the same").
 *
 *  - ADDED lines: green. Ticked by default.
 *  - REMOVED lines: red, struck through while unticked. Unticked by
 *    default — a deletion made on purpose stands unless restored.
 *  - CONFLICT (the same passage rewritten two ways): amber, both readings
 *    shown one after the other, both ticked. This is the only kind that
 *    genuinely needs a person.
 *  - Lines both versions share: plain, indented, no tint, no tick.
 *
 * With no base version to compare against (history from before parent
 * tracking) nothing can be called added or removed, so the fallback is
 * the merge-editor convention: current side green, incoming side blue.
 */
object DiffColors {
    val Added = Color(0xFF8FD46A)
    val Removed = Color(0xFFE06C6C)
    val Conflict = Color(0xFFE0B04A)
    /** Two-way fallback only: the version on screen. */
    val Current = Added
    /** Two-way fallback only: the other version. */
    val Incoming = Color(0xFF64A8D8)

    /** The gutter mark a code diff would print for this block. */
    fun glyph(kind: com.eumeter.app.domain.sync.TextPieces.Kind, threeWay: Boolean, mine: Boolean): String =
        when {
            !threeWay -> if (mine) "•" else "•"
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.ADDED -> "+"
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.REMOVED -> "−"
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.CONFLICT -> "!"
            else -> ""
        }

    /**
     * [own] = the change was made on THIS device (by this person). Another
     * device's — or another person's, in a shared room — change takes the
     * same hue a shade cooler and lighter, so the eye can tell whose
     * without reading the label. The kind still carries the meaning; the
     * shade is only an extra cue.
     */
    fun tint(
        kind: com.eumeter.app.domain.sync.TextPieces.Kind,
        threeWay: Boolean,
        mine: Boolean,
        own: Boolean = mine,
    ): Color {
        val c = when {
            !threeWay -> return if (mine) Current else Incoming
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.ADDED -> Added
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.REMOVED -> Removed
            kind == com.eumeter.app.domain.sync.TextPieces.Kind.CONFLICT -> Conflict
            else -> return Color.Unspecified
        }
        return if (own) c else other(c)
    }

    /** The same colour, shifted for "someone else did this". */
    private fun other(c: Color): Color = Color(
        red = (c.red * 0.72f + 0.20f).coerceIn(0f, 1f),
        green = (c.green * 0.72f + 0.24f).coerceIn(0f, 1f),
        blue = (c.blue * 0.72f + 0.30f).coerceIn(0f, 1f),
        alpha = c.alpha,
    )
}
