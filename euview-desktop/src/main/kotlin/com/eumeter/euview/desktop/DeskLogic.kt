package com.eumeter.euview.desktop

import com.eumeter.common.SafeFile
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * THE PURE PART OF DESKTOP EUVIEW — what a command line names, what the
 * start screen remembers, which picture comes next, where unsaved typing is
 * parked. No window, no Compose: held by the JVM tests.
 *
 * The phone app has the same rules in its own files (euview/…/Library.kt
 * LibraryRules, Drafts.kt DraftStore, PictureActs.order), tied there to
 * content:// links. They are written again here over plain paths; the day
 * they move into ui-core both apps should take them from there.
 */

// ── one editor in the family ────────────────────────────────────────────────

/**
 * ONE EDITOR IN THE FAMILY (Jim, 2026-12-13; docs/EUOFFICE.md §1.0): where euoffice is on this computer ([euoffice],
 * its program) an office file is handed to it to edit, and euview's own light editing is not offered. This is the
 * whole rule for "which file": a document, a workbook or a deck ([FileKinds.forOffice]) that is a file on this
 * computer (one lying inside an archive has no path to hand over). Null: euview keeps its own light edit, as it does
 * alone. Until 2026-12-22 any file with a path qualified, so a book and a web page said "Edit in euoffice" too.
 */
fun officeFor(source: com.eumeter.ui.files.FileSource, euoffice: File?): File? =
    euoffice?.takeIf { source is PathSource && FileKinds.forOffice(source.name, source.mime) }

// ── eubrowser's reader, offered ─────────────────────────────────────────────

/**
 * "OPEN IN eubrowser's READER" (Jim, 2026-12-24; docs/EUVIEW.md "PDFs: one reader for the family", step 2). Where
 * eubrowser is on this computer, a PDF open in euview can be handed to eubrowser's reader, Firefox's, which also
 * fills forms and signs. Offered, never forced: euview goes on showing the PDF with its own reader, and where
 * eubrowser is absent nothing is offered at all.
 *
 * The hand-over is the family's door, the way eumail's attachments already go (eubrowser's EubrowserTabs.sys.mjs):
 * `{ op: "pdf", path }` to eubrowser's family socket. The running eubrowser shows the file where it lies, as a tab of
 * its window, and comes forward. It answers only for one ordinary file that starts as a PDF does, so what is sent is
 * the file's real place (a link to it followed here). Not running, or an older one that does not know the word:
 * eubrowser's program is started with the file, as the desktop itself opens a file with a program.
 */
object BrowserReader {
    enum class How { DOOR, STARTED, FAILED }

    /** eubrowser's program when [source] can be handed to it: a file with a path on this computer. Null: not offered. */
    fun offeredFor(source: com.eumeter.ui.files.FileSource, eubrowser: File?): File? =
        eubrowser?.takeIf { source is PathSource && source.file.isFile }

    /** Where the file really is (a link followed): what eubrowser is told. */
    fun real(file: File): File = runCatching { file.canonicalFile }.getOrDefault(file.absoluteFile)

    /** The one line said to eubrowser's door. */
    fun request(file: File): JSONObject = JSONObject().put("op", "pdf").put("path", real(file).path)

    /**
     * Hands [file] to eubrowser ([bin], its program). Blocking (a socket ask, a process start): off the UI thread.
     * [ask] and [start] are the door and the program start; only a test puts others here.
     */
    fun open(
        file: File, bin: File,
        ask: (JSONObject) -> JSONObject? = { com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUBROWSER, it, 8_000) },
        start: (List<String>) -> Boolean = { cmd ->
            runCatching { ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.isSuccess
        },
    ): How {
        if (ask(request(file))?.optBoolean("ok") == true) return How.DOOR
        return if (start(listOf(bin.absolutePath, real(file).path))) How.STARTED else How.FAILED
    }
}

// ── the command line ────────────────────────────────────────────────────────

/** What a launch asked for: the files to open (in the order named), what could not be one, and whether to start in the editor. */
class OpenAsk(val files: List<File>, val folders: List<File>, val edit: Boolean)

