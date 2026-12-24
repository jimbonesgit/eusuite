package com.eumeter.keys.core

/**
 * A NAME SOMEONE ELSE CHOSE, MADE FIT TO SHOW (2026-12-24, docs/EUSAFE.md §14.45): an app's name as Android gives it,
 * a page's host as an app says it. Whoever chose it chose every character, so a name with line breaks, a few
 * hundred letters or marks that turn the reading order could push the one true thing on a card (the app's id)
 * out of sight, or write a line that reads as eusafe's own. Until this date the fill showed an app's name as it
 * came; only the passkey sheet cleaned it.
 *
 * One rule, used wherever a foreign name is shown:
 *  - no control characters, no line or paragraph breaks, no marks that only steer the text (the "format" class:
 *    right-to-left overrides, zero-width joiners) and no characters with no meaning assigned;
 *  - every run of spaces of any kind is one plain space;
 *  - a double quote of any kind becomes a single one, so the name can never close the quotes eusafe puts around it;
 *  - at most [MAX] characters, the cut said with "…".
 *
 * What comes out is still only a name: the words beside it say so, and the id it stands beside is always on a
 * line of its own.
 */
object Shown {
    const val MAX = 40
    /** A host is shown whole up to this many characters (the longest a host name can be is 253; none a person reads is near it). */
    const val HOST = 80

    /** The host of an address someone else wrote, fit to show; null where it names no host ([Import.hostOf]). */
    fun host(address: String?): String? = address?.let { Import.hostOf(it) }?.let { name(it, HOST) }?.takeIf { it.isNotEmpty() }

    private const val QUOTES = "\"\u201c\u201d\u201e\u201f\u00ab\u00bb\u2033\u2036\uff02"

    fun name(raw: String?, max: Int = MAX): String {
        val out = StringBuilder()
        var gap = false
        var i = 0
        val text = raw.orEmpty()
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            val type = Character.getType(cp)
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0x85 -> gap = true
                type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt() || type == Character.UNASSIGNED.toInt() ||
                    type == Character.SURROGATE.toInt() || type == Character.PRIVATE_USE.toInt() -> Unit
                else -> {
                    if (gap && out.isNotEmpty()) out.append(' ')
                    gap = false
                    if (cp < 0x10000 && cp.toChar() in QUOTES) out.append('\'') else out.appendCodePoint(cp)
                }
            }
        }
        val s = out.toString()
        if (s.codePointCount(0, s.length) <= max) return s
        return s.substring(0, s.offsetByCodePoints(0, max - 1)).trimEnd() + "…"
    }
}
