package com.eumeter.eubooks.core

/**
 * WHO SAID WHAT (docs/EUBOOKS.md, "Who said what"): how a highlight stands, worked out from every row ever written of it
 * on every device. A colour, a note, a place, a removal and a joining are separate facts, each with the time of the row
 * that says it; two devices that were apart are put together fact by fact and never by the newest whole row.
 *
 *  - COLOUR, PLACE, GONE: the one said last. A device says a fact later than everything it had seen of it (Store), so a
 *    clock that is ahead wins nothing against what was done knowing it.
 *  - A NOTE is words, and words are not outvoted. Each note names the notes it was written over; those are replaced, and
 *    a note nobody wrote over stands. Two that stand were written apart: the lines each changed go together where the
 *    note both began from is known, and what truly collides is kept, one under the other ([Annotation.apart]).
 *  - A REMOVAL takes the notes its device had seen. A note NO removal had seen keeps its highlight ([Annotation.rescued]):
 *    removed on two devices, it is held against what either of them had seen. Where the highlight became one with
 *    another, the note goes on to that one.
 *  - NO NOTE IS TAKEN FOR ANOTHER BY ITS LETTERS. Which notes were seen is said by their ids; two of the very same words
 *    are one, and nothing else is ("true" was swallowed by "I doubt this is untrue").
 *  - WHAT AN IMPORT SAYS ([Annotation.by]) stands only where the person said nothing of that fact.
 *
 * ROWS OF AN OLDER EUBOOKS name no facts: each is a whole copy of how the highlight stood there, with one thing changed.
 * Which, is read from the row it was copied from: the one of those its device can have had before it that differs least.
 * Where that cannot be told, the reading that loses no words is taken.
 *
 * Not for two threads at once: whoever holds one guards it.
 */
class Marks {
    private class Entry(val id: String, val text: String, val over: List<String>, val own: Boolean, val order: Int)
    /** One highlight by its own rows alone. */
    private class Core(val state: Annotation, val heads: List<Entry>, val entries: Map<String, Entry>, val removal: Annotation?,
        /** The notes that the removals (all since it last stood) had seen, by id; and, of an older eubooks' rows, as they stood in them. */ val taken: Set<String>, val shown: List<String>)
    private class Of { val rows = ArrayList<Annotation>(2); var core: Core? = null; var state: Annotation? = null }

    private val of = LinkedHashMap<String, Of>()
    private val taken = HashMap<String, LinkedHashSet<String>>()        // a highlight → those that became one with it
    private val books = HashMap<String, LinkedHashSet<String>>()

    val size get() = of.size
    fun clear() { of.clear(); taken.clear(); books.clear() }

    fun add(a: Annotation) {
        val o = of.getOrPut(a.uid) { Of() }
        // the same row once more (written again after a disk that failed half way): once is enough
        val same = o.rows.indexOfFirst { it.updatedAt == a.updatedAt && it.writer == a.writer && it.says == a.says && it.deleted == a.deleted && it.note == a.note && it.colour == a.colour }
        if (same >= 0) return
        o.rows += a
        books.getOrPut(a.book) { LinkedHashSet() } += a.uid
        if (a.into.isNotEmpty()) taken.getOrPut(a.into) { LinkedHashSet() } += a.uid
        stale(a.uid, HashSet())
    }

    /** What is worked out of [uid] and of those it is tied to by a joining is worked out anew. */
    private fun stale(uid: String, been: HashSet<String>) {
        if (!been.add(uid)) return
        val o = of[uid]
        if (o != null) { o.core = null; o.state = null; o.rows.forEach { if (it.into.isNotEmpty()) stale(it.into, been) } }
        taken[uid]?.forEach { stale(it, been) }
    }

    /** How [uid] stands (removed ones say [Annotation.deleted]); null when nothing is known of it. */
    fun state(uid: String): Annotation? = of[uid]?.let { o -> o.state ?: work(uid).also { o.state = it } }
    fun all(): Map<String, Annotation> = of.keys.associateWithTo(LinkedHashMap()) { state(it)!! }
    /** The books any row is of. */
    fun books(): Set<String> = books.keys
    fun ofBook(book: String): List<Annotation> = books[book].orEmpty().map { state(it)!! }
    /** The newest time any row of [uid] carries: what is said next is said after it. */
    fun lastAt(uid: String): Long = of[uid]?.rows?.maxOf { it.updatedAt } ?: 0L

