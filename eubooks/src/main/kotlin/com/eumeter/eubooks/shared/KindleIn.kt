package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.BookMatch
import com.eumeter.eubooks.core.BookText
import com.eumeter.eubooks.core.CopyFinder
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleAllBooks
import com.eumeter.eubooks.core.KindleBook
import com.eumeter.eubooks.core.KindleIntake
import com.eumeter.eubooks.core.KindleParts
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.eubooks.core.Placement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.Properties

/**
 * "BRING YOUR KINDLE" for the screens (docs/EUBOOKS.md): the door (core
 * [KindleTransfer]) and everything eubooks does by itself once something comes
 * through it — books into the library, notes kept, matched, placed — with what
 * happened said in a sentence per book.
 */
class KindleIn(private val store: Store, private val host: BooksHost) {
    val transfer = KindleTransfer(File(host.dataDir, "kindle"), store.deviceId, store.keeper, store::nowOf)
    private val lock = Mutex()

    /** Every Kindle book that came, as it stands. */
    var statuses by mutableStateOf<List<KindleTransfer.Status>>(emptyList())
        private set
    /** What the last arrivals did, a sentence each, newest first. */
    var said by mutableStateOf<List<String>>(emptyList())
        private set
    /** How many pieces of work wait for the one that is being done. */
    var waitingTurn by mutableStateOf(0)
        private set
    /** Something is being taken in or placed. */
    var busy by mutableStateOf(false)
        private set
    /** Books are left to look through for waiting highlights' words: the next [refresh] goes on. */
    var more by mutableStateOf(false)
        private set
    /** "Bring your Kindle" is open: the places Kindle's files land in are looked at by themselves ([look]). */
    var watching by mutableStateOf(false)
    /** Bumped whenever Kindle notes came in (a file given, found, pasted): the page then shows what came. */
    var arrived by mutableStateOf(0)
        private set
    /**
     * What came just now, in one sentence, for the top of "What came from Kindle": how many books and highlights, how
     * many books went onto the shelf, how many files could not be read. The page's figures and lists say the rest, so
     * no line is said twice. Empty once the person has left that page ([seenJust]).
     */
    var just by mutableStateOf("")
        private set
    fun seenJust() { just = "" }
    /** Books that need the person: a copy to confirm. */
    val toSee: Int get() = statuses.count { it.state == KindleTransfer.State.TO_CONFIRM }

    fun dismiss() { said = emptyList() }

    /** Newest first; an older sentence about the same book gives way to the newer one. */
    private fun tell(lines: List<String>) {
        if (lines.isEmpty()) return
        fun subject(l: String) = l.substringBefore(": ").substringBefore(" went into your copy")
        val fresh = lines.map { subject(it) }.toSet()
        said = (lines + said.filter { subject(it) !in fresh }).take(12)
    }

    // ── coming in ───────────────────────────────────────────────────────────

