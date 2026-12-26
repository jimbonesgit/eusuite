package com.eumeter.eubooks.core

/**
 * A HIGHLIGHT'S PLACE IN THIS DEVICE'S COPY. An EPUB's text is the same everywhere. A book made out of a PDF is set
 * anew on each device by that device's own PDF library, and a letter more or less somewhere before it moves everything
 * after. The words say where it is: tried first where the row says, then the nearest same words in that chapter, then
 * in the others. Nothing is written: the row keeps what it said.
 */
object Refind {
    fun at(a: Anchor, chapters: List<Chapter>): Anchor {
        if (a.exact.isEmpty() || a.chapter < 0) return a
        chapters.getOrNull(a.chapter)?.text?.let { t -> if (t.regionMatches(a.start, a.exact, 0, a.exact.length)) return a }
        // the same chapter, then its neighbours, then all: a chapter read is a chapter taken apart
        for (c in listOf(a.chapter, a.chapter - 1, a.chapter + 1).filter { it in chapters.indices }) nearest(chapters[c].text, a)?.let { return a.copy(chapter = c, start = it, end = it + a.exact.length) }
        // a highlight made on a PDF's own pages says a page, not a chapter of this text (core PdfPlace): its words alone say where it is
        if (a.exact.length >= 24 || a.chapter !in chapters.indices && a.exact.length >= 8) for (c in chapters.indices) if (c !in a.chapter - 1..a.chapter + 1) nearest(chapters[c].text, a)?.let { return a.copy(chapter = c, start = it, end = it + a.exact.length) }
        return a
    }

    /**
     * THE SAME PLACE IN ANOTHER FILE OF THE BOOK (its details written in anew, a newer edition): the words as they were,
     * then as a Kindle highlight is looked for ([Placer.find]: other quotes and dashes, a few words changed). Null when
     * they stand nowhere in it: then it is said to be so, and never shown in a place that is not its own.
     */
    fun inOther(a: Anchor, chapters: List<Chapter>, folded: () -> BookText): Anchor? {
        if (a.exact.isBlank()) return null
        at(a, chapters).let { got -> if (chapters.getOrNull(got.chapter)?.text?.regionMatches(got.start, a.exact, 0, a.exact.length) == true) return got }
        if (a.exact.length < 12) return null
        return Placer.find(folded(), a.exact)
    }

    /** The best of the places with these words: what stands before and after decides, then how near it is. */
    private fun nearest(text: String, a: Anchor): Int? {
        var best = -1; var score = Int.MIN_VALUE; var i = text.indexOf(a.exact)
        while (i >= 0) {
            val before = a.prefix.reversed().zip(text.substring(maxOf(0, i - a.prefix.length), i).reversed()).takeWhile { it.first == it.second }.size
            val e = i + a.exact.length
            val after = a.suffix.zip(text.substring(e, minOf(text.length, e + a.suffix.length))).takeWhile { it.first == it.second }.size
            val s = (before + after) * 100_000 - kotlin.math.abs(i - a.start)
            if (s > score) { score = s; best = i }
            i = text.indexOf(a.exact, i + 1)
        }
        return best.takeIf { it >= 0 }
    }
}
