package com.eumeter.eubooks.core

/**
 * A BOOK'S WORDS, chapter by chapter (one entry per spine item, in reading
 * order), as the reader lays them out. Folded once for searching; a match in
 * the folded whole maps back to a chapter and a range of its real text.
 */
class BookText(val chapters: List<String>, marks: List<Triple<Int, Int, Int>> = emptyList()) {
    internal val folded: List<Folded> = chapters.map { Fold.fold(it) }
    internal val starts: IntArray
    internal val all: String
    /**
     * What the book itself says of Kindle's locations ([marks]: location, chapter, offset; a book read from a Kindle
     * file has them): location → place in [all]. The placer trusts it when the highlights agree with it.
     */
    internal val known: List<Pair<Int, Int>> by lazy {
        marks.filter { it.second in folded.indices }.map { (l, c, o) -> l to starts[c] + folded[c].at(o) }.sortedWith(compareBy({ it.first }, { it.second }))
    }

    init {
        val sb = StringBuilder()
        starts = IntArray(folded.size)
        for ((i, f) in folded.withIndex()) {
            if (i > 0) sb.append(' ')
            starts[i] = sb.length
            sb.append(f.text)
        }
        all = sb.toString()
    }

    internal fun chapterAt(pos: Int): Int {
        var c = 0
        while (c + 1 < starts.size && starts[c + 1] <= pos) c++
        return c
    }
}

/**
 * PLACING KINDLE'S HIGHLIGHTS IN THE PERSON'S OWN COPY (docs/EUBOOKS.md, "Placing
 * highlights"). Kindle locations are Kindle's own units and differ between
 * editions; the words are what is searched, the locations only say where first.
 *
 * 1. Every highlight whose words occur exactly once in the book is placed at
 *    once. Those places, against their Kindle locations, calibrate the book:
 *    "location L is about here" by interpolating between them — far better than
 *    the location's share of the whole, since front matter and notes differ
 *    between editions.
 * 2. The rest are searched near where the calibration expects them: an exact
 *    occurrence nearest the expected place, else a tolerant match (an edit
 *    distance over the stretch around seed words), scored 0..1.
 * 3. A quote that ends in an ellipsis (the app export's cut) has its end set at
 *    the end of that sentence in the book, flagged [Annotation.endGuessed].
 * 4. Notes on no highlight and bookmarks become positions where the calibration
 *    puts their location.
 *
 * Nothing is dropped: what cannot be found is an [Placement.UNPLACED] row with
 * its words. Clippings of one book are NOT assumed to be in reading order (My
 * Clippings is in the order they were made; rereading breaks it) — the
 * calibration keeps only places that rise with their locations.
 */
object Placer {
    const val PLACED_AT = 0.9
    const val CHECK_AT = 0.75

    /** Under this many letters, words found in several places are to check wherever they are put. */
    const val SHORT = 40

    private data class Hit(val start: Int, val end: Int, val score: Double, val sure: Boolean)

