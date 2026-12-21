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
import com.eumeter.eubooks.core.KindleBook
import com.eumeter.eubooks.core.KindleIntake
import com.eumeter.eubooks.core.KindleParts
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.eubooks.core.Placement
import kotlinx.coroutines.Dispatchers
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
    val transfer = KindleTransfer(File(host.dataDir, "kindle"), store.deviceId)
    private val lock = Mutex()

    /** Every Kindle book that came, as it stands. */
    var statuses by mutableStateOf<List<KindleTransfer.Status>>(emptyList())
        private set
    /** What the last arrivals did, a sentence each, newest first. */
    var said by mutableStateOf<List<String>>(emptyList())
        private set
    /** Something is being taken in or placed. */
    var busy by mutableStateOf(false)
        private set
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

    /** Files given to eubooks (shared, opened, chosen, dropped). Returns what happened, a sentence each. */
    suspend fun receive(files: List<Pair<String, () -> InputStream>>, quiet: Boolean = false, notesOnly: Boolean = false): List<String> = work {
        val lines = ArrayList<String>()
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
                lines += runCatching { store.add(name, store.sidesOf(name, byName), open) }.getOrElse { "$name couldn't be added: ${it.message}" }
                continue
            }
            val bytes = runCatching { open().use { readCapped(it) } }.getOrElse { lines += "$name couldn't be read: ${it.message}"; null } ?: continue
            for (p in transfer.receive(name, bytes)) when {
                p.format == KindleIntake.Format.BOOK -> if (!notesOnly) lines += store.add(p.name) { ByteArrayInputStream(p.bytes) }
                p.isNotes -> notes += p.books
                // words that aren't Kindle's are a book like any other, when the person gave them (a folder looked through by itself takes none)
                !quiet && BookFiles.named(p.name) && p.bytes.isNotEmpty() -> lines += store.add(p.name) { ByteArrayInputStream(p.bytes) }
                !quiet -> lines += p.said
            }
        }
        val placed = settleNow()
        val described = notes.map { KindleTransfer.keyOf(it) }.toSet()
        lines.addAll(0, notes.map { describe(it) } + placed.filter { p -> statuses.none { s -> s.incoming.keys.any { it in described } && p.startsWith(s.incoming.book.title) } })
        tell(lines)
        lines
    }

    suspend fun receivePasted(text: String): List<String> = work {
        val p = transfer.receivePasted(text)
        settleNow()
        val lines = if (p.isNotes) p.books.map { describe(it) } else listOf(
            if (text.isBlank()) "There was nothing to paste." else "What you pasted isn't from Kindle's notebook. Copy the notebook page's words (select all, then copy) and paste again.")
        tell(lines); lines
    }

    /** Reads the library, matches and places whatever changed. */
    suspend fun refresh() = work { tell(settleNow()) }

    fun decide(s: KindleTransfer.Status, bookId: String?) { transfer.decide(s.incoming, bookId) }
    fun undecide(s: KindleTransfer.Status) { transfer.undecide(s.incoming) }

    private var shelf: List<Shelved> = emptyList()

    /** Matches and places; returns a sentence for each book whose highlights just went into a copy. */
    private fun settleNow(): List<String> {
        shelf = runCatching { store.shelf() }.getOrDefault(emptyList())
        val library = shelf.map { BookMatch.LibraryBook(it.id, it.title, it.authors) }
        val st = transfer.status(library)
        val settled = transfer.settle(st,
            textOf = { id -> shelf.firstOrNull { it.id == id }?.let { store.ready(it) }?.read?.let { read -> runCatching { Epub.open(read).use { e -> e.bookText() } }.getOrNull() } },
            rowsOf = { store.rowsWithRemoved(it) },
            write = { store.write(it) })
        statuses = st
        return settled.filter { it.written > 0 }.map { d ->
            val c = st.firstOrNull { it.book?.id == d.book.id }?.let { counts(it) }
            "${d.kindle.title.ifBlank { d.book.title }} went into your copy (“${d.book.title}”): " + (c?.sentence ?: "")
        }
    }

    /** The library book a status is in, for "Open". */
    fun shelved(id: String): Shelved? = shelf.firstOrNull { it.id == id }

    /** How a Kindle book stands, in one sentence. */
    fun describe(b: KindleBook): String {
        val key = KindleTransfer.keyOf(b)
        val s = statuses.firstOrNull { key in it.incoming.keys }
        val title = b.title.ifBlank { "A book" }
        val what = KindleIntake.plural(b.clips.count { it.kind == Kind.HIGHLIGHT }, "highlight")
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

    // ── looking by itself (desktop) ─────────────────────────────────────────

    private val seenFile get() = File(host.dataDir, "kindle/seen.properties")
    private val seen: Properties by lazy { SafeFile.readProperties(seenFile) }

    /** Reads what is new in the places eubooks looks in by itself. Quiet: only Kindle notes and books from the door speak. */
    suspend fun look() {
        val places = host.lookPlaces(store.kindleWays, store.kindleDownloads)
        if (places.isEmpty()) return
        val fresh = withContext(Dispatchers.IO) {
            places.flatMap { place ->
                if (!place.dir.isDirectory) return@flatMap emptyList()
                FileFolder(place.dir).files(place.depth, 2000).filter { f ->
                    seen.getProperty(f.key) == null && f.size in 1..(if (place.notesOnly) 32L shl 20 else Long.MAX_VALUE) && wanted(f.name, place.notesOnly)
                }.map { it to place }
            }
        }
        if (fresh.isEmpty()) return
        // one pass per kind of place, so the library is read and placed once, however many files came
        for ((notesOnly, group) in fresh.groupBy { it.second.notesOnly }) {
            receive(group.map { it.first.name to it.first.open }, quiet = true, notesOnly = notesOnly)
            for ((f, _) in group) seen.setProperty(f.key, "1")
        }
        withContext(Dispatchers.IO) { runCatching { seenFile.parentFile.mkdirs(); SafeFile.writeProperties(seenFile, seen, "eubooks: files already read for Kindle notes") } }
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
            store.add(f.name, f.open)
        }
        val placed = settleNow()
        val out = if (lines.isEmpty()) listOf("No copies of the waiting books were found in ${folder.label}.")
            else lines + placed + "Looked through ${KindleIntake.plural(all.size, "book")} in ${folder.label}."
        tell(out); out
    }

    private suspend fun <T> work(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock { busy = true; try { block() } finally { busy = false } }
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