    /**
     * FOR AN OLDER EUBOOKS on another device, which reads only the newest whole row: those highlights whose newest row is
     * not how they stand, each as a row that says how they stand and nothing else. Once written there is none left, on
     * any device.
     */
    fun toTell(): List<Annotation> = of.keys.mapNotNull { uid ->
        val s = state(uid)!!; val l = sorted(of.getValue(uid).rows).last()
        // (of two of one moment an older one takes whichever it reads last: both must say it)
        if (of.getValue(uid).rows.all { r -> r.updatedAt < l.updatedAt || r.colour == s.colour && r.note.trim() == s.note.trim() && r.deleted == s.deleted && r.anchor == s.anchor && r.placement == s.placement }) null
        else s.copy(says = emptySet(), by = "", over = s.heads, into = l.into.takeIf { s.deleted }.orEmpty(), updatedAt = l.updatedAt + 1)
    }
    /** Where [uid] stood before it was last given a place by hand or grew over another; null when it only ever stood in one. */
    fun placeBefore(uid: String): Anchor? = of[uid]?.let { o -> sorted(o.rows).filter { it.anchor != null && (it.says == null || Fact.PLACE in it.says) }.map { it.anchor!! }.distinct().let { l -> l.getOrNull(l.size - 2) } }
    /** The devices whose newest row names no facts: an older eubooks is what last wrote there. */
    fun olderWriters(): Set<String> {
        val last = HashMap<String, Annotation>()
        for (o in of.values) for (r in o.rows) { val h = last[r.writer]; if (h == null || r.updatedAt >= h.updatedAt) last[r.writer] = r }
        return last.values.filter { it.says == null }.map { it.writer }.toSet()
    }

    /**
     * ONE HIGHLIGHT MADE LONGER ON TWO DEVICES at once became two over the same words, each with the note; and one put back
     * (Undo) after another device had made it a part of a longer one stood beside that. Both are ONE. What is to be said for
     * it, and the same on every device: the longest of them stays, over all the words any of them had, and the others become
     * one with it; what was written on them goes on to it, as with any joining ([goesTo]).
     */
    fun toJoin(): List<Annotation> {
        val out = ArrayList<Annotation>(); val gone = HashSet<String>()
        // (what it became one with may have become one with another since)
        fun end(u: String): String { var at = u; val been = hashSetOf(u); while (true) { val s = state(at) ?: return at; if (!s.deleted || s.into.isEmpty() || !been.add(s.into)) return at; at = s.into } }
        fun up(u: String): Annotation? = state(u)?.takeIf { !it.deleted && u !in gone && it.kind == Kind.HIGHLIGHT && it.anchor != null }
        fun along(a: Annotation, b: Annotation) = a.book == b.book && a.file == b.file && a.anchor!!.chapter == b.anchor!!.chapter && a.anchor.start < b.anchor.end && b.anchor.start < a.anchor.end
        fun into(a: Annotation, one: Annotation) { gone += a.uid
            // (nothing of it is said to have been seen: its notes go on)
            out += a.copy(deleted = true, into = one.uid, says = setOf(Fact.GONE), by = "", over = emptyList()) }
        for ((u, o) in of) { val to = o.rows.mapNotNull { it.into.ifEmpty { null } }.map(::end).distinct(); if (to.isEmpty()) continue
            val twins = to.mapNotNull(::up).sortedWith(compareByDescending<Annotation> { it.anchor!!.end - it.anchor.start }.thenBy { it.uid })
            val one = twins.firstOrNull() ?: continue
            for (t in twins.drop(1)) if (along(t, one)) {
                val a = one.anchor!!; val b = t.anchor!!
                if (b.start < a.start || b.end > a.end) { val l = if (b.start < a.start) b else a; val r = if (b.end > a.end) b else a
                    out += one.copy(anchor = Anchor(l.exact + r.exact.drop((l.end - r.start).coerceIn(0, r.exact.length)).let { if (l.end >= r.end) "" else it }, l.prefix, (if (l.end >= r.end) l else r).suffix, l.chapter, l.start, maxOf(l.end, r.end)), says = setOf(Fact.PLACE), by = "", over = one.heads) }
                into(t, one) }
            // (it stands again though it is a part of that one)
            up(u)?.let { h -> if (h.uid != one.uid && h.anchor!!.start >= one.anchor!!.start && h.anchor.end <= one.anchor.end && along(h, one)) into(h, one) }
        }
        return out
    }