    fun place(text: BookText, book: KindleBook, bookId: String, writer: String = "", now: Long = 0): List<Annotation> {
        val g = text.all
        val clips = book.clips
        val highlights = clips.filter { it.kind == Kind.HIGHLIGHT && query(it).isNotEmpty() }
        val maxLoc = clips.maxOfOrNull { it.locEnd ?: it.locStart ?: 0 } ?: 0
        val totalLoc = maxOf(maxLoc, g.length / 140, 1)

        // 1. the unmistakable ones
        val hits = HashMap<KindleClip, Hit>()
        for (h in highlights) {
            val q = query(h)
            if (q.length < 20) continue
            val occ = occurrences(g, q, 0, g.length, 2)
            if (occ.size == 1) hits[h] = Hit(occ[0], occ[0] + q.length, 1.0, true)
        }
        val found = rising(hits.mapNotNull { (c, hit) -> c.locStart?.let { it to hit.start } })
        // the book's own word on its locations (a Kindle file's), when what was found agrees with it: the same edition
        val own = rising(text.known)
        val byBook = own.size >= 2 && found.count { (l, p) -> kotlin.math.abs(expectedAt(l, own, totalLoc, g.length) - p) <= 1500 } * 5 >= found.size * 4
        val calibration = if (byBook) own else found
        /** Whether the location alone says which of several places it is: for a few words only where the book itself names its locations. */
        fun clear(q: String, d0: Int, d1: Int) = (q.length >= SHORT || byBook) && d1 > 3 * d0 + 2000
        fun expected(loc: Int): Int = expectedAt(loc, calibration, totalLoc, g.length)

        // 2. words that stand in several places: WHERE KINDLE SAYS decides. Those highlighted more than once go in the
        // order of their locations, each to a place of its own; and short ones are always for the person to check
        val rest = highlights.filter { it !in hits }
        for ((q, same) in rest.groupBy { query(it) }) {
            val located = same.filter { it.locStart != null }.sortedWith(compareBy({ it.locStart }, { it.nth })); if (located.size < 2) continue
            val occ = occurrences(g, q, 0, g.length, 400); if (occ.size < located.size) continue
            inOrder(occ, located.map { expected(it.locStart!!) }).forEachIndexed { i, k ->
                val e = expected(located[i].locStart!!); val d0 = kotlin.math.abs(occ[k] - e)
                hits[located[i]] = Hit(occ[k], occ[k] + q.length, 1.0, byBook && clear(q, d0, occ.filterIndexed { j, _ -> j != k }.minOf { kotlin.math.abs(it - e) })) }
        }
        // 3. the rest
        for (h in rest) {
            if (h in hits) continue
            val q = query(h)
            val exp = h.locStart?.let { expected(it) }
            findNear(g, q, exp, ::clear)?.let { hit ->
                // one or two words that stand once, and far from where Kindle says: another edition's, to check
                val astray = q.length < 20 && exp != null && calibration.size >= 2 && kotlin.math.abs(hit.start - exp) > maxOf(g.length / 20, 15_000)
                hits[h] = if (astray) hit.copy(sure = false) else hit
            }
        }

        return clips.map { c ->
            val base = Annotation(
                uid = Annotation.importUid(bookId, c),
                book = bookId, kind = c.kind, anchor = null, placement = Placement.UNPLACED,
                quote = c.text, note = if (c.kind == Kind.NOTE) c.text else c.note, colour = c.colour,
                source = c.source, score = 0.0, kindlePage = c.page, kindleLocation = c.locationText,
                made = c.added, madeAt = KindleDates.parse(c.added), updatedAt = now, writer = writer,
            )
            when (c.kind) {
                Kind.HIGHLIGHT -> {
                    val hit = hits[c] ?: return@map base
                    var end = hit.end
                    val cut = c.maybeCut && c.text.trimEnd().let { it.endsWith("...") || it.endsWith("…") }
                    if (cut) end = sentenceEnd(g, end)
                    val anchor = anchorFor(text, hit.start, end)
                    val placement = when {
                        anchor == null -> Placement.UNPLACED
                        cut || !anchor.second -> Placement.CHECK
                        hit.score >= PLACED_AT && hit.sure -> Placement.PLACED
                        hit.score >= CHECK_AT -> Placement.CHECK
                        else -> Placement.UNPLACED
                    }
                    if (placement == Placement.UNPLACED) base.copy(score = hit.score)
                    else base.copy(anchor = anchor!!.first, placement = placement, score = hit.score, endGuessed = cut)
                }
                Kind.NOTE, Kind.BOOKMARK -> {
                    val loc = c.locStart ?: return@map base
                    val pos = wordStart(g, expected(loc))
                    val anchor = anchorFor(text, pos, pos)?.first ?: return@map base
                    // between two calibrated places the position is good; outside them, or uncalibrated, it is a guess
                    val good = calibration.size >= 2 && loc >= calibration.first().first && loc <= calibration.last().first
                    base.copy(anchor = anchor, placement = if (good) Placement.PLACED else Placement.CHECK, score = if (good) 1.0 else 0.5)
                }
            }
        }
    }

    /** Where [words] stand in the book, as they are or nearly; null when nowhere surely enough. */
    fun find(text: BookText, words: String): Refind.Found? {
        val q = Fold.key(words); if (q.length < 8) return null
        val h = findNear(text.all, q, null) { _, _, _ -> false }?.takeIf { it.score >= CHECK_AT } ?: return null
        return anchorFor(text, h.start, h.end)?.let { Refind.Found(it.first, it.second && h.sure && h.score >= PLACED_AT) }
    }

