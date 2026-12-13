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
 * 4. paired books are placed ([Placer]) and their rows written: rows the person
 *    removed are never brought back, rows they changed keep their colour and note,
 *    and a better version (the e-reader's uncut words after the app's capped ones)
 *    replaces an older import.
 *
 *   <dir>/arrived/<hash>.<ext>   what came, as it came (write-once)
 *   <dir>/<device>.jsonl         this device's rows: arrived, pair, placed (others' read beside it)
 */
class KindleTransfer(val dir: File, private val device: String) {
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

    data class Status(val incoming: Incoming, val state: State, val book: BookMatch.LibraryBook?, val candidates: List<BookMatch.Match>)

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
        append(JSONObject().put("t", "pair").put("keys", incoming.keys.joinToString("\n")).put("book", bookId ?: NO_COPY).put("at", now))
    }

    /** Back to undecided (a mistaken "no copy", a wrong pair). */
    fun undecide(incoming: Incoming, now: Long = System.currentTimeMillis()) {
        append(JSONObject().put("t", "pair").put("keys", incoming.keys.joinToString("\n")).put("book", "").put("at", now))
    }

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
        return incoming().map { inc ->
            val word = inc.keys.mapNotNull { decided[it] }.firstOrNull { it.isNotEmpty() }
            val match = BookMatch.match(inc.book, library).let { m ->
                // only books whose title is like it are asked about: "Persuasion" is not offered for "Pride and Prejudice"
                m.copy(candidates = m.candidates.filter { BookMatch.titleSimilarity(inc.book.title, it.book) >= TITLE_ASK })
            }
            when {
                word == NO_COPY -> Status(inc, State.NO_COPY, null, match.candidates)
                word != null && byId[word] != null -> Status(inc, State.IN_BOOK, byId[word], match.candidates)
                match.sure -> Status(inc, State.IN_BOOK, match.best!!.book, match.candidates)
                match.candidates.isNotEmpty() -> Status(inc, State.TO_CONFIRM, null, match.candidates)
                else -> Status(inc, State.WAITING, null, emptyList())
            }
        }
    }

    // ── placing ─────────────────────────────────────────────────────────────

    data class Settled(val book: BookMatch.LibraryBook, val kindle: KindleBook, val written: Int)

    /**
     * Places every paired book whose highlights or pairing changed since it was last
     * placed. [textOf] opens a library book's words; [rowsOf] gives the book's rows as
     * they stand (tombstones included); [write] appends a row.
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
            // the person paired it elsewhere, or said they have no copy: what was imported into the old book goes
            // (their own rows there stay). A book merely missing from the library is left alone.
            val moved = lastBook.isNotEmpty() && ((s.state == State.IN_BOOK && s.book?.id != lastBook) || s.state == State.NO_COPY)
            if (moved) {
                val rows = rowsOf(lastBook)
                val gone = org.json.JSONArray()
                for (c in inc.book.clips) {
                    val r = rows[Annotation.importUid(lastBook, c.kind, c.locStart, c.text)] ?: continue
                    if (!r.deleted && r.source.startsWith("kindle")) { write(r.copy(deleted = true, updatedAt = now)); gone.put(r.uid) }
                }
                append(JSONObject().put("t", "placed").put("keys", inc.keys.joinToString("\n")).put("book", "")
                    .put("from", lastBook).put("uids", gone).put("print", "").put("at", now))
            }
            val book = s.book ?: continue
            if (s.state != State.IN_BOOK) continue
            val p = print(book.id, inc.book)
            if (!moved && last?.optString("print") == p) continue
            // rows taken out by an earlier re-pairing may come back if it is paired here again
            val revivable = mine.filter { it.optString("from") == book.id }.flatMap { r ->
                val a = r.optJSONArray("uids") ?: return@flatMap emptyList<String>()
                (0 until a.length()).map { a.getString(it) }
            }.toSet()
            val text = textOf(book.id) ?: continue
            val rows = rowsOf(book.id)
            var written = 0
            val placed = Placer.place(text, inc.book, book.id, device, now)
            // A HIGHLIGHT THE PERSON MADE LONGER AT ITS START on Kindle comes back under another id (the id is where it
            // starts and how it begins): the row an earlier import wrote for it is the same highlight, not a second
            // one. It gives way to the new row (its colour and note, when the person set them here, go with it); and
            // when the person had removed it here, the longer one is not brought back either.
            val fresh = placed.mapTo(HashSet()) { it.uid }
            val older = rows.values.filter { it.kind == Kind.HIGHLIGHT && it.source.startsWith("kindle") && it.uid !in fresh }
            for (r in placed) {
                val had = rows[r.uid]
                val was = if (had == null && r.kind == Kind.HIGHLIGHT) older.filter { KindleImport.sameHighlight(clipOf(it), clipOf(r)) } else emptyList()
                if (was.isNotEmpty() && was.all { it.deleted }) continue
                val kept = was.firstOrNull { !it.deleted }
                for (o in was) if (!o.deleted) { write(o.copy(deleted = true, updatedAt = now)); written++ }
                val row = when {
                    kept != null -> r.copy(colour = kept.colour.ifEmpty { r.colour }, note = kept.note.ifEmpty { r.note })
                    had == null -> r
                    had.deleted -> if (r.uid in revivable) r else null
                    !had.source.startsWith("kindle") -> null
                    better(r, had) -> r.copy(colour = had.colour.ifEmpty { r.colour }, note = had.note.ifEmpty { r.note })
                    else -> null
                } ?: continue
                write(row); written++
            }
            append(JSONObject().put("t", "placed").put("keys", inc.keys.joinToString("\n")).put("book", book.id).put("print", p).put("rows", written).put("at", now))
            out += Settled(book, inc.book, written)
        }
        return out
    }

    /** A row as the clip it came from, for [KindleImport.sameHighlight]: its words and Kindle's own location ("98-100"). */
    private fun clipOf(a: Annotation): KindleClip {
        val loc = a.kindleLocation.split('-').mapNotNull { it.trim().toIntOrNull() }
        return KindleClip(Kind.HIGHLIGHT, a.quote, locStart = loc.getOrNull(0), locEnd = loc.getOrNull(1), source = a.source, seq = 0)
    }

    private fun better(n: Annotation, had: Annotation): Boolean =
        Fold.key(n.quote).length > Fold.key(had.quote).length + 3 ||
            (had.placement == Placement.UNPLACED && n.placement != Placement.UNPLACED) ||
            (had.colour.isEmpty() && n.colour.isNotEmpty()) ||
            (had.note.isEmpty() && n.note.isNotEmpty())

    private fun print(bookId: String, b: KindleBook): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(bookId.toByteArray())
        for (c in b.clips) md.update("|${c.kind}|${c.locStart}|${c.colour}|${c.text}|${c.note}".toByteArray())
        return md.digest().take(12).joinToString("") { "%02x".format(it) }
    }

    // ── rows ────────────────────────────────────────────────────────────────

    private fun append(o: JSONObject) { dir.mkdirs(); SafeFile.appendLines(journal, listOf(o.put("device", device).toString())) }

    private fun rows(): List<JSONObject> = dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty()
        .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()) }
        .mapNotNull { l -> if (l.isBlank()) null else runCatching { JSONObject(l) }.getOrNull() }

    companion object {
        const val NO_COPY = "-"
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
