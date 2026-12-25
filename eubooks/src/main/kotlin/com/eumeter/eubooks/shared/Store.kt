package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.BookCarry
import com.eumeter.eubooks.core.KindleParts
import com.eumeter.eubooks.core.BookException
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.BookKind
import com.eumeter.eubooks.core.BookNames
import com.eumeter.eubooks.core.BookState
import com.eumeter.eubooks.core.Fold
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.EpubWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID

/** How a page turns (docs/EUBOOKS.md §3). The curl is the default (Jim, 2026-11-27). */
enum class TurnStyle(val key: String, val label: String) {
    CURL("curl", "Curl"), SLIDE("slide", "Slide"), FADE("fade", "Fade"), NONE("none", "None"), SCROLL("scroll", "Scroll");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: CURL }
}

/** The highlight colours, the Kindle apps' four, in their order. */
enum class Mark(val key: String, val label: String, val argb: Long) {
    YELLOW("yellow", "Yellow", 0xFFF2C94C), BLUE("blue", "Blue", 0xFF5DADE2), PINK("pink", "Pink", 0xFFF178B6), ORANGE("orange", "Orange", 0xFFF2994A);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: YELLOW }
}

/** The order the library stands in. Not the alphabet unless asked: the book being read, or the newest; by title or by author is the person's to choose. */
enum class ShelfOrder(val key: String, val label: String) {
    READ("read", "Last read"), ADDED("added", "Newest"), TITLE("title", "Title"), AUTHOR("author", "Author");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: READ }
}

/** The room between lines and at the sides, in three steps each. */
enum class Leading(val key: String, val label: String, val em: Float) {
    TIGHT("tight", "Close", 1.32f), NORMAL("normal", "Normal", 1.5f), WIDE("wide", "Open", 1.75f);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: NORMAL }
}
enum class Sides(val key: String, val label: String, val times: Float) {
    NARROW("narrow", "Narrow", 0.55f), NORMAL("normal", "Normal", 1f), WIDE("wide", "Wide", 1.7f);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: NORMAL }
}

/**
 * A book in the library: the person's file and what it says of itself. [read] is what the reader opens: the file itself for
 * an EPUB, eubooks' own copy for every other kind (core BookFiles), null until that copy is made. [trouble]: why it can't be.
 */
data class Shelved(val file: File, val id: String, val title: String, val authors: List<String>, val cover: String?,
    val read: File? = file, val trouble: String? = null, val kind: BookKind = BookKind.EPUB,
    /** The PDF its own pages are in: the file itself, or the one found inside a Kindle file. */ val pdf: File? = null,
    /** Where the title shown came from (core BookNames): the book, its contents, its title page, the file's name, the person. */
    val from: com.eumeter.eubooks.core.BookNames.From = com.eumeter.eubooks.core.BookNames.From.BOOK,
    /** The file's own title as it stands there, whatever is shown. */ val said: String = title,
    /** The title and authors as read from the file by eubooks' rules, before anything the person wrote. */ val readTitle: String = title, val readAuthors: List<String> = authors,
    /** A cover the person chose from their own files, kept in eubooks' data. */ val ownCover: File? = null,
    /** Each author as sorted ("Austen, Jane"), as far as the book or eubooks' rules give it. */ val sortAuthors: List<String> = emptyList(),
    /** The series the book's own details name, and its place in it ("2"); empty where it names none. */ val series: String = "", val seriesIndex: String = "")

/** Where a device was in a book. */
data class Place(val book: String, val chapter: Int, val offset: Int, val percent: Int, val at: Long, val device: String, val deviceName: String)

/**
 * EUBOOKS' FILES. The books are the library folder's files, read as they are and
 * never written to. eubooks' own:
 *
 *   <data>/settings.properties     text size, the turn, the last highlight colour, this device's id
 *   <data>/index.properties        each book file's hash, by path + size + time (so it is hashed once)
 *   <data>/books.jsonl             what each book says of itself (title, authors, cover), by hash, so a shelf opens none
 *   <data>/read/<hash>.epub        a PDF, a Kindle book, a text… set as eubooks reads it; made again whenever missing
 *   <data>/notes/<device>.jsonl    highlights, notes, bookmarks: one row each, appended (core/Annotation)
 *   <data>/places/<device>.jsonl   where this device was in each book, appended
 *   <data>/state/<device>.jsonl    what the person said of a book: its title put right, read, its cover (core/BookState)
 *   <data>/covers/<hash>           a cover the person chose from their own files
 *
 * One journal per device, as eusync carries them (docs/EUSUITE.md): another
 * device's journals are read beside this one's and never written.
 */
class Store(private val host: BooksHost, deviceName: String) {
    private val settingsFile = File(host.dataDir, "settings.properties")
    private val settings: Properties = SafeFile.readProperties(settingsFile)

    val deviceId: String = settings.getProperty("device") ?: UUID.randomUUID().toString().take(8).also { set("device", it) }
    val deviceName: String = deviceName

