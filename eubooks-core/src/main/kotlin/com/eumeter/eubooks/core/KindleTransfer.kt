package com.eumeter.eubooks.core

import com.eumeter.common.SafeFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * BRINGING A KINDLE OVER, kept (docs/EUBOOKS.md, "Bring your Kindle"): the receiving
 * door that stays ready, and everything eubooks does after a file comes through it.
 *
 * Amazon offers no sanctioned way for another app to read a person's Kindle
 * highlights or library, and eubooks will not read their logged-in pages for them.
 * So "linking" is this door: the Kindle apps' own exports (and the e-reader's own
 * file) arrive here, by a share, a drop or a folder eubooks looks in, and from then
 * on eubooks does the rest by itself:
 *
 * 1. every file is kept as it came, write-once, named by its content
 *    (`arrived/<hash>.<ext>`), and one row says it came: the raw data stays, the
 *    views are worked out from it (the family's rule);
 * 2. the books in all the files are put together ([KindleImport]: the same book from
 *    an app export and My Clippings is one, an extended highlight its newest version);
 * 3. each Kindle book is matched to the person's own copy ([BookMatch]); a sure
 *    match is taken, an unsure one waits for the person's yes, a book with no copy
 *    waits for one (and is placed the moment one is added);
 * 4. paired books are placed ([Placer]) and their rows written AS THE IMPORT'S WORD ([Annotation.by]): what the
 *    person said here stands over it, whatever a later file brings (a note they emptied stays empty, a place they gave
 *    by hand stays, what they removed is never brought back). Paired with another copy, their own words go along.
 *
 *   <dir>/arrived/<hash>.<ext>   what came, as it came (write-once)
 *   <dir>/<device>.jsonl         this device's rows: arrived, pair, placed (others' read beside it)
 */
