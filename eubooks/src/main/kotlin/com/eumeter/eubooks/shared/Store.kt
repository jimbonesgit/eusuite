package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID

/** How a page turns (docs/EUBOOKS.md §3). The curl is the default (Jim, 2026-11-27). */
enum class TurnStyle(val key: String, val label: String) {
    CURL("curl", "Curl"), SLIDE("slide", "Slide"), NONE("none", "None"), SCROLL("scroll", "Scroll");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: CURL }
}

/** The highlight colours, the Kindle apps' four, in their order. */
enum class Mark(val key: String, val label: String, val argb: Long) {
    YELLOW("yellow", "Yellow", 0xFFF2C94C), BLUE("blue", "Blue", 0xFF5DADE2), PINK("pink", "Pink", 0xFFF178B6), ORANGE("orange", "Orange", 0xFFF2994A);
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: YELLOW }
}

/** The order the library stands in. Never the alphabet: the book being read, or the newest. */
enum class ShelfOrder(val key: String, val label: String) {
    READ("read", "Last read"), ADDED("added", "Newest");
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

/** A book in the library: its file and what its package says. */
data class Shelved(val file: File, val id: String, val title: String, val authors: List<String>, val cover: String?)

/** Where a device was in a book. */
data class Place(val book: String, val chapter: Int, val offset: Int, val percent: Int, val at: Long, val device: String, val deviceName: String)

/**
 * EUBOOKS' FILES. The books are the library folder's files, read as they are and
 * never written to. eubooks' own:
 *
 *   <data>/settings.properties     text size, the turn, the last highlight colour, this device's id
 *   <data>/index.properties        each book file's hash, by path + size + time (so it is hashed once)
 *   <data>/notes/<device>.jsonl    highlights, notes, bookmarks: one row each, appended (core/Annotation)
 *   <data>/places/<device>.jsonl   where this device was in each book, appended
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
    /** Bumped when highlights change, so open pages redraw. */
    var notesVersion by mutableStateOf(0)
        private set

    /** How the person reads on Kindle ("android", "ios", "pc", "web", "ereader"): only those steps are shown. */
    var kindleWays by mutableStateOf(settings.getProperty("kindleWays").orEmpty().split(',').filter { it.isNotBlank() }.toSet())
        private set
    /** The desktop also looks in Downloads for Kindle's exports (asked for, never by itself). */
    var kindleDownloads by mutableStateOf(settings.getProperty("kindleDownloads") == "true")
        private set
    /**
     * "All books at once from Kindle in a browser" (docs/EUBOOKS.md, "All books at once"): the helper the person runs
     * on their own notebook page. Off until switched on (Jim, 2026-12-19); off, nothing of it is shown.
     */
    var kindleAllAtOnce by mutableStateOf(settings.getProperty("kindleAllAtOnce") == "true")
        private set
    /** Bumped when a book comes into the library, so the shelf reads it again. */
    var libraryVersion by mutableStateOf(0)
        private set

    fun chooseKindleWays(w: Set<String>) { kindleWays = w; set("kindleWays", w.joinToString(",")) }
    fun chooseKindleDownloads(on: Boolean) { kindleDownloads = on; set("kindleDownloads", on.toString()) }
    fun chooseKindleAllAtOnce(on: Boolean) { kindleAllAtOnce = on; set("kindleAllAtOnce", on.toString()) }

    fun chooseTurn(t: TurnStyle) { turn = t; set("turn", t.key) }
    fun chooseTextSize(s: Float) { textSize = s.coerceIn(12f, 40f); set("textSize", textSize.toString()) }
    fun chooseMark(m: Mark) { lastMark = m; set("mark", m.key) }

    fun chooseSans(on: Boolean) { sans = on; set("typeface", if (on) "sans" else "serif") }
    fun chooseLeading(l: Leading) { leading = l; set("leading", l.key) }
    fun chooseSides(s: Sides) { sides = s; set("sides", s.key) }
    fun chooseJustify(on: Boolean) { justify = on; set("justify", on.toString()) }
    fun chooseOrder(o: ShelfOrder) { order = o; set("order", o.key) }