object OpenArgs {
    /**
     * `euview a.md "b c.png" file:///home/x/d.txt` — plain paths (relative
     * ones against [cwd]) and the `file://` links a desktop hands over for
     * %F/%U. `--edit` starts in the editor; any other `-option` is skipped
     * (a launcher's own), and after `--` everything is a file, so a file
     * named "-notes.txt" can be opened. The same file named twice opens once.
     * Folders are told apart, to be said rather than failed on.
     */
    fun parse(args: Array<String>, cwd: File = File(System.getProperty("user.dir") ?: "/")): OpenAsk {
        val files = LinkedHashMap<String, File>()
        val folders = ArrayList<File>()
        var edit = false
        var onlyFiles = false
        for (a in args) {
            if (a.isEmpty()) continue
            if (!onlyFiles && a == "--") { onlyFiles = true; continue }
            if (!onlyFiles && a.startsWith("-") && !a.startsWith("--link=")) { if (a == "--edit") edit = true; continue }
            val f = (if (onlyFiles) null else linkedFile(a.removePrefix("--link="))) ?: fileOf(a, cwd) ?: continue
            if (f.isDirectory) folders += f else files.putIfAbsent(f.path, f)
        }
        return OpenAsk(files.values.toList(), folders, edit)
    }

    /** One argument as a file: a `file://` link decoded (%20 and the rest), a relative path made whole; null for any other link. */
    fun fileOf(arg: String, cwd: File): File? {
        if (arg.startsWith("file:", ignoreCase = true)) return runCatching { File(java.net.URI(arg)) }.getOrNull()?.absoluteFile?.normalize()
        // a link of another kind (https://…, eu://…) is not a file on this computer
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(arg)) return null
        val f = File(arg)
        return (if (f.isAbsolute) f else File(cwd, arg)).absoluteFile.normalize()
    }

    /**
     * The asks a second launch sends the running euview, each small enough
     * for one line of the family socket ([maxChars]; FamilySocket carries
     * 64 KB): a great many files go over in several.
     */
    fun handOver(ask: OpenAsk, maxChars: Int = 48_000): List<JSONObject> {
        if (ask.files.isEmpty()) return listOf(JSONObject().put("op", "show"))
        val out = ArrayList<JSONObject>()
        var batch = JSONArray()
        var size = 0
        for (f in ask.files) {
            if (batch.length() > 0 && size + f.path.length > maxChars) { out += JSONObject().put("op", OP_OPEN).put("files", batch).put("edit", ask.edit); batch = JSONArray(); size = 0 }
            batch.put(f.path); size += f.path.length + 4
        }
        out += JSONObject().put("op", OP_OPEN).put("files", batch).put("edit", ask.edit)
        return out
    }

    /** The files of one such ask, as the running euview reads it. */
    fun handed(req: JSONObject): OpenAsk {
        val a = req.optJSONArray("files") ?: JSONArray()
        // a family link from another app (eu-desk FamilyOpen sends `open {link}`): the file it names
        val own = (0 until a.length()).mapNotNull { a.optString(it).takeIf { p -> p.isNotBlank() }?.let(::File) }
        // THE FAMILY'S PLAIN ASK, `open {path, paths}` (eu-desk FamilyOpen.request): what the launcher that starts no
        // Java sends (scripts/desktop-runtime/eu-open, laid as /opt/euview/bin/euview-open). It hands whole paths
        // as they were written, so they are read here as [parse] reads a command line: made plain (`a/../b`), a
        // link of another kind left out (it arrives as a path under the folder the launcher ran in, which no file
        // has), and the same file named twice opened once.
        val p = req.optJSONArray("paths") ?: JSONArray()
        val plain = (0 until p.length()).mapNotNull { p.optString(it).takeIf { t -> t.isNotBlank() } }
            .ifEmpty { listOfNotNull(req.optString("path").takeIf { it.isNotBlank() }) }
            .filter { !FOREIGN_LINK.containsMatchIn(it) || File(it).exists() }
            .map { File(it).absoluteFile.normalize() }
        val files = (own + plain + listOfNotNull(linkedFile(req.optString("link")))).distinctBy { it.path }
        return OpenAsk(files.filter { !it.isDirectory }, files.filter { it.isDirectory }, req.optBoolean("edit", false))
    }

    /** `eu://euview/file/<absolute path>`: the file a family link names (opened as a new tab); null for any other text. */
    fun linkedFile(text: String?): File? = com.eumeter.common.EuLink.parse(text)
        ?.takeIf { it.app == com.eumeter.common.EuApps.EUVIEW.name && it.kind == "file" && it.id.isNotBlank() }
        ?.let { File("/" + it.id.trimStart('/')) }

    const val OP_OPEN = "open"

    /** `…/https:/example.org/x`: what a link of another kind looks like once the launcher has read it as a path. */
    private val FOREIGN_LINK = Regex("/[a-zA-Z][a-zA-Z0-9+.-]*:/")
}