    var turn by mutableStateOf(TurnStyle.of(settings.getProperty("turn")))
        private set
    var textSize by mutableStateOf(settings.getProperty("textSize")?.toFloatOrNull()?.coerceIn(12f, 40f) ?: 19f)
        private set
    var lastMark by mutableStateOf(Mark.of(settings.getProperty("mark")))
        private set
    var sans by mutableStateOf(settings.getProperty("typeface") == "sans")
        private set
    var leading by mutableStateOf(Leading.of(settings.getProperty("leading")))
        private set
    var sides by mutableStateOf(Sides.of(settings.getProperty("sides")))
        private set
    var justify by mutableStateOf(settings.getProperty("justify") != "false")
        private set
    var order by mutableStateOf(ShelfOrder.of(settings.getProperty("order")))
        private set
    /** The three places of a page (back, the bar, on) were shown once, the first time a book was opened; never again. */
    var hinted by mutableStateOf(settings.getProperty("hinted") == "true")
        private set
    fun chooseHinted() { hinted = true; set("hinted", "true") }
    /** How the page is set and what stands round it (View.kt): typeface, weight, paper, what is shown while reading. */
    val view: ReadingView by lazy { ReadingView(this) }
    /** A setting of eubooks' own by its name, for what is kept beside this class (View.kt). */
    fun pref(key: String): String? = settings.getProperty(key)
    fun choose(key: String, value: String) = set(key, value)
    /** Bumped when highlights change, so open pages redraw. */
    var notesVersion by mutableStateOf(0)
        private set

    /**
     * Not empty once the person has been to "Bring your Kindle" (the shelf then stops offering it in words; the gear
     * always has it). Until 2026-12-23 these were five switches, "Where do you read on Kindle?", that only chose which
     * steps were shown; the ways are plain rows now (docs/EUBOOKS.md, "Bring your Kindle, one plain page").
     */
    var kindleWays by mutableStateOf(settings.getProperty("kindleWays").orEmpty().split(',').filter { it.isNotBlank() }.toSet())
        private set
    /**
     * THE PERSON'S LEAVE TO LOOK IN DOWNLOADS for Kindle's files (computer), given with one button on the Kindle page
     * and taken back there. It is acted on only while that page is open, unless [kindleWatch] is on.
     */
    var kindleDownloads by mutableStateOf(settings.getProperty("kindleDownloads") == "true")
        private set
    /**
     * THE ONE STANDING KINDLE SETTING (Settings › Kindle, computer; off unless chosen): Downloads and a connected Kindle
     * e-reader are looked at all the time eubooks is open, not only while "Bring your Kindle" is. Whoever had the old
     * switch "Also look in Downloads" on, or had said they read on an e-reader or in Kindle for PC (eubooks then looked
     * at those all the time), keeps what they had.
     */
    var kindleWatch by mutableStateOf(settings.getProperty("kindleWatch")?.let { it == "true" }
        ?: (settings.getProperty("kindleDownloads") == "true" || kindleWays.any { it == "ereader" || it == "pc" }))
        private set
    /** Which Amazon the person's Kindle books are from (KindleSites), for the address of their notebook page; empty until they say. */
    var kindleSite by mutableStateOf(settings.getProperty("kindleSite").orEmpty())
        private set
    /** Bumped when a book comes into the library, so the shelf reads it again. */
    var libraryVersion by mutableStateOf(0)
        private set

    fun chooseKindleWays(w: Set<String>) { kindleWays = w; set("kindleWays", w.joinToString(",")) }
    fun chooseKindleDownloads(on: Boolean) { kindleDownloads = on; set("kindleDownloads", on.toString()) }
    /** On is the leave for Downloads too: the setting says so. */
    fun chooseKindleWatch(on: Boolean) { kindleWatch = on; set("kindleWatch", on.toString()); if (on) chooseKindleDownloads(true) }
    fun chooseKindleSite(key: String) { kindleSite = key; set("kindleSite", key) }

    fun chooseTurn(t: TurnStyle) { turn = t; set("turn", t.key) }
    fun chooseTextSize(s: Float) { textSize = s.coerceIn(12f, 40f); set("textSize", textSize.toString()) }
    fun chooseMark(m: Mark) { lastMark = m; set("mark", m.key) }

    fun chooseSans(on: Boolean) { sans = on; set("typeface", if (on) "sans" else "serif") }
    fun chooseLeading(l: Leading) { leading = l; set("leading", l.key) }
    fun chooseSides(s: Sides) { sides = s; set("sides", s.key) }
    fun chooseJustify(on: Boolean) { justify = on; set("justify", on.toString()) }
    fun chooseOrder(o: ShelfOrder) { order = o; set("order", o.key) }
    /** The shelf as a list of lines (title, author, how it stands) and not as covers: the person's choice, for a long shelf. */
    var shelfList by mutableStateOf(settings.getProperty("shelfList") == "true")
        private set
    fun chooseShelfList(on: Boolean) { shelfList = on; set("shelfList", on.toString()) }
    /** How large the covers on the shelf are: 0 small, 1 as they were, 2 large. */
    var coverSize by mutableStateOf(settings.getProperty("coverSize")?.toIntOrNull()?.coerceIn(0, 2) ?: 1)
        private set
    fun chooseCoverSize(n: Int) { coverSize = n.coerceIn(0, 2); set("coverSize", coverSize.toString()) }

