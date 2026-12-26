package com.eumeter.eubooks.core

import java.text.BreakIterator

/** FROM WORD TO WORD, for choosing words with the keyboard alone (F7 in a book, in a PDF): what counts as a word is Java's own rule, so it holds for a script without spaces too. */
object WordSteps {
    private const val AROUND = 400

    /** The first word that begins at [from] or after it, and before [until]; null when there is none. */
    fun next(text: String, from: Int, until: Int = text.length): IntRange? {
        var at = from.coerceIn(0, text.length); val end = until.coerceIn(at, text.length)
        // (from inside a word: past it)
        while (at < end) {
            val to = minOf(text.length, at + AROUND); val part = text.substring(at, to)
            val b = BreakIterator.getWordInstance().apply { setText(part) }
            var s = b.first(); var e = b.next()
            while (e != BreakIterator.DONE) {
                if (at + s >= end) return null
                // (the last piece of the stretch may go on past it)
                if ((e < part.length || to == text.length || s == 0) && (s until e).any { part[it].isLetterOrDigit() }) return at + s until at + e
                if (e == part.length && s > 0 && to < text.length) break
                s = e; e = b.next()
            }
            if (s == 0 || to == text.length) return null
            at += s
        }
        return null
    }

    /** The last word that ends before [before], at [from] or after it. */
    fun previous(text: String, before: Int, from: Int = 0): IntRange? {
        val end = before.coerceIn(0, text.length); if (end <= from) return null
        val start = maxOf(0, end - AROUND); val part = text.substring(start, end)
        val b = BreakIterator.getWordInstance().apply { setText(part) }
        var e = b.last(); var s = b.previous()
        while (s != BreakIterator.DONE) {
            if ((s until e).any { part[it].isLetterOrDigit() }) return (start + s until start + e).takeIf { it.first >= from }
            e = s; s = b.previous()
        }
        return null
    }
}