    // ── one highlight by its own rows ───────────────────────────────────────

    private fun sorted(rows: List<Annotation>) = if (rows.size < 2) rows else rows.sortedWith(compareBy({ it.updatedAt }, { it.writer }))
    private fun core(uid: String): Core = of.getValue(uid).let { o -> o.core ?: fold(sorted(o.rows)).also { o.core = it } }

    private fun fold(rows: List<Annotation>): Core {
        val entries = LinkedHashMap<String, Entry>()
        val replaced = HashSet<String>()
        val seen = ArrayList<List<String>>(rows.size)       // the notes each row shows
        val own = HashSet<Fact>()
        var colour: Annotation? = null; var place: Annotation? = null; var gone: Annotation? = null
        var ownColour = false; var ownPlace = false
        val gonesSaw = HashSet<String>(); val gonesShow = ArrayList<String>()
        for ((i, r) in rows.withIndex()) {
            var says: Set<Fact>; val import: Boolean; var over = r.over; var before = emptyList<String>()
            if (r.says != null) { says = r.says; import = r.by.isNotEmpty(); before = r.over }
            else {
                val p = parentOf(rows, i)
                if (p < 0) { says = whole(r); import = KindleSource.isKindle(r.source) }
                else {
                    val was = rows[p]
                    says = differing(r, was)
                    import = KindleSource.isKindle(r.source) && (r.quote != was.quote || r.made != was.made || r.kindlePage != was.kindlePage || r.kindleLocation != was.kindleLocation || r.source != was.source ||
                        Fact.PLACE in says && r.score != was.score && r.score >= Placer.CHECK_AT)
                    // an import empties nothing: where its row is emptier, that was only how it came
                    if (import || (Fact.GONE in says && !r.deleted)) { if (r.note.isBlank()) says = says - Fact.NOTE; if (r.colour.isEmpty()) says = says - Fact.COLOUR }
                    before = seen[p]
                    // (which of two different notes it took the place of cannot be told: of neither, so that neither is lost)
                    over = if (Fact.NOTE !in says) before else mayBe(rows, i, p).fold(before) { l, k -> if (k < i) l.filter { it in seen[k] } else emptyList() }
                }
            }
            if (Fact.NOTE in says) {
                val e = Entry(idOf(r), r.note.trim(), over, !import, i)
                entries[e.id] = e; if (!import) { replaced += over; own += Fact.NOTE }
                seen += listOf(e.id)
            } else seen += before
            if (Fact.COLOUR in says && (!import || !ownColour && r.colour.isNotEmpty())) { colour = r; if (!import) { ownColour = true; own += Fact.COLOUR } }
            if (Fact.PLACE in says && (!import || !ownPlace && (place == null || r.placement != Placement.UNPLACED || place.placement == Placement.UNPLACED))) { place = r; if (!import) { ownPlace = true; own += Fact.PLACE } }
            if (Fact.GONE in says) { gone = r
                if (r.deleted) { gonesSaw += r.over; if (r.says == null) gonesShow += r.note } else { gonesSaw.clear(); gonesShow.clear() } }
        }
        // the notes that stand: the person's own that no other took the place of; else the import's newest
        val mine = entries.values.filter { it.own && it.id !in replaced }
        val heads = if (Fact.NOTE in own) mine else listOfNotNull(entries.values.lastOrNull { !it.own && it.text.isNotEmpty() })
        // what came from the source: from whichever row brought it, a longer quote before a shorter
        val first = rows.first(); val newest = rows.last()
        var s = first
        for (r in rows) if (r !== first && (r.by.isNotEmpty() || r.says == null)) s = s.copy(
            quote = if (r.quote.length > s.quote.length) r.quote else s.quote, made = s.made.ifEmpty { r.made }, madeAt = if (s.madeAt == 0L) r.madeAt else s.madeAt,
            kindlePage = s.kindlePage.ifEmpty { r.kindlePage }, kindleLocation = r.kindleLocation.ifEmpty { s.kindleLocation }, source = r.source)
        val at = place ?: newest
        val state = s.copy(anchor = at.anchor, placement = at.placement, score = at.score, endGuessed = at.endGuessed, file = at.file,
            colour = colour?.colour ?: newest.colour, note = if (entries.isEmpty()) newest.note else "", deleted = gone?.deleted == true,
            updatedAt = rows.lastOrNull { it.says == null || it.says.isNotEmpty() }?.updatedAt ?: newest.updatedAt, writer = newest.writer,
            says = null, by = "", over = emptyList(), into = gone?.into.orEmpty(), own = own)
        return Core(state, heads, entries, gone?.takeIf { it.deleted }, gonesSaw, gonesShow)
    }