    /**
     * Files given to eubooks (shared, opened, chosen, dropped). Returns what happened, a sentence each.
     *
     * [forKindle]: the person gave them AS KINDLE'S (on "Bring your Kindle": its buttons, a drop while it is open). A web
     * page or a text that is not Kindle's is then refused with why, and never made a book of: a saved page and a text
     * named My Clippings once became the books "page" and "My Clippings". Given as books (Add books on the shelf), the
     * same file is a book like any other, and one that is no book is refused in words about books, not about Kindle.
     */
    suspend fun receive(files: List<Pair<String, () -> InputStream>>, quiet: Boolean = false, notesOnly: Boolean = false, forKindle: Boolean = watching,
                        /** Filled with the files that could not be taken in because nothing could be written: they are not done with. */ unwritten: MutableSet<String>? = null): List<String> = work {
        val lines = ArrayList<String>()
        val refused = ArrayList<String>()
        fun refuse(line: String) { lines += line; refused += line }
        val notes = ArrayList<KindleBook>()
        val names = files.map { it.first.lowercase() }.toSet()
        val names0 = files.map { it.first }
        val byName = files.toMap()
        // what a Kindle keeps beside a book goes in with that book, never by itself
        val beside = files.flatMap { (n, _) -> KindleParts.sides(n, names0) }.toSet()
        for ((name, open) in files) {
            val low = name.lowercase()
            if (name in beside || quiet && KindleParts.isSide(name)) continue
            val words = WORDS_FIRST.any { low.endsWith(it) }
            if (!words && (BookFiles.named(name) || BookFiles.KNOWN_NOT.any { low.endsWith(".$it") })) {
                // a book: straight into the library, never held in memory whole. Kindle's own PDF of notes beside its CSV is none
                if (notesOnly || low.endsWith(".pdf") && BookFiles.plainName(low) + ".csv" in names) continue
                lines += runCatching { store.add(name, store.sidesOf(name, byName), open) }.getOrElse { if (it is com.eumeter.eubooks.core.CantWrite) unwritten?.add(name); notAdded(name, it) }
                continue
            }
            val bytes = runCatching { open().use { readCapped(it) } }.getOrElse { lines += "$name couldn't be read: ${it.message}"; null } ?: continue
            // what cannot be kept (a full disk) is said not to have come: it can be given again, and a file found by itself is found again
            val pieces = runCatching { transfer.receive(name, bytes) }.getOrElse { e -> unwritten?.add(name); lines += "$name couldn't be added: ${com.eumeter.eubooks.core.Keeper.why(e)}. Give it again when that is put right."; null } ?: continue
            for (p in pieces) when {
                p.format == KindleIntake.Format.BOOK -> if (!notesOnly) lines += runCatching { store.add(p.name) { ByteArrayInputStream(p.bytes) } }.getOrElse { if (it is com.eumeter.eubooks.core.CantWrite) unwritten?.add(name); notAdded(p.name, it) }
                p.isNotes -> notes += p.books
                // a folder looked through by itself takes only what is Kindle's, and says nothing of the rest
                quiet -> {}
                // given as Kindle's and not Kindle's: said why, and nothing is made of it
                forKindle -> refuse(p.said + (if (p.format == KindleIntake.Format.NOT_READ && BookFiles.named(p.name)) " Nothing was added. If it is a book of your own, add it from the shelf with Add books." else " Nothing was added."))
                // given as a book: words that aren't Kindle's are a book like any other
                BookFiles.named(p.name) && p.bytes.isNotEmpty() -> lines += runCatching { store.add(p.name) { ByteArrayInputStream(p.bytes) } }.getOrElse { notAdded(p.name, it) }
                // given as a book and no book: said in words about books (a picture is not "something from Kindle")
                p.format == KindleIntake.Format.NOT_READ && p.name == name -> refuse(KindleIntake.notABook(name, bytes))
                else -> refuse(p.said)
            }
        }
        val placed = settleNow()
        val failed = lines.filter { it in refused || it.contains("couldn't be read") || it.contains("isn't something from Kindle") || it.contains("but has no highlights or notes in it") || it.contains("couldn't be added") }
        // "Could not be read" on the Kindle page keeps only what was given as Kindle's: a picture tried in Add books is no news there
        if (!quiet && forKindle) notRead(failed)
        val added = lines.count { it.startsWith("Added ") }
        val other = lines.filter { it !in failed && !it.startsWith("Added ") }
        // counted as they stand once put together: a book that came in two files at once is one book
        val came = notes.map { KindleTransfer.keyOf(it) }.toSet().let { keys -> statuses.filter { s -> s.incoming.keys.any { it in keys } } }
        if (notes.isNotEmpty() || !quiet) just = listOfNotNull(
            if (notes.isNotEmpty()) "Just now: " + KindleIntake.plural(came.size, "book") + " with " + KindleIntake.plural(came.sumOf { s -> s.incoming.book.clips.count { it.kind == Kind.HIGHLIGHT } }, "highlight") + " came from Kindle." else null,
            if (added > 0) (if (added == 1) "1 book was" else "$added books were") + " added to your shelf." else null,
            if (failed.isNotEmpty() && !quiet) (if (failed.size == 1) "1 file" else "${failed.size} files") + " could not be read (below)." else null,
        ).plus(other.take(3)).plus(if (other.size > 3) listOf("And ${other.size - 3} more.") else emptyList()).joinToString(" ")
        val described = notes.map { KindleTransfer.keyOf(it) }.toSet()
        lines.addAll(0, notes.map { describe(it) } + placed.filter { p -> statuses.none { s -> s.incoming.keys.any { it in described } && p.startsWith(s.incoming.book.title) } })
        tell(lines)
        // the page shows what came: whenever notes did, and whenever the person gave something themselves (also when it held nothing)
        if (notes.isNotEmpty() || (!quiet && lines.isNotEmpty())) arrived++
        lines
    }