// ── the start screen's recents ──────────────────────────────────────────────

/** A file opened lately: where it is, and when. Never the file itself. */
data class DeskRecent(val path: String, val name: String, val size: Long?, val openedAt: Long)

object RecentRules {
    const val CAP = 60

    /** [r] at the front (most recent first, never by name); the same file only once; never more than [cap]. */
    fun add(list: List<DeskRecent>, r: DeskRecent, cap: Int = CAP): List<DeskRecent> =
        (listOf(r) + list.filter { it.path != r.path }).take(cap)

    /** The recents whose name or folder holds every word of [query] (any case), in the order they were; all for an empty query. */
    fun search(list: List<DeskRecent>, query: String): List<DeskRecent> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return list
        return list.filter { r -> words.all { w -> r.name.contains(w, ignoreCase = true) || r.path.contains(w, ignoreCase = true) } }
    }

    fun encode(list: List<DeskRecent>): String = JSONArray().apply {
        list.forEach { r -> put(JSONObject().put("path", r.path).put("name", r.name).put("size", r.size ?: JSONObject.NULL).put("at", r.openedAt)) }
    }.toString()

    /** What [encode] wrote; a damaged or foreign file reads as no recents (and a row without a path is skipped). */
    fun decode(text: String?): List<DeskRecent> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val path = o.optString("path").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            DeskRecent(path, o.optString("name").ifBlank { File(path).name }, if (o.isNull("size")) null else o.optLong("size"), o.optLong("at"))
        }
    }.getOrDefault(emptyList())

    /** "Today 14:05", "Yesterday 09:12", "2026/11/12" — when a row was last opened, as of [now]. */
    fun whenLabel(at: Long, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        val t = java.time.Instant.ofEpochMilli(at).atZone(zone)
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hm = String.format(java.util.Locale.ROOT, "%02d:%02d", t.hour, t.minute)
        return when (t.toLocalDate()) {
            // the clock hidden (eu-common HiddenClock): the day alone
            today -> com.eumeter.common.HiddenClock.dateTime("Today", hm, " ")
            today.minusDays(1) -> com.eumeter.common.HiddenClock.dateTime("Yesterday", hm, " ")
            else -> com.eumeter.common.EuDate.date(t.toLocalDate())
        }
    }
}

/** The recents on disk: one small JSON file in euview's own data folder, written whole or not at all. */
class RecentStore(private val file: File) {
    fun load(): List<DeskRecent> = RecentRules.decode(runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull())
    /** Throws when the folder can't be written: the caller says so once. */
    fun save(list: List<DeskRecent>) { file.absoluteFile.parentFile?.mkdirs(); SafeFile.writeText(file, RecentRules.encode(list)) }
}

// ── the folder's other pictures ─────────────────────────────────────────────

object FolderWalk {
    /** A picture the viewer walks to: any image by its name but SVG (that one is a drawing with a source, shown by itself). */
    fun isPicture(name: String): Boolean = FileKinds.of(name, null) == FileKind.IMAGE && !name.endsWith(".svg", ignoreCase = true)

    /**
     * Newest first, as on the phone (a camera folder is looked at from its
     * latest picture); the same moment: by name, so the order never changes
     * between two looks.
     */
    fun <T> order(found: List<Triple<T, Long, String>>): List<T> =
        found.sortedWith(compareByDescending<Triple<T, Long, String>> { it.second }.thenBy { it.third.lowercase() }).map { it.first }