    private fun whole(r: Annotation) = buildSet { add(Fact.PLACE); if (r.colour.isNotEmpty()) add(Fact.COLOUR); if (r.note.isNotBlank()) add(Fact.NOTE); if (r.deleted) add(Fact.GONE) }

    private fun differing(r: Annotation, p: Annotation): Set<Fact> = buildSet {
        if (r.colour != p.colour) add(Fact.COLOUR)
        if (r.note.trim() != p.note.trim()) add(Fact.NOTE)
        if (r.anchor != p.anchor || r.placement != p.placement) add(Fact.PLACE)
        if (r.deleted != p.deleted) add(Fact.GONE)
    }

    /**
     * The other rows [i] may as well have been copied from as [p], with another note than [p] has. ONE THAT STANDS LATER
     * may be it too: a device whose clock is behind wrote [i] with the time it took it for, and what it had in sight was
     * the newest row by the time in it, not its own last (tried with the released build, its clock an hour behind: what
     * was typed there took the place of a note it had never shown). Only a row of today's kind says whether it had seen
     * [i]; between two older ones the time is taken as it stands, as both of them do.
     */
    private fun mayBe(rows: List<Annotation>, i: Int, p: Int): List<Int> {
        val r = rows[i]; val was = rows[p]; val n = differing(r, was).size
        // (where it reads like [p]'s note gone on with, only one that is nearer to it still: in fewer facts, or with every
        // word of its own in [r] where [p] has words that are not)
        val like = goesOn(was.note, r.note); val whole = like && holds(r.note, was.note)
        fun may(x: Annotation) = differing(r, x).size.let { d -> if (!like) d <= n else d < n || !whole && d <= n && x.note.isNotBlank() && holds(r.note, x.note) }
        val own = (i - 1 downTo 0).firstOrNull { rows[it].writer == r.writer } ?: 0
        return (own until i).filter { k -> k != p && (k == own || rows[k].writer != r.writer) && rows[k].note.trim() != was.note.trim() && may(rows[k]) } +
            (i + 1 until rows.size).filter { k -> rows[k].let { x -> x.writer != r.writer && x.says != null && x.updatedAt <= r.updatedAt + BEHIND && idOf(r) !in x.over && x.note.trim() != was.note.trim() && may(x) } }
    }

    /** The row an older eubooks copied row [i] from: its device's own last one, or a newer one of another device it may have had by then. -1: none, this one began it. */
    private fun parentOf(rows: List<Annotation>, i: Int): Int {
        val r = rows[i]
        val own = (i - 1 downTo 0).firstOrNull { rows[it].writer == r.writer } ?: -1
        var best = -1; var least = Int.MAX_VALUE
        for (k in maxOf(own, 0) until i) {
            if (k != own && rows[k].writer == r.writer) continue
            val d = differing(r, rows[k]); val n = d.size
            // two it may come from, and the note is what differs: the one whose words it goes on from; else the older, so that
            // neither note is taken for replaced
            if (n < least || n == least && (Fact.NOTE !in d || goesOn(rows[k].note, r.note) && !goesOn(rows[best].note, r.note))) { best = k; least = n }
        }
        return best
    }

    private fun holds(all: String, part: String): Boolean { val w = all.split(Regex("\\s+")).toHashSet(); return part.split(Regex("\\s+")).all { it.isEmpty() || it in w } }