    suspend fun receivePasted(text: String): List<String> = work {
        val p = runCatching { transfer.receivePasted(text) }.getOrElse { e -> return@work listOf("What you pasted couldn't be kept: ${com.eumeter.eubooks.core.Keeper.why(e)}. Paste it again when that is put right.").also { just = it[0]; tell(it); arrived++ } }
        settleNow()
        val lines = if (p.isNotes) p.books.map { describe(it) } else listOf(
            if (text.isBlank()) "There was nothing to paste." else "What you pasted isn't from Kindle's notebook. Copy the notebook page's words (select all, then copy) and paste again.")
        just = if (p.isNotes) "Just now: " + KindleIntake.plural(p.books.size, "book") + " with " + KindleIntake.plural(p.books.sumOf { b -> b.clips.count { it.kind == Kind.HIGHLIGHT } }, "highlight") + " came from what you pasted." else lines.first()
        tell(lines); arrived++; lines
    }

    /** Reads the library, matches and places whatever changed. */
    suspend fun refresh() = work { tell(settleNow()) }

    fun decide(s: KindleTransfer.Status, bookId: String?) { transfer.decide(s.incoming, bookId) }

    private val own = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    /** The person's word on which copy it is ([bookId]; null: they have none), done at once, with the way back. */
    fun pair(s: KindleTransfer.Status, bookId: String?) {
        val was = transfer.decided(s.incoming); val title = s.incoming.book.title.ifBlank { "The book" }
        decide(s, bookId); own.launch { refresh() }
        store.board.offer(Undoable(if (bookId == null) (if (s.state == KindleTransfer.State.IN_BOOK) "“$title” is out of that book" else "“$title” is kept without a copy") else "“$title” goes into that book", 20_000) {
            transfer.putBack(s.incoming, was); own.launch { refresh() } })
    }
    /** The notes the person wrote here on highlights that are in no copy now, by the highlight's place among the Kindle book's. */
    fun ownNotes(s: KindleTransfer.Status): Map<Int, String> = transfer.own(s.incoming) { store.rowsWithRemoved(it) }.mapValues { it.value.note }

    /** The library as it was last read, in the person's order: to pair a Kindle book with one of them by hand. */
    fun books(): List<Shelved> = store.inOrder(shelf, emptyMap())
    /** Kindle books whose highlights are in no copy yet: to bring into a book from its own page. */
    fun waiting(): List<KindleTransfer.Status> = statuses.filter { it.state == KindleTransfer.State.WAITING || it.state == KindleTransfer.State.TO_CONFIRM || it.state == KindleTransfer.State.NO_COPY }
    /** The Kindle books whose highlights are in [bookId]. */
    fun inBook(bookId: String): List<KindleTransfer.Status> = statuses.filter { it.state == KindleTransfer.State.IN_BOOK && it.book?.id == bookId }
    fun undecide(s: KindleTransfer.Status) { transfer.undecide(s.incoming) }

    private var shelf: List<Shelved> = emptyList()