    private fun set(k: String, v: String) {
        settings.setProperty(k, v)
        runCatching { host.dataDir.mkdirs(); SafeFile.writeProperties(settingsFile, settings, "eubooks settings") }
    }

    // ── the library ─────────────────────────────────────────────────────────

    private val indexFile = File(host.dataDir, "index.properties")
    private val index: Properties = SafeFile.readProperties(indexFile)

    private val lock = Any()
    private val readDir = File(host.dataDir, "read")
    private val factsFile = File(host.dataDir, "books.jsonl")
    private val facts = HashMap<String, JSONObject>().apply {
        runCatching { factsFile.takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().forEach { l -> runCatching { JSONObject(l) }.getOrNull()?.let { put(it.optString("id"), it) } }
    }

    private fun bookFiles(): List<File> {
        host.libraryDir.mkdirs()
        return host.libraryDir.listFiles { f -> f.isFile && !f.name.startsWith(".") && BookFiles.named(f.name) }.orEmpty().toList()
    }

    private fun keyOf(f: File) = "${f.name}|${f.length()}|${f.lastModified()}"
    private var indexChanged = false
    private fun idOf(f: File): String = keyOf(f).let { key ->
        synchronized(lock) { index.getProperty(key) } ?: hashOf(f).also { id -> synchronized(lock) { index.setProperty(key, id); indexChanged = true } }
    }
    private fun keepIndex() = synchronized(lock) { if (indexChanged) { indexChanged = false; runCatching { SafeFile.writeProperties(indexFile, index, "eubooks: book file -> hash") } } }

    /** Every book in the library folder, newest first. Call off the main thread. Those eubooks has not read yet are made ready behind it ([prepareNext]). */
    fun shelf(): List<Shelved> {
        val out = bookFiles().sortedByDescending { it.lastModified() }.map { f -> shelved(f, idOf(f)) }
        keepIndex()
        out.filter { (it.read == null && it.trouble == null) || stale(it.id) }.forEach { wait(it.file, it.id) }
        return out
    }

    private fun shelved(f: File, id: String): Shelved {
        val o = synchronized(lock) { facts[id] }
        val said = stateOf(id)
        val unread = Shelved(f, id, said[BookState.TITLE]?.value?.ifBlank { null } ?: BookFiles.plainName(f.name), emptyList(), null, read = null)
        if (o == null || o.optInt("made") != EpubWriter.MADE) return unread
        val kind = BookKind.entries.firstOrNull { it.name == o.optString("kind") } ?: BookKind.EPUB
        o.optString("trouble").ifEmpty { null }?.let { return unread.copy(trouble = it, kind = kind) }
        val read = if (kind == BookKind.EPUB) f else File(readDir, "$id.epub").takeIf { it.isFile } ?: return unread
        val authors = o.optJSONArray("authors")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        val title = o.optString("title").ifBlank { BookFiles.plainName(f.name) }
        // what the person wrote wins over whatever the file says, now and after any later reading of it
        val myTitle = said[BookState.TITLE]?.value?.trim()?.ifEmpty { null }
        // " " alone: the person said the book names no author
        val myAuthors = said[BookState.AUTHORS]?.value?.takeIf { it.isNotEmpty() }?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }
        val myCover = said[BookState.COVER]?.value?.ifEmpty { null }
        val own = File(coversDir, id).takeIf { myCover == OWN_COVER && it.isFile }
        return Shelved(f, id, myTitle ?: title, myAuthors ?: authors, (myCover?.takeIf { it != OWN_COVER } ?: o.optString("cover")).ifEmpty { null }, read, null, kind,
            pdf = if (kind == BookKind.PDF) f else BookFiles.innerPdf(File(readDir, "$id.epub")).takeIf { it.isFile },
            from = if (myTitle != null) BookNames.From.PERSON else BookNames.From.entries.firstOrNull { it.name == o.optString("from") } ?: BookNames.From.BOOK,
            said = o.optString("said", title), readTitle = title, readAuthors = authors, ownCover = own,
            // the person's own authors are sorted by eubooks' rule; the book's by what was read with them
            sortAuthors = if (myAuthors != null) myAuthors.map { BookNames.author(it).second } else o.optJSONArray("sort")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(),
            series = o.optString("series"), seriesIndex = o.optString("seriesIndex"))
    }

    /** The names and cover were read by an older eubooks' rules: read again, once, behind the shelf ([FACTS]). */
    private fun stale(id: String): Boolean = synchronized(lock) { facts[id] }?.let { it.optInt("made") == EpubWriter.MADE && !it.has("trouble") && it.optInt("facts") != FACTS } == true

