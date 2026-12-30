package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.BookMatch
import com.eumeter.eubooks.core.Fact
import com.eumeter.eubooks.core.Keeper
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.KindleSource
import com.eumeter.eubooks.core.Marks
import com.eumeter.eubooks.core.Placement
import com.eumeter.eubooks.core.Refind
import com.eumeter.eubooks.core.TextPrint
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
    /** When its file came, as the shelf was read: asked of the disk once, and not at every letter typed over the shelf (the order is made anew on the drawing thread; seen in a profile). */ val since: Long = file.lastModified(),
    /** [trouble] is the disk's and not the book's: nothing could be written, and it is tried again. */ val waits: Boolean = false,
    /** The series the book's own details name, and its place in it ("2"); empty where it names none. */ val series: String = "", val seriesIndex: String = "",
    /** Its file is not on this device (taken away, not come yet, or changed so that eubooks does not know it): there are highlights of it, and they are listed all the same. */ val missing: Boolean = false)

/** Where a device was in a book. */
data class Place(val book: String, val chapter: Int, val offset: Int, val percent: Int, val at: Long, val device: String, val deviceName: String, /** The words that stand there: by them it is found again when the book's file was changed. */ val words: String = "")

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
 *   <data>/prints.jsonl            each book's text known by a few numbers (core TextPrint), so a changed file of it is known
 *   <data>/drafts.json             a note being typed, per book ([Draft])
 *
 * One journal per device, as eusync carries them (docs/EUSUITE.md): another
 * device's journals are read beside this one's and never written.
 *
 * NOTHING HERE THROWS BECAUSE IT COULD NOT BE WRITTEN: all of it goes through one [Keeper], which holds what the disk
 * refuses, in its order, and says so once ([Board]).
 */
class Store(private val host: BooksHost, private val deviceNameNow: String) {
    /** What lies over every page: the way back, trouble with the disk, long work. */
    val board = Board()
    val keeper = Keeper { why -> if (why != null) { board.troubleSeen = false; board.mended = false } else board.mended = true; board.trouble = why }

    private val settingsFile = File(host.dataDir, "settings.properties")
    /** Started again with an empty library: done before anything is read ([StartAgain]). Why it could not be, or null. */
    private val notAgain: String? = StartAgain.finish(host, settingsFile)
    private val settings: Properties = SafeFile.readProperties(settingsFile)