    /** The words to search for: folded, a cut's ellipsis off. */
    private fun query(c: KindleClip): String = Fold.key(c.text).removeSuffix("...").trim()

    private fun findNear(g: String, q: String, exp: Int?, clear: (String, Int, Int) -> Boolean): Hit? {
        val all = occurrences(g, q, 0, g.length, 50)
        if (all.isNotEmpty()) {
            if (all.size == 1) return Hit(all[0], all[0] + q.length, 1.0, true)
            if (exp == null) return Hit(all[0], all[0] + q.length, 1.0, false)
            val byDistance = all.sortedBy { kotlin.math.abs(it - exp) }
            val d0 = kotlin.math.abs(byDistance[0] - exp); val d1 = kotlin.math.abs(byDistance[1] - exp)
            // several places: sure only when the nearest is clearly the one the location points at, and never for a few words
            return Hit(byDistance[0], byDistance[0] + q.length, 1.0, clear(q, d0, d1))
        }
        val reach = maxOf(g.length / 20, 15_000)
        val from = if (exp == null) 0 else maxOf(0, exp - reach)
        val to = if (exp == null) g.length else minOf(g.length, exp + reach + q.length)
        var best: Hit? = null
        for (cand in seedStarts(g, q, from, to)) {
            val a = maxOf(0, cand - q.length / 5 - 10)
            val b = minOf(g.length, cand + q.length + q.length / 4 + 10)
            val h = semiGlobal(q, g, a, b)
            if (best == null || h.score > best.score) best = h
        }
        if (best == null && q.length <= 300 && (to - from) <= 60_000) best = semiGlobal(q, g, from, to)
        return best?.takeIf { it.score >= CHECK_AT }
    }

    /** For each of [want] (rising) one of the places [occ], each its own and in the same order, as near as can be together. */
    private fun inOrder(occ: List<Int>, want: List<Int>): IntArray {
        val n = occ.size; val m = want.size
        val cost = Array(m + 1) { LongArray(n + 1) { Long.MAX_VALUE / 4 } }; java.util.Arrays.fill(cost[0], 0)
        for (i in 1..m) for (k in i..n) cost[i][k] = minOf(cost[i][k - 1], cost[i - 1][k - 1] + kotlin.math.abs(occ[k - 1] - want[i - 1]))
        val out = IntArray(m); var k = n
        for (i in m downTo 1) { while (k > i && cost[i][k] == cost[i][k - 1]) k--; out[i - 1] = k - 1; k-- }
        return out
    }

    /** Where the quote would start, from exact occurrences of pieces of it in [from, to). */
    private fun seedStarts(g: String, q: String, from: Int, to: Int): List<Int> {
        val piece = 16
        if (q.length < piece * 2) return emptyList()
        // (none may run past the end: with 32 to 47 letters the third piece did, and the whole import stopped there)
        val offsets = listOf(0, q.length / 3, 2 * q.length / 3, q.length - piece).map { it.coerceAtMost(q.length - piece) }.distinct()
        val starts = sortedSetOf<Int>()
        for (o in offsets) for (at in occurrences(g, q.substring(o, o + piece), from, to, 20)) starts += at - o
        // nearby candidates are one
        val out = mutableListOf<Int>()
        for (s in starts) if (out.isEmpty() || s - out.last() > 50) out += s
        return out
    }

    /**
     * The best place for [p] anywhere in [t] between [from] and [to] (the pattern
     * whole, the text any stretch of it): edit distance, start tracked through.
     */
    private fun semiGlobal(p: String, t: String, from: Int, to: Int): Hit {
        val m = p.length
        var prev = IntArray(m + 1) { it }
        var prevStart = IntArray(m + 1) { from }
        var cur = IntArray(m + 1)
        var curStart = IntArray(m + 1)
        var bestDist = prev[m]; var bestEnd = from; var bestStart = from
        for (j in from until to) {
            cur[0] = 0; curStart[0] = j + 1
            val tc = t[j]
            for (i in 1..m) {
                val diag = prev[i - 1] + if (p[i - 1] == tc) 0 else 1
                val up = cur[i - 1] + 1
                val left = prev[i] + 1
                if (diag <= up && diag <= left) { cur[i] = diag; curStart[i] = prevStart[i - 1] }
                else if (left <= up) { cur[i] = left; curStart[i] = prevStart[i] }
                else { cur[i] = up; curStart[i] = curStart[i - 1] }
            }
            if (cur[m] < bestDist) { bestDist = cur[m]; bestEnd = j + 1; bestStart = curStart[m] }
            val a = prev; prev = cur; cur = a
            val b = prevStart; prevStart = curStart; curStart = b
        }
        return Hit(bestStart, bestEnd, 1.0 - bestDist.toDouble() / maxOf(1, m), true)
    }