    /** What the book says of itself, by eubooks' rules (core BookNames; the cover however the book names it), into [o]. */
    private fun readNames(read: File, f: File, kind: BookKind, o: JSONObject) {
        Epub.open(read).use { b ->
            val n = b.named(f.name)
            // a book made from another kind of file was given its file's name where it had none of its own
            val from = if (kind != BookKind.EPUB && n.from == BookNames.From.BOOK && Fold.key(n.said) == Fold.key(BookNames.fromFile(f.name))) BookNames.From.FILE else n.from
            o.put("title", n.title).put("said", n.said).put("from", from.name).put("authors", JSONArray(n.authors)).put("sort", JSONArray(n.sort))
                .put("cover", b.cover.orEmpty()).put("language", b.language).put("facts", FACTS)
                .put("series", b.series?.name.orEmpty()).put("seriesIndex", b.series?.index.orEmpty())
        }
    }

    /** Reads a book for the first time: what it is, its names, and for every kind but EPUB the copy the reader opens. */
    private fun prepare(f: File, id: String): Shelved = synchronized(making.computeIfAbsent(id) { Any() }) {
        shelved(f, id).takeIf { it.read != null || it.trouble != null }?.let { had ->
            if (!stale(id) || had.read == null) return had
            // ONE READING AGAIN of a book already on the shelf (2026-12-23): its names and cover by today's rules; the book's
            // own copy is not made again, and what the person wrote of it stays theirs
            val again = synchronized(lock) { JSONObject(facts.getValue(id).toString()) }
            runCatching { readNames(had.read, f, had.kind, again) }.onFailure { again.put("facts", FACTS) }
            synchronized(lock) { facts[id] = again; runCatching { SafeFile.writeText(factsFile, facts.values.joinToString("\n", postfix = "\n")) } }
            return shelved(f, id)
        }
        val o = JSONObject().put("id", id).put("made", EpubWriter.MADE)
        try {
            val kind = BookFiles.kind(f); o.put("kind", kind.name)
            val read = if (kind == BookKind.EPUB) f else File(readDir, "$id.epub").also { to ->
                readDir.mkdirs()
                val tmp = File(readDir, "$id.making.epub")
                BookFiles.convert(f, f.name, tmp, host.pdf)
                BookFiles.innerPdf(tmp).takeIf { it.isFile }?.renameTo(BookFiles.innerPdf(to))
                if (!tmp.renameTo(to)) { tmp.copyTo(to, overwrite = true); tmp.delete() }
            }
            readNames(read, f, kind, o)
        } catch (e: BookException) { o.put("trouble", e.message ?: "This book can't be opened."); if (e.keep) o.put("keep", true) }
        catch (e: Exception) { o.put("trouble", "This book can't be opened (${e.message ?: e.javaClass.simpleName}).") }
        catch (e: OutOfMemoryError) { o.put("trouble", "This book is too large for this device's memory.") }
        synchronized(lock) { facts[id] = o; runCatching { SafeFile.writeText(factsFile, facts.values.joinToString("\n", postfix = "\n")) } }
        shelved(f, id)
    }
    private val making = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** The book as the reader can open it, made ready now when it isn't yet. Takes a moment for a long PDF: never on the main thread. */
    fun ready(b: Shelved): Shelved = if ((b.read?.isFile == true && !stale(b.id)) || b.trouble != null) b else prepare(b.file, b.id)

    /** What is still to be made ready, one at a time, quietly. */
    private val waiting = LinkedHashMap<String, File>()
    private var worker: Thread? = null
    /** How many books are being made ready (for one plain line over the shelf). */
    var preparing by mutableStateOf(0)
        private set

    // A PDF opens as its own pages at once and waits for nothing, so it is not counted in the line over the shelf. Its
    // flowing text is still made behind the shelf like any book's copy: its title, authors and cover on the shelf and
    // the placing of Kindle highlights are read from it.
    private fun shownWaiting() = waiting.values.count { !it.name.endsWith(".pdf", ignoreCase = true) }