    /** Whether [now] reads like [was] gone on with: most of its words are still there. */
    private fun goesOn(was: String, now: String): Boolean {
        val a = was.split(Regex("\\s+")).filter { it.isNotEmpty() }; if (a.isEmpty()) return false
        val b = now.split(Regex("\\s+")).toHashSet()
        return a.count { it in b } * 2 >= a.size
    }

    // ── with those it became one with, or they with it ──────────────────────

    /** Whether what was said of [uid] (a note over them, a removal) took [e] along. */
    private fun covers(uid: String, e: Entry): Boolean = of[uid]?.rows.orEmpty().any { r -> e.id in r.over && (r.says == null || Fact.NOTE in r.says || Fact.GONE in r.says) || r.says == null && r.deleted && shows(r.note, e.text) }

    /** Whether [note], as an older eubooks wrote it whole, shows [text]: line for line. */
    private fun shows(note: String, text: String): Boolean { val l = note.lines().mapTo(HashSet()) { it.trim() }; return text.lines().all { it.trim() in l } }

    /** The person's notes on [uid], which is removed, that the removal had not seen. */
    private fun loose(uid: String): List<Entry> {
        val c = core(uid); if (c.removal == null) return emptyList()
        return if (Fact.NOTE !in c.state.own) emptyList() else c.heads.filter { e -> e.text.isNotEmpty() && e.id !in c.taken && c.shown.none { shows(it, e.text) } }
    }

    /** Where a loose note of the removed [uid] goes: the highlight it became one with, if that stands; [uid] itself when none does; null when it was taken along on the way. */
    private fun goesTo(uid: String, e: Entry): String? {
        var at = uid; val been = hashSetOf(uid)
        while (true) {
            val next = core(at).state.into.takeIf { it.isNotEmpty() && of[it] != null && been.add(it) } ?: return uid
            if (covers(next, e)) return null
            if (core(next).removal == null) return next
            at = next
        }
    }

    private fun work(uid: String): Annotation {
        val c = core(uid)
        if (c.removal != null) {
            val stay = loose(uid).filter { goesTo(uid, it) == uid }
            return if (stay.isEmpty()) told(c.state, c.heads, c.entries) else told(c.state.copy(deleted = false, into = "", rescued = true), stay, c.entries)
        }
        // the notes of those that became one with it, written where that was not known yet
        val come = LinkedHashMap<String, Entry>(); val all = HashMap(c.entries); val been = HashSet<String>()
        fun gather(u: String) { taken[u]?.forEach { m -> if (been.add(m)) { if (core(m).removal != null) loose(m).forEach { e -> if (goesTo(m, e) == uid) { come[e.id] = e; all.putAll(core(m).entries) } }; gather(m) } } }
        gather(uid)
        return told(c.state, c.heads + come.values, all)
    }

    /** [s] with the note that [heads] make together. */
    private fun told(s: Annotation, heads: List<Entry>, entries: Map<String, Entry>): Annotation {
        if (heads.isEmpty()) return s
        val ids = heads.map { it.id }
        val words = heads.filter { it.text.isNotEmpty() }.distinctBy { it.text }.sortedBy { it.id }
        if (words.size < 2) return s.copy(note = words.firstOrNull()?.text.orEmpty(), heads = ids)
        var text = words[0].text; var apart = false
        for (e in words.drop(1)) {
            val base = baseOf(words[0], e, entries)
            val m = Merge3.merge(base.orEmpty(), text, e.text)
            text = m.first; if (base.isNullOrEmpty() || !m.second) apart = true
        }
        return s.copy(note = text.trim(), heads = ids, apart = apart)
    }

    /** The newest note both came from. */
    private fun baseOf(a: Entry, b: Entry, entries: Map<String, Entry>): String? {
        fun back(e: Entry): Set<String> { val out = LinkedHashSet<String>(); val q = ArrayDeque(e.over); while (q.isNotEmpty()) { val x = q.removeFirst(); if (out.add(x)) entries[x]?.over?.let { q += it } }; return out }
        val common = back(a).intersect(back(b))
        return common.mapNotNull { entries[it] }.maxByOrNull { it.order }?.text
    }