    /** Matches and places; returns a sentence for each book whose highlights just went into a copy. */
    private fun settleNow(): List<String> {
        shelf = runCatching { store.shelf() }.getOrDefault(emptyList())
        val library = shelf.map { BookMatch.LibraryBook(it.id, it.title, it.authors) }
        var st = transfer.status(library)
        // the second route (core KindleTransfer.look): highlights still waiting are looked for in the words of the books
        // themselves, the poorly named first; bounded, and what is left goes on at the next look ([more])
        val text: (String) -> BookText? = { id -> shelf.firstOrNull { it.id == id }?.takeIf { it.read?.isFile == true }?.read?.let { read -> runCatching { Epub.open(read).use { e -> e.bookText() } }.getOrNull() } }
        if (st.any { it.state == KindleTransfer.State.WAITING || it.state == KindleTransfer.State.TO_CONFIRM }) {
            more = runCatching { transfer.look(st, library, store.poorlyNamed(shelf), text) }.getOrDefault(false)
            st = transfer.status(library)
        } else more = false
        // (a book's rows written in one go: thousands of highlights are not flushed to the disk one by one)
        val rows = ArrayList<com.eumeter.eubooks.core.Annotation>()
        fun flush() { if (rows.isNotEmpty()) { store.put(rows.toList()); rows.clear() } }
        val settled = transfer.settle(st,
            textOf = { id -> shelf.firstOrNull { it.id == id }?.let { store.ready(it) }?.read?.let { read -> runCatching { Epub.open(read).use { e -> e.bookText() } }.getOrNull() } },
            rowsOf = { flush(); store.rowsWithRemoved(it) },
            write = { rows += it })
        flush()
        statuses = st
        return settled.filter { it.written > 0 }.map { d ->
            val c = st.firstOrNull { it.book?.id == d.book.id }?.let { counts(it) }
            "${d.kindle.title.ifBlank { d.book.title }} went into your copy (“${d.book.title}”): " + (c?.sentence ?: "") +
                (st.firstOrNull { it.book?.id == d.book.id }?.evidence?.let { " Known by its words: ${it.words}." } ?: "")
        }
    }

    /** The library book a status is in, for "Open". */
    fun shelved(id: String): Shelved? = shelf.firstOrNull { it.id == id }

    /** How a Kindle book stands, in one sentence. */
    fun describe(b: KindleBook): String {
        val key = KindleTransfer.keyOf(b)
        val s = statuses.firstOrNull { key in it.incoming.keys }
        val title = b.title.ifBlank { "A book" }
        val what = KindleIntake.plural(b.clips.count { it.kind == Kind.HIGHLIGHT }, "highlight") + (if (b.withheld > 0) " (and ${b.withheld} without their words: the publisher's limit was reached on the Kindle. An export from a Kindle app may have them)" else "")
        return when (s?.state) {
            KindleTransfer.State.IN_BOOK -> "$title: $what, in your copy: " + counts(s).sentence
            KindleTransfer.State.TO_CONFIRM -> "$title: $what. Is “${s.candidates.first().book.title}” your copy of it? (below)"
            KindleTransfer.State.NO_COPY -> "$title: $what, kept here (you said you have no copy)."
            else -> "$title: $what, kept. They go into your copy the moment you add it."
        }
    }

    class Counts(val placed: Int, val check: Int, val unplaced: Int) {
        val sentence: String get() = listOfNotNull(
            if (placed > 0) "$placed placed" else null,
            if (check > 0) "$check to check" else null,
            if (unplaced > 0) "$unplaced not found, kept" else null,
        ).joinToString(", ").ifEmpty { "nothing to place" } + "."
    }

    /** The Kindle rows in a paired book, by how sure their place is. */
    fun counts(s: KindleTransfer.Status): Counts {
        val id = s.book?.id ?: return Counts(0, 0, 0)
        val rows = store.notes(id).filter { it.source.startsWith("kindle") }
        return Counts(rows.count { it.placement == Placement.PLACED }, rows.count { it.placement == Placement.CHECK }, rows.count { it.placement == Placement.UNPLACED })
    }

    // ── what came, to read again later ──────────────────────────────────────

    private val notReadFile get() = File(host.dataDir, "kindle/not-read.txt")
    /** Files the person gave that held nothing eubooks could take, with why: the newest first, a sentence each. ("Could not be read" on the page; nothing to do with books not yet read.) */
    var unread by mutableStateOf(runCatching { notReadFile.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList()))
        private set
    private fun notRead(lines: List<String>) {
        if (lines.isEmpty()) return
        unread = (lines + unread).distinct().take(40)
        store.keeper.text(notReadFile) { unread.joinToString("\n", postfix = "\n") }
    }
    fun forgetUnread() { unread = emptyList(); runCatching { notReadFile.delete() } }

    /**
     * What the helper's files ("everything at once") tell beside the notes themselves, the newest file's word on each
     * book: how many books Kindle's page listed, which the helper could not read and why, and for which the publisher's
     * limit hides highlights (core KindleAllBooks.report). A book not read in one file and read in a later one is read.
     */
    class Website(val files: Int, val listed: Int, val notRead: List<KindleAllBooks.Told>, val limited: List<KindleAllBooks.Told>, val withoutNotes: Int)

