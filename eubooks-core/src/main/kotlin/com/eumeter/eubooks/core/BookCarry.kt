package com.eumeter.eubooks.core

import com.eumeter.common.CarryLent
import com.eumeter.common.SafeFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * THE PERSON'S BOOKS ON ALL THEIR DEVICES (Jim, 2026-12-20: "of course want my books across devices!";
 * docs/EUBOOKS.md §5½). eubooks has no internet. What it wants carried stands in its carry folder, and eusync takes it
 * (eusync-core BooksPass):
 *
 *   notes/<device>.000.jsonl    each device's highlights, notes and bookmarks, its own journal in parts
 *   places/<device>.000.jsonl   where each device is in each book
 *   state/<device>.000.jsonl    what the person said of a book: read, its title corrected, its cover ([BookState])
 *   books/<device>.jsonl        the shelf: a row for each book added or taken away ([Row])
 *   files/<hash>.00000          the books themselves, lent in pieces out of the library's own files (CarryLent)
 *
 * One writer per file, so nothing can conflict. A book is known by its content's hash and checked against it before it
 * goes into the library. The only thing that takes a book away from another device is its "gone" row: a file missing
 * somewhere is brought back, never removed elsewhere.
 */
class BookCarry(private val root: File, private val data: File, private val device: String, private val library: File,
    /** A library file's hash, remembered. */ private val hashOf: (File) -> String,
    /** Takes a file out of the library (the wastebasket where there is one). */ private val discard: (File) -> Boolean,
    /** Adds lines to a journal ([Keeper]: what cannot be written waits). */ private val append: (File, List<String>) -> Unit = SafeFile::appendLines,
    /** A book that need not come here: the same book stands here in a newer file (Store, "which book"). */ private val stands: (String) -> Boolean = { false }) {

    /** The newest row of a book over all devices is how it stands. */
    data class Row(val id: String, val name: String, val size: Long, val title: String, val at: Long, val gone: Boolean) {
        fun toJson() = JSONObject().put("id", id).put("name", name).put("size", size).put("title", title).put("at", at).put("gone", gone).toString()
        companion object {
            fun of(line: String): Row? = runCatching {
                val o = JSONObject(line); val id = o.getString("id")
                if (!ID.matches(id)) null else Row(id, o.optString("name"), o.optLong("size"), o.optString("title"), o.optLong("at"), o.optBoolean("gone"))
            }.getOrNull()
        }
    }

    /** [here]: books in the library. [coming]: on another device and not whole here yet, with how much of each has come. */
    class Standing(val here: Int, val coming: List<Pair<Row, Int>>, /** Came and were not what they said. */ val broken: Int, /** Something in the library or the notes changed. */ val changed: Boolean)

    private val lines = File(root, "books")
    private val mine = File(data, "carried.txt")
    private val files = File(root, "files")

    fun rows(): Map<String, Row> = lines.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).mapNotNull(Row::of) }
        .groupBy { it.id }.mapValues { (_, r) -> r.maxWith(compareBy<Row> { it.at }.thenBy { it.gone }) }

    /** Everything settled both ways. [books]: the library's book files. Call off the main thread; costs little when nothing changed. */
    fun settle(books: List<File>, now: Long = System.currentTimeMillis(), title: (File) -> String = { BookFiles.plainName(it.name) }): Standing {
        listOf("notes", "places", "state").forEach { File(root, it).mkdirs() }; lines.mkdirs(); files.mkdirs()
        var changed = journals("notes") or journals("places") or journals("state")
        val rows = rows().toMutableMap()
        val known = runCatching { mine.readLines().toSet() }.getOrDefault(emptySet())
        val have = LinkedHashMap<String, File>()
        val fresh = ArrayList<Row>()
        for (f in books) {
            val id = hashOf(f)
            val r = rows[id]
            if (r != null && r.gone && id in known && f.lastModified() <= r.at) {
                // taken away on another device, and it was the same book that stood here then
                if (discard(f)) { changed = true; continue }
            }
            if (have.putIfAbsent(id, f) != null) continue
            if (r == null || r.gone) fresh += Row(id, f.name, f.length(), title(f), maxOf(now, (r?.at ?: 0) + 1), false).also { rows[id] = it }
        }
        if (fresh.isNotEmpty()) append(File(lines, "$device.jsonl"), fresh.map { it.toJson() })

        // what came whole goes into the library
        val coming = ArrayList<Pair<Row, Int>>(); var broken = 0
        for (r in rows.values) {
            if (r.gone || r.id in have || stands(r.id)) continue
            val n = CarryLent.pieces(r.size)
            val parts = (0 until n).map { File(root, CarryLent.name("files/${r.id}", it)) }
            val got = parts.count { it.isFile && (it.length() > 0 || r.size == 0L) }
            if (got < n) { coming += r to got * 100 / n; continue }
            val f = join(r, parts)
            if (f == null) { broken++; parts.forEach { it.delete() }; continue }
            have[r.id] = f; changed = true
        }
        // a book that is here needs no pieces of its own beside it; one that is gone has none to show
        CarryLent.write(root, have.map { (id, f) -> CarryLent.Lent("files/$id", f.length(), f) } + rows.values.filter { it.gone }.map { CarryLent.Lent("files/${it.id}", it.size, File(""), hollow = true) }, CarryLent.From.Folder(library))
        files.listFiles().orEmpty().forEach { f -> CarryLent.piece("files/${f.name}")?.first?.removePrefix("files/")?.let { id -> if (id in have || rows[id]?.gone == true) f.delete() } }
        val now2 = have.keys.sorted()
        if (now2.toSet() != known) { data.mkdirs(); SafeFile.writeText(mine, now2.joinToString("\n")) }
        return Standing(have.size, coming.sortedBy { it.first.at }, broken, changed)
    }

    /** The person took a book away everywhere: said to the other devices. Its file here is removed by the caller. */
    fun gone(id: String, now: Long = System.currentTimeMillis()) {
        val r = rows()[id] ?: return
        lines.mkdirs()
        append(File(lines, "$device.jsonl"), listOf(r.copy(at = maxOf(now, r.at + 1), gone = true).toJson()))
    }

    private fun join(r: Row, parts: List<File>): File? {
        val tmp = File(library, ".${r.id}.part")
        return runCatching {
            library.mkdirs()
            val md = MessageDigest.getInstance("SHA-256")
            tmp.outputStream().use { o -> for (p in parts) { val b = p.readBytes(); md.update(b); o.write(b) } }
            if (md.digest().take(16).joinToString("") { "%02x".format(it) } != r.id) { tmp.delete(); return null }
            val to = free(library, r.name)
            if (!tmp.renameTo(to)) { tmp.copyTo(to); tmp.delete() }
            to
        }.getOrElse { tmp.delete(); null }
    }

    /** This device's journal out, the others' in. True when something of another device's came. */
    private fun journals(kind: String): Boolean {
        val own = File(data, kind); val out = File(root, kind)
        val mineNow = File(own, "$device.jsonl").takeIf { it.isFile }?.readText().orEmpty()
        val parts = cut(mineNow)
        for ((i, t) in parts.withIndex()) put(File(out, "$device.%03d.jsonl".format(java.util.Locale.ROOT, i)), t)
        // the journal was made shorter: the parts past its end stay as empty ones (nothing is deleted by being missing)
        out.listFiles().orEmpty().forEach { f -> part(f.name)?.let { (d, n) -> if (d == device && n >= parts.size) put(f, "") } }
        var came = false
        for (f in out.listFiles().orEmpty()) {
            val (d, _) = part(f.name) ?: continue
            if (d == device) continue
            val here = File(own, f.name)
            if (here.isFile && here.length() == f.length() && here.lastModified() >= f.lastModified()) continue
            if (put(here, runCatching { f.readText() }.getOrNull() ?: continue)) came = true
            here.setLastModified(maxOf(here.lastModified(), f.lastModified()))
        }
        return came
    }

    private fun put(f: File, text: String): Boolean {
        if (f.isFile && f.readText() == text) return false
        f.parentFile.mkdirs(); SafeFile.writeText(f, text); return true
    }

    companion object {
        private val ID = Regex("[0-9a-f]{32}")
        private val PART = Regex("""([A-Za-z0-9_-]+)\.(\d{3})\.jsonl""")
        internal fun part(name: String): Pair<String, Int>? = PART.matchEntire(name)?.let { it.groupValues[1] to it.groupValues[2].toInt() }

        /** A journal in parts a carry folder takes, cut between lines. */
        internal fun cut(text: String, most: Int = 400_000): List<String> {
            if (text.isEmpty()) return emptyList()
            val out = ArrayList<String>(); val sb = StringBuilder(); var bytes = 0
            for (l in text.lineSequence()) {
                if (l.isEmpty()) continue
                val n = l.toByteArray().size + 1
                if (bytes > 0 && bytes + n > most) { out += sb.toString(); sb.setLength(0); bytes = 0 }
                sb.append(l).append('\n'); bytes += n
            }
            if (sb.isNotEmpty()) out += sb.toString()
            return out
        }

        /** A free name in [dir] for [name]: "Book.pdf", "Book (2).pdf". */
        fun free(dir: File, name: String): File {
            val safe = name.substringAfterLast('/').replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').ifBlank { "book" }
            var f = File(dir, safe); var n = 2
            while (f.exists()) f = File(dir, BookFiles.plainName(safe) + " (${n++})" + BookFiles.extOf(safe))
            return f
        }
    }
}
