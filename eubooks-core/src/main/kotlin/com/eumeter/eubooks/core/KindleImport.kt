package com.eumeter.eubooks.core

/**
 * TIDYING WHAT KINDLE GAVE (docs/EUBOOKS.md §5), before anything is placed.
 *
 * - The same book from several files (an app export and My Clippings, or two
 *   e-readers) becomes one [KindleBook].
 * - My Clippings is an append-only log: extending or trimming a highlight writes
 *   it again and the old entry stays. Entries that are the same highlight
 *   (overlapping locations, words that contain one another or start or end the
 *   same) collapse to the newest. Two different highlights side by side stay two.
 * - The same highlight from both sources is one: the e-reader's words (never cut
 *   by the export limit) and the app's colour.
 * - A note goes onto the highlight it was written on (Kindle puts a note at its
 *   highlight's last location); a note with no highlight stays a note.
 *
 * Deletions can't be known from either file. Every imported highlight can be
 * removed in eubooks.
 */
object KindleImport {

    fun combine(books: List<KindleBook>): List<KindleBook> = groups(books).map { merge(it) }

    /** The files' books, grouped: each group is one book (an app export and My Clippings, two e-readers…). */
    fun groups(books: List<KindleBook>): List<List<KindleBook>> {
        val groups = mutableListOf<MutableList<KindleBook>>()
        for (b in books) {
            val g = groups.firstOrNull { g -> g.any { sameBook(it, b) } }
            if (g != null) g += b else groups += mutableListOf(b)
        }
        return groups
    }

    /** One group → one tidied book. */
    fun merge(g: List<KindleBook>): KindleBook {
        // the app export's title and author read better ("Jane Austen", no edition noise in brackets)
        val face = g.firstOrNull { b -> b.title.isNotBlank() && b.clips.any { it.source != MyClippings.SOURCE } }
            ?: g.firstOrNull { it.title.isNotBlank() } ?: g.first()
        return tidy(KindleBook(face.title, face.author.ifEmpty { g.firstOrNull { it.author.isNotEmpty() }?.author ?: "" }, g.flatMap { it.clips }))
    }

    private fun sameBook(a: KindleBook, b: KindleBook): Boolean {
        if (BookMatch.titleKey(a.title) != BookMatch.titleKey(b.title)) return false
        val ta = BookMatch.authorTokens(a.author); val tb = BookMatch.authorTokens(b.author)
        return ta.isEmpty() || tb.isEmpty() || ta.intersect(tb).isNotEmpty()
    }

    fun tidy(book: KindleBook): KindleBook {
        val highlights = collapseHighlights(book.clips.filter { it.kind == Kind.HIGHLIGHT })
        val notes = collapseNotes(book.clips.filter { it.kind == Kind.NOTE })
        val bookmarks = book.clips.filter { it.kind == Kind.BOOKMARK }
            .distinctBy { it.locStart ?: ("seq" + it.seq) }

        val withNotes = highlights.toMutableList()
        val loose = mutableListOf<KindleClip>()
        for (n in notes) {
            val at = n.locStart
            val i = if (at == null) -1 else bestHighlightFor(withNotes, at)
            if (i < 0) loose += n
            else withNotes[i] = withNotes[i].let { h -> h.copy(note = if (h.note.isEmpty()) n.text else h.note + "\n\n" + n.text) }
        }
        val all = withNotes + loose + bookmarks
        return book.copy(clips = all.sortedWith(compareBy<KindleClip> { it.locStart ?: Int.MAX_VALUE }.thenBy { it.seq }))
    }

    /** The highlight a note at location [at] belongs to: one ending there, else one containing it. */
    private fun bestHighlightFor(hs: List<KindleClip>, at: Int): Int {
        hs.indexOfLast { (it.locEnd ?: it.locStart) == at }.let { if (it >= 0) return it }
        return hs.indexOfLast { val s = it.locStart; s != null && s <= at && at <= (it.locEnd ?: s) }
    }

    private fun collapseHighlights(hs: List<KindleClip>): List<KindleClip> {
        val groups = mutableListOf<MutableList<KindleClip>>()
        for (h in hs) {
            val g = groups.firstOrNull { g -> g.any { sameHighlight(it, h) } }
            if (g != null) g += h else groups += mutableListOf(h)
        }
        return groups.map { g ->
            // the e-reader's newest version holds the words; the app export, the colour
            val fromReader = g.filter { it.source == MyClippings.SOURCE }.maxByOrNull { it.seq }
            // no e-reader copy: the longest of the app-side ones (two exports of one book, or the web page's beside the app's)
            val best = fromReader ?: g.maxWith(compareBy<KindleClip>({ words(it.text).length }, { it.seq }))
            val colour = g.firstOrNull { it.colour.isNotEmpty() }?.colour ?: best.colour
            val notes = g.map { it.note }.filter { it.isNotEmpty() }.distinct().joinToString("\n\n")
            best.copy(colour = colour, note = notes, maybeCut = fromReader == null && best.maybeCut,
                page = best.page.ifEmpty { g.firstOrNull { it.page.isNotEmpty() }?.page ?: "" },
                // Kindle's own date, from whichever copy of the highlight carries one (the e-reader's)
                added = best.added.ifEmpty { g.firstOrNull { it.added.isNotEmpty() }?.added ?: "" })
        }
    }

    internal fun sameHighlight(a: KindleClip, b: KindleClip): Boolean {
        val fa = words(a.text); val fb = words(b.text)
        if (fa.isEmpty() || fb.isEmpty()) return false
        if (fa == fb) return true
        val sa = a.locStart; val sb = b.locStart
        val related = fa.contains(fb) || fb.contains(fa) ||
            commonPrefix(fa, fb) >= minOf(24, fa.length, fb.length) ||
            commonSuffix(fa, fb) >= minOf(24, fa.length, fb.length)
        if (!related) return false
        if (sa == null || sb == null) return fa.contains(fb) || fb.contains(fa)
        val ea = a.locEnd ?: sa; val eb = b.locEnd ?: sb
        return sa <= eb + 1 && sb <= ea + 1
    }

    private fun collapseNotes(ns: List<KindleClip>): List<KindleClip> {
        val out = mutableListOf<KindleClip>()
        for (n in ns.sortedBy { it.seq }) {
            val k = words(n.text)
            // an identical note (both sources, or imported twice) is one; an edited note (same place, the newer
            // one begins as the older did) replaces it; anything else at the same place is a second note
            val i = out.indexOfFirst { o ->
                o.locStart == n.locStart && (words(o.text) == k ||
                    (o.source == n.source && commonPrefix(words(o.text), k) >= minOf(12, k.length, words(o.text).length)))
            }
            if (i >= 0) out[i] = n else out += n
        }
        return out
    }

    /** Folded, with a trailing ellipsis (a cut's mark) taken off. */
    private fun words(s: String) = Fold.key(s).removeSuffix("...").trim()

    private fun commonPrefix(a: String, b: String): Int { var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++; return i }
    private fun commonSuffix(a: String, b: String): Int { var i = 0; while (i < a.length && i < b.length && a[a.length - 1 - i] == b[b.length - 1 - i]) i++; return i }
}