    private fun wait(f: File, id: String) = synchronized(waiting) {
        waiting.putIfAbsent(id, f); preparing = shownWaiting()
        if (worker?.isAlive != true) worker = Thread({ prepareNext() }, "eubooks-ready").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun prepareNext() {
        var told = 0L
        while (true) {
            val (id, f) = synchronized(waiting) { waiting.entries.firstOrNull()?.let { it.key to it.value } ?: run { worker = null; null } } ?: return
            if (f.isFile) runCatching { prepare(f, id) }
            val left = synchronized(waiting) { waiting.remove(id); preparing = shownWaiting(); waiting.size }
            val now = System.currentTimeMillis()
            if (left == 0 || now - told > 1500) { told = now; libraryVersion++ }
        }
    }

    /** Files put into the library's folder by any program, or brought by eusync: the shelf follows. Costs one look at the folder. */
    fun look() {
        val now = bookFiles().map { keyOf(it) }.toSet()
        val was = seen; seen = now
        if (was != null && was != now) libraryVersion++
        val t = System.currentTimeMillis()
        synchronized(standing) { standing.keys.retainAll(now); now.forEach { standing.putIfAbsent(it, t) } }
    }
    @Volatile private var seen: Set<String>? = null
    /** Since when each file has stood there as it is: one still being copied in is not a book yet. */
    private val standing = HashMap<String, Long>()

    /**
     * The shelf in the person's order. Last read: the book being read first, then everything by when it was
     * last touched (read, or added), so a book just brought in is never at the bottom.
     */
    fun inOrder(books: List<Shelved>, read: Map<String, Place>): List<Shelved> {
        val added = compareByDescending<Shelved> { it.file.lastModified() }
        if (order == ShelfOrder.ADDED) return books.sortedWith(added)
        // by title leaves a leading "The", "A", "An" out; by author is by family name, books with no author named last
        if (order == ShelfOrder.TITLE) return books.sortedWith(compareBy<Shelved> { Fold.key(it.title).replace(Regex("^(the|a|an) "), "") }.then(added))
        if (order == ShelfOrder.AUTHOR) return books.sortedWith(compareBy<Shelved>({ it.authors.isEmpty() }, { Fold.key(it.sortAuthors.firstOrNull() ?: it.authors.firstOrNull().orEmpty()) }, { Fold.key(it.title) }))
        val first = books.filter { it.id in read }.maxByOrNull { read.getValue(it.id).at }
        return listOfNotNull(first) + books.filter { it !== first }.sortedByDescending { maxOf(it.file.lastModified(), read[it.id]?.at ?: 0L) }
    }

    /**
     * Takes a book's file out of the library (the computer's wastebasket where there is one). Its highlights and place stay:
     * the same file added again finds them. While books are kept on all devices, it goes from each of them.
     */
    fun remove(b: Shelved): Boolean = host.discard(b.file).also { done ->
        if (!done) return@also
        readDir.listFiles { f -> f.name.startsWith(b.id) }.orEmpty().forEach { it.delete() }
        if (host.carrying) runCatching { carry().gone(b.id) }
        libraryVersion++
    }

    /**
     * Copies a chosen file into the library as it is (the original stays where it was), whatever kind of book it is.
     * The same book already there (same bytes) is not copied twice. Returns what happened, in words.
     */
    fun add(name: String, open: () -> java.io.InputStream): String = add(name, emptyList(), open)

    /** Among [all] (path or name, and a way to read it), the files a Kindle keeps beside the book at [path]. */
    fun sidesOf(path: String, all: Map<String, () -> java.io.InputStream>): List<Pair<String, () -> java.io.InputStream>> {
        if (listOf(".azw", ".kfx", ".azw8").none { path.endsWith(it, true) }) return emptyList()
        return KindleParts.sides(path, all.keys).mapNotNull { p -> all[p]?.let { p to it } }
    }

    /**
     * A WHOLE FOLDER at once: every book in it and in the folders inside it, each known by what it is; what can't be read
     * is named with why. A Kindle's own folders hold a book in several files (its .azw, .azw.res and .azw.md; a .kfx and
     * its .sdr folder): those go in as one book. Kindle's notes stay the Kindle door's. Returns what happened, a sentence a book.
     */
    fun addFolder(folder: DoorFolder): List<String> {
        val all = folder.files(depth = 8, limit = 20_000)
        val beside = all.associate { it.path to it.open }
        val found = all.filter { BookFiles.named(it.name) && !KindleParts.isSide(it.path) }
        if (found.isEmpty()) return listOf("No books in ${folder.label}: ${BookFiles.WORDS} are taken.")
        return found.map { f -> runCatching { add(f.name, sidesOf(f.path, beside), f.open) }.getOrElse { "${f.name}: ${it.message}" } }
    }

    /**
     * [sides]: the files a Kindle keeps beside this book (core KindleParts: its pictures, its names). With a Kindle KFX
     * book they go into the library as one file with it, so the book is whole there and on every device it is carried to.
     */
    fun add(name: String, sides: List<Pair<String, () -> java.io.InputStream>>, open: () -> java.io.InputStream): String {
        host.libraryDir.mkdirs()
        val given = name.substringAfterLast('/')
        if (KindleParts.isSide(given)) return "$given: ${KindleParts.SIDE}"
        val packed = sides.isNotEmpty() && runCatching { open().use { s -> val h = ByteArray(8); var n = 0; while (n < 8) { val r = s.read(h, n, 8 - n); if (r < 0) break; n += r }; KindleParts.isKfx(h.copyOf(n)) } }.getOrDefault(false)
        val shown = if (packed) given.substringBeforeLast('.') + ".kfx-zip" else given
        if (!BookFiles.named(shown) && BookFiles.KNOWN_NOT.none { shown.endsWith(".$it", true) }) return "$shown isn't a kind of book eubooks knows. It opens ${BookFiles.WORDS}."
        val tmp = File(host.libraryDir, ".${UUID.randomUUID()}.part")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            if (packed) java.security.DigestOutputStream(tmp.outputStream().buffered(), md).use { out -> KindleParts.pack(out, listOf(given to open) + sides) }
            else open().use { input -> tmp.outputStream().use { out -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n); out.write(buf, 0, n) } } }
            val id = hex(md)
            bookFiles().firstOrNull { f -> f.length() == tmp.length() && idOf(f) == id }?.let { return "Already in your library (${it.name})." }
            val kind = try { BookFiles.kind(tmp, shown) } catch (e: BookException) { return "$shown: ${e.message}" }
            // a file without its kind in the name ("book" from a mail): given one, so it is known next time too
            val target = BookCarry.free(host.libraryDir, if (BookFiles.named(shown)) shown else BookFiles.plainName(shown) + "." + kind.ext)
            if (!tmp.renameTo(target)) tmp.copyTo(target)
            // a PDF is long work and goes on behind the shelf; everything else is read now, so a book that can't be opened is said at once
            val b = if (kind == BookKind.PDF) null else prepare(target, idOf(target))
            keepIndex()
            b?.trouble?.let { why ->
                // a file that is no fault of the person's and may open one day stays, said to be unreadable for now (a Kindle KFX book eubooks can't read yet)
                if (synchronized(lock) { facts[id]?.optBoolean("keep") } == true) { libraryVersion++; return "$shown: $why" }
                target.delete(); synchronized(lock) { facts.remove(id) }; return "$shown: $why"
            }
            libraryVersion++
            return "Added ${b?.title ?: BookFiles.plainName(target.name)}."
        } finally { tmp.delete() }
    }

    // ── what the person said of a book ──────────────────────────────────────

    private val stateDir get() = File(host.dataDir, "state")
    private val coversDir get() = File(host.dataDir, "covers")
    @Volatile private var states: Map<String, Map<String, BookState.Row>>? = null
    /** Bumped when something is said of a book, so the shelf and an open page follow. */
    var stateVersion by mutableStateOf(0)
        private set

    private fun allStates(): Map<String, Map<String, BookState.Row>> = states ?: BookState.current(
        stateDir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence().flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).asSequence() }).also { states = it }

    /** How [book] stands by the person's word: the newest row of each thing said, from every device. */
    fun stateOf(book: String): Map<String, BookState.Row> = allStates()[book].orEmpty()

    /** The person's word on a book, kept and carried: [key] and [value] as core BookState names them. */
    fun say(book: String, key: String, value: String) = sayAll(listOf(Triple(book, key, value)))

    /**
     * Several words at once (many books marked read, put in a collection, their names confirmed): written in one go,
     * and what is held in memory is brought up to date with them. Each word used to be written on its own and every
     * journal read again for the next, so two thousand books took two thousand readings of everything said so far.
     */
    private val sayLock = Any()
    fun sayAll(words: List<Triple<String, String, String>>) {
        if (words.isEmpty()) return
        stateDir.mkdirs()
        synchronized(sayLock) {
            val now = HashMap(allStates())
            val mine = HashMap<String, HashMap<String, BookState.Row>>()
            val rows = words.map { (book, key, value) ->
                val of = mine.getOrPut(book) { HashMap(now[book].orEmpty()).also { now[book] = it } }
                BookState.Row(book, key, value, maxOf(System.currentTimeMillis(), (of[key]?.at ?: 0) + 1), deviceId).also { of[key] = it }
            }
            SafeFile.appendLines(File(stateDir, "$deviceId.jsonl"), rows.map { it.toJson() })
            states = now
        }
        stateVersion++; libraryVersion++
    }

    /** Title and authors put right by hand. A field left as eubooks read it is not kept as the person's: a later, better reading still reaches it. */
    fun rename(b: Shelved, title: String, authors: List<String>) {
        val t = title.replace(Regex("\\s+"), " ").trim()
        val a = authors.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        val had = stateOf(b.id)
        val newTitle = if (t.isEmpty() || t == b.readTitle) "" else t
        val newAuthors = if (a == b.readAuthors) "" else a.joinToString("\n").ifEmpty { " " }
        if (newTitle != had[BookState.TITLE]?.value.orEmpty()) say(b.id, BookState.TITLE, newTitle)
        if (newAuthors != had[BookState.AUTHORS]?.value.orEmpty()) say(b.id, BookState.AUTHORS, newAuthors)
    }

    /** A picture inside the book as its cover ([path]); null: the book's own again. */
    fun chooseCover(b: Shelved, path: String?) = say(b.id, BookState.COVER, path.orEmpty())

    /** A picture from the person's own files as the cover. Kept on this device (it is not carried to the others yet). */
    fun chooseOwnCover(b: Shelved, bytes: ByteArray): Boolean {
        if (!Epub.isPicture(bytes) || bytes.size > 24 * 1024 * 1024) return false
        coversDir.mkdirs(); SafeFile.write(File(coversDir, b.id), bytes)
        say(b.id, BookState.COVER, OWN_COVER)
        return true
    }

    /** How a book stands (core Reading): unread, being read, read. [percent]: how far this device is in it, null when never opened. */
    fun stand(book: String, percent: Int?): com.eumeter.eubooks.core.Reading.Stand = com.eumeter.eubooks.core.Reading.stand(stateOf(book), percent)
    /** The person's word: read, or not. The place in the book stays where it is, and no date is made up for it. */
    fun markRead(books: Collection<String>, read: Boolean) = sayAll(books.map { Triple(it, BookState.READ, if (read) "read" else "unread") })
    /** How each of [books] stood as read or unread by the person's word ("" where they never said), to put back ([putRead]). */
    fun readWords(books: Collection<String>): Map<String, String> = books.associateWith { stateOf(it)[BookState.READ]?.value.orEmpty() }
    /** Puts back what [readWords] kept: the Undo of marking many books at once. */
    fun putRead(was: Map<String, String>) = sayAll(was.filter { (book, word) -> stateOf(book)[BookState.READ]?.value.orEmpty() != word }.map { (book, word) -> Triple(book, BookState.READ, word) })

    // ── COLLECTIONS: the person's own shelves ───────────────────────────────
    // A collection is a name; a book can be in several. Both are rows of the same journal as read and unread (core
    // BookState), so eusync carries them as it carries those: the collection under the book-id COLLECTIONS with its own
    // id as the key and its name as the value (an empty name: removed); a book's place in it under the book, key
    // "in:<id>", value "1" (empty: taken out). The newest row stands, on every device.

    /** The collections there are, in the order they were made (their id begins with when). Never by the alphabet. */
    fun collections(): List<Pair<String, String>> = stateOf(BookState.COLLECTIONS).values.filter { it.value.isNotBlank() }.sortedBy { it.key }.map { it.key to it.value }
    fun makeCollection(name: String): String? {
        val n = name.replace(Regex("\\s+"), " ").trim().take(60); if (n.isEmpty()) return null
        collections().firstOrNull { it.second.equals(n, true) }?.let { return it.first }
        val id = java.lang.Long.toString(System.currentTimeMillis(), 36).padStart(9, '0') + UUID.randomUUID().toString().take(4)
        say(BookState.COLLECTIONS, id, n); return id
    }
    fun renameCollection(id: String, name: String) { val n = name.replace(Regex("\\s+"), " ").trim().take(60); if (n.isNotEmpty()) say(BookState.COLLECTIONS, id, n) }
    /** The collection goes; the books in it stay on the shelf. */
    fun removeCollection(id: String) = say(BookState.COLLECTIONS, id, "")
    fun inCollection(book: String, id: String): Boolean = stateOf(book)[BookState.IN + id]?.value == "1"
    fun collect(books: Collection<String>, id: String, on: Boolean) = sayAll(books.filter { inCollection(it, id) != on }.map { Triple(it, BookState.IN + id, if (on) "1" else "") })
    /** Taken off "Go on reading" in one action; reading it again puts it back. */
    fun notReading(book: String) = say(book, BookState.READING, "off")
    /**
     * A book opened for the first time since eubooks tells looking from reading: not being read until a sitting counts
     * (core Reading.counts), however far a look into it goes. A book with a place from before (1 % or more and no word
     * on it) is left as it stands, being read, or every book the person is in the middle of would drop off the shelf's top.
     */
    fun opened(book: String) { if (stateOf(book)[BookState.READING] == null && (myPlace(book)?.percent ?: 0) < 1) say(book, BookState.READING, "off") }
    /** This sitting counted as reading (core Reading.counts): said once, not at every page. */
    fun reading(book: String) { val said = stateOf(book); val on = said[BookState.READING]; val read = said[BookState.READ]
        if (on?.value != "on" || (read != null && read.at > on.at)) say(book, BookState.READING, "on") }

    /** Books whose names eubooks could not take from the book itself, or that name no author: looked at first when Kindle highlights wait. */
    fun poorlyNamed(books: List<Shelved>): Set<String> = books.filter { it.from != BookNames.From.BOOK && it.from != BookNames.From.PERSON || it.authors.isEmpty() }.map { it.id }.toSet()

    // ── kept on all the person's devices, by eusync ─────────────────────────

    private fun carry() = BookCarry(host.carryDir, host.dataDir, deviceId, host.libraryDir, { idOf(it) }, { host.discard(it) })

    var carrying by mutableStateOf(host.carrying)
        private set
    /** How the books stand between the devices, after the last [settle]; null while nothing is carried. */
    var between by mutableStateOf<BookCarry.Standing?>(null)
        private set
    /** The question is asked once; the switch stays in Settings. */
    var carryAnswered by mutableStateOf(settings.getProperty("carryAnswered") == "true")
        private set
    fun chooseCarrying(on: Boolean) { carryAnswered = true; set("carryAnswered", "true"); host.carrying = on; carrying = on; if (!on) between = null }

    /** Gives eusync what is new here and takes in what it brought. Off the main thread; cheap when nothing changed. */
    fun settle() {
        if (!host.carrying) return
        synchronized(settling) {
            look()
            val t = System.currentTimeMillis()
            val still = bookFiles().filter { f -> synchronized(standing) { (standing[keyOf(f)] ?: t) <= t - 8_000 } }
            val s = carry().settle(still, t) { f -> shelved(f, idOf(f)).title }
            keepIndex()
            between = s
            if (s.changed) { states = null; stateVersion++; notesVersion++; libraryVersion++ }
        }
    }
    private val settling = Any()
    /** A book on its way here that the person doesn't want: taken off all devices' lists. */
    fun dropComing(id: String) { runCatching { carry().gone(id) }; settle() }

    private fun hashOf(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return hex(md)
    }

    companion object {
        /** The rules names and covers are read by (core BookNames, Epub.cover). Raised, every book is read again once: names only, never its words. */
        const val FACTS = 3
        const val OWN_COVER = "own"
    }

    private fun hex(md: MessageDigest) = md.digest().take(16).joinToString("") { "%02x".format(it) }

    /** Whether a PDF is read as its own printed pages instead of set as a book. */
    fun printed(book: String): Boolean = settings.getProperty("printed.$book") == "true"
    fun choosePrinted(book: String, on: Boolean) = set("printed.$book", on.toString())

    // ── highlights, notes, bookmarks ────────────────────────────────────────

    private val notesDir get() = File(host.dataDir, "notes")
    private val placesDir get() = File(host.dataDir, "places")

    /** Every device's rows for [book], current (last row of a uid wins, removed ones gone). */
    fun notes(book: String): List<Annotation> {
        val lines = notesDir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence()
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).asSequence() }
            .filter { it.contains(book) }
        return Annotation.current(lines).filter { it.book == book }
    }

    /** Every book's current rows: for the library's search. */
    fun allNotes(): List<Annotation> = Annotation.current(
        notesDir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence()
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).asSequence() }).toList()

    /** Every device's rows for [book] as they stand, the removed ones too (an import must not bring those back). */
    fun rowsWithRemoved(book: String): Map<String, Annotation> {
        val lines = notesDir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().asSequence()
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).asSequence() }
            .filter { it.contains(book) }
        return Annotation.latest(lines).filterValues { it.book == book }
    }

    fun write(a: Annotation) {
        notesDir.mkdirs()
        SafeFile.appendLines(File(notesDir, "$deviceId.jsonl"), listOf(a.copy(updatedAt = System.currentTimeMillis(), writer = deviceId).toJson().toString()))
        notesVersion++
    }

    // ── places ──────────────────────────────────────────────────────────────

    fun savePlace(book: String, chapter: Int, offset: Int, percent: Int) {
        placesDir.mkdirs()
        val o = JSONObject().put("book", book).put("chapter", chapter).put("offset", offset).put("percent", percent)
            .put("at", System.currentTimeMillis()).put("device", deviceId).put("name", deviceName)
        SafeFile.appendLines(File(placesDir, "$deviceId.jsonl"), listOf(o.toString()))
    }

    /** The newest place per device for [book] (this device's included). */
    fun places(book: String): List<Place> =
        placesDir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().mapNotNull { f ->
            // by the time in the line, not its place in the file (core/Places)
            com.eumeter.eubooks.core.Places.newest(runCatching { f.readLines() }.getOrDefault(emptyList()), book)?.let {
                Place(book, it.optInt("chapter"), it.optInt("offset"), it.optInt("percent"), it.optLong("at"), it.optString("device"), it.optString("name"))
            }
        }

    /** Where this device is in every book it has opened. */
    fun myPlaces(): Map<String, Place> =
        com.eumeter.eubooks.core.Places.newestOfEach(runCatching { File(placesDir, "$deviceId.jsonl").readLines() }.getOrDefault(emptyList()))
            .mapValues { (book, o) -> Place(book, o.optInt("chapter"), o.optInt("offset"), o.optInt("percent"), o.optLong("at"), o.optString("device"), o.optString("name")) }

    /**
     * This device's own places file made small when it has grown long: a line
     * was added at every page turned and none ever went, and the whole file is
     * read each time a place is asked for. Only this device's file (another
     * device's is never written here); each book's newest place is kept.
     */
    private fun compactPlaces() {
        runCatching {
            val f = File(placesDir, "$deviceId.jsonl")
            if (!f.isFile) return
            val lines = f.readLines()
            if (lines.size <= com.eumeter.eubooks.core.Places.COMPACT_OVER_LINES) return
            val small = com.eumeter.eubooks.core.Places.compact(lines)
            if (small.size < lines.size) SafeFile.writeText(f, small.joinToString("\n", postfix = "\n"))
        }
    }

    init { compactPlaces() }

    fun myPlace(book: String): Place? = places(book).firstOrNull { it.device == deviceId }

    /** Another device's place, when it differs from this one's (shown plainly; the person chooses: docs/EUBOOKS.md §5½). */
    fun otherPlace(book: String): Place? {
        val all = places(book)
        val mine = all.firstOrNull { it.device == deviceId }
        return all.filter { it.device != deviceId && (mine == null || it.chapter != mine.chapter || kotlin.math.abs(it.offset - mine.offset) > 200) }
            .maxByOrNull { it.at }
    }
}