    /**
     * WHICH DEVICE THIS IS. One writer per journal is what keeps two devices from writing over each other, and a home folder
     * copied onto a second computer brought the first one's name along (the fourth walk). So the name is kept with a mark of
     * the machine it was given on: on a machine that has none, where another has, a new name is given, and what this one
     * wrote as the first stays as the first's. The first start since the mark is asked for gives it to whichever machine
     * that is: no device is made new by the update. A home used from two machines in turn has one name on each. Where the
     * machine's id cannot be read the name stays; where it became another (a system put on anew) this counts as a new device,
     * and all it wrote before is read as ever. The mark is a one-way hash with a word of eubooks' own before it, and stands
     * in this settings file alone: not in the carry folder, an export or a message.
     */
    val deviceId: String = run {
        val had = settings.getProperty("device"); val here = host.machine?.let { m -> "deviceOn." + MessageDigest.getInstance("SHA-256").digest("eubooks $m".toByteArray()).take(6).joinToString("") { "%02x".format(it) } }
        val marks = settings.stringPropertyNames().count { it.startsWith("deviceOn.") }
        // (a machine whose id is another at every start names nothing: after a few of those it is no longer asked)
        val id = when { had == null -> null; here == null || marks == 0 -> had; settings.getProperty(here) == null && marks >= 8 -> had; else -> settings.getProperty(here) } ?: UUID.randomUUID().toString().take(8)
        if (here != null && settings.getProperty(here) != id) set(here, id)
        if (had != id) set("device", id)
        if (had != null && had != id) placesOf(had, id)
        id
    }
    /** Where one was in every book, said by the new name too: the books stand where they stood. */
    private fun placesOf(was: String, now: String) { val dir = File(host.dataDir, "places"); val f = File(dir, "$now.jsonl"); if (f.exists()) return
        val rows = com.eumeter.eubooks.core.Places.newestOfEach(keeper.lines(File(dir, "$was.jsonl"))).values.map { JSONObject(it.toString()).put("device", now).put("name", deviceNameNow).toString() }
        if (rows.isNotEmpty()) keeper.append(f, rows) }
    val deviceName: String = deviceNameNow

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
    /** The keys that choose words were said once in this sitting. */
    var wordKeys = false
    /** Bumped when highlights change, so open pages redraw. */
    var notesVersion by Heard(0)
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
    var libraryVersion by Heard(0)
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
        keeper.properties(settingsFile, settings, "eubooks settings")
    }

    // ── the library ─────────────────────────────────────────────────────────

    private val indexFile = File(host.dataDir, "index.properties")
    private val index: Properties = SafeFile.readProperties(indexFile)

    private val lock = Any()
    private val readDir = File(host.dataDir, "read")
    private val factsFile = File(host.dataDir, "books.jsonl")
    private val facts = HashMap<String, JSONObject>().apply {
        runCatching { factsFile.takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().forEach { l -> runCatching { JSONObject(l) }.getOrNull()?.let { put(it.optString("id"), it) } }
        // (kept by the eubooks before as the book's fault, and it was the disk's: read again)
        values.removeAll { o -> o.optString("trouble").let { t -> DISK.any { t.contains(it, true) } } }
    }
    /** Books that could not be made ready because nothing could be written: why, how often, and when it is tried again. Never kept. */
    private val unwritten = java.util.concurrent.ConcurrentHashMap<String, Triple<String, Int, Long>>()

    private fun bookFiles(): List<File> {
        // (made where there never was one; a library that had books and is not there is on a disk that is away: not made anew in its place)
        if (synchronized(lock) { index.isEmpty }) host.libraryDir.mkdirs()
        return host.libraryDir.listFiles { f -> f.isFile && !f.name.startsWith(".") && BookFiles.named(f.name) }.orEmpty().toList()
    }

    private fun keyOf(f: File) = "${f.name}|${f.length()}|${f.lastModified()}"
    private var indexChanged = false
    private fun idOf(f: File): String = keyOf(f).let { key ->
        synchronized(lock) { index.getProperty(key) } ?: hashOf(f).also { id -> synchronized(lock) { index.setProperty(key, id); indexChanged = true } }
    }
    // (never the keeper asked while [lock] is held: what it writes asks for that lock itself)
    private fun keepIndex() { if (synchronized(lock) { indexChanged.also { indexChanged = false } }) keeper.properties(indexFile, index, "eubooks: book file -> hash") }

    /** Every book in the library folder, newest first. Call off the main thread. Those eubooks has not read yet are made ready behind it ([prepareNext]). */
    fun shelf(): List<Shelved> {
        val all = bookFiles().sortedByDescending { it.lastModified() }.map { f -> f to idOf(f) }
        // a file that was replaced on another device by one that is here too is not a second book: it is named on that one's page ([older])
        val there = all.associate { (f, id) -> id to f }; val old = if (host.carrying) runCatching { carry().all() }.getOrDefault(emptyMap()) else emptyMap()
        fun newer(id: String): String? { var at = id; val been = hashSetOf(id); while (true) { val n = old[at]?.now?.ifEmpty { null } ?: return at.takeIf { it != id && it in there }; if (!been.add(n)) return null; at = n } }
        val hidden = there.keys.mapNotNull { id -> newer(id)?.let { id to it } }.toMap()
        replaced = hidden.map { (id, n) -> there.getValue(id) to n }
        val files = if (hidden.isEmpty()) all else all.filter { it.second !in hidden }
        here = files.asReversed().associate { (f, id) -> id to f }
        statesFresh()
        var out = files.map { (f, id) -> shelved(f, id) }
        keepIndex()
        // a book whose file was changed is still that book: its highlights, its place and what was said of it are found again
        if (runCatching { knit(out) }.getOrDefault(false)) out = files.map { (f, id) -> shelved(f, id) }
        out.filter { (it.read == null && (it.trouble == null || again(it.id))) || stale(it.id) || (it.read != null && !printed0(it.id)) }.forEach { wait(it.file, it.id) }
        return out
    }

    private fun shelved(f: File, id: String): Shelved {
        val o = synchronized(lock) { facts[id] }
        val said = stateOf(id)
        val unread = Shelved(f, id, said[BookState.TITLE]?.value?.ifBlank { null } ?: BookFiles.plainName(f.name), emptyList(), null, read = null)
        if (o == null || o.optInt("made") != EpubWriter.MADE) return unwritten[id]?.let { (why, _, _) -> unread.copy(trouble = "It can't be made ready: $why. eubooks tries again by itself.", waits = true) } ?: unread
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
        val own = if (myCover == OWN_COVER) idsOf(id).map { File(coversDir, it) }.firstOrNull { it.isFile } else null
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
        shelved(f, id).takeIf { it.read != null || it.trouble != null && !it.waits }?.let { had ->
            if (!stale(id) || had.read == null) return had
            // ONE READING AGAIN of a book already on the shelf (2026-12-23): its names and cover by today's rules; the book's
            // own copy is not made again, and what the person wrote of it stays theirs
            val again = synchronized(lock) { JSONObject(facts.getValue(id).toString()) }
            runCatching { readNames(had.read, f, had.kind, again) }.onFailure { again.put("facts", FACTS) }
            synchronized(lock) { facts[id] = again }; keepFacts()
            return shelved(f, id)
        }
        val o = JSONObject().put("id", id).put("made", EpubWriter.MADE)
        // NOTHING COULD BE WRITTEN: that is no fault of the book's, and is never kept as one. It is tried again, later each time
        fun later(e: Exception): Shelved { val n = (unwritten[id]?.second ?: 0) + 1; unwritten[id] = Triple(Keeper.why(e), n, System.currentTimeMillis() + minOf(1_800_000L, 30_000L shl minOf(n - 1, 6))); return shelved(f, id) }
        try {
            val kind = BookFiles.kind(f); o.put("kind", kind.name)
            val read = if (kind == BookKind.EPUB) f else File(readDir, "$id.epub").also { to ->
                val tmp = File(readDir, "$id.making.epub")
                // (asked before the long work of a large book, which would be for nothing)
                com.eumeter.eubooks.core.cantWrite { readDir.mkdirs(); tmp.writeText("") }
                BookFiles.convert(f, f.name, tmp, host.pdf)
                BookFiles.innerPdf(tmp).takeIf { it.isFile }?.renameTo(BookFiles.innerPdf(to))
                if (!tmp.renameTo(to)) { com.eumeter.eubooks.core.cantWrite { tmp.copyTo(to, overwrite = true) }; tmp.delete() }
            }
            readNames(read, f, kind, o)
        } catch (e: com.eumeter.eubooks.core.CantWrite) { return@synchronized later(e) }
        catch (e: BookException) { o.put("trouble", e.message ?: "This book can't be opened."); if (e.keep) o.put("keep", true) }
        catch (e: Exception) { o.put("trouble", "This book can't be opened (${e.message ?: e.javaClass.simpleName}).") }
        catch (e: OutOfMemoryError) { o.put("trouble", "This book is too large for this device's memory.") }
        // (nor is a file that went away while it was read, with its disk)
        if (o.has("trouble") && !f.canRead()) return@synchronized unread(f, id)
        unwritten.remove(id)
        synchronized(lock) { facts[id] = o }; keepFacts()
        shelved(f, id)
    }
    private fun unread(f: File, id: String) = Shelved(f, id, BookFiles.plainName(f.name), emptyList(), null, read = null)
    /** One that nothing could be written for, whose time to be tried again has come. */
    private fun again(id: String) = unwritten[id]?.let { it.third <= System.currentTimeMillis() } == true
    private fun keepFacts() = keeper.text(factsFile) { synchronized(lock) { facts.values.joinToString("\n", postfix = "\n") } }
    private val making = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** The book as the reader can open it, made ready now when it isn't yet. Takes a moment for a long PDF: never on the main thread. */
    fun ready(b: Shelved): Shelved = if ((b.read?.isFile == true && !stale(b.id)) || b.trouble != null && !b.waits) b else prepare(b.file, b.id)

    /** What is still to be made ready, one at a time, quietly. */
    private val waiting = LinkedHashMap<String, File>()
    private var worker: Thread? = null
    /** How many books are being made ready (for one plain line over the shelf). */
    var preparing by Heard(0)
        private set

    private fun wait(f: File, id: String) = synchronized(waiting) {
        waiting.putIfAbsent(id, f); preparing = waiting.size
        if (worker?.isAlive != true) worker = Thread({ prepareNext() }, "eubooks-ready").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun prepareNext() {
        var told = 0L
        while (true) {
            val (id, f) = synchronized(waiting) { waiting.entries.firstOrNull()?.let { it.key to it.value } ?: run { worker = null; null } } ?: return
            if (f.isFile) runCatching { prepare(f, id).let { b -> if (b.read != null) printOf(b) } }
            val left = synchronized(waiting) { waiting.remove(id); preparing = waiting.size; waiting.size }
            val now = System.currentTimeMillis()
            if (left == 0 || now - told > 1500) { told = now; libraryVersion++ }
        }
    }

    /** Files put into the library's folder by any program, or brought by eusync: the shelf follows. Costs one look at the folder. */
    fun look() {
        val files = bookFiles().associateBy { keyOf(it) }; val now = files.keys
        val was = seen; seen = now
        if (was != null && was != now || unwritten.keys.any(::again)) libraryVersion++
        (gone() || host.carrying && between?.away == true).let { if (it != away) away = it }
        val t = System.currentTimeMillis()
        synchronized(standing) { standing.keys.retainAll(now); files.forEach { (k, f) ->
            // (one last written a minute ago or more stands since then: taken for just come at every start of eubooks, the whole
            // library was said to be on its way here, and a book taken away on another device meanwhile was sent back to it)
            standing.putIfAbsent(k, f.lastModified().takeIf { it in 1..t - 60_000 } ?: t) } }
    }
    @Volatile private var seen: Set<String>? = null
    /** Since when each file has stood there as it is: one still being copied in is not a book yet. */
    private val standing = HashMap<String, Long>()

    /**
     * The shelf in the person's order. Last read: the book being read first, then everything by when it was
     * last touched (read, or added), so a book just brought in is never at the bottom.
     */
    fun inOrder(books: List<Shelved>, read: Map<String, Place>): List<Shelved> {
        val added = compareByDescending<Shelved> { it.since }
        if (order == ShelfOrder.ADDED) return books.sortedWith(added)
        // by title leaves a leading "The", "A", "An" out; by author is by family name, books with no author named last
        if (order == ShelfOrder.TITLE) return books.sortedWith(compareBy<Shelved> { Fold.key(it.title).replace(Regex("^(the|a|an) "), "") }.then(added))
        if (order == ShelfOrder.AUTHOR) return books.sortedWith(compareBy<Shelved>({ it.authors.isEmpty() }, { Fold.key(it.sortAuthors.firstOrNull() ?: it.authors.firstOrNull().orEmpty()) }, { Fold.key(it.title) }))
        val first = books.filter { it.id in read }.maxByOrNull { read.getValue(it.id).at }
        return listOfNotNull(first) + books.filter { it !== first }.sortedByDescending { maxOf(it.since, read[it.id]?.at ?: 0L) }
    }

    /**
     * Takes a book's file out of the library (the computer's wastebasket where there is one). Its highlights and place stay:
     * the same file added again finds them. While books are kept on all devices, it goes from each of them.
     */
    fun remove(b: Shelved): Boolean = synchronized(settling) { host.discard(b.file).also { done ->
        if (!done) return@also
        // the same file lay in the library twice: one of the two goes, and the book is here still
        if (bookFiles().any { idOf(it) == b.id }) { libraryVersion++; return@also }
        val ids = if (host.carrying) runCatching { carry().gone(b.id) }.getOrDefault(setOf(b.id)) else setOf(b.id)
        // (the older files of it that lie here go with it: they are this book too)
        if (ids.size > 1) for (f in bookFiles()) if (idOf(f) in ids) host.discard(f)
        readDir.listFiles { f -> ids.any { f.name.startsWith(it) } }.orEmpty().forEach { it.delete() }
        libraryVersion++
    } }
    /** The files that lie in the library and were replaced by another of the same book: each with the id of that one. */
    private var replaced by Heard<List<Pair<File, String>>>(emptyList())
    fun older(book: String): List<File> = replaced.filter { it.second == book }.map { it.first }
    /** An older file of a book, off this device alone: it was replaced already. */
    fun removeOlder(f: File): Boolean = host.discard(f).also { if (it) libraryVersion++ }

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
        // the whole folder, however many files and however deep (64 folders down only stops a folder that leads back into itself)
        val all = folder.files(depth = 64, limit = Int.MAX_VALUE)
        val beside = all.associate { it.path to it.open }
        val found = all.filter { BookFiles.named(it.name) && !KindleParts.isSide(it.path) }
        if (found.isEmpty()) return listOf("No books in ${folder.label}: ${BookFiles.WORDS} are taken.")
        return found.map { f -> runCatching { add(f.name, sidesOf(f.path, beside), f.open) }.getOrElse { notAdded(f.name, it) } }
    }

    /**
     * [sides]: the files a Kindle keeps beside this book (core KindleParts: its pictures, its names). With a Kindle KFX
     * book they go into the library as one file with it, so the book is whole there and on every device it is carried to.
     */
    fun add(name: String, sides: List<Pair<String, () -> java.io.InputStream>>, open: () -> java.io.InputStream): String {
        // THE LIBRARY'S FOLDER IS AWAY (its disk): it is not made anew in that place for one book, or the whole library would
        // be fetched into it from the other devices. A folder that is there takes a book, whatever was done in it by hand
        if (!emptyMeant && (gone() || between?.let { it.away && !it.emptied } == true && bookFiles().isEmpty())) { away = true; libraryVersion++; return "$name was not added: your library's folder is away just now (${host.libraryDir.path}). Add it again when its disk is there, or press Bring my books here again on the shelf." }
        host.libraryDir.mkdirs()
        val given = name.substringAfterLast('/')
        if (KindleParts.isSide(given)) return "$given: ${KindleParts.SIDE}"
        val packed = sides.isNotEmpty() && runCatching { open().use { s -> val h = ByteArray(8); var n = 0; while (n < 8) { val r = s.read(h, n, 8 - n); if (r < 0) break; n += r }; KindleParts.isKfx(h.copyOf(n)) } }.getOrDefault(false)
        val shown = if (packed) given.substringBeforeLast('.') + ".kfx-zip" else given
        if (!BookFiles.named(shown) && BookFiles.KNOWN_NOT.none { shown.endsWith(".$it", true) }) return "$shown isn't a kind of book eubooks knows. It opens ${BookFiles.WORDS}."
        val tmp = File(host.libraryDir, ".${UUID.randomUUID()}.part")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            if (packed) java.security.DigestOutputStream(com.eumeter.eubooks.core.cantWrite { com.eumeter.eubooks.core.Outward(tmp.outputStream()) }.buffered(), md).use { out -> KindleParts.pack(out, listOf(given to open) + sides) }
            else open().use { input -> com.eumeter.eubooks.core.cantWrite { com.eumeter.eubooks.core.Outward(tmp.outputStream()) }.use { out -> val buf = ByteArray(1 shl 16); while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n); out.write(buf, 0, n) } } }
            val id = hex(md)
            fun given(f: File) { if (host.carrying) runCatching { carry().added(id, f, BookFiles.plainName(f.name)) } }
            // (one that was replaced by another file, or was being taken off just now, is on the shelf again: the person gave it)
            bookFiles().firstOrNull { f -> f.length() == tmp.length() && idOf(f) == id }?.let { given(it); if (id !in here) { libraryVersion++; return "On your shelf again (${it.name})." }; return "Already in your library (${it.name})." }
            val kind = try { BookFiles.kind(tmp, shown) } catch (e: BookException) { return "$shown: ${e.message}" }
            // a file without its kind in the name ("book" from a mail): given one, so it is known next time too
            val target = BookCarry.free(host.libraryDir, if (BookFiles.named(shown)) shown else BookFiles.plainName(shown) + "." + kind.ext)
            if (!tmp.renameTo(target)) com.eumeter.eubooks.core.cantWrite { tmp.copyTo(target) }
            // a PDF is long work and goes on behind the shelf; everything else is read now, so a book that can't be opened is said at once
            val b = if (kind == BookKind.PDF) null else prepare(target, idOf(target))
            here = here + (id to target)
            keepIndex()
            if (b?.waits == true) { given(target); libraryVersion++; return "Added ${BookFiles.plainName(target.name)}. ${b.trouble}" }
            b?.trouble?.let { why ->
                // a file that is no fault of the person's and may open one day stays, said to be unreadable for now (a Kindle KFX book eubooks can't read yet)
                if (synchronized(lock) { facts[id]?.optBoolean("keep") } == true) { libraryVersion++; return "$shown: $why" }
                target.delete(); synchronized(lock) { facts.remove(id) }; return "$shown: $why"
            }
            given(target)
            libraryVersion++
            return "Added ${b?.title ?: BookFiles.plainName(target.name)}."
        } finally { tmp.delete() }
    }

    // ── what the person said of a book ──────────────────────────────────────

    private val stateDir get() = File(host.dataDir, "state")
    private val coversDir get() = File(host.dataDir, "covers")
    @Volatile private var states: Map<String, Map<String, BookState.Row>>? = null
    @Volatile private var statesAt = ""
    /** What another window of eubooks, or eusync, wrote there is read before the shelf is. */
    private fun statesFresh() { val now = stampOf(stateDir); if (now != statesAt) { states = null; ties = null; statesAt = now } }
    private fun journalsIn(dir: File, own: Boolean = true): List<File> =
        (dir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().toList() + if (own) listOf(File(dir, "$deviceId.jsonl")) else emptyList()).distinct()
    private fun stampOf(dir: File) = dir.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }.joinToString(";") { "${it.name}|${it.length()}|${it.lastModified()}" }
    /** Bumped when something is said of a book, so the shelf and an open page follow. */
    var stateVersion by Heard(0)
        private set

    private fun allStates(): Map<String, Map<String, BookState.Row>> = states ?: BookState.current(
        journalsIn(stateDir).asSequence().flatMap { f -> keeper.lines(f).asSequence() }).also { states = it }

    /** How [book] stands by the person's word: the newest row of each thing said, from every device; of an earlier file of the same book too. */
    fun stateOf(book: String): Map<String, BookState.Row> {
        val all = allStates(); val ids = idsOf(book)
        if (ids.size < 2) return all[book].orEmpty()
        val out = HashMap<String, BookState.Row>()
        for (id in ids) for ((k, r) in all[id].orEmpty()) { val had = out[k]; if (had == null || r.at > had.at || r.at == had.at && r.device >= had.device) out[k] = r }
        return out
    }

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
        synchronized(sayLock) {
            val now = HashMap(allStates())
            val mine = HashMap<String, HashMap<String, BookState.Row>>()
            val rows = words.map { (book, key, value) ->
                val of = mine.getOrPut(book) { HashMap(now[book].orEmpty()).also { now[book] = it } }
                BookState.Row(book, key, value, maxOf(clock(), (stateOf(book)[key]?.at ?: 0) + 1, (of[key]?.at ?: 0) + 1), deviceId).also { of[key] = it }
            }
            states = now
            if (words.any { it.second.startsWith(BookState.FOUND) || it.second.startsWith(BookState.IS) }) ties = null
            keeper.append(File(stateDir, "$deviceId.jsonl"), rows.map { it.toJson() })
            statesAt = stampOf(stateDir)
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
        keeper.whole(File(coversDir, b.id)) { bytes }
        say(b.id, BookState.COVER, OWN_COVER)
        return true
    }

    /** How a book stands (core Reading): unread, being read, read. [percent]: how far this device is in it, null when never opened. */
    fun stand(book: String, place: Place?): com.eumeter.eubooks.core.Reading.Stand = com.eumeter.eubooks.core.Reading.stand(stateOf(book), place?.percent, place?.at)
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

    /** Books whose names eubooks could not take from the book itself, or that name no author: looked at first when Kindle highlights wait. */
    fun poorlyNamed(books: List<Shelved>): Set<String> = books.filter { it.from != BookNames.From.BOOK && it.from != BookNames.From.PERSON || it.authors.isEmpty() }.map { it.id }.toSet()

    // ── kept on all the person's devices, by eusync ─────────────────────────

    private fun carry() = BookCarry(host.carryDir, host.dataDir, deviceId, host.libraryDir, { idOf(it) }, { host.discard(it) }, { f, l -> keeper.append(f, l) },
        // (asked in the middle of a settling: what the other devices just said of the two is read first)
        { id, among -> if (!onceHere(id)) null else (statesFresh().let { idsOf(id) } - id).filter { it in among }.maxByOrNull { here[it]?.lastModified() ?: 0L } }, ::weighing, pref(StartAgain.START).orEmpty())

    /** [id]'s file stood in this library once, whether it does now or not. */
    private fun onceHere(id: String) = synchronized(lock) { index.containsValue(id) }
    /**
     * A file that was here and is not may have been replaced by one that is: which that is, is found out of the books'
     * words ([knit]), a moment after they are read, or the person is asked. Until then it is not brought back from another
     * device, or the old file and the new one would stand here as two books.
     */
    private fun weighing(id: String): Boolean {
        // (with no file here at all, none can have taken its place)
        if (noFiles || !onceHere(id)) return false
        if (asks.any { it.first.id == id }) return true
        val now = here.keys
        if (weighed.first == now && id in weighed.second) return false
        synchronized(toWeigh) { if (toWeigh.add(id)) libraryVersion++ }
        return true
    }
    private val toWeigh = HashSet<String>()
    @Volatile private var noFiles = false
    /** Those that [knit] has looked for among these files. */
    @Volatile private var weighed: Pair<Set<String>, Set<String>> = emptySet<String>() to emptySet()

    var carrying by mutableStateOf(host.carrying)
        private set
    /** How the books stand between the devices, after the last [settle]; null while nothing is carried. */
    var between by Heard<BookCarry.Standing?>(null)
        private set
    /** The question is asked once; the switch stays in Settings. */
    var carryAnswered by mutableStateOf(settings.getProperty("carryAnswered") == "true")
        private set
    fun chooseCarrying(on: Boolean) { carryAnswered = true; set("carryAnswered", "true"); host.carrying = on; carrying = on; if (!on) between = null }

    /** Gives eusync what is new here and takes in what it brought. Off the main thread; cheap when nothing changed. */
    fun settle() {
        if (!host.carrying) return
        synchronized(settling) {
            if (keeper.closed || StartAgain.due(settings)) return
            // (eubooks was started again on another device: this one gives and takes nothing until it has too)
            if (StartAgain.behind(host, this)) { if (!againDue) againDue = true; return }
            look()
            val t = System.currentTimeMillis()
            val files = bookFiles(); noFiles = files.isEmpty(); val still = files.filter { f -> synchronized(standing) { (standing[keyOf(f)] ?: t) <= t - 8_000 } }
            val s = carry().settle(still, t, files.isEmpty(), emptyMeant) { f -> shelved(f, idOf(f)).title }
            if (files.isNotEmpty()) emptyMeant = false
            keepIndex()
            // (a file that is now another's older one, or was: the shelf follows)
            if (s.replaced != between?.replaced.orEmpty()) libraryVersion++
            between = s; away = s.away || gone()
            if (s.left.isNotEmpty()) board.word = (if (s.left.size == 1) "“${s.left[0]}” was" else "${s.left.size} books were") + " taken off on another device, and so here too. " + (if (s.left.size == 1) "Its" else "Their") + " highlights stay."
            if (s.changed) { states = null; ties = null; put(synchronized(notesLock) { fresh().toJoin() }); tellOlder(); stateVersion++; notesVersion++; libraryVersion++ }
        }
    }
    private val settling = Any()

    /** eubooks was started again with an empty library on another device, and this one is to be: done as soon as no book is open ([BooksApp]). */
    var againDue by Heard(false)
        private set
    /**
     * This store ends: eubooks starts again with an empty library, on every device while books are carried, else on this
     * one alone ([Shelves] makes the next). False where that cannot be now, which is said. What it holds in memory is written no more.
     */
    internal fun close(elsewhere: Boolean): Boolean = synchronized(settling) {
        if (keeper.closed) return false
        if (gone() || between?.let { it.away && !it.emptied } == true) { board.word = "Your library's folder is away just now (${host.libraryDir.path}). Start again when its disk is there."; return false }
        keepAll()
        val start = if (!host.carrying) "" else if (elsewhere) com.eumeter.common.FreshStart.newest(host.carryDir) else com.eumeter.common.FreshStart.name(host.carryDir, pref(StartAgain.START).orEmpty())
        try { StartAgain.ask(settingsFile, start) } catch (e: Exception) { board.word = "It could not be started again: ${Keeper.why(e)}. Nothing was changed."; return false }
        keeper.closed = true; true
    }
    /** The library is empty because the person emptied it: what stands on their other devices is brought here again. */
    @Volatile private var emptyMeant = false
    fun bringAll() { emptyMeant = true; host.libraryDir.mkdirs(); away = false; settle(); libraryVersion++ }
    /** The folder that had books is not there. */
    private fun gone() = !host.libraryDir.isDirectory && synchronized(lock) { !index.isEmpty }
    /** The library's folder is away, or is empty, or is another one than the books stood in: said on the shelf and in Settings, and nothing is concluded from it. */
    var away by Heard(false)
        private set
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
        /** What stands in a verdict that was the disk's and not the book's (before 2026-12-26 it was kept as the book's). */
        private val DISK = listOf(".making.epub", "No space left", "Permission denied", "Read-only file system", "Disk quota", "ENOSPC", "EACCES", "EROFS")
        /** Since when this program runs: a half copied file older than that is nobody's. */
        private val BEGAN = System.currentTimeMillis()
        /** Two devices' clocks may differ by this much and what they say is still taken for the same time. */
        const val CLOCKS_APART = 60 * 60_000L
    }

    private fun hex(md: MessageDigest) = md.digest().take(16).joinToString("") { "%02x".format(it) }

    // ── highlights, notes, bookmarks ────────────────────────────────────────
    // WHO SAID WHAT (docs/EUBOOKS.md): how each stands is worked out of every device's rows (core Marks). Everything that
    // changes one says the ONE fact it changes and nothing else, later than all this device had seen of that highlight
    // ([put], the only way), whatever copy of it the screen that asks holds.

    private val notesDir get() = File(host.dataDir, "notes")
    private val placesDir get() = File(host.dataDir, "places")
    /** The clock; a test puts its own in. */
    internal var clock: () -> Long = System::currentTimeMillis

    private val notesLock = Any()
    private val marks = Marks()
    private var marksAt: String? = null
    /** Every row there is, read once and again when a journal was changed by anyone but this window. Call inside [notesLock]. */
    private fun fresh(): Marks {
        val now = stampOf(notesDir)
        if (now != marksAt) { marks.clear(); for (f in journalsIn(notesDir)) keeper.lines(f).forEach { l -> Annotation.parse(l)?.let(marks::add) }; marksAt = now }
        return marks
    }

    /** The highlights, notes and bookmarks of [book] as they stand, those made in an earlier file of it too (their places are that file's: [within] finds them in this one). */
    fun notes(book: String): List<Annotation> {
        val ids = idsOf(book)
        val all = synchronized(notesLock) { fresh().let { m -> ids.flatMap { m.ofBook(it) } } }.filter { !it.deleted }
        if (ids.size < 2) return all
        // the same Kindle highlight brought into both files (on two devices): once, and the one the person wrote on where only one was
        val twice = all.filter { KindleSource.isKindle(it.source) && '-' !in it.uid }.groupBy { it.kind.name + it.kindleLocation + Fold.key(it.quote).take(48) }.values.filter { l -> l.size > 1 && l.map { it.book }.distinct().size > 1 }
            .flatMap { l -> val best = l.maxBy { it.own.size + if (it.note.isNotBlank()) 1 else 0 }; l.filter { it !== best && (it.note.isBlank() || best.note.contains(it.note)) } }.toHashSet()
        return if (twice.isEmpty()) all else all.filter { it !in twice }
    }

    /** Every book's current rows: for the library's search and the list of all of them. */
    fun allNotes(): List<Annotation> = synchronized(notesLock) { fresh().all().values.filter { !it.deleted } }

    /** The rows of [book] as they stand, the removed ones too (an import must not bring those back). */
    fun rowsWithRemoved(book: String): Map<String, Annotation> = synchronized(notesLock) { fresh().ofBook(book).associateBy { it.uid } }

    /** One highlight as it stands now; null when there is none of that id. */
    fun mark(uid: String): Annotation? = synchronized(notesLock) { fresh().state(uid) }

    /**
     * THE ONLY WAY A ROW IS WRITTEN. Each is said after everything this device has seen of that highlight, whichever
     * clock that was said by: a device whose clock is ahead wins nothing against what the person did knowing it.
     */
    fun put(rows: List<Annotation>) {
        if (rows.isEmpty()) return
        synchronized(notesLock) {
            val m = fresh(); val t = clock()
            val said = rows.map { a -> a.copy(updatedAt = maxOf(t, m.lastAt(a.uid) + 1), writer = deviceId).also(m::add) }
            keeper.append(File(notesDir, "$deviceId.jsonl"), said.map { it.toJson().toString() })
            marksAt = stampOf(notesDir)
        }
        notesVersion++
    }

    /** A new one, whole; of one that stands already, whatever is different in [a] is said (a test's and an importer's way: the screens say one fact). */
    fun write(a: Annotation) {
        val had = mark(a.uid)
        if (had == null) { put(listOf(a.copy(says = buildSet { add(Fact.PLACE); if (a.colour.isNotEmpty()) add(Fact.COLOUR); if (a.note.isNotBlank()) add(Fact.NOTE); if (a.deleted) add(Fact.GONE) }))); return }
        val says = buildSet { if (a.colour != had.colour) add(Fact.COLOUR); if (a.note.trim() != had.note.trim()) add(Fact.NOTE); if (a.anchor != had.anchor || a.placement != had.placement) add(Fact.PLACE); if (a.deleted != had.deleted) add(Fact.GONE) }
        if (says.isNotEmpty()) put(listOf(a.copy(says = says, by = "", over = a.heads.ifEmpty { had.heads })))
    }

    /**
     * A highlight that stands only for a note that came after its removal ([Annotation.rescued]) is KEPT by whatever the
     * person does with it: a colour, its place, its note, also an emptied one. It went with the note until now.
     */
    private fun kept(now: Annotation, says: Set<Fact>): Set<Fact> = if (now.rescued) says + Fact.GONE else says

    /** [change] said of each of [uids] as it stands now, naming [says]. */
    private fun say(uids: Collection<String>, vararg says: Fact, change: (Annotation) -> Annotation?) {
        val now = synchronized(notesLock) { fresh().let { m -> uids.mapNotNull { m.state(it) } } }
        put(now.mapNotNull { a -> change(a)?.copy(says = kept(a, says.toSet()), by = "", over = a.heads) })
    }

    fun colour(list: List<Annotation>, m: Mark, tell: String? = null) {
        val was = synchronized(notesLock) { fresh().let { m -> list.mapNotNull { m.state(it.uid) } } }
        say(was.map { it.uid }, Fact.COLOUR) { it.copy(colour = m.key) }
        if (tell != null) board.offer(Undoable(tell, 15_000) { val by = was.associate { it.uid to it.colour }; many(was.size, "Putting the colours back") { say(by.keys, Fact.COLOUR) { a -> a.takeIf { it.colour == m.key }?.copy(colour = by.getValue(a.uid)) } } })
    }

    /** The person's note on [a]. It takes the place of the notes that stood when its box was opened ([over]); one that came from another device since is kept with it. */
    fun note(a: Annotation, text: String, over: List<String> = a.heads) {
        val now = mark(a.uid) ?: return
        put(listOf(now.copy(note = text.trim(), says = kept(now, setOf(Fact.NOTE)), by = "", over = over)))
    }

    /** The place the person gave it by hand in the file [file]; its own words and where it came from stay with it. */
    fun place(a: Annotation, anchor: Anchor, file: String, colour: String = "") {
        val was = mark(a.uid) ?: return
        put(listOf(was.copy(anchor = anchor, placement = Placement.PLACED, file = file.takeIf { it != was.book }.orEmpty(), colour = was.colour.ifEmpty { colour }, over = was.heads, by = "",
            says = kept(was, if (was.colour.isEmpty() && colour.isNotEmpty()) setOf(Fact.PLACE, Fact.COLOUR) else setOf(Fact.PLACE)))))
        board.offer(Undoable("The highlight is placed here", 15_000) { say(listOf(a.uid), Fact.PLACE) { it.copy(anchor = was.anchor, placement = was.placement, score = was.score, endGuessed = was.endGuessed, file = was.file) } })
    }
    /** "It is in the right place." [file]: the book's file whose text [a] is shown in, when its place was found there ([within]): that is the place meant. */
    fun settleMark(a: Annotation, file: String? = null) = say(listOf(a.uid), Fact.PLACE) { now ->
        if (file == null || a.anchor == null || a.anchor == now.anchor) now.copy(placement = Placement.PLACED)
        else now.copy(anchor = a.anchor, placement = Placement.PLACED, file = file.takeIf { it != now.book }.orEmpty()) }

    /** The notes the person has had before them on [a], as the page holds it: those it shows, and any written here. One that came from another device since is not among them. */
    private fun shown(a: Annotation, now: List<String> = mark(a.uid)?.heads.orEmpty()): List<String> = (a.heads + now.filter { it.split('.').getOrNull(1) == deviceId }).distinct()

    /** Removed, with the way back ([Board]) that stays when the book is left. It takes the notes that were shown with it, and no other. */
    fun removeMarks(list: List<Annotation>, words: String) {
        if (list.isEmpty()) return
        val uids = list.map { it.uid }
        // (asked for all of them at once: thousands go in one go)
        val now = synchronized(notesLock) { fresh().let { m -> list.mapNotNull { a -> m.state(a.uid)?.let { a to it } } } }
        put(now.map { (a, n) -> n.copy(deleted = true, says = setOf(Fact.GONE), by = "", over = shown(a, n.heads)) })
        board.offer(Undoable(words, if (list.size > 1) 15_000 else 9_000) { many(uids.size, "Putting them back") {
            // (one that became a part of a longer highlight on another device meanwhile is there, in that one)
            say(uids, Fact.GONE) { a -> a.takeIf { !(it.into.isNotEmpty() && mark(it.into)?.deleted == false) }?.copy(deleted = false, into = "") } } })
    }

    /**
     * A new highlight [a], which [joined] become one with: they go into it, their notes are in it, and one from Kindle
     * gives it its date, its location and that it is from Kindle. The way back is offered.
     */
    fun make(a: Annotation, joined: List<Annotation> = emptyList(), merged: String = a.note, /** The notes of [joined] that were shown (when the note's box was opened): one that came since goes on to the new highlight. */ over: List<String> = joined.flatMap(::shown)) {
        val from = joined.mapNotNull { mark(it.uid) }
        val seen = over.toHashSet(); val notes = from.map { it.note }
        val k = from.firstOrNull { KindleSource.isKindle(it.source) }
        val ends = from.filter { KindleSource.isKindle(it.source) }.flatMap { it.kindleLocation.split('-') }.mapNotNull { it.trim().toIntOrNull() }
        val one = if (k == null) a else a.copy(source = k.source, made = k.made, madeAt = k.madeAt, kindlePage = k.kindlePage,
            kindleLocation = if (ends.isEmpty()) k.kindleLocation else if (ends.min() == ends.max()) "${ends.min()}" else "${ends.min()}-${ends.max()}")
        put(listOf(one.copy(says = buildSet { add(Fact.PLACE); add(Fact.COLOUR); if (a.note.isNotBlank()) add(Fact.NOTE) }, over = over, by = "")) +
            from.map { it.copy(deleted = true, into = a.uid, says = setOf(Fact.GONE), by = "", over = it.heads.filter(seen::contains)) })
        if (from.isEmpty()) return
        board.offer(Undoable(if (from.size == 1) "Joined with the highlight that was there" else "${from.size} highlights are one now", 15_000) {
            // (what was written on the one since is not lost with it: each line goes to the highlight whose note it stood in)
            val typed = mark(a.uid)?.note.orEmpty(); val theirs = com.eumeter.eubooks.core.Merge3.share(notes, merged, typed)
            val rows = from.map { (mark(it.uid) ?: it).copy(deleted = false, into = "", says = setOf(Fact.GONE), over = it.heads, by = "") }
            // (another device had made it longer too, and the two became one: only what this one added goes, and the other's
            // words stay marked. Where the other's was the longer of the two, that one goes back to its own words)
            val ids = from.mapTo(HashSet()) { it.uid }; val said = mark(a.uid); val one = said?.takeIf { it.deleted && it.into.isNotEmpty() }?.let { mark(it.into) }?.takeIf { !it.deleted }
            val theirsToo = synchronized(notesLock) { fresh().ofBook(a.book) }.filter { it.deleted && it.into == a.uid && it.uid !in ids }.map { it.copy(deleted = false, into = "", says = setOf(Fact.GONE), over = it.heads, by = "") }
            val own = one?.let { o -> synchronized(notesLock) { fresh().placeBefore(o.uid) }?.takeIf { w -> within(w, o.anchor) && !within(said.anchor, w) }?.let { o.copy(anchor = it, says = setOf(Fact.PLACE), over = o.heads, by = "") } }
            put(listOfNotNull(said?.let { it.copy(deleted = true, says = setOf(Fact.GONE), over = it.heads, by = "", into = "") }, own) + theirsToo + rows)
            // (what another device wrote on one of them is on that one again by itself, and on no other)
            if (typed.isNotBlank() && typed.trim() != merged.trim()) { val now = from.map { mark(it.uid)?.note.orEmpty() }; val there = now.flatMapTo(HashSet()) { n -> n.lines().map { it.trim() } }
                for ((i, f) in from.withIndex()) { val was = notes[i].trim(); val got = theirs[i].trim(); if (got == was) continue
                    val more = got.lines().filter { l -> l.trim() !in there || was.lines().any { it.trim() == l.trim() } }.joinToString("\n").trim()
                    val text = if (now[i].trim() == was) more else (now[i].trim().lines() + more.lines().filter { l -> now[i].lines().none { it.trim() == l.trim() } }).joinToString("\n").trim()
                    if (text.isNotEmpty() && text != now[i].trim()) mark(f.uid)?.let { note(it, text) } } }
        })
    }

    private fun within(a: com.eumeter.eubooks.core.Anchor?, b: com.eumeter.eubooks.core.Anchor?) = a != null && b != null && a.chapter == b.chapter && a.start >= b.start && a.end <= b.end

    /** [work] on many rows at once, off the window's thread, with a word that it goes on; a few are done at once. */
    fun many(n: Int, words: String, work: () -> Unit) {
        if (n < 60) { work(); return }
        board.busy = "$words: ${"%,d".format(java.util.Locale.ROOT, n)}"
        Thread({ try { work() } finally { board.busy = null } }, "eubooks-many").apply { isDaemon = true; start() }
    }

    /** An older eubooks on another device reads only the newest whole row of a highlight: where that is not how it stands, it is told (core Marks.toTell). */
    private fun tellOlder() {
        val tell = synchronized(notesLock) { fresh().let { m -> if ((m.olderWriters() - deviceId).isEmpty()) emptyList() else m.toTell() } }
        put(tell)
    }

    /** [list] with each place found in the file [book], whose text is [chapters]: one made in another file of the book is looked for by its words, and said to be not placed here where they stand nowhere. Nothing is written. */
    internal fun within(list: List<Annotation>, book: String, chapters: List<com.eumeter.eubooks.core.Chapter>): List<Annotation> {
        val folded by lazy { com.eumeter.eubooks.core.BookText(chapters.map { it.text }) }
        /** Where words that were surely found stood in their own file, and stand now: chapter → (from, chapter, from). */
        val sure = HashMap<Pair<String, Int>, ArrayList<Triple<Int, Int, Int>>>()
        val out = list.map { a -> val an = a.anchor; val file = a.file.ifEmpty { a.book }
            if (an == null || a.placement == Placement.UNPLACED || file == book) a
            // (a bookmark is known by the first words of its page)
            else if (an.exact.isBlank()) (if (a.kind == Kind.BOOKMARK) Refind.inOther(Anchor(a.quote.take(60).trim(), chapter = an.chapter, start = an.start), chapters) { folded } else null)
                ?.let { a.copy(anchor = Anchor("", chapter = it.anchor.chapter, start = it.anchor.start, end = it.anchor.start)) } ?: a.copy(placement = Placement.UNPLACED)
            else Refind.inOther(an, chapters) { folded }?.let { f ->
                if (f.sure) sure.getOrPut(file to an.chapter) { ArrayList() } += Triple(an.start, f.anchor.chapter, f.anchor.start)
                a.copy(anchor = f.anchor, placement = if (f.sure) a.placement else Placement.CHECK) } ?: a.copy(placement = Placement.UNPLACED) }
        // A FEW WORDS THAT STAND IN MANY PLACES are where they were beside those that are sure: as far from them as before
        return out.mapIndexed { i, a -> val was = list[i]; val an = was.anchor
            if (a === was || a.placement != Placement.CHECK || an == null || an.exact.isBlank()) return@mapIndexed a
            val near = sure[was.file.ifEmpty { was.book } to an.chapter].orEmpty().sortedBy { kotlin.math.abs(it.first - an.start) }
            for ((from, c, now) in near.take(8)) { val at = now + an.start - from
                if (at >= 0 && chapters[c].text.regionMatches(at, an.exact, 0, an.exact.length)) return@mapIndexed a.copy(anchor = an.copy(chapter = c, start = at, end = at + an.exact.length), placement = was.placement) }
            a }
    }

    /** A place kept in another file of the book, found in this one by the words that stood there; else as far through as it was. */
    internal fun within(p: Place?, book: String, chapters: List<com.eumeter.eubooks.core.Chapter>): Place? {
        // (a place kept by the page of a PDF, from when eubooks showed a PDF's pages itself, is as far through the book made of it)
        if (p == null) return null
        val byPage = com.eumeter.eubooks.core.PdfPlace.isPage(p.chapter)
        if (byPage) com.eumeter.eubooks.core.PdfPlace.inBook(com.eumeter.eubooks.core.PdfPlace.page(p.chapter), chapters)?.let { (c, o) -> return p.copy(chapter = c, offset = o) }
        // the same file: as it was kept, while the words kept with it stand there. (A book made of a PDF is made anew when the making is bettered, and its letters move: then by the words, then as far through.)
        if (p.book == book && !byPage && chapters.getOrNull(p.chapter)?.text?.let { t -> p.offset in 0..t.length && t.startsWith(p.words, p.offset) } == true) return p
        if (!byPage && p.words.length >= 12) Refind.inOther(Anchor(p.words, chapter = p.chapter, start = p.offset, end = p.offset + p.words.length), chapters) { com.eumeter.eubooks.core.BookText(chapters.map { it.text }) }?.let { return p.copy(chapter = it.anchor.chapter, offset = it.anchor.start) }
        val total = chapters.sumOf { it.text.length.toLong() }.coerceAtLeast(1)
        val same = p.chapter in chapters.indices && p.offset <= chapters[p.chapter].text.length && kotlin.math.abs((chapters.take(p.chapter).sumOf { it.text.length.toLong() } + p.offset) * 100 / total - p.percent) <= 1
        if (same) return p
        var left = total * p.percent / 100
        for ((c, ch) in chapters.withIndex()) { if (left <= ch.text.length) return p.copy(chapter = c, offset = left.toInt()); left -= ch.text.length }
        return p.copy(chapter = 0, offset = 0)
    }

    // ── a note being typed ──────────────────────────────────────────────────

    private val draftsFile = File(host.dataDir, "drafts.json")
    private val drafts: LinkedHashMap<String, Draft> = LinkedHashMap<String, Draft>().apply {
        runCatching { JSONObject(draftsFile.readText()) }.getOrNull()?.let { all -> for (b in all.keys()) runCatching {
            val o = all.getJSONObject(b)
            fun list(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
            put(b, Draft(b, Annotation.fromJson(o.getJSONObject("row")), o.getString("text"), list("over"), o.optBoolean("fresh"), list("joins"))) } }
    }
    /** Bumped when a note begins or stops being half typed, for the shelf's word of it. */
    var draftsVersion by Heard(0)
        private set
    /** What stands typed in the note's box of [Draft.book]. Kept in memory at once; on the disk by [keepDrafts]. */
    fun typing(d: Draft) = synchronized(drafts) { val new = d.book !in drafts; drafts[d.book] = d; new }.let { if (it) draftsVersion++ }
    fun typed(book: String) { val ids = idsOf(book); val had = synchronized(drafts) { ids.mapNotNull { drafts.remove(it) }.isNotEmpty() }; if (had) { keepDrafts(); draftsVersion++ } }
    fun draft(book: String): Draft? { val ids = idsOf(book); return synchronized(drafts) { ids.firstNotNullOfOrNull { drafts[it] } } }
    fun drafts(): List<Draft> = synchronized(drafts) { drafts.values.toList() }
    fun keepDrafts() { keeper.text(draftsFile) { synchronized(drafts) { JSONObject().also { o -> for ((b, d) in drafts) o.put(b, JSONObject().put("row", d.row.toJson()).put("text", d.text).put("over", JSONArray(d.over)).put("fresh", d.fresh).put("joins", JSONArray(d.joins))) }.toString() } } }

    /** Before eubooks ends: what is being typed and what waits is written. False when something could not be. */
    fun keepAll(): Boolean { if (synchronized(drafts) { drafts.isNotEmpty() }) keepDrafts(); return keeper.retry() }

    // ── which book ──────────────────────────────────────────────────────────
    // A BOOK IS KNOWN BY ITS FILE'S BYTES, AND BY ITS TEXT WHEN THOSE CHANGE (docs/EUBOOKS.md, "Which book"): one more
    // detail written into the file, a newer edition, another name. What was kept under the old file is then found again
    // under the new one: the two are tied by a row of the state journal (core BookState FOUND, IS), so every device knows.

    /** The books whose files are here, as the shelf was last read. */
    @Volatile private var here: Map<String, File> = emptyMap()
    @Volatile private var ties: Map<String, Set<String>>? = null
    private fun allTies(): Map<String, Set<String>> = ties ?: run {
        val out = HashMap<String, MutableSet<String>>()
        for ((book, said) in allStates()) for ((k, r) in said) {
            val old = when { k.startsWith(BookState.IS) -> k.removePrefix(BookState.IS).takeIf { r.value == "yes" }
                k.startsWith(BookState.FOUND) -> k.removePrefix(BookState.FOUND).takeIf { r.value == "1" && said[BookState.IS + it]?.value != "no" }; else -> null } ?: continue
            val all = (out[book] ?: hashSetOf(book)); val more = (out[old] ?: hashSetOf(old)); all += more
            for (x in all) out[x] = all
        }
        out.also { ties = it }
    }
    /** [book] and the ids of the other files that are the same book. */
    fun idsOf(book: String): Set<String> = allTies()[book] ?: setOf(book)
    /** The id under which [book] stands on the shelf now: its own, or that of its changed file. */
    fun nowOf(book: String): String = if (book in here) book else idsOf(book).filter { it in here }.maxByOrNull { here[it]!!.lastModified() } ?: book

    private val printsFile = File(host.dataDir, "prints.jsonl")
    private val prints: java.util.concurrent.ConcurrentHashMap<String, LongArray> by lazy {
        java.util.concurrent.ConcurrentHashMap<String, LongArray>().also { m -> keeper.lines(printsFile).forEach { l -> runCatching { JSONObject(l) }.getOrNull()?.let { m[it.optString("id")] = TextPrint.read(it.optString("print")) } } }
    }
    private fun printed0(id: String) = prints.containsKey(id)
    private fun printOf(b: Shelved): LongArray = prints[b.id] ?: runCatching { Epub.open(b.read!!).use { e -> TextPrint.of(e.chapters.map { it.text }) } }.getOrDefault(LongArray(0)).also { p ->
        if (prints.putIfAbsent(b.id, p) == null) keeper.append(printsFile, listOf(JSONObject().put("id", b.id).put("print", TextPrint.write(p)).toString())) }

    /** Two files that may be one book and eubooks is not sure: the person is asked. The one that is gone, the one that is here. */
    var asks by Heard<List<Pair<Shelved, Shelved>>>(emptyList())
        private set
    fun answerSame(gone: Shelved, now: Shelved, yes: Boolean) { say(now.id, BookState.IS + gone.id, if (yes) "yes" else "no"); asks = asks.filter { it.first.id != gone.id || (!yes && it.second.id != now.id) }; notesVersion++ }
    /** The earlier files [book] is tied to, by name: to see it, and to say that it is not so. */
    fun earlier(book: String): List<Shelved> = (idsOf(book) - book).filter { it !in here }.map(::gone)
    fun notSame(gone: Shelved, now: String) { sayAll(idsOf(now).filter { it != gone.id }.map { Triple(it, BookState.IS + gone.id, "no") } + idsOf(now).filter { it != gone.id }.map { Triple(gone.id, BookState.IS + it, "no") })
        // (its file lay here as an older one of this book: it is a book of its own again, here and elsewhere)
        replaced.firstOrNull { idOf(it.first) == gone.id }?.let { (f, _) -> runCatching { carry().added(gone.id, f, gone.title) }; libraryVersion++ }
        notesVersion++ }

    /** The books with highlights whose files are not on this device, by the names they had. */
    fun missing(): List<Shelved> {
        val with = synchronized(notesLock) { fresh().let { m -> m.books().filter { b -> nowOf(b) !in here && m.ofBook(b).any { !it.deleted } } } }
        return with.groupBy { idsOf(it).min() }.values.map { gone(it.first()) }
    }
    private fun gone(id: String): Shelved {
        val o = synchronized(lock) { facts[id] }; val said = stateOf(id)
        val row by lazy { if (host.carrying) runCatching { carry().rows()[id] }.getOrNull() else null }
        val name = said[BookState.TITLE]?.value?.trim()?.ifEmpty { null } ?: o?.optString("title")?.ifBlank { null } ?: row?.title?.ifBlank { null } ?: namesOf(id).firstOrNull()?.let(BookFiles::plainName) ?: "A book with no name here"
        val authors = said[BookState.AUTHORS]?.value?.takeIf { it.isNotEmpty() }?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: o?.optJSONArray("authors")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        return Shelved(File(host.libraryDir, namesOf(id).firstOrNull() ?: name), id, name, authors, null, read = null, missing = true)
    }
    /** The names the file [id] ever stood under in the library. */
    private fun namesOf(id: String): List<String> = synchronized(lock) { index.entries.filter { it.value == id }.map { (it.key as String).substringBeforeLast('|').substringBeforeLast('|') } }

    /** What was made of two files before: 2 the same book, 1 perhaps, 0 not. Asked once, however often the shelf is read. */
    private val compared = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Looks for the changed file of every book that has something kept and no file here. True when one was found. */
    private fun knit(shelf: List<Shelved>): Boolean {
        val noted = synchronized(notesLock) { fresh().books().toSet() } + allPlaces().keys
        // (and those that another device has and that are not here any more: whether one of these took their place)
        val weigh = synchronized(toWeigh) { toWeigh.toSet() }
        val kept = noted + allStates().keys.filter { it.length == 32 } + weigh
        val done = { if (weigh.isNotEmpty() && shelf.all { it.trouble != null || it.read != null && printed0(it.id) }) { weighed = here.keys to weigh } }
        val lost = kept.filter { nowOf(it) !in here }; if (lost.isEmpty()) { if (asks.isNotEmpty()) asks = emptyList(); done(); return false }
        var found = false; val ask = ArrayList<Pair<Shelved, Shelved>>()
        val open = shelf.filter { it.trouble == null && it.read != null }
        for (old in lost) {
            val mark = prints[old]?.takeIf { it.isNotEmpty() }
            val was by lazy { gone(old) }; val names by lazy { namesOf(old).toSet() }
            var best: Shelved? = null; var maybe: Shelved? = null
            for (b in open) {
                val known = printed0(b.id)
                val v = compared.getOrPut("$old|${b.id}|${b.title}|${mark != null}|$known") {
                    // the likely ones: of the same name or title, and, where the old text is known, whichever has the same
                    val near = b.file.name in names || BookMatch.titleSimilarity(was.title, BookMatch.LibraryBook(b.id, b.title, b.authors)) >= 0.8
                    when {
                        !near && (mark == null || !known) -> 0
                        mark != null -> TextPrint.like(mark, printOf(b)).let { if (it >= TextPrint.SAME) 2 else if (it >= TextPrint.ASK) 1 else 0 }
                        else -> when (bySaid(old, was, b, names)) { true -> 2; false -> 1; null -> 0 }
                    }
                }
                if (v == 0 || stateOf(b.id)[BookState.IS + old]?.value == "no") continue
                if (v == 2 && best == null) best = b else if (v == 1 && maybe == null) maybe = b
            }
            val b = best
            if (b != null) { say(b.id, BookState.FOUND + old, "1"); found = true } else maybe?.let { if (old in noted) ask += was to it }
        }
        if (asks.map { it.first.id to it.second.id } != ask.map { it.first.id to it.second.id }) asks = ask
        done()
        if (found) notesVersion++
        return found
    }

    /** Of a book eubooks has no mark of the text of: by the words highlighted in it, else by its name and title alike. True: it is the book; false: it may be; null: it is not. */
    private fun bySaid(old: String, was: Shelved, b: Shelved, names: Set<String>): Boolean? {
        val words = synchronized(notesLock) { fresh().ofBook(old) }.mapNotNull { a -> Fold.key(a.anchor?.exact.orEmpty()).takeIf { it.length >= 16 }?.take(60) }.distinct().sortedByDescending { it.length }.take(12)
        val title = BookMatch.titleKey(was.title).isNotEmpty() && BookMatch.titleKey(was.title) == BookMatch.titleKey(b.title)
        if (words.isEmpty()) return if (title && b.file.name in names) true else if (title || b.file.name in names) false else null
        val text = runCatching { Epub.open(b.read!!).use { e -> Fold.key(e.chapters.joinToString(" ") { it.text }) } }.getOrNull() ?: return false
        val n = words.count { it in text }
        return if (n * 5 >= words.size * 3 && (n >= 3 || title || b.file.name in names)) true else if (n > 0 || title) false else null
    }

    // ── places ──────────────────────────────────────────────────────────────

    private var placeAt = 0L
    /** [words]: what stands at that place, a line or so. Later than the last one always, so a clock put back does not bring an old place back. */
    fun savePlace(book: String, chapter: Int, offset: Int, percent: Int, words: String = "") {
        val o = synchronized(this) {
            if (placeAt == 0L) placeAt = keeper.lines(File(placesDir, "$deviceId.jsonl")).maxOfOrNull { l -> AT.find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L } ?: 0L
            placeAt = maxOf(clock(), placeAt + 1)
            JSONObject().put("book", book).put("chapter", chapter).put("offset", offset).put("percent", percent).put("at", placeAt).put("device", deviceId).put("name", deviceName)
        }
        if (words.isNotBlank()) o.put("words", words.take(80))
        keeper.append(File(placesDir, "$deviceId.jsonl"), listOf(o.toString()))
    }
    private val AT = Regex(""""at":(\d+)""")

    private fun placeOf(o: JSONObject, book: String = o.optString("book")) = Place(book, o.optInt("chapter"), o.optInt("offset"), o.optInt("percent"), o.optLong("at"), o.optString("device"), o.optString("name"), o.optString("words"))

    /** The newest place per device for [book] (this device's included). */
    fun places(book: String): List<Place> { val ids = idsOf(book)
        return journalsIn(placesDir).flatMap { f -> val lines = keeper.lines(f)
            // by the time in the line, not its place in the file (core/Places)
            ids.mapNotNull { id -> com.eumeter.eubooks.core.Places.newest(lines, id)?.let { placeOf(it) } } }
            .groupBy { it.device }.values.map { l -> l.maxBy { it.at } }
    }

    private fun allPlaces(): Map<String, JSONObject> = com.eumeter.eubooks.core.Places.newestOfEach(keeper.lines(File(placesDir, "$deviceId.jsonl")))
    /** Where this device is in every book it has opened, by the id the book stands under now. */
    fun myPlaces(): Map<String, Place> = allPlaces().values.map { placeOf(it) }.groupBy { nowOf(it.book) }.mapValues { (_, l) -> l.maxBy { it.at } }

    /**
     * This device's own places file made small when it has grown long: a line
     * was added at every page turned and none ever went, and the whole file is
     * read each time a place is asked for. Only this device's file (another
     * device's is never written here); each book's newest place is kept.
     */
    private fun compactPlaces() {
        val f = File(placesDir, "$deviceId.jsonl")
        if (keeper.lines(f).size <= com.eumeter.eubooks.core.Places.COMPACT_OVER_LINES) return
        // (read again at the moment it is written: a line added meanwhile by another window of eubooks is in it)
        keeper.text(f) { com.eumeter.eubooks.core.Places.compact(f.readLines()).joinToString("\n", postfix = "\n") }
    }

    init {
        if (notAgain != null) board.word = "Not everything could be set aside: $notAgain. eubooks goes on with it at its next start; until then nothing is carried between your devices."
        compactPlaces()
        // what was being copied in when eubooks was ended: half a book under a hidden name, and nobody else's to clear away
        runCatching { (host.libraryDir.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".part") }.orEmpty().toList() + readDir.listFiles { f -> f.name.endsWith(".making.epub") }.orEmpty().toList())
            .filter { it.lastModified() < BEGAN }.forEach { it.delete() } }
    }

    /** Where this device is in [book]; in an earlier file of it when it was not opened in this one yet (then [Place.book] says which: see [within]). */
    fun myPlace(book: String): Place? = places(book).firstOrNull { it.device == deviceId }

    /**
     * Another device's place, when it differs from this one's (shown plainly; the person chooses: docs/EUBOOKS.md §5½).
     * Offered while it is news: not one left behind long before this device last read here, and not again once the person
     * has answered it ([answered]) until that device has read on.
     */
    fun otherPlace(book: String): Place? {
        val all = places(book)
        val mine = all.firstOrNull { it.device == deviceId }
        return all.filter { it.device != deviceId && (mine == null || it.chapter != mine.chapter || kotlin.math.abs(it.offset - mine.offset) > 200) }
            .filter { mine == null || it.at > mine.at - CLOCKS_APART }
            .filter { it.at > (settings.getProperty("stay.$book.${it.device}")?.toLongOrNull() ?: 0L) }
            .maxByOrNull { it.at }
    }
    /** "Stay" or "Go there": this place of that device's is not offered again. */
    fun answered(p: Place, book: String) = set("stay.$book.${p.device}", p.at.toString())
}