    fun isPlayed(name: String): Boolean = FileKinds.of(name, null).let { it == FileKind.AUDIO || it == FileKind.VIDEO }

    /**
     * The pictures lying beside [file], [file] among them; null when the folder can't be read or holds this one only.
     * Beside a sound or a video: what plays, in the order of the names as people number them (the phone's: an album, a series).
     */
    fun siblings(file: File): List<File>? {
        if (isPlayed(file.name)) return file.absoluteFile.parentFile?.listFiles()?.filter { it.isFile && isPlayed(it.name) }
            ?.sortedWith { a, b -> com.eumeter.ui.files.FolderRules.compareNatural(a.name, b.name) }?.takeIf { l -> l.size > 1 && l.any { it.absolutePath == file.absolutePath } }
        val all = file.absoluteFile.parentFile?.listFiles()?.filter { it.isFile && isPicture(it.name) } ?: return null
        val list = order(all.map { Triple(it, it.lastModified(), it.name) })
        return list.takeIf { it.size > 1 && it.any { f -> f.absolutePath == file.absolutePath } }
    }

    /** The picture after (or before) [current] in [list]; null at either end (the walk stops, it never wraps round unseen). */
    fun step(list: List<File>, current: File, forward: Boolean): File? {
        val at = list.indexOfFirst { it.absolutePath == current.absolutePath }
        if (at < 0) return null
        return list.getOrNull(if (forward) at + 1 else at - 1)
    }

    /** "3 / 24"; "" when [current] isn't in [list]. */
    fun place(list: List<File>, current: File): String {
        val at = list.indexOfFirst { it.absolutePath == current.absolutePath }
        return if (at < 0) "" else "${at + 1} / ${list.size}"
    }

    /** Where to go once [gone] has left [list]: the one that took its place, else the one before; null when it was the last. */
    fun afterRemoving(list: List<File>, gone: File): File? {
        val at = list.indexOfFirst { it.absolutePath == gone.absolutePath }
        val rest = list.filter { it.absolutePath != gone.absolutePath }
        return if (at < 0 || rest.isEmpty()) null else rest[at.coerceAtMost(rest.lastIndex)]
    }
}

// ── parked drafts ───────────────────────────────────────────────────────────

/**
 * WHERE UNSAVED TYPING WAITS (the family's F2: nothing typed is lost on
 * close or crash): one file per (file, kind of work) in euview's own data
 * folder — `$XDG_DATA_HOME/euview/drafts` — named by a hash of the file's
 * path, so no name of the person's shows there. Written beside and renamed
 * into place (SafeFile): a draft is whole or absent, never half.
 */
class DeskDraftStore(val dir: File, private val clock: () -> Long = System::currentTimeMillis) {

    fun file(key: String, what: String): File = File(dir, hash(key) + "." + what.filter { it.isLetterOrDigit() })

    /** Parks [bytes] for [key]; null takes the draft away. false = not parked (too big, or the folder can't be written). */
    @Synchronized
    fun park(key: String, what: String, bytes: ByteArray?): Boolean {
        val f = file(key, what)
        if (bytes == null) { f.delete(); return true }
        if (bytes.size > MAX_BYTES) return false
        return runCatching { dir.mkdirs(); SafeFile.write(f, bytes, ownerOnly = true); true }.getOrDefault(false)
    }

    @Synchronized
    fun load(key: String, what: String): ByteArray? = runCatching { file(key, what).takeIf { it.isFile }?.readBytes() }.getOrNull()

    /** Every kind of work parked for [key] goes ("Discard changes?" answered Discard; the file deleted). */
    @Synchronized
    fun discard(key: String) { val h = hash(key); dir.listFiles()?.filter { it.name.startsWith("$h.") }?.forEach { it.delete() } }

    /** Once a start: drafts nobody came back for in [maxAgeMs] go, and half-written leftovers with them. */
    @Synchronized
    fun prune(maxAgeMs: Long = 90L * 24 * 3600 * 1000) {
        val now = clock()
        dir.listFiles()?.filter { it.isFile }?.forEach { f -> if (SafeFile.isTemp(f.name) || now - f.lastModified() > maxAgeMs) f.delete() }
    }

