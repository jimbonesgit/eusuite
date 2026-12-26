package com.eumeter.eubooks.core

/**
 * TIDYING WHAT KINDLE GAVE (docs/EUBOOKS.md §5), before anything is placed.
 *
 * - The same book from several files (an app export and My Clippings, or two
 *   e-readers) becomes one [KindleBook].
 * - My Clippings is an append-only log: extending or trimming a highlight writes
 *   it again and the old entry stays. Entries that are the same highlight
 *   (overlapping locations, words that contain one another or start or end the
 *   same) collapse to the newest. Two different highlights side by side stay two,
 *   and so do the same words highlighted in two places.
 * - The apps' exports each hold all there was at that moment: of several, the newest
 *   says a highlight's colour and its note.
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
        return tidy(KindleBook(face.title, face.author.ifEmpty { g.firstOrNull { it.author.isNotEmpty() }?.author ?: "" }, g.flatMapIndexed { turn, b -> numbered(b).map { it.copy(turn = turn) } }, g.maxOf { it.withheld }))
    }

    /** The clips of one file; in an export, the same words named again at the same location are a second highlight. */
    private fun numbered(b: KindleBook): List<KindleClip> { val had = HashMap<String, Int>()
        return b.clips.map { c -> if (!c.snapshot || c.kind != Kind.HIGHLIGHT) c else { val n = had.merge("${c.locStart}|${c.page}|${words(c.text)}", 1, Int::plus)!! - 1; if (n > 0) c.copy(nth = n) else c } }
    }

    private fun sameBook(a: KindleBook, b: KindleBook): Boolean {
        if (BookMatch.titleKey(a.title) != BookMatch.titleKey(b.title)) return false
        val ta = BookMatch.authorTokens(a.author); val tb = BookMatch.authorTokens(b.author)
        return ta.isEmpty() || tb.isEmpty() || ta.intersect(tb).isNotEmpty()
    }

    /** One highlight, from every file that named it. */
    private class Group(val all: MutableList<KindleClip>) { val notes = ArrayList<KindleClip>() }

    fun tidy(book: KindleBook): KindleBook {
        val groups = group(book.clips.filter { it.kind == Kind.HIGHLIGHT })
        for (g in groups) for (c in g.all) if (c.note.isNotBlank()) g.notes += c.copy(kind = Kind.NOTE, text = c.note, note = "")
        val loose = mutableListOf<KindleClip>()
        for (n in book.clips.filter { it.kind == Kind.NOTE }) { val g = n.locStart?.let { on(groups, n, it) }; if (g == null) loose += n else g.notes += n }
        val highlights = groups.map { g -> one(g, groups.count { o -> o.all.any { a -> g.all.any { b -> a.locStart != null && b.locStart != null && over(a, b) } } } == 1) }
        // what an earlier reading of the same words may have given a row: the notes and colours of all of them
        val same = highlights.groupBy { words(it.text) }
        // the same words on several pages, where Kindle gives no location: each after the first is told apart by its page
        val paged = HashMap<String, String>()
        val told = highlights.sortedWith(compareBy({ it.locStart != null }, { it.page.toIntOrNull() ?: Int.MAX_VALUE }, { it.seq })).map { h ->
            if (h.locStart != null || h.page.isEmpty()) h else { val first = paged.getOrPut(words(h.text)) { h.page }; if (first == h.page || h.nth > 0) h else h.copy(nth = 1 + (h.page.hashCode() and 0xFFFFFF)) } }.map { h -> val l = same.getValue(words(h.text)); if (l.size < 2) h else h.copy(notes = l.flatMapTo(HashSet()) { it.notes }, colours = l.flatMapTo(HashSet()) { it.colours }) }
        val bookmarks = book.clips.filter { it.kind == Kind.BOOKMARK }
            .distinctBy { it.locStart ?: ("seq" + it.seq) }
        val all = told + standing(loose).map { n -> n.copy(notes = loose.filter { it.locStart == n.locStart }.mapTo(HashSet()) { it.text.trim() }) } + bookmarks
        return book.copy(clips = all.sortedWith(compareBy<KindleClip> { it.locStart ?: Int.MAX_VALUE }.thenBy { it.seq }))
    }

    /**
     * The highlight a note at location [at] belongs to: one ending there, else one containing it. Of several (two short
     * ones in one location) the one named last before it in the note's own file.
     */
    private fun on(groups: List<Group>, n: KindleClip, at: Int): Group? {
        // AN EXPORT SAYS ONLY WHERE A HIGHLIGHT BEGINS, and its note stands at the end of it, named right after it: the
        // highlight before the note in the same export, where it is long enough to reach that far (a location is some 150
        // letters of Latin text, a third of that in Japanese)
        if (n.snapshot) { var best: Pair<Int, Group>? = null
            for (g in groups) for (c in g.all) if (c.turn == n.turn && c.source == n.source && c.seq < n.seq && c.seq > (best?.first ?: -1)) best = c.seq to g
            best?.let { (seq, g) -> val c = g.all.first { it.turn == n.turn && it.source == n.source && it.seq == seq }; val s = c.locStart; if (s != null && at in s..(c.locEnd ?: s) + reach(c.text)) return g } }
        val there = groups.filter { g -> g.all.any { (it.locEnd ?: it.locStart) == at } }.ifEmpty { groups.filter { g -> g.all.any { val s = it.locStart; s != null && s <= at && at <= (it.locEnd ?: s) } } }
        if (there.size < 2) return there.firstOrNull()
        return there.mapNotNull { g -> g.all.filter { it.turn == n.turn && it.source == n.source && it.seq < n.seq }.maxOfOrNull { it.seq }?.let { it to g } }.maxByOrNull { it.first }?.second ?: there.last()
    }

    /** How many locations [text] may go on over, generously. */
    private fun reach(text: String) = 1 + text.toByteArray().size / 100

    private fun group(hs: List<KindleClip>): List<Group> {
        val groups = ArrayList<Group>()
        for (h in hs) {
            // (an export names each highlight once: two of one export are never one)
            val open = groups.filter { g -> g.all.any { sameHighlight(it, h) } && (!h.snapshot || g.all.none { it.snapshot && it.turn == h.turn }) }
            val g = if (open.size < 2) open.firstOrNull() else open.firstOrNull { g -> g.all.any { over(it, h) && words(it.text) == words(h.text) } } ?: open.firstOrNull { g -> g.all.any { over(it, h) } } ?: open.first()
            if (g != null) g.all += h else groups += Group(mutableListOf(h))
        }
        return groups
    }

    /** Of the e-reader's notes at one location the newest: a highlight there has one note. */
    private fun newest(ns: List<KindleClip>): List<KindleClip> { val last = ns.filter { !it.snapshot }.groupBy { it.locStart }.mapValues { (_, l) -> l.maxWith(compareBy({ it.turn }, { it.seq })) }
        return ns.filter { it.snapshot || last[it.locStart] === it } }

    private fun one(o: Group, alone: Boolean): KindleClip { val g = o.all
        // the e-reader's newest version holds the words; the app export, the colour
        val fromReader = g.filter { !it.snapshot }.maxWithOrNull(compareBy({ it.turn }, { it.seq }))
        // no e-reader copy: the newest of the app-side ones, or the longer one it is only the beginning of (cut by the export limit)
        val newest = g.maxWith(compareBy({ it.turn }, { it.seq })); val longest = g.maxBy { words(it.text).length }
        val best = fromReader ?: if (words(longest.text).startsWith(words(newest.text))) longest else newest
        val coloured = g.filter { it.colour.isNotEmpty() }
        // (changed on the Kindle between two exports: as the newer one has it)
        return best.copy(colour = coloured.maxByOrNull { it.turn }?.colour ?: best.colour, maybeCut = fromReader == null && best.maybeCut,
            // (an e-reader's log has a note once more each time it was written again; where this is the only highlight there, the newest is the note)
            note = standing(if (alone) newest(o.notes) else o.notes, true).map { it.text.trim() }.distinctBy { words(it) }.joinToString("\n\n"), nth = g.minOf { it.nth },
            page = best.page.ifEmpty { g.firstOrNull { it.page.isNotEmpty() }?.page ?: "" },
            // Kindle's own date, from whichever copy of the highlight carries one (the e-reader's)
            added = best.added.ifEmpty { g.firstOrNull { it.added.isNotEmpty() }?.added ?: "" },
            notes = o.notes.mapTo(HashSet()) { it.text.trim() }, colours = coloured.mapTo(HashSet()) { it.colour }, texts = g.mapTo(HashSet()) { words(it.text) })
    }

    /** The notes of one place that stand: of the exports, those of the newest that has any there; of the e-reader's log all, an edited one in its newest version. */
    private fun standing(ns: List<KindleClip>, one: Boolean = false): List<KindleClip> {
        val last = HashMap<Int?, Int>()
        fun at(n: KindleClip) = if (one) 0 else n.locStart
        for (n in ns) if (n.snapshot) last.merge(at(n), n.turn, ::maxOf)
        return collapseNotes(ns.filter { !it.snapshot || at(it) == null || it.turn == last[at(it)] })
    }

    /** Their locations have a letter in common, or one of them says none. */
    private fun over(a: KindleClip, b: KindleClip, by: Int = 0): Boolean {
        val sa = a.locStart; val sb = b.locStart
        if (sa == null || sb == null) return a.page.isEmpty() || b.page.isEmpty() || a.page == b.page
        return sa <= (b.locEnd ?: sb) + by && sb <= (a.locEnd ?: sa) + by
    }

    internal fun sameHighlight(a: KindleClip, b: KindleClip): Boolean {
        // WHERE IT STANDS DECIDES BEFORE ITS WORDS DO: "So it goes." highlighted in three places is three highlights
        // (an export says only where one begins: how far a long one reaches is taken from its length)
        if (!over(a, b, 1 + maxOf(a.text.length, b.text.length) / 120)) return false
        val fa = words(a.text); val fb = words(b.text)
        if (fa == fb && !over(a, b, if (a.source == b.source) 0 else 1)) return false
        if (a.locEnd != null && b.locEnd != null && !over(a, b, 1)) return false
        if (fa.isEmpty() || fb.isEmpty()) return false
        if (fa == fb) return true
        if (a.locStart == null || b.locStart == null) return fa.contains(fb) || fb.contains(fa)
        // ONE MADE LONGER OR SHORTER has its beginning or its end in common with what it was. A word marked by itself inside a
        // sentence that is marked too is a second highlight ("2 highlights" was said, and one made)
        val (long, short) = if (fa.length >= fb.length) fa to fb else fb to fa
        return long.startsWith(short) || long.endsWith(short) || short.length >= 24 && long.contains(short) ||
            commonPrefix(fa, fb) >= minOf(24, fa.length, fb.length) ||
            commonSuffix(fa, fb) >= minOf(24, fa.length, fb.length)
    }

    private fun collapseNotes(ns: List<KindleClip>): List<KindleClip> {
        val out = mutableListOf<KindleClip>()
        for (n in ns.sortedWith(compareBy({ it.turn }, { it.seq }))) {
            val k = words(n.text)
            // an identical note (both sources, or imported twice) is one; an edited note (same place, the newer
            // one begins as the older did) replaces it; anything else at the same place is a second note
            val i = out.indexOfFirst { o ->
                o.locStart == n.locStart && (words(o.text) == k ||
                    // ("no" is not a newer "nothing here": all of the older is in the newer, or a good beginning)
                    (!o.snapshot && !n.snapshot && (k.startsWith(words(o.text)) || commonPrefix(words(o.text), k) >= 12)))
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