    fun website(): Website? {
        val files = transfer.arrivals().filter { it.format == KindleIntake.Format.WEB_ALL }
        if (files.isEmpty()) return null
        val told = LinkedHashMap<String, KindleAllBooks.Told>()
        var listed = -1
        for (a in files) {
            val r = runCatching { KindleAllBooks.report(File(transfer.dir, "arrived/" + a.file).readText()) }.getOrNull() ?: continue
            listed = maxOf(listed, r.listed)
            for (b in r.books) {
                val key = KindleTransfer.keyOf(KindleBook(b.title, b.author, emptyList()))
                val had = told[key]
                // a later file that could not read a book does not undo an earlier one that did
                if (had == null || b.failed.isEmpty() || had.failed.isNotEmpty()) told[key] = b
            }
        }
        val all = told.values.toList()
        return Website(files.size, listed, all.filter { it.failed.isNotEmpty() }, all.filter { it.limited }, all.count { it.failed.isEmpty() && it.highlights == 0 && it.notes == 0 })
    }

    /** Everything that came, in figures a person can hold against Kindle's own. */
    class Totals(val books: Int, val highlights: Int, val notes: Int, val inCopies: Int, val placed: Int, val check: Int, val unplaced: Int,
        val toConfirm: Int, val waiting: Int, val waitingHighlights: Int, val noCopy: Int)

    fun totals(): Totals {
        val st = statuses
        fun hs(l: List<KindleTransfer.Status>) = l.sumOf { s -> s.incoming.book.clips.count { it.kind == Kind.HIGHLIGHT } }
        val inBook = st.filter { it.state == KindleTransfer.State.IN_BOOK }
        val cs = inBook.map { counts(it) }
        val waiting = st.filter { it.state == KindleTransfer.State.WAITING || it.state == KindleTransfer.State.TO_CONFIRM }
        return Totals(st.size, hs(st), st.sumOf { s -> s.incoming.book.clips.count { it.kind == Kind.NOTE || it.note.isNotEmpty() } },
            inBook.size, cs.sumOf { it.placed }, cs.sumOf { it.check }, cs.sumOf { it.unplaced },
            st.count { it.state == KindleTransfer.State.TO_CONFIRM }, st.count { it.state == KindleTransfer.State.WAITING }, hs(waiting),
            st.count { it.state == KindleTransfer.State.NO_COPY })
    }

    // ── looking by itself (desktop) ─────────────────────────────────────────

    private val seenFile get() = File(host.dataDir, "kindle/seen.properties")
    private val seen: Properties by lazy { SafeFile.readProperties(seenFile) }

    /** Reads what is new in the places eubooks looks in by itself. Quiet: only Kindle notes and books from the door speak. */
    suspend fun look() {
        // one look at a time: the app looks every few seconds, the Kindle page more often while it is open
        looking.withLock { lookNow() }
    }
    private val looking = Mutex()
    private val later = HashMap<String, Long>()

    private suspend fun lookNow() {
        // the door folder always; a connected e-reader, Kindle for PC's folder and (by the person's leave) Downloads only
        // while "Bring your Kindle" is open, or all the time with the one standing setting on (Store.kindleWatch)
        val wide = watching || store.kindleWatch
        val places = host.lookPlaces(if (wide) setOf("ereader", "pc") else emptySet(), store.kindleWatch || (watching && store.kindleDownloads))
        if (places.isEmpty()) return
        val fresh = withContext(Dispatchers.IO) {
            places.flatMap { place ->
                if (!place.dir.isDirectory) return@flatMap emptyList()
                FileFolder(place.dir).files(place.depth, 2000).filter { f ->
                    seen.getProperty(f.key) == null && (later[f.key] ?: 0L) <= System.currentTimeMillis() && f.size in 1..(if (place.notesOnly) 32L shl 20 else Long.MAX_VALUE) && wanted(f.name, place.notesOnly)
                }.map { it to place }
            }
        }
        if (fresh.isEmpty()) return
        // one pass per kind of place, so the library is read and placed once, however many files came
        for ((notesOnly, group) in fresh.groupBy { it.second.notesOnly }) {
            val not = HashSet<String>()
            receive(group.map { it.first.name to it.first.open }, quiet = true, notesOnly = notesOnly, unwritten = not)
            // (one that could not be kept because nothing could be written is not read: it is tried again a minute later)
            for ((f, _) in group) if (f.name in not) later[f.key] = System.currentTimeMillis() + 60_000 else { seen.setProperty(f.key, "1"); later.remove(f.key) }
        }
        withContext(Dispatchers.IO) { store.keeper.properties(seenFile, seen, "eubooks: files already read for Kindle notes") }
    }

