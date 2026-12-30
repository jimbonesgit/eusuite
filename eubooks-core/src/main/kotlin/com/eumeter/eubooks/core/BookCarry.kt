package com.eumeter.eubooks.core

import com.eumeter.common.CarryLent
import com.eumeter.common.FreshStart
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
 * Since eubooks was started again with nothing (eu-common FreshStart), all of it stands one folder deeper, in that start's.
 *
 * One writer per file, so nothing can conflict. A book is known by its content's hash and checked against it before it
 * goes into the library.
 *
 * A BOOK LEAVES OR COMES BACK ONLY BY WHAT A PERSON DID WITH THAT VERY FILE, AND THAT IS WRITTEN DOWN (the fourth walk;
 * docs/EUBOOKS.md, "A book taken off, put back, replaced"). Three things are written ([Row]): ADDED, TAKEN OFF, and
 * REPLACED by another file of the same book. Taking off and replacing name every adding they knew of ([Row.over]); an
 * adding none of them knew of stands. So no clock decides between a removal and a book, and no date of a file counts.
 * What lies in the folder says little by itself.
 *
 * AWAY IS THE DISK GONE, NOT THE BOOKS CHANGED (the sixth walk: a folder tidied by hand was called away for good, and books
 * stopped being carried). The folder is known by itself: by a book that stood in it, by being the same folder on the disk
 * as when one did ([place]), or by another file of the same book. So:
 *
 *
 *   a file that is not there      nothing: its disk may be away, or it was lost. It is brought back, never taken off elsewhere
 *   the folder itself is not the one the books stood in ([place]), or is empty    nothing at all: nothing is read out of it and nothing is brought into it ([Standing.away])
 *   a file that this device had and that was taken off elsewhere    leaves, whatever its date
 *   a file that this device did not have, or had taken off itself   was put there by the person: added
 *   a file that was here and is not, while another file of the same book is   was replaced by that one
 */