    private fun set(k: String, v: String) {
        settings.setProperty(k, v)
        runCatching { host.dataDir.mkdirs(); SafeFile.writeProperties(settingsFile, settings, "eubooks settings") }
    }

    // ── the library ─────────────────────────────────────────────────────────

    private val indexFile = File(host.dataDir, "index.properties")
    private val index: Properties = SafeFile.readProperties(indexFile)

    /** Every book in the library folder, newest first. Reads each book's package; call off the main thread. */
    fun shelf(): List<Shelved> {
        host.libraryDir.mkdirs()
        val files = host.libraryDir.listFiles { f -> f.isFile && f.name.endsWith(".epub", true) && !SafeFile.isTemp(f.name) }.orEmpty()
        var changed = false
        val out = files.sortedByDescending { it.lastModified() }.mapNotNull { f ->
            val key = "${f.name}|${f.length()}|${f.lastModified()}"
            val id = index.getProperty(key) ?: hashOf(f).also { index.setProperty(key, it); changed = true }
            runCatching { Epub.open(f).use { b -> Shelved(f, id, b.title.ifBlank { f.nameWithoutExtension }, b.authors, b.cover) } }
                .getOrElse { Shelved(f, id, f.nameWithoutExtension, emptyList(), null) }
        }
        if (changed) runCatching { SafeFile.writeProperties(indexFile, index, "eubooks: book file -> hash") }
        return out
    }

    /**
     * The shelf in the person's order. Last read: the book being read first, then everything by when it was
     * last touched (read, or added), so a book just brought in is never at the bottom.
     */
    fun inOrder(books: List<Shelved>, read: Map<String, Place>): List<Shelved> {
        val added = compareByDescending<Shelved> { it.file.lastModified() }
        if (order == ShelfOrder.ADDED) return books.sortedWith(added)
        val first = books.filter { it.id in read }.maxByOrNull { read.getValue(it.id).at }
        return listOfNotNull(first) + books.filter { it !== first }.sortedByDescending { maxOf(it.file.lastModified(), read[it.id]?.at ?: 0L) }
    }

    /** Takes a book's file out of the library (the computer's wastebasket where there is one). Its highlights and place stay: the same file added again finds them. */
    fun remove(b: Shelved): Boolean = host.discard(b.file).also { if (it) libraryVersion++ }

    /**
     * Copies a chosen file into the library (the original stays where it was). The same book
     * already there (same bytes) is not copied twice. Returns what happened, in words.
     */
    fun add(name: String, open: () -> java.io.InputStream): String {
        host.libraryDir.mkdirs()
        val safeName = name.substringAfterLast('/').replace(Regex("""[\\/:*?"<>|\u0000]"""), "_").ifBlank { "book.epub" }
        if (!safeName.endsWith(".epub", true)) return "$safeName isn't an EPUB. eubooks reads EPUB books for now."
        val tmp = File(host.libraryDir, ".${safeName}.part")
        open().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val id = hashOf(tmp)
        val have = host.libraryDir.listFiles { f -> f.isFile && f.name.endsWith(".epub", true) }.orEmpty()
            .firstOrNull { f -> index.getProperty("${f.name}|${f.length()}|${f.lastModified()}") == id || (f.length() == tmp.length() && hashOf(f) == id) }
        if (have != null) { tmp.delete(); return "Already in your library (${have.name})." }
        val check = runCatching { Epub.open(tmp).use { it.title } }
        if (check.isFailure) { tmp.delete(); return "$safeName couldn't be opened: ${check.exceptionOrNull()?.message}" }
        var target = File(host.libraryDir, safeName)
        var n = 2
        while (target.exists()) target = File(host.libraryDir, safeName.removeSuffix(".epub").removeSuffix(".EPUB") + " ($n).epub").also { n++ }
        if (!tmp.renameTo(target)) { tmp.copyTo(target); tmp.delete() }
        libraryVersion++
        return "Added ${check.getOrNull()?.ifBlank { null } ?: target.nameWithoutExtension}."
    }

    private fun hashOf(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().take(16).joinToString("") { "%02x".format(it) }
    }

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