    companion object {
        /** The most one draft may weigh (the editor itself stops at 1 MB of text; a .docx's typed paragraphs are smaller still). */
        const val MAX_BYTES = 16 * 1024 * 1024

        fun hash(key: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8)).take(20).joinToString("") { "%02x".format(it) }
    }
}

// ── a photo's own details (EXIF), read and turned without a library ─────────

/**
 * WHAT A JPEG SAYS ABOUT ITSELF, and the one tag that turns it. The phone
 * asks Android's ExifInterface; the JVM has none, and a library for this
 * much would be a dependency for forty lines: a JPEG's APP1 segment holds a
 * small TIFF, whose first table has the orientation, the camera and the
 * date, and points at the table with the shot and the one with the place.
 */
object Exif {
    class Details(
        /** 1…8 as EXIF counts them; 1 = as stored. */
        val orientation: Int = 1,
        val make: String? = null, val model: String? = null,
        /** "2024:05:01 12:33:10", as the camera wrote it. */
        val taken: String? = null,
        val fNumber: Double? = null, val exposure: Double? = null, val iso: Int? = null,
        val lat: Double? = null, val lon: Double? = null,
        /** Where in the file the orientation's two bytes lie, and their byte order: turning rewrites just these. */
        internal val orientationAt: Int = -1, internal val little: Boolean = true,
    )

    /** The details of [jpeg]; an empty [Details] for anything that isn't a JPEG with EXIF (never throws). */
    fun read(jpeg: ByteArray): Details = runCatching { parse(jpeg) }.getOrNull() ?: Details()