    private fun wanted(name: String, notesOnly: Boolean): Boolean {
        val n = name.lowercase()
        return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".csv") || n.endsWith(".txt") || n.endsWith(".zip") ||
            (!notesOnly && BookFiles.named(n))
    }

    // ── finding the person's own copies ────────────────────────────────────

    /**
     * Looks through a folder the person chose for their own copies of the Kindle books still
     * waiting for one, and adds the sure ones to the library (the files there stay as they are).
     */
    suspend fun findCopies(folder: DoorFolder): List<String> = work {
        val waiting = statuses.filter { it.state == KindleTransfer.State.WAITING || it.state == KindleTransfer.State.TO_CONFIRM }.map { it.incoming }
        if (waiting.isEmpty()) return@work listOf("No book is waiting for a copy.")
        val all = folder.files().filter { BookFiles.named(it.name) && WORDS_FIRST.none { w -> it.name.endsWith(w, true) } }
        // the name first (cheap); a folder of a few hundred books is opened whole
        val likely = all.filter { f ->
            if (all.size <= 300 && f.name.endsWith(".epub", true)) return@filter true
            val asBook = BookMatch.LibraryBook(f.key, BookFiles.plainName(f.name).replace('_', ' '), emptyList())
            waiting.any { BookMatch.titleSimilarity(it.book.title, asBook) >= 0.3 || BookMatch.titleSimilarity(it.book.title, asBook.copy(title = asBook.title.substringAfter(" - "))) >= 0.3 }
        }
        val tmp = File(host.dataDir, "kindle/.look").apply { mkdirs() }
        val found = likely.mapNotNull { f ->
            // an EPUB says who it is; another kind is known by its file's name ("Author - Title.azw3")
            if (!f.name.endsWith(".epub", true)) return@mapNotNull BookFiles.plainName(f.name).replace('_', ' ').let { n ->
                BookMatch.LibraryBook(f.key, n.substringAfter(" - "), listOf(n.substringBefore(" - ", "")).filter { it.isNotEmpty() }) }
            runCatching {
                val t = File(tmp, "book.epub")
                f.open().use { i -> t.outputStream().use { i.copyTo(it) } }
                Epub.open(t).use { e -> BookMatch.LibraryBook(f.key, e.title.ifBlank { f.name }, e.authors) }
            }.getOrNull()
        }
        tmp.deleteRecursively()
        val pairs = CopyFinder.find(waiting, found)
        val lines = pairs.map { (_, b) ->
            val f = likely.first { it.key == b.id }
            runCatching { store.add(f.name, f.open) }.getOrElse { notAdded(f.name, it) }
        }
        val placed = settleNow()
        val out = if (lines.isEmpty()) listOf("No copies of the waiting books were found in ${folder.label}.")
            else lines + placed + "Looked through ${KindleIntake.plural(all.size, "book")} in ${folder.label}."
        tell(out); out
    }

    private suspend fun <T> work(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        var waits = lock.isLocked; if (waits) synchronized(this@KindleIn) { waitingTurn++ }
        fun on() { if (waits) { waits = false; synchronized(this@KindleIn) { waitingTurn-- } } }
        try { lock.withLock { on(); busy = true; try { block() } finally { busy = false } } } finally { on() }
    }

    private fun readCapped(i: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16); var total = 0L
        while (true) { val n = i.read(buf); if (n < 0) break; total += n; if (total > MAX) throw java.io.IOException("it is larger than eubooks takes in (${MAX shr 20} MB)"); out.write(buf, 0, n) }
        return out.toByteArray()
    }

    companion object {
        const val MAX = 200L shl 20
        /** Kinds that may be Kindle notes: looked into first. Every other book file goes straight into the library. */
        private val WORDS_FIRST = listOf(".html", ".htm", ".xhtml", ".csv", ".txt", ".text", ".zip")
    }
}