    companion object {
        /** How far behind an older device's clock may be, and what it wrote is still read as written after what it had seen. */
        private const val BEHIND = 2 * 60 * 60_000L
        /** The id of the note [r] says, by which another row says it was written over it. */
        fun idOf(r: Annotation) = "${r.updatedAt}.${r.writer}.${r.uid}"
    }
}

/**
 * TWO TEXTS THAT CAME FROM ONE, put together line by line: a line one side changed is as that side has it, what each side
 * added is there, and lines both changed differently are both kept, the first side's before the other's. No line of
 * either is lost but one the other side took out unchanged. Second: whether nothing collided.
 */
object Merge3 {
    fun merge(base: String, a: String, b: String): Pair<String, Boolean> {
        if (a == b || b == base) return a to true
        if (a == base) return b to true
        fun lines(s: String) = if (s.isEmpty()) emptyList() else s.lines()
        val o = lines(base); val x = lines(a); val y = lines(b)
        val mx = match(o, x); val my = match(o, y)
        val out = ArrayList<String>(); var clean = true
        var i = 0; var p = 0; var q = 0
        fun chunk(i2: Int, p2: Int, q2: Int) {
            val co = o.subList(i, i2); val ca = x.subList(p, p2); val cb = y.subList(q, q2)
            when {
                ca == cb || cb == co -> out += ca
                ca == co -> out += cb
                // (two lines written new at the same place contradict nothing: both are there)
                else -> { out += ca; out += cb.filter { it !in ca }; if (co.isNotEmpty()) clean = false }
            }
        }
        for (k in o.indices) {
            val a1 = mx[k]; val b1 = my[k]
            if (a1 < 0 || b1 < 0) continue
            chunk(k, a1, b1); out += o[k]; i = k + 1; p = a1 + 1; q = b1 + 1
        }
        chunk(o.size, x.size, y.size)
        return out.joinToString("\n") to clean
    }

    /**
     * [whole] was put together of [parts], one under the other, and is now [now]: what of [now] belongs to each part. A line
     * that stood stays with its part, a new one goes with the line before it. A part of which nothing is left is as it was.
     */
    fun share(parts: List<String>, whole: String, now: String): List<String> {
        if (parts.isEmpty() || whole.trim() == now.trim()) return parts
        val w = whole.trim().lines(); val n = now.trim().lines()
        // whose each line of the whole is
        val of = IntArray(w.size) { -1 }; var from = 0
        for ((k, p) in parts.withIndex()) { val l = p.trim().lines(); if (p.isBlank()) continue
            val at = (from..w.size - l.size).firstOrNull { i -> l.indices.all { w[i + it] == l[it] } } ?: continue
            for (i in l.indices) of[at + i] = k; from = at + l.size }
        val m = match(w, n); val lineOf = IntArray(n.size) { -1 }; for (i in w.indices) if (m[i] >= 0) lineOf[m[i]] = i
        val out = Array(parts.size) { ArrayList<String>() }; var k = of.firstOrNull { it >= 0 } ?: 0; var last = -1
        for ((i, line) in n.withIndex()) {
            if (lineOf[i] >= 0) { last = lineOf[i]; if (of[last] >= 0) k = of[last] }
            // (a line changed in the place of another is that one's)
            else if (last + 1 < w.size && m[last + 1] < 0 && of[last + 1] >= 0) { last++; k = of[last] }
            out[k] += line
        }
        return parts.mapIndexed { i, p -> out[i].joinToString("\n").trim().ifEmpty { p } }
    }

    /** For each line of [o], where it stands in [n] (the longest run of lines both have), or -1. */
    private fun match(o: List<String>, n: List<String>): IntArray {
        val out = IntArray(o.size) { -1 }
        if (o.size.toLong() * n.size > 4_000_000L) return out        // two very long notes: nothing is matched, so both are kept whole
        val t = Array(o.size + 1) { IntArray(n.size + 1) }
        for (i in o.size - 1 downTo 0) for (j in n.size - 1 downTo 0) t[i][j] = if (o[i] == n[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
        var i = 0; var j = 0
        while (i < o.size && j < n.size) if (o[i] == n[j]) { out[i] = j; i++; j++ } else if (t[i + 1][j] >= t[i][j + 1]) i++ else j++
        return out
    }
}