    /** Where the EXIF segment's TIFF begins in [b], or -1. Walks the markers before the picture data. */
    private fun tiffStart(b: ByteArray): Int {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return -1
        var i = 2
        while (i + 4 <= b.size) {
            if (b[i] != 0xFF.toByte()) return -1
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) return -1          // the picture itself begins: no EXIF before it
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (marker == 0xE1 && len >= 8 && i + 10 <= b.size && String(b, i + 4, 6, Charsets.ISO_8859_1) == "Exif\u0000\u0000") return i + 10
            i += 2 + len
        }
        return -1
    }

    private fun parse(b: ByteArray): Details? {
        val t = tiffStart(b)
        if (t < 0 || t + 8 > b.size) return null
        val little = when (String(b, t, 2, Charsets.ISO_8859_1)) { "II" -> true; "MM" -> false; else -> return null }
        fun u16(at: Int) = if (little) (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) else ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)
        fun u32(at: Int): Long = if (little) u16(at).toLong() or (u16(at + 2).toLong() shl 16) else (u16(at).toLong() shl 16) or u16(at + 2).toLong()
        fun ok(at: Int, n: Int) = at >= t && at + n <= b.size
        var orientation = 1; var orientationAt = -1
        var make: String? = null; var model: String? = null; var date: String? = null; var original: String? = null
        var fNumber: Double? = null; var exposure: Double? = null; var iso: Int? = null
        var latRef: String? = null; var lonRef: String? = null; var lat: Double? = null; var lon: Double? = null
        fun text(at: Int, count: Int): String? {
            val p = if (count <= 4) at + 8 else t + u32(at + 8).toInt()
            if (!ok(p, count)) return null
            return String(b, p, count, Charsets.ISO_8859_1).substringBefore('\u0000').trim().takeIf { it.isNotEmpty() }
        }
        fun rational(p: Int): Double? { if (!ok(p, 8)) return null; val d = u32(p + 4); return if (d == 0L) null else u32(p).toDouble() / d }
        fun rationalAt(at: Int): Double? = rational(t + u32(at + 8).toInt())
        fun degrees(at: Int): Double? {
            val p = t + u32(at + 8).toInt()
            val d = rational(p) ?: return null; val m = rational(p + 8) ?: 0.0; val s = rational(p + 16) ?: 0.0
            return d + m / 60 + s / 3600
        }
        /** One table: [each] sees an entry's tag, where the entry lies, and how many values it has. A table can't loop: [depth] stops it. */
        fun table(offset: Long, depth: Int, each: (tag: Int, at: Int, count: Int) -> Unit) {
            val at = t + offset.toInt()
            if (depth > 2 || offset <= 0 || !ok(at, 2)) return
            val n = u16(at)
            for (k in 0 until n) { val e = at + 2 + k * 12; if (!ok(e, 12)) return; each(u16(e), e, u32(e + 4).toInt()) }
        }
        var exifAt = 0L; var gpsAt = 0L
        table(u32(t + 4), 0) { tag, e, count ->
            when (tag) {
                0x0112 -> { orientation = u16(e + 8).takeIf { it in 1..8 } ?: 1; orientationAt = e + 8 }
                0x010F -> make = text(e, count)
                0x0110 -> model = text(e, count)
                0x0132 -> date = text(e, count)
                0x8769 -> exifAt = u32(e + 8)
                0x8825 -> gpsAt = u32(e + 8)
            }
        }
        table(exifAt, 1) { tag, e, count ->
            when (tag) {
                0x9003 -> original = text(e, count)
                0x829D -> fNumber = rationalAt(e)
                0x829A -> exposure = rationalAt(e)
                0x8827 -> iso = u16(e + 8).takeIf { it > 0 }
            }
        }
        table(gpsAt, 1) { tag, e, count ->
            when (tag) {
                1 -> latRef = text(e, count)
                2 -> lat = degrees(e)
                3 -> lonRef = text(e, count)
                4 -> lon = degrees(e)
            }
        }
        val la = lat?.let { if (latRef == "S") -it else it }
        val lo = lon?.let { if (lonRef == "W") -it else it }
        return Details(orientation, make, model, original ?: date, fNumber, exposure, iso,
            la.takeIf { lo != null }, lo.takeIf { la != null }, orientationAt, little)
    }

    /**
     * The orientation a picture has after a quarter turn (clockwise or not)
     * from [orientation]: a JPEG is turned by this one tag, its pixels
     * untouched, so turning never costs quality. Mirrored ones keep their mirror.
     */
    fun turned(orientation: Int, clockwise: Boolean): Int {
        val plain = intArrayOf(1, 6, 3, 8)
        val mirrored = intArrayOf(2, 7, 4, 5)
        val ring = if (orientation in mirrored) mirrored else plain
        val at = ring.indexOf(orientation).coerceAtLeast(0)
        return ring[(at + if (clockwise) 1 else 3) % 4]
    }

    /**
     * [jpeg] turned a quarter: its orientation tag rewritten in place, or —
     * a JPEG with no EXIF at all — a smallest EXIF segment that holds only
     * the tag put in right after the file's first marker. Nothing else of
     * the file changes. Throws when [jpeg] isn't a JPEG.
     */
    fun turn(jpeg: ByteArray, clockwise: Boolean): ByteArray {
        require(jpeg.size >= 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
        val d = read(jpeg)
        val to = turned(d.orientation, clockwise)
        if (d.orientationAt >= 0) return jpeg.copyOf().also { out ->
            if (d.little) { out[d.orientationAt] = to.toByte(); out[d.orientationAt + 1] = 0 } else { out[d.orientationAt] = 0; out[d.orientationAt + 1] = to.toByte() }
        }
        // (a JPEG whose EXIF has no orientation tag is rare, and rewriting its table would move every offset after
        // it: such a file gets the small segment too only when it has no EXIF at all; else it is refused, said by the caller)
        require(tiffStart(jpeg) < 0) { "its details can't be rewritten" }
        val tiff = byteArrayOf(
            'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8,      // big-endian TIFF, first table at 8
            0, 1,                                                           // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, to.toByte(), 0, 0,             // Orientation, SHORT, 1 value
            0, 0, 0, 0,                                                     // no next table
        )
        val len = 2 + 6 + tiff.size
        val seg = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        return jpeg.copyOfRange(0, 2) + seg + jpeg.copyOfRange(2, jpeg.size)
    }

    /** What kind of picture [head] (a file's first bytes) starts: "jpeg", "png", "webp", "gif", or null. */
    fun format(head: ByteArray): String? = when {
        head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> "jpeg"
        head.size >= 8 && head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte() -> "png"
        head.size >= 12 && String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
        head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "GIF8" -> "gif"
        else -> null
    }
}