    private fun occurrences(g: String, q: String, from: Int, to: Int, max: Int): List<Int> {
        val out = mutableListOf<Int>()
        var i = g.indexOf(q, from)
        while (i >= 0 && i + q.length <= to && out.size < max) { out += i; i = g.indexOf(q, i + 1) }
        return out
    }

    /** (location, place) pairs that rise together: the longest such run, so a misplaced one cannot bend the rest. */
    private fun rising(points: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val p = points.sortedWith(compareBy({ it.first }, { it.second }))
        if (p.size < 2) return p
        val len = IntArray(p.size) { 1 }; val back = IntArray(p.size) { -1 }
        for (i in p.indices) for (j in 0 until i) if (p[j].second <= p[i].second && p[j].first < p[i].first && len[j] + 1 > len[i]) { len[i] = len[j] + 1; back[i] = j }
        var i = len.indices.maxBy { len[it] }
        val out = ArrayList<Pair<Int, Int>>()
        while (i >= 0) { out += p[i]; i = back[i] }
        return out.reversed()
    }

    internal fun expectedAt(loc: Int, cal: List<Pair<Int, Int>>, totalLoc: Int, length: Int): Int {
        val perLoc = if (cal.size >= 2) (cal.last().second - cal.first().second).toDouble() / maxOf(1, cal.last().first - cal.first().first)
            else length.toDouble() / totalLoc
        val raw = when {
            cal.isEmpty() -> loc * perLoc
            loc <= cal.first().first -> cal.first().second - (cal.first().first - loc) * perLoc
            loc >= cal.last().first -> cal.last().second + (loc - cal.last().first) * perLoc
            else -> {
                val k = cal.indexOfFirst { it.first >= loc }
                val (l0, p0) = cal[k - 1]; val (l1, p1) = cal[k]
                p0 + (p1 - p0) * (loc - l0).toDouble() / maxOf(1, l1 - l0)
            }
        }
        return raw.toInt().coerceIn(0, maxOf(0, length - 1))
    }

    /** The end of the sentence a cut highlight stopped in (within a page's reach). */
    private fun sentenceEnd(g: String, from: Int): Int {
        val limit = minOf(g.length, from + 600)
        var i = from
        while (i < limit) {
            val c = g[i]
            if (c == '.' || c == '!' || c == '?') {
                var e = i + 1
                while (e < g.length && (g[e] == '"' || g[e] == '\'' || g[e] == ')')) e++
                return e
            }
            i++
        }
        return from
    }

    private fun wordStart(g: String, pos: Int): Int {
        var i = pos.coerceIn(0, g.length)
        while (i > 0 && g[i - 1] != ' ') i--
        return i
    }

    /** A folded range of the whole → an anchor in one chapter; second = false when it ran past the chapter's end. */
    private fun anchorFor(text: BookText, start: Int, end: Int): Pair<Anchor, Boolean>? {
        if (text.chapters.isEmpty()) return null
        val c = text.chapterAt(start)
        val f = text.folded[c]
        val fs = (start - text.starts[c]).coerceIn(0, f.length)
        val feRaw = end - text.starts[c]
        val fe = feRaw.coerceIn(fs, f.length)
        val chapter = text.chapters[c]
        var s = f.start(fs); var e = f.end(fs, fe)
        while (s < e && chapter[s].isWhitespace()) s++
        while (e > s && chapter[e - 1].isWhitespace()) e--
        return Anchor.of(c, chapter, s, e) to (feRaw <= f.length)
    }
}
