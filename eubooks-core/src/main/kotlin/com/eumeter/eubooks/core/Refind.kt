package com.eumeter.eubooks.core

/**
 * A HIGHLIGHT'S PLACE IN THIS DEVICE'S COPY. An EPUB's text is the same everywhere. A book made out of a PDF is set
 * anew on each device by that device's own PDF library, and a letter more or less somewhere before it moves everything
 * after. The words say where it is: tried first where the row says, then the nearest same words in that chapter, then
 * in the others. Nothing is written: the row keeps what it said.
 */
object Refind {
    /** [sure]: these are the words meant and no other ones alike; else they may be, and the person is asked. */
    class Found(val anchor: Anchor, val sure: Boolean)
    private class Place(val chapter: Int, val start: Int, /** How many letters before and after are as they were. */ val fits: Int)

    /** Words shorter than this say too little of where they stand by themselves. */
    private const val SHORT = 24
    /** So many letters round them must be as they were, for words that stand in more than one place. */
    private const val FITS = 16

    /** In the same file, as this device set it: [a] where its words stand here; as it was when they are nowhere near. */
    fun at(a: Anchor, chapters: List<Chapter>): Anchor {
        if (a.exact.isEmpty() || a.chapter < 0) return a
        chapters.getOrNull(a.chapter)?.text?.let { t -> if (t.regionMatches(a.start, a.exact, 0, a.exact.length)) return a }
        fun best(c: Int, short: Int) = places(chapters[c].text, c, a).maxWithOrNull(nearer(a))?.takeIf { a.exact.length >= SHORT || it.fits >= short }?.let { a.copy(chapter = c, start = it.start, end = it.start + a.exact.length) }
        // the same chapter, then its neighbours, then all: a chapter read is a chapter taken apart
        if (a.chapter in chapters.indices) best(a.chapter, 0)?.let { return it }
        for (c in listOf(a.chapter - 1, a.chapter + 1).filter { it in chapters.indices }) best(c, FITS / 2)?.let { return it }
        // a highlight made on a PDF's own pages says a page, not a chapter of this text (core PdfPlace): its words alone say where it is
        if (a.exact.length >= SHORT || a.chapter !in chapters.indices && a.exact.length >= 8) for (c in chapters.indices) if (c !in a.chapter - 1..a.chapter + 1) best(c, 0)?.let { return it }
        return a
    }

    /** Whether [a]'s numbers name its own words in [chapters]. */
    fun stands(a: Anchor, chapters: List<Chapter>): Boolean = a.exact.isEmpty() && a.chapter in chapters.indices || chapters.getOrNull(a.chapter)?.text?.regionMatches(a.start, a.exact, 0, a.exact.length) == true

    /**
     * THE SAME PLACE IN ANOTHER FILE OF THE BOOK (its details written in anew, a newer edition): the words as they were,
     * then as a Kindle highlight is looked for ([Placer.find]: other quotes and dashes, a few words changed). Null when
     * they stand nowhere in it: then it is said to be so, and never shown in a place that is not its own.
     *
     * "THE WEATHER" STANDS IN EVERY CHAPTER (the fourth walk: three short highlights moved from part 3 into part 2 and
     * were said to be placed). So the whole book is looked through, and what stood round the words decides: words that
     * stand in several places are sure only where their surroundings are as they were and no other place's are nearly so;
     * a few letters that stand once, only with something round them. The rest is given its likeliest place, to check.
     */
    fun inOther(a: Anchor, chapters: List<Chapter>, folded: () -> BookText): Found? {
        if (a.exact.isBlank()) return null
        val all = chapters.indices.flatMap { places(chapters[it].text, it, a) }.sortedWith(nearer(a).reversed())
        val best = all.firstOrNull()
        if (best != null) {
            val next = all.drop(1).maxOfOrNull { it.fits }
            val sure = if (next == null) a.exact.length >= SHORT || best.fits >= FITS / 2 else best.fits >= FITS && best.fits - next >= FITS / 2
            return Found(a.copy(chapter = best.chapter, start = best.start, end = best.start + a.exact.length), sure)
        }
        if (a.exact.length < 12) return null
        return Placer.find(folded(), a.exact)
    }

    /** Where [a]'s words stand in one page's [text]: the place whose surroundings are most as they were, how much, and whether another there is as good. */
    fun onPage(text: String, a: Anchor): Triple<Int, Int, Boolean>? {
        val l = places(text, 0, a).sortedWith(nearer(a.copy(chapter = 0)).reversed()); val b = l.firstOrNull() ?: return null
        return Triple(b.start, b.fits, l.size == 1 || b.fits >= FITS && b.fits - l[1].fits >= FITS / 2)
    }

    /** What stands before and after decides, then how near it is. */
    private fun nearer(a: Anchor): Comparator<Place> = compareBy<Place> { it.fits }.thenByDescending { kotlin.math.abs(it.chapter - a.chapter) }.thenByDescending { kotlin.math.abs(it.start - a.start) }

    private fun places(text: String, c: Int, a: Anchor): List<Place> {
        if (a.exact.isEmpty()) return emptyList()
        val out = ArrayList<Place>(); var i = text.indexOf(a.exact)
        while (i >= 0 && out.size < 5_000) {
            var before = 0; while (before < a.prefix.length && i - before > 0 && text[i - before - 1] == a.prefix[a.prefix.length - 1 - before]) before++
            val e = i + a.exact.length
            var after = 0; while (after < a.suffix.length && e + after < text.length && text[e + after] == a.suffix[after]) after++
            out += Place(c, i, before + after)
            i = text.indexOf(a.exact, i + 1)
        }
        return out
    }
}