class BookCarry(private val root: File, private val data: File, private val device: String, private val library: File,
    /** A library file's hash, remembered. */ private val hashOf: (File) -> String,
    /** Takes a file out of the library (the wastebasket where there is one). */ private val discard: (File) -> Boolean,
    /** Adds lines to a journal ([Keeper]: what cannot be written waits). */ private val append: (File, List<String>) -> Unit = SafeFile::appendLines,
    /** Of a file that was here once: the one of [among] that is the same book (Store, "which book"); null when none is. */ private val sameAs: (String, Set<String>) -> String? = { _, _ -> null },
    /** Whether that is still being found out of a file that is missing here: until then it is not brought back. */ private val weighing: (String) -> Boolean = { false },
    /** The start this device is at (FreshStart); empty: there was none. */ private val start: String = "") {

    /** One thing done with a book's file. [now]: it was replaced by that one. [over]: what it knew of ([key]): for an end the addings, for an adding the ends; null in a row of an older eubooks, which does not say. */
    data class Row(val id: String, val name: String, val size: Long, val title: String, val at: Long, val gone: Boolean, val now: String = "", val over: List<String>? = null, /** Whose journal it is in. */ val by: String = "") {
        val adds get() = !gone && now.isEmpty()
        val key get() = "$at.$by"
        fun toJson() = JSONObject().put("id", id).put("name", name).put("size", size).put("title", title).put("at", at).put("gone", gone).also { o ->
            if (now.isNotEmpty()) o.put("now", now); over?.let { o.put("over", org.json.JSONArray(it)) } }.toString()
        companion object {
            fun of(line: String, by: String = ""): Row? = runCatching {
                val o = JSONObject(line); val id = o.getString("id")
                if (!ID.matches(id)) null else Row(id, o.optString("name"), o.optLong("size"), o.optString("title"), o.optLong("at"), o.optBoolean("gone"),
                    o.optString("now").takeIf { ID.matches(it) }.orEmpty(), o.optJSONArray("over")?.let { a -> List(a.length()) { a.optString(it) } }, by)
            }.getOrNull()
        }
    }

    /** How a book's file stands by all its [rows]: it stands, it was taken off, or it was replaced ([now]). */
    class How(rows: List<Row>, device: String) {
        /** The newest row: its name, its size, its title. */
        val row = rows.maxWith(compareBy<Row> { it.at }.thenBy { it.gone })
        private val added = rows.filter { it.adds }
        private val ends = rows.filter { !it.adds }
        /**
         * Whether [e] ended the adding [a]. One of today's says so itself. AN OLDER EUBOOKS DOES NOT SAY WHAT IT KNEW, and from
         * that nothing is concluded: its removal ended the older one's addings before it, as it always read them itself, and
         * one of today's only where there is no other it can have meant. So its silence, or its clock, can bring a book back
         * and never take one away.
         */
        private fun ended(e: Row, a: Row): Boolean = e.over?.let { o -> a.key in o || o.any { k -> k.substringBefore('.') == "${a.at}" && added.none { it.key == k && !same(it, a) } } }
            ?: (a.at <= e.at && (a.over == null || added.none { it !== a && !same(it, a) && it.at <= e.at }))
        /**
         * ONE ADDING IN TWO JOURNALS is one: a device that got another name (a home copied to a second computer, a system put on
         * anew) wrote what it had said once more under the new one, and no removal named the copy: every book ever taken off
         * was on its way again, for good (the fifth walk). What ends the one ends the other, wherever that has happened already.
         */
        private fun same(x: Row, y: Row) = x.at == y.at && x.name == y.name && x.size == y.size && x.title == y.title && x.over == y.over
        val stands = added.any { a -> ends.none { ended(it, a) } }
        // (taken off by whoever knew of every adding; replaced where that is all that ended one of them: that takes nothing away)
        val gone = !stands && (ends.any { e -> e.gone && added.all { ended(e, it) } } || ends.none { it.now.isNotEmpty() })
        val now = if (stands || gone) "" else ends.maxByOrNull { it.at }?.now.orEmpty()
        /** Taken off or replaced on this very device, knowing all there was. */
        val endedHere = !stands && ends.filter { it.by == device }.let { mine -> added.all { a -> mine.any { ended(it, a) } } && mine.isNotEmpty() }
        /** The addings there were, for whoever ends them. */
        val known = added.map { it.key }
        /** The ends there were, for whoever adds it. */
        val ended = ends.map { it.key }
    }

    /** [here]: books in the library. [coming]: on another device and not whole here yet, with how much of each has come. */
    class Standing(val here: Int, val coming: List<Pair<Row, Int>>, /** Came and were not what they said. */ val broken: Int, /** Something in the library or the notes changed. */ val changed: Boolean,
        /** The library's folder is empty or not there, though books stood in it: nothing is concluded from that, and nothing brought into it. */ val away: Boolean = false,
        /** It is the very folder they stood in, and there is no book in it: it is there, and takes a book. */ val emptied: Boolean = false,
        /** Taken off on another device, and so here now: their names. */ val left: List<String> = emptyList(),
        /** Why books that came whole could not be put into the library, in words; null when they could. They wait, whole. */ val shut: String? = null,
        /** Files that lie here still and were replaced by another of the same book: each with that one. */ val replaced: Map<String, String> = emptyMap())

    private fun at(kind: String) = FreshStart.inside(kind, start)
    private val lines = File(root, at("books"))
    private val mine = File(data, "carried.txt")
    private val files = File(root, at("files"))

    fun all(): Map<String, How> = lines.listFiles { f -> f.name.endsWith(".jsonl") }.orEmpty().flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()).mapNotNull { Row.of(it, f.name.removeSuffix(".jsonl")) } }
        .groupBy { it.id }.mapValues { (_, r) -> How(r, device) }
    /** The newest row of each book. */
    fun rows(): Map<String, Row> = all().mapValues { it.value.row }

    /**
     * Which folder on the disk the library is: its number in the file system, so a folder of the same name that stands there
     * while the disk is away is another. Not the disk's own number, which changes when it is put in again. Null: not told.
     */
    private fun place(): String? = runCatching { java.nio.file.Files.readAttributes(library.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey()?.toString()?.let { INO.find(it)?.groupValues?.get(1) } }.getOrNull()
    private val placeFile = File(data, "library-place.txt")
    private fun placeWas(): String? = runCatching { placeFile.readText().trim().ifEmpty { null } }.getOrNull()

    /** What this device had: once in it, an id stays until its file leaves by a person's doing. A folder that is away changes nothing in it. */
    private fun known(): Set<String> = runCatching { mine.readLines().filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())
    private fun keepKnown(ids: Set<String>) { data.mkdirs(); SafeFile.writeText(mine, ids.sorted().joinToString("\n")) }
    private fun say(rows: List<Row>) { if (rows.isNotEmpty()) { lines.mkdirs(); val l = rows.map { it.toJson() }; append(own, l); append(File(lines, "$device.jsonl"), l) } }
    /**
     * What this device said, kept beside its other journals too: the carry folder goes when the person stops carrying, and
     * begun again without what was taken off or replaced, those books came back.
     */
    private val own = File(data, "shelf-$device.jsonl")
    private fun ownThere() { val there = File(lines, "$device.jsonl"); val before = File(data, "shelf.jsonl")
        // (kept without the device's name for some hours of 2026-12-26: what another journal has is that one's)
        if (!own.isFile && before.isFile) runCatching { val others = lines.listFiles { f -> f.name.endsWith(".jsonl") && f != there }.orEmpty().flatMapTo(HashSet()) { it.readLines() }
            val mine = before.readLines().filter { it.isNotBlank() && it !in others }; if (mine.isNotEmpty()) SafeFile.writeText(own, mine.joinToString("\n", postfix = "\n")); before.delete() }
        runCatching { val a = if (own.isFile) own.readLines() else emptyList(); val b = if (there.isFile) there.readLines() else emptyList(); if (a == b) return
            val all = (b + a).distinct(); if (all != b) SafeFile.writeText(there, all.joinToString("\n", postfix = "\n")); if (all != a) { data.mkdirs(); SafeFile.writeText(own, all.joinToString("\n", postfix = "\n")) } } }

    /**
     * Everything settled both ways. [books]: the library's book files. [empty]: there is no book in it at all (not even one
     * just being copied in). [anyway]: the person said that an empty library is meant. Call off the main thread; costs little when nothing changed.
     */
    fun settle(books: List<File>, now: Long = System.currentTimeMillis(), empty: Boolean = books.isEmpty(), anyway: Boolean = false, title: (File) -> String = { BookFiles.plainName(it.name) }): Standing {
        listOf("notes", "places", "state").forEach { File(root, at(it)).mkdirs() }; lines.mkdirs(); files.mkdirs()
        FreshStart.enter(root, start); FreshStart.tidy(root, start, LINES, listOf("files")); ownThere()
        var changed = journals("notes") or journals("places") or journals("state")
        val how = all().toMutableMap(); val known = known()
        val were = known.filter { how[it]?.stands == true }
        val here = place(); val same = here != null && here == placeWas()
        if (!anyway && were.isNotEmpty()) {
            val ids = books.mapTo(LinkedHashSet()) { hashOf(it) }
            // (of one single book: another in its place is another book, not another folder)
            val ours = ids.any { it in known } || same || were.size == 1 && ids.isNotEmpty() || ids.isNotEmpty() && were.any { sameAs(it, ids)?.let { n -> n != it } == true }
            if (empty || !ours) return Standing(0, emptyList(), 0, changed, away = true, emptied = empty && same)
        }
        if (here != null && !same && books.isNotEmpty()) { data.mkdirs(); SafeFile.writeText(placeFile, here) }
        val have = LinkedHashMap<String, File>(); val old = LinkedHashMap<String, String>(); val stuck = HashSet<String>(); val off = HashSet<String>()
        val fresh = LinkedHashMap<String, Row>(); val left = ArrayList<String>()
        for (f in books) {
            val id = hashOf(f); val h = how[id]
            if (id in have || id in old || id in stuck) { if (id in off && discard(f)) changed = true; continue }
            fun added() { if (f.isFile) { fresh[id] = Row(id, f.name, f.length(), title(f), maxOf(now, (h?.row?.at ?: 0) + 1), false, over = h?.ended.orEmpty(), by = device); have[id] = f } }
            when {
                h == null -> added()
                // (an older eubooks goes by the newest row alone: where that says "taken off" and it stands, it is said again)
                h.stands -> if (h.row.gone) added() else have[id] = f
                id !in known || h.endedHere -> added()
                h.now.isNotEmpty() -> old[id] = h.now
                // taken off on another device, and it is the same file that stood here then
                else -> { val name = title(f); off += id; stuck += id; if (discard(f)) { changed = true; left += name } else off -= id }
            }
        }
        say(fresh.values.toList())
        // a file that was here and is not, while another file of the same book is: replaced by that one
        val replaced = how.values.filter { it.stands && it.row.id !in have }.mapNotNull { h -> sameAs(h.row.id, have.keys)?.takeIf { it != h.row.id && it in have }?.let { h.row.copy(at = maxOf(now, h.row.at + 1), gone = false, now = it, over = h.known, by = device) } }
        say(replaced); val done = replaced.map { it.id }.toSet()

        // what came whole goes into the library
        val coming = ArrayList<Pair<Row, Int>>(); var broken = 0
        val whole = ArrayList<Pair<Row, List<File>>>()
        for (h in how.values) { val r = h.row
            if (!h.stands || r.id in have || r.id in done || weighing(r.id)) continue
            val n = CarryLent.pieces(r.size)
            val parts = (0 until n).map { File(root, CarryLent.name("${at("files")}/${r.id}", it)) }
            val got = parts.count { it.isFile && (it.length() > 0 || r.size == 0L) }
            if (got < n) coming += r to got * 100 / n else whole += r to parts
        }
        // (known before it stands here: ended between the two, it would be taken for one the person put there)
        val had = known + have.keys + old.keys - off
        if (whole.isNotEmpty()) keepKnown(had + whole.map { it.first.id })
        var shut: String? = null
        for ((r, parts) in whole) {
            // (nothing can be written there: they are no worse for it, and wait as they are)
            val f = if (shut != null) null else try { join(r, parts) } catch (e: CantWrite) { shut = Keeper.why(e); null }
            if (shut != null) { coming += r to 100; continue }
            if (f == null) { broken++; parts.forEach { it.delete() }; continue }
            have[r.id] = f; changed = true
        }
        // a book that is here needs no pieces of its own beside it; one that is gone has none to show
        fun ended(id: String) = id !in have && how[id]?.stands == false || id in done
        CarryLent.write(root, have.map { (id, f) -> CarryLent.Lent("${at("files")}/$id", f.length(), f) } + how.values.filter { ended(it.row.id) }.map { CarryLent.Lent("${at("files")}/${it.row.id}", it.row.size, File(""), hollow = true) }, CarryLent.From.Folder(library))
        files.listFiles().orEmpty().forEach { f -> CarryLent.piece("files/${f.name}")?.first?.removePrefix("files/")?.let { id -> if (id in have || ended(id)) f.delete() } }
        val now2 = had + have.keys - how.filter { (id, h) -> h.endedHere && id !in have }.keys
        if (now2 != known()) keepKnown(now2)
        return Standing(have.size, coming.sortedBy { it.first.at }, broken, changed, left = left, shut = shut, replaced = old)
    }

    /** [id] and every file that it replaced or that replaced it. */
    private fun group(id: String, how: Map<String, How>): Set<String> {
        val out = linkedSetOf(id); var n = 0
        while (n != out.size) { n = out.size; for ((a, h) in how) if (h.now.isNotEmpty() && (a in out || h.now in out)) { out += a; out += h.now } }
        return out
    }

    /**
     * The person took a book away everywhere: said to the other devices, of this file and of those it replaced (or that
     * replaced it): the book goes, not its newest file alone. Their files here are removed by the caller. All of them.
     */
    fun gone(id: String, now: Long = System.currentTimeMillis()): Set<String> {
        val how = all(); val ids = group(id, how)
        say(ids.mapNotNull { how[it] }.filter { !it.gone }.map { h -> h.row.copy(at = maxOf(now, h.row.at + 1), gone = true, now = "", over = h.known) })
        return ids
    }

    /** The person gave this very file to eubooks: where it was taken off or replaced, it stands again. */
    fun added(id: String, f: File, title: String, now: Long = System.currentTimeMillis()) {
        val h = all()[id] ?: return
        if (!h.stands) say(listOf(Row(id, f.name, f.length(), title, maxOf(now, h.row.at + 1), false, over = h.ended)))
    }

    private fun join(r: Row, parts: List<File>): File? {
        val tmp = File(library, ".${r.id}.part")
        return try {
            cantWrite { library.mkdirs() }
            val md = MessageDigest.getInstance("SHA-256")
            cantWrite { Outward(tmp.outputStream()) }.use { o -> for (p in parts) { val b = p.readBytes(); md.update(b); o.write(b) } }
            if (md.digest().take(16).joinToString("") { "%02x".format(it) } != r.id) { tmp.delete(); return null }
            val to = free(library, r.name)
            if (!tmp.renameTo(to)) { cantWrite { tmp.copyTo(to) }; tmp.delete() }
            to
        } catch (e: CantWrite) { tmp.delete(); throw e } catch (e: Exception) { tmp.delete(); null }
    }

    /** This device's journal out, the others' in. True when something of another device's came. */
    private fun journals(kind: String): Boolean {
        val own = File(data, kind); val out = File(root, at(kind))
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
        /** Where the lines are, in the carry folder. */
        val LINES = listOf("notes", "places", "state", "books")

        /**
         * This device goes to [start]: said, with the names it wrote under before ([devices]), and every book carried before it is
         * made empty pieces, once. Not as hollow lent ones: those stand only as long as somebody remembers to list them.
         */
        fun enter(root: File, start: String, devices: Collection<String>) {
            for (f in File(root, "books").walkTopDown().onEnter { it.name != start }.filter { it.isFile && it.name.endsWith(".jsonl") }.toList()) {
                val dir = "files" + f.parentFile.relativeTo(File(root, "books")).path.let { if (it.isEmpty()) "" else "/$it" }
                for (r in runCatching { f.readLines() }.getOrDefault(emptyList()).mapNotNull { Row.of(it) }.distinctBy { it.id }) if (r.size in 0..(4L shl 30)) for (n in 0 until CarryLent.pieces(r.size))
                    File(root, CarryLent.name("$dir/${r.id}", n)).let { if (!it.isFile || it.length() > 0) { it.parentFile.mkdirs(); it.writeText("") } }
            }
            File(root, CarryLent.FILE).delete()
            FreshStart.enter(root, start, devices); FreshStart.tidy(root, start, LINES, listOf("files"))
        }
        private val INO = Regex("""ino=(\d+)""")
        private val ID = Regex("[0-9a-f]{32}")
        private val PART = Regex("""([A-Za-z0-9_-]+)\.(\d{3})\.jsonl""")
        /** A journal another device's words were brought in. */
        fun isOthers(name: String): Boolean = part(name) != null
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
