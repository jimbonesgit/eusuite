package com.eumeter.eubooks.core

import java.text.Normalizer

/**
 * TEXT FOLDED FOR COMPARISON, with the way back. A Kindle quote and the same
 * words in the person's EPUB differ in ways that mean nothing: curly or
 * straight quotes, en or em dashes, "…" or "...", ligatures (ﬁ), soft
 * hyphens, accents an OCR dropped, case, runs of spaces and line breaks.
 * Folding removes all of that; [origin] maps every folded character back to
 * the character of the original it came from, so a match found in folded
 * text becomes a range in the real text.
 */
class Folded internal constructor(val text: String, private val origin: IntArray, private val originalLength: Int) {
    val length: Int get() = text.length

    /** Where folded character [i] starts in the original. [i] == [length] → the original's end. */
    fun start(i: Int): Int = if (i >= origin.size) originalLength else origin[i]

    /** The folded place of original offset [o]: the first folded character that starts at or after it. */
    fun at(o: Int): Int {
        var lo = 0; var hi = origin.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (origin[mid] < o) lo = mid + 1 else hi = mid }
        return lo
    }

    /** The original offset just after folded range [from, to). */
    fun end(from: Int, to: Int): Int {
        if (to <= from) return start(from)
        if (to >= origin.size) return originalLength
        // the next folded character's origin; characters that folded to nothing in between stay inside
        return origin[to]
    }
}

object Fold {
    private val SKIP = setOf('­', '​', '‌', '‍', '⁠', '﻿')
    private const val SINGLE_QUOTES = "‘’‚‛′`´"
    private const val DOUBLE_QUOTES = "“”„‟″«»"
    private const val DASHES = "‐‑‒–—―−"

    fun fold(s: String): Folded {
        val out = StringBuilder(s.length)
        val origin = IntArray(s.length * 2 + 4)
        var n = 0
        fun put(c: Char, from: Int) {
            if (c == ' ' && (out.isEmpty() || out[out.length - 1] == ' ')) return
            if (n == origin.size) return
            out.append(c); origin[n++] = from
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val from = i
            i++
            when {
                c in SKIP -> {}
                c.isWhitespace() || c == ' ' || c == ' ' || c == ' ' -> put(' ', from)
                c in SINGLE_QUOTES -> put('\'', from)
                c in DOUBLE_QUOTES -> put('"', from)
                c in DASHES -> put('-', from)
                c == '…' -> { put('.', from); put('.', from); put('.', from) }
                c.code < 0x80 -> put(c.lowercaseChar(), from)
                else -> {
                    val chunk = if (Character.isHighSurrogate(c) && i < s.length) { i++; s.substring(from, i) } else c.toString()
                    // NFKD: ligatures apart (ﬁ → fi), accents off their letters; the marks are then dropped
                    for (d in Normalizer.normalize(chunk, Normalizer.Form.NFKD)) {
                        if (Character.getType(d) == Character.NON_SPACING_MARK.toInt()) continue
                        put(d.lowercaseChar(), from)
                    }
                }
            }
        }
        // no trailing space: a quote and its place in a book should not differ by one
        if (out.isNotEmpty() && out[out.length - 1] == ' ') { out.setLength(out.length - 1); n-- }
        return Folded(out.toString(), origin.copyOf(n), s.length)
    }

    /** Folded text alone, trimmed: for comparing two strings, where no way back is needed. */
    fun key(s: String): String = fold(s).text.trim()
}