class KindleTransfer(val dir: File, private val device: String, /** The one way eubooks writes (it never throws; what cannot be written waits). */ private val keeper: Keeper = Keeper(),
    /** A book's id as its file is here now: a file that was changed has another one than when Kindle's highlights went in (Store, "which book"). */ private val now0: (String) -> String = { it }) {
    private val arrivedDir get() = File(dir, "arrived")
    private val journal get() = File(dir, "$device.jsonl")

    data class Arrival(val file: String, val name: String, val format: KindleIntake.Format, val at: Long)

    /** One Kindle book as it stands, put together from every file that held it. [keys]: its key in each file. */
    data class Incoming(val key: String, val keys: Set<String>, val book: KindleBook, val from: Set<KindleIntake.Format>)

    enum class State {
        /** No copy of it in the library yet: it is placed the moment one comes. */
        WAITING,
        /** A likely copy, not sure enough to take without the person. */
        TO_CONFIRM,
        /** Paired with a library book: its highlights are in it. */
        IN_BOOK,
        /** The person said they have no copy: its highlights are kept here, listed. */
        NO_COPY,
    }

    data class Status(val incoming: Incoming, val state: State, val book: BookMatch.LibraryBook?, val candidates: List<BookMatch.Match>,
        /** Paired, or offered, because its highlights' own words stand in that book ([look]); null when by title, or by the person. */
        val evidence: Evidence? = null,
        /** The person's own word paired it (or said there is no copy). */
        val byHand: Boolean = false)

    /** [found] of [tried] of a Kindle book's highlights stand, word for word, in library book [book]. */
    data class Evidence(val book: String, val found: Int, val tried: Int) {
        /** Three or more, and three in five of those tried: the book is the book, whatever its title says. */
        val sure: Boolean get() = found >= SURE_FOUND && found * 5 >= tried * 3
        val words: String get() = "$found of $tried of its highlights tried stand word for word in this book"
    }

    // ── the door ────────────────────────────────────────────────────────────

    /**
     * A file came through the door. Kindle notes in it are kept and recorded (the same file
     * twice is one); the pieces are returned so the caller can add a book that came the same way.
     */
    fun receive(name: String, bytes: ByteArray, now: Long = System.currentTimeMillis()): List<KindleIntake.Piece> {
        val pieces = KindleIntake.read(name, bytes)
        for (p in pieces.filter { it.isNotes }) keep(p, now)
        return pieces
    }

    /** Words the person pasted. */
    fun receivePasted(text: String, now: Long = System.currentTimeMillis()): KindleIntake.Piece {
        val p = KindleIntake.readPasted(text)
        if (p.isNotes) keep(p, now)
        return p
    }

    /** Throws when the file cannot be kept (a full disk): it is then not said to have come, and can be given again. */
    private fun keep(p: KindleIntake.Piece, now: Long) {
        val hash = hash(p.bytes)
        val ext = when (p.format) { KindleIntake.Format.CLIPPINGS, KindleIntake.Format.QUOTE -> "txt"; KindleIntake.Format.CSV -> "csv"
            KindleIntake.Format.WEB -> if (p.name.endsWith(".htm", true) || p.name.endsWith(".html", true)) "html" else "txt"; else -> "html" }
        val f = File(arrivedDir, "$hash.$ext")
        if (!f.exists()) { arrivedDir.mkdirs(); SafeFile.write(f, p.bytes) }
        if (arrivals().none { it.file == f.name }) append(JSONObject().put("t", "arrived").put("file", f.name).put("name", p.name).put("format", p.format.name).put("at", now))
    }

    /** Everything that has come, oldest first, from every device's rows. */
    fun arrivals(): List<Arrival> = rows().filter { it.optString("t") == "arrived" }.mapNotNull { o ->
        val fmt = runCatching { KindleIntake.Format.valueOf(o.optString("format")) }.getOrNull() ?: return@mapNotNull null
        Arrival(o.optString("file"), o.optString("name"), fmt, o.optLong("at"))
    }.distinctBy { it.file }.sortedBy { it.at }

    // ── what the files hold ─────────────────────────────────────────────────

    private val parsed = HashMap<String, List<KindleBook>>()

    /** Every Kindle book in everything that came, put together. */
    fun incoming(): List<Incoming> {
        val withFormat = arrivals().flatMap { a ->
            val books = parsed.getOrPut(a.file) {
                val f = File(arrivedDir, a.file)
                if (!f.isFile) emptyList() else runCatching { KindleIntake.read(a.name, f.readBytes()).flatMap { it.books } }.getOrDefault(emptyList())
            }
            books.map { it to a.format }
        }
        val formatOf = withFormat.associate { (b, f) -> System.identityHashCode(b) to f }
        return KindleImport.groups(withFormat.map { it.first }).map { g ->
            val merged = KindleImport.merge(g)
            Incoming(keyOf(merged), g.map { keyOf(it) }.toSet() + keyOf(merged), merged,
                g.mapNotNull { formatOf[System.identityHashCode(it)] }.toSet())
        }
    }

    // ── pairing ─────────────────────────────────────────────────────────────

    /** The person's word on a Kindle book: this library book, or (null) "I have no copy of it". */
    fun decide(incoming: Incoming, bookId: String?, now: Long = System.currentTimeMillis()) {
        say(incoming, bookId ?: NO_COPY, now)
    }

    /** What the person last said of it: a book's id, [NO_COPY], or "" for nothing: to put it back ([putBack]). */
    fun decided(incoming: Incoming): String = decisions().let { d -> incoming.keys.mapNotNull { d[it] }.firstOrNull { it.isNotEmpty() }.orEmpty() }
    fun putBack(incoming: Incoming, was: String, now: Long = System.currentTimeMillis()) = say(incoming, was, now)

    // (later than whatever was said of it before, whichever clock that was said by)
    private fun say(incoming: Incoming, book: String, now: Long) {
        val had = rows().filter { (it.optString("t") == "pair" || it.optString("t") == "placed") && it.optString("keys").split('\n').any { k -> k in incoming.keys } }.maxOfOrNull { it.optLong("at") } ?: 0L
        append(JSONObject().put("t", "pair").put("keys", incoming.keys.joinToString("\n")).put("book", book).put("at", maxOf(now, had + 1)))
    }

    /** Back to undecided (a mistaken "no copy", a wrong pair). */
    fun undecide(incoming: Incoming, now: Long = System.currentTimeMillis()) = say(incoming, "", now)

    private fun decisions(): Map<String, String> {
        val out = HashMap<String, Pair<Long, String>>()
        for (o in rows().filter { it.optString("t") == "pair" }) {
            val at = o.optLong("at"); val book = o.optString("book")
            for (k in o.optString("keys").split('\n').filter { it.isNotEmpty() }) {
                val had = out[k]
                if (had == null || at >= had.first) out[k] = at to book
            }
        }
        return out.mapValues { it.value.second }
    }

    fun status(library: List<BookMatch.LibraryBook>): List<Status> {
        val decided = decisions()
        val byId = library.associateBy { it.id }
        val found = evidence()
        return incoming().map { inc ->
            val word = inc.keys.mapNotNull { decided[it] }.firstOrNull { it.isNotEmpty() }?.let { if (it == NO_COPY || it in byId) it else now0(it) }
            val match = BookMatch.match(inc.book, library).let { m ->
                // only books whose title is like it are asked about: "Persuasion" is not offered for "Pride and Prejudice"
                m.copy(candidates = m.candidates.filter { BookMatch.titleSimilarity(inc.book.title, it.book) >= TITLE_ASK })
            }
            when {
                word == NO_COPY -> Status(inc, State.NO_COPY, null, match.candidates, byHand = true)
                word != null && byId[word] != null -> Status(inc, State.IN_BOOK, byId[word], match.candidates, byHand = true)
                match.sure -> Status(inc, State.IN_BOOK, match.best!!.book, match.candidates)
                else -> {
                    // THE SECOND ROUTE: the highlights' own words found in a book ([look]). One book that surely holds them is
                    // the book; two that do (two editions on the shelf), or one that holds only a few, are asked about.
                    val ev = found.filter { (k, _) -> k in inc.keys }.flatMap { it.value }.map { e -> if (e.book in byId) e else e.copy(book = now0(e.book)) }.filter { it.book in byId && it.found > 0 }
                        .groupBy { it.book }.map { (_, l) -> l.maxBy { it.found } }.sortedByDescending { it.found }
                    val sure = ev.filter { it.sure }
                    val offered = ev.map { BookMatch.Match(byId.getValue(it.book), 0.5 + 0.5 * it.found / it.tried.coerceAtLeast(1)) } +
                        match.candidates.filter { c -> ev.none { it.book == c.book.id } }
                    when {
                        sure.size == 1 -> Status(inc, State.IN_BOOK, byId[sure[0].book], offered, evidence = sure[0])
                        offered.isNotEmpty() -> Status(inc, State.TO_CONFIRM, null, offered, evidence = ev.firstOrNull())
                        else -> Status(inc, State.WAITING, null, emptyList())
                    }
                }
            }
        }
    }

    // ── the second route: the highlights' own words ─────────────────────────

    /**
     * The words to look for: up to [PROBES] of a Kindle book's longest highlights, the first [PROBE] letters of each
     * (folded as the placer folds). Its start, because the apps' exports cut a long highlight's END short.
     */
    fun probes(b: KindleBook): List<String> = b.clips.asSequence().filter { it.kind == Kind.HIGHLIGHT }
        .map { Fold.key(it.text).removeSuffix("...").trim() }.filter { it.length >= PROBE }.distinct()
        .sortedByDescending { it.length }.take(PROBES).map { it.substring(0, PROBE) }.toList()

    private fun short(key: String) = hash(key.toByteArray()).take(10)

    /** What [look] found so far: a Kindle book's key → the books its words stand in. */
    private fun evidence(): Map<String, List<Evidence>> {
        val out = HashMap<String, MutableList<Evidence>>()
        for (o in rows().filter { it.optString("t") == "looked" }) {
            val hits = o.optJSONArray("hits") ?: continue
            for (i in 0 until hits.length()) {
                val h = hits.optJSONObject(i) ?: continue
                out.getOrPut(h.optString("key")) { ArrayList() } += Evidence(o.optString("book"), h.optInt("found"), h.optInt("tried"))
            }
        }
        return out
    }

    /**
     * LOOKS FOR WAITING HIGHLIGHTS IN THE BOOKS THEMSELVES (Jim, 2026-12-23: a book stood on the shelf as "test" by
     * "test", and its Kindle highlights would have waited for ever for a title that matched). For every Kindle book
     * still waiting or unsure, a handful of its highlights are looked for, word for word, in the words of library books
     * no Kindle book is in yet: [first] (books whose names are poor) before the rest. Three found, and three in five of
     * those tried, pair the two ([Evidence.sure]); fewer are offered to the person.
     *
     * BOUNDED: a book is opened once for all the waiting Kindle books together and the answer is kept (a "looked" row),
     * so it is opened again only when a Kindle book it was never tried with arrives; one call opens at most [maxBooks]
     * books and stops after [budgetMs]. Returns true when books are left for a next call.
     */
    fun look(statuses: List<Status>, library: List<BookMatch.LibraryBook>, first: Set<String>, textOf: (String) -> BookText?,
             maxBooks: Int = 30, budgetMs: Long = 6_000, now: () -> Long = System::currentTimeMillis): Boolean {
        val waiting = statuses.filter { (it.state == State.WAITING || it.state == State.TO_CONFIRM) && !it.byHand }
            .map { it.incoming to probes(it.incoming.book) }.filter { it.second.isNotEmpty() }
        if (waiting.isEmpty()) return false
        val taken = statuses.filter { it.state == State.IN_BOOK }.mapNotNull { it.book?.id }.toSet()
        val tried = HashMap<String, MutableSet<String>>()
        for (o in rows().filter { it.optString("t") == "looked" }) tried.getOrPut(o.optString("book")) { HashSet() } += o.optString("with").split(' ')
        val todo = library.filter { it.id !in taken }.sortedBy { if (it.id in first) 0 else 1 }
            .mapNotNull { b -> waiting.filter { short(it.first.key) !in tried[b.id].orEmpty() }.takeIf { it.isNotEmpty() }?.let { b to it } }
        val start = now(); var opened = 0
        for ((b, groups) in todo) {
            if (opened >= maxBooks || now() - start > budgetMs) return true
            val all = runCatching { textOf(b.id)?.all }.getOrNull()
            opened++
            val hits = org.json.JSONArray()
            if (all != null) for ((inc, ps) in groups) {
                val n = ps.count { all.contains(it) }
                if (n > 0) hits.put(JSONObject().put("key", inc.key).put("found", n).put("tried", ps.size))
            }
            // a book that could not be read now is not written down: it is tried again
            if (all != null) append(JSONObject().put("t", "looked").put("book", b.id).put("with", groups.joinToString(" ") { short(it.first.key) }).put("hits", hits).put("at", now()))
        }
        return false
    }

    // ── placing ─────────────────────────────────────────────────────────────

    data class Settled(val book: BookMatch.LibraryBook, val kindle: KindleBook, val written: Int)

    /**
     * Places every paired book whose highlights or pairing changed since it was last
     * placed. [textOf] opens a library book's words; [rowsOf] gives the book's rows as
     * they stand (removed ones included); [write] appends a row, which names what it says ([Annotation.says]).
     */
    fun settle(
        statuses: List<Status>,
        textOf: (String) -> BookText?,
        rowsOf: (String) -> Map<String, Annotation>,
        write: (Annotation) -> Unit,
        now: Long = System.currentTimeMillis(),
    ): List<Settled> {
        val placedRows = rows().filter { it.optString("t") == "placed" }.sortedBy { it.optLong("at") }
        val out = ArrayList<Settled>()
        for (s in statuses) {
            val inc = s.incoming
            val mine = placedRows.filter { r -> r.optString("keys").split('\n').any { it in inc.keys } }
            val last = mine.lastOrNull()
            val lastBook = last?.optString("book").orEmpty()
            // said after everything said before of it, whichever clock that was
            val at = maxOf(now, (last?.optLong("at") ?: 0L) + 1)
            // the file of the book it is in was changed since: still that book, and its rows stay where they are
            val home = s.book?.id?.let { id -> if (lastBook.isNotEmpty() && now0(lastBook) == id) lastBook else id }
            // the person paired it elsewhere, or said they have no copy: what was imported into the old book goes
            // (their own rows there stay). A book merely missing from the library is left alone.
            // SO DO THEY WHEN THE PERSON TAKES THEIR WORD BACK (the Undo of "This is my copy"): said after they went in,
            // and nothing else says that they belong there
            val takenBack = s.book == null && s.state != State.NO_COPY && last != null && wordAt(inc)?.let { (at0, word) -> word.isEmpty() && at0 > last.optLong("at") } == true
            val moved = lastBook.isNotEmpty() && ((s.state == State.IN_BOOK && home != lastBook) || s.state == State.NO_COPY || takenBack)
            // WHAT THE PERSON SAID OF THEM THERE GOES ALONG to the copy they go into next (their note, their colour, a
            // place given by hand, that they removed one): the rows of the book they were last taken out of
            val from = if (moved) lastBook else if (lastBook.isEmpty()) last?.optString("from").orEmpty() else ""
            val there = if (from.isNotEmpty() && from != home) rowsOf(from) else emptyMap()
            var takenOut: Set<String> = if (moved) emptySet() else last?.takeIf { from.isNotEmpty() }?.let(::uids).orEmpty()
            if (moved) {
                val rows = if (there.isNotEmpty()) there else rowsOf(lastBook)
                val gone = org.json.JSONArray()
                for (c in inc.book.clips) {
                    val r = rows[Annotation.importUid(lastBook, c)] ?: continue
                    if (!r.deleted && r.source.startsWith("kindle")) { write(r.copy(deleted = true, says = setOf(Fact.GONE), over = r.heads, updatedAt = now)); gone.put(r.uid) }
                }
                takenOut = (0 until gone.length()).map { gone.getString(it) }.toSet()
                append(JSONObject().put("t", "placed").put("keys", inc.keys.joinToString("\n")).put("book", "")
                    .put("from", lastBook).put("uids", gone).put("print", "").put("at", at))
            }
            val book = s.book ?: continue
            if (s.state != State.IN_BOOK || home == null) continue
            val p = print(home, inc.book)
            if (!moved && last?.optString("print") == p) continue
            // rows taken out by an earlier re-pairing come back if it is paired here again (the last time it left this book:
            // one the person removed since then is not among them)
            val revivable = mine.lastOrNull { it.optString("from") == home }?.let(::uids).orEmpty()
            val text = textOf(book.id) ?: continue
            val rows = rowsOf(home)
            var written = 0
            val placed = Placer.place(text, inc.book, home, device, now)
            // the clips' own rows in the book they come from
            val were = if (there.isEmpty()) emptyMap() else inc.book.clips.mapNotNull { c -> there[Annotation.importUid(from, c)]?.let { Annotation.importUid(home, c) to it } }.toMap()
            // A HIGHLIGHT THE PERSON MADE LONGER AT ITS START on Kindle comes back under another id (the id is where it
            // starts and how it begins): the row an earlier import wrote for it is the same highlight, not a second
            // one. It gives way to the new row (its colour and note, when the person set them here, go with it); and
            // when the person had removed it here, the longer one is not brought back either.
            val fresh = placed.mapTo(HashSet()) { it.uid }
            val older = rows.values.filter { it.kind == Kind.HIGHLIGHT && it.source.startsWith("kindle") && it.uid !in fresh && '-' !in it.uid }
            fun put(a: Annotation) { write(a); written++ }
            val clips = inc.book.clips.associateBy { Annotation.importUid(home, it) }
            for (r0 in placed) {
                // the numbers of the place are of the file they were found in
                val r = if (book.id == home) r0 else r0.copy(file = book.id)
                val had = rows[r.uid]
                val was = if (had == null && r.kind == Kind.HIGHLIGHT) older.filter { KindleImport.sameHighlight(clipOf(it), clipOf(r)) } else emptyList()
                if (was.isNotEmpty() && was.all { it.deleted }) continue
                val kept = was.firstOrNull { !it.deleted } ?: were[r.uid]?.takeIf { had == null }
                val ownThere = kept?.own.orEmpty()
                if (had == null) {
                    // the import's word first, then what the person had said of the same highlight
                    val row = r.copy(colour = r.colour.ifEmpty { kept?.colour.orEmpty() }, note = r.note.ifEmpty { kept?.note.orEmpty() }, by = BY)
                    put(row.copy(says = said(row)))
                    for (o in was) if (!o.deleted) put(o.copy(deleted = true, says = setOf(Fact.GONE), over = o.heads, into = r.uid, updatedAt = now))
                    along(row, kept, ownThere, from)?.let(::put)
                    // removed by the person in the book it comes from: removed here too, not brought back
                    if (kept != null && kept.deleted && kept.uid !in takenOut) put(row.copy(deleted = true, by = "", says = setOf(Fact.GONE)))
                    continue
                }
                var stands: Annotation = had
                if (had.deleted) {
                    if (r.uid !in revivable) continue
                    stands = had.copy(deleted = false, into = "", says = setOf(Fact.GONE), over = had.heads); put(stands)
                }
                were[r.uid]?.let { w -> along(stands, w, w.own, from)?.let { a -> put(a); stands = a.copy(own = stands.own + a.says.orEmpty()) } }
                if (!had.source.startsWith("kindle")) continue
                val says = changed(r, clips.getValue(r.uid), stands)
                if (says.isEmpty() && !told(r, stands)) continue
                val place = Fact.PLACE in says
                put(r.copy(anchor = if (place) r.anchor else stands.anchor, placement = if (place) r.placement else stands.placement, score = if (place) r.score else stands.score, endGuessed = if (place) r.endGuessed else stands.endGuessed, file = if (place) r.file else stands.file,
                    colour = if (Fact.COLOUR in says) r.colour else stands.colour, note = if (Fact.NOTE in says) r.note else stands.note, over = stands.heads, says = says, by = BY))
            }
            // a row an earlier reading of the files made of words that are a highlight's note (a note that stood loose, a note
            // taken for a highlight): one with that highlight now. Never one the person wrote on.
            for (o in rows.values) if (!o.deleted && o.uid !in fresh && o.own.isEmpty() && '-' !in o.uid && o.source.startsWith("kindle") && (o.kind == Kind.NOTE || o.kind == Kind.HIGHLIGHT && o.placement == Placement.UNPLACED)) {
                // Kindle's word that the publisher's limit was reached, taken for a highlight
                if (KindleWords.limit(o.quote)) { put(o.copy(deleted = true, says = setOf(Fact.GONE), by = BY, over = o.heads, updatedAt = now)); continue }
                val was = clipOf(o).copy(page = o.kindlePage)
                val now1 = clips.entries.firstOrNull { (_, c) -> c.kind == Kind.HIGHLIGHT && o.quote.trim() in c.notes && KindleImport.reaches(c, was) } ?: continue
                put(o.copy(deleted = true, says = setOf(Fact.GONE), by = BY, over = o.heads, into = now1.key, updatedAt = now))
            }
            append(JSONObject().put("t", "placed").put("keys", inc.keys.joinToString("\n")).put("book", home).put("print", p).put("rows", written).put("at", maxOf(at, now) + 1))
            out += Settled(book, inc.book, written)
        }
        return out
    }

    /** What a new row of an import says: all it brings. */
    private fun said(r: Annotation) = buildSet { add(Fact.PLACE); if (r.colour.isNotEmpty()) add(Fact.COLOUR); if (r.note.isNotEmpty()) add(Fact.NOTE) }

    /** [to] with what the person said of the same highlight in another copy ([was], the facts [own]); null when they said nothing [to] does not have already. */
    private fun along(to: Annotation, was: Annotation?, own: Set<Fact>, from: String): Annotation? {
        if (was == null) return null
        var a = to; val says = HashSet<Fact>()
        if (Fact.COLOUR in own && (was.colour != to.colour || to.by.isNotEmpty())) { a = a.copy(colour = was.colour); says += Fact.COLOUR }
        if (Fact.NOTE in own && (was.note != to.note || to.by.isNotEmpty())) { a = a.copy(note = was.note); says += Fact.NOTE }
        if (Fact.PLACE in own && was.anchor != null) { a = a.copy(anchor = was.anchor, placement = was.placement, score = was.score, endGuessed = was.endGuessed, file = was.file.ifEmpty { from.ifEmpty { was.book } }); says += Fact.PLACE }
        return if (says.isEmpty()) null else a.copy(says = says, by = "", over = to.heads)
    }

    private fun uids(o: JSONObject): Set<String> = o.optJSONArray("uids")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()

    /** The person's own words on the highlights of a Kindle book that is in no copy now: by the place of the clip in it. */
    fun own(inc: Incoming, rowsOf: (String) -> Map<String, Annotation>): Map<Int, Annotation> {
        val last = rows().filter { it.optString("t") == "placed" && it.optString("keys").split('\n').any { k -> k in inc.keys } }.maxByOrNull { it.optLong("at") } ?: return emptyMap()
        val from = last.optString("from").ifEmpty { return emptyMap() }
        val rows = rowsOf(from)
        return inc.book.clips.withIndex().mapNotNull { (i, c) -> rows[Annotation.importUid(from, c)]?.takeIf { Fact.NOTE in it.own && it.note.isNotBlank() }?.let { i to it } }.toMap()
    }

    /** A row as the clip it came from, for [KindleImport.sameHighlight]: its words and Kindle's own location ("98-100"). */
    private fun clipOf(a: Annotation): KindleClip {
        val loc = a.kindleLocation.split('-').mapNotNull { it.trim().toIntOrNull() }
        return KindleClip(Kind.HIGHLIGHT, a.quote, locStart = loc.getOrNull(0), locEnd = loc.getOrNull(1), source = a.source, seq = 0)
    }

    /**
     * WHAT A LATER FILE CHANGES in [had], which an earlier one brought ([r], made of [c], is how the files say it now): the
     * facts that changed on the Kindle, wherever the person said nothing of them here. A note or a colour gives way only
     * where this device's own files show it to be the older one; what another device brought from a file that never came
     * here is left as it is.
     */
    private fun changed(r: Annotation, c: KindleClip, had: Annotation): Set<Fact> = buildSet {
        if (Fact.COLOUR !in had.own && r.colour.isNotEmpty() && r.colour != had.colour && (had.colour.isEmpty() || had.colour in c.colours)) add(Fact.COLOUR)
        if (Fact.NOTE !in had.own && r.note.isNotBlank() && r.note.trim() != had.note.trim() && madeOf(had.note, c.notes)) add(Fact.NOTE)
        val q = Fold.key(r.quote); val q0 = Fold.key(had.quote)
        if (Fact.PLACE !in had.own && r.placement != Placement.UNPLACED && (had.placement == Placement.UNPLACED || q.length > q0.length + 3 || q != q0 && had.anchor?.exact != r.anchor?.exact && q0 in c.texts && q.length < q0.length)) add(Fact.PLACE)
    }

    /** Whether [note] holds nothing but [known] notes. */
    private fun madeOf(note: String, known: Set<String>): Boolean {
        var left = note; for (k in known.sortedByDescending { it.length }) if (k.isNotBlank()) left = left.replace(k.trim(), "")
        return left.isBlank()
    }

    /** Whether [n] tells more of where [had] came from: longer words, or Kindle's own date, page or location (the e-reader's My Clippings after an app's export). */
    private fun told(n: Annotation, had: Annotation): Boolean = Fold.key(n.quote).length > Fold.key(had.quote).length + 3 ||
        (had.made.isEmpty() && n.made.isNotEmpty()) || (had.kindlePage.isEmpty() && n.kindlePage.isNotEmpty()) ||
        (had.kindleLocation.isEmpty() && n.kindleLocation.isNotEmpty())

    /** The person's last word on which book [inc] is, and when. */
    private fun wordAt(inc: Incoming): Pair<Long, String>? = rows().filter { it.optString("t") == "pair" && it.optString("keys").split('\n').any { k -> k in inc.keys } }.maxByOrNull { it.optLong("at") }?.let { it.optLong("at") to it.optString("book") }

    private fun print(bookId: String, b: KindleBook): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(bookId.toByteArray())
        // a date changes the print only where there is one, so books settled before dates were kept are not settled again for nothing
        for (c in b.clips) md.update(("|${c.kind}|${c.locStart}|${c.colour}|${c.text}|${c.note}" + (if (c.added.isNotEmpty()) "|${c.added}" else "")).toByteArray())
        return md.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    // ── rows ────────────────────────────────────────────────────────────────

    private fun append(o: JSONObject) { keeper.append(journal, listOf(o.put("device", device).toString())) }

    private fun rows(): List<JSONObject> = (dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().toList() + journal).distinct()
        .flatMap { f -> keeper.lines(f) }
        .mapNotNull { l -> if (l.isBlank()) null else runCatching { JSONObject(l) }.getOrNull() }

    companion object {
        const val NO_COPY = "-"
        /** Who says what an import brings ([Annotation.by]). */
        const val BY = "kindle"
        const val PROBES = 8
        const val PROBE = 44
        const val SURE_FOUND = 3
        const val TITLE_ASK = 0.45

        /** A Kindle book's key: its title's words and its author's, as matching sees them. */
        fun keyOf(b: KindleBook): String = BookMatch.titleKey(b.title) + "|" + BookMatch.authorTokens(b.author).sorted().joinToString(" ")

        fun hash(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).take(16).joinToString("") { "%02x".format(it) }
    }
}

/**
 * FINDING THE PERSON'S OWN COPIES for Kindle books still waiting for one: [found] are
 * book files in a folder the person chose (their id is the file's path). Only sure
 * matches are offered; the rest stay waiting.
 */
object CopyFinder {
    fun find(waiting: List<KindleTransfer.Incoming>, found: List<BookMatch.LibraryBook>): List<Pair<KindleTransfer.Incoming, BookMatch.LibraryBook>> =
        waiting.mapNotNull { w -> BookMatch.match(w.book, found).takeIf { it.sure }?.best?.let { w to it.book } }
            .distinctBy { it.second.id }
}
