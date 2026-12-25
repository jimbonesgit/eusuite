package com.eumeter.eureferences

import java.io.File
import java.security.MessageDigest

/**
 * ONE PDF AT A TIME, FROM THE COMPUTER TO THE PHONE (docs/EUREFERENCES.md "A PDF on the phone, when asked for"; Jim,
 * 2026-12-21: "keep it available to download not downloaded everything all at once").
 *
 * eureferences opens no connection. The computer LENDS its linked PDFs to eusync, the family's carrier, the way eubooks
 * lends its books (eu-common `CarryLent`: a `.lent` list in the carry folder, each file standing for pieces of 500 KB
 * named by its content, `files/<hash>.00000` …). A phone says which ones it WANTS, and eusync brings the pieces of those
 * and of no others into the phone's carry folder; here they are put together, checked against the hash, kept, and the
 * pieces deleted. Nothing in this file knows eusync: it reads and writes plain files, and tests stand a few lines in
 * for the carrier.
 *
 * The names and sizes here are eu-common's `CarryLent`'s (this module depends on nothing, so they are said again and a
 * test holds the two together).
 */
object PdfCarry {
    const val PIECE = 500 * 1024
    const val LENT = ".lent"
    const val DIR = "files"
    private val HASH = Regex("[0-9a-f]{32}")

    fun isHash(s: String): Boolean = HASH.matches(s)
    fun pieces(size: Long): Int = ((size + PIECE - 1) / PIECE).toInt().coerceAtLeast(1)
    /** What a file's pieces are called, without the piece's number: "files/<hash>". */
    fun path(hash: String): String = "$DIR/$hash"
    fun piece(hash: String, n: Int): String = path(hash) + "." + n.toString().padStart(5, '0')
    fun sizeOf(size: Long, n: Int): Long = (size - n.toLong() * PIECE).coerceIn(0, PIECE.toLong())

    /** What names a file by its content: the first 32 hex digits of its SHA-256. The file is read once, never held whole. */
    fun hash(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(1 shl 16)
        f.inputStream().use { i -> while (true) { val n = i.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
        return d.digest().take(16).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
    }

    /** "3.2 MB", "640 KB". */
    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "${round1(bytes / (1L shl 30).toDouble())} GB"
        bytes >= 1L shl 20 -> "${round1(bytes / (1L shl 20).toDouble())} MB"
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes bytes"
    }
    private fun round1(v: Double): String = (Math.round(v * 10) / 10.0).let { if (it >= 100 || it == Math.floor(it)) it.toLong().toString() else it.toString() }
}

/**
 * WHICH LINKS WERE NOT MADE ON THIS COMPUTER (2026-12-25, docs/EUREFERENCES.md; docs/EUSYNC_SPEC.md §17). A linked file
 * is named by its path, and with one library on every device a path can come in a line that another device wrote, or
 * that someone else put into the storage: `~/.ssh/…` under the title "paper.pdf". Lending read whatever stood there and
 * eusync sent it. So [LibrarySync] writes down each path that came from outside ([came]), and such a file is read out
 * only when its content is what the line already says it is ([mayLend]): the other side then learns nothing it did not
 * know. A link the person makes here is their own word ([ours]). The list is this device's alone, beside the library
 * and never in the carry folder.
 */
class LinksFromElsewhere(home: File, private val save: (File, String) -> Unit) {
    private val file = File(home, "links-elsewhere.txt"); private val state = File(home, "sync.json")
    /** Null: never written on this device. Read from the disk only when the file is another than the one read last. */
    private fun read(): Set<String>? { if (!file.exists()) return null
        val now = file.lastModified() to file.length(); val key = file.absolutePath; held[key]?.let { (at, s) -> if (at == now) return s }
        return runCatching { file.readLines().filter { it.isNotEmpty() }.toSet() }.getOrNull()?.also { held[key] = now to it } }
    val begun: Boolean get() = file.exists()
    private fun put(s: Set<String>) { file.absoluteFile.parentFile?.mkdirs(); save(file, s.joinToString("") { it + "\n" }); held[file.absolutePath] = (file.lastModified() to file.length()) to s }
    private fun line(p: String) = p.replace('\n', ' ').replace('\r', ' ')
    fun came(paths: Collection<String>) = synchronized(held) { val had = read(); val now = had.orEmpty() + paths.map(::line); if (now != had) put(now) }
    fun ours(path: String) = ours(listOf(path))
    /** [paths] are this device's own: the person linked them here, or this computer's own Zotero names them. */
    fun ours(paths: Collection<String>) = synchronized(held) { val had = read(); if (had != null) { val now = had - paths.mapTo(HashSet(), ::line); if (now.size != had.size) put(now) } }
    /** The path came from another device. Unknown (this device carried the library before the list was kept, and the list is not made yet): yes, to be sure. */
    fun elsewhere(path: String): Boolean = synchronized(held) { read()?.let { line(path) in it } ?: state.exists() }

    companion object {
        private val held = HashMap<String, Pair<Pair<Long, Long>, Set<String>>>()
        /** [f] is a PDF by what is in it, not by what it is called. */
        fun isPdf(f: File): Boolean = runCatching { f.isFile && f.inputStream().use { i -> val b = ByteArray(1024); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n, Charsets.ISO_8859_1) }.contains("%PDF-") }.getOrDefault(false)
    }
    /** Why a file may be read out of this computer, or not. */
    enum class May { YES, /** Not a PDF, whatever it is called. */ NO_PDF, /** Linked on another device, and not known to be the file that device means: it changed here, or it is another. */ ANOTHER }
    /** Whether [f] may be read out of this computer: a PDF, and where the link came from elsewhere, one whose content the link already names. */
    fun may(f: Linked, known: FileHashes): May { val x = File(f.path); if (known.of(x) == null && !isPdf(x)) return May.NO_PDF
        return if (!elsewhere(f.path) || f.hash.isNotEmpty() && f.size == x.length() && known.hash(x) == f.hash) May.YES else May.ANOTHER }
    fun mayLend(f: Linked, known: FileHashes = FileHashes(null) { _, _ -> }): Boolean = may(f, known) == May.YES
}

/**
 * WHAT NAMES EACH PDF'S CONTENT, READ ONCE (the fifth walk: every linked PDF that came from another device was read whole
 * at every start, every link and every search). A file is known by its path, its size and the time it was last written:
 * while those are as they were, it is not opened. Kept beside the library ([home]; null: in memory only), on this device
 * alone. Only PDFs are in it. Any thread.
 */
class FileHashes(home: File?, private val save: (File, String) -> Unit) {
    private class Known(val size: Long, val time: Long, val hash: String)
    private val file = home?.let { File(it, "file-hashes.txt") }; private var dirty = 0
    private val all: HashMap<String, Known> by lazy { val m = HashMap<String, Known>()
        runCatching { file?.takeIf { it.isFile }?.forEachLine { l -> val p = l.split('\t', limit = 4); if (p.size == 4 && PdfCarry.isHash(p[0])) m[p[3]] = Known(p[1].toLong(), p[2].toLong(), p[0]) } }; m }
    private fun key(f: File) = f.absolutePath
    /** The name of [f]'s content, where it is known without reading it. */
    @Synchronized fun of(f: File): String? = all[key(f)]?.takeIf { it.size == f.length() && it.time == f.lastModified() && it.time > 0 }?.hash
    /** The same, read where it is not known; null when it is no PDF or cannot be read. The file is read outside the lock. */
    fun hash(f: File): String? { of(f)?.let { return it }
        val size = f.length(); val time = f.lastModified(); if (!LinksFromElsewhere.isPdf(f)) return null
        val h = runCatching { PdfCarry.hash(f) }.getOrNull() ?: return null
        // (written to while it was read: it is read again the next time)
        if (f.length() == size && f.lastModified() == time) synchronized(this) { if ('\n' !in key(f)) { all[key(f)] = Known(size, time, h); dirty++ } }
        return h }
    @Synchronized fun keep() { if (file == null || dirty == 0) return; dirty = 0; file.absoluteFile.parentFile?.mkdirs(); save(file, all.entries.sortedBy { it.key }.joinToString("") { (k, v) -> "${v.hash}\t${v.size}\t${v.time}\t$k\n" }) }
}

/**
 * THE COMPUTER'S HALF: which files stand for which pieces. [carry] is the folder eusync looks into
 * (`~/.local/share/eureferences/carry`). Nothing is copied: eusync reads each piece out of the PDF where it is.
 */
class PdfLend(private val carry: File, private val save: (File, String) -> Unit) {
    data class Lent(val hash: String, val size: Long, val file: File, /** Taken away: its pieces go on as empty ones, so they stop taking room wherever they were carried to. */ val hollow: Boolean = false)

    private val list = File(carry, PdfCarry.LENT)

    fun lent(): List<Lent> = runCatching { list.takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().mapNotNull { l ->
        val p = l.split('\t', limit = 4); if (p.size < 4) return@mapNotNull null
        val hash = p[0].removePrefix(PdfCarry.DIR + "/"); if (!PdfCarry.isHash(hash)) return@mapNotNull null
        Lent(hash, p[1].toLongOrNull() ?: return@mapNotNull null, File(p[3]), p[2] == "1")
    }

    /**
     * [now] is what is lent from here on. What was lent before and is not among them is made hollow, never just dropped:
     * a carry folder forgets nothing by a file being missing, so only an empty piece frees the room a full one took.
     */
    fun lend(now: List<Lent>, known: FileHashes = FileHashes(null) { _, _ -> }) {
        val by = LinkedHashMap<String, Lent>()
        for (l in now) if (PdfCarry.isHash(l.hash) && (known.of(l.file) != null || LinksFromElsewhere.isPdf(l.file))) by.putIfAbsent(l.hash, l.copy(hollow = false))
        for (old in lent()) if (old.hash !in by) by[old.hash] = old.copy(hollow = true)
        val text = by.values.joinToString("") { "${PdfCarry.path(it.hash)}\t${it.size}\t${if (it.hollow) 1 else 0}\t${it.file.path}\n" }
        if (!list.isFile && by.isEmpty() || list.isFile && list.readText() == text) return
        carry.mkdirs(); save(list, text)
    }
}

/**
 * THE PHONE'S HALF. [carry]: the folder eusync writes the pieces into (the app's own `files/carry`). [keep]: where a
 * PDF that arrived is kept (`files/pdf`), with the list of what is wanted (`want.txt`), which is NOT in the carry folder:
 * it is this device's alone and is told to eusync with the folder's list, never carried.
 */
class PdfKeep(private val carry: File, private val keep: File, private val save: (File, String) -> Unit) {
    private val wantFile = File(keep, "want.txt")

    /** What came of one wanted file when it was looked at ([settle]). */
    class Settled(val hash: String, /** It is here now. */ val here: Boolean, /** Why it will not come, in words; null while it is here or still coming. */ val failed: String? = null)

    @Synchronized fun wanted(): Map<String, Long> = runCatching { wantFile.takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().mapNotNull { l ->
        val p = l.split('\t'); val hash = p[0].removePrefix(PdfCarry.DIR + "/")
        if (p.size < 2 || !PdfCarry.isHash(hash)) null else hash to (p[1].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null)
    }.toMap()

    /** The want list as eusync is told it: "files/<hash>\t<size>" a line. Empty: nothing is wanted, and nothing is to be brought. */
    fun wantText(): String = wanted().entries.joinToString("") { "${PdfCarry.path(it.key)}\t${it.value}\n" }

    private fun write(w: Map<String, Long>) { keep.mkdirs(); save(wantFile, w.entries.joinToString("") { "${PdfCarry.path(it.key)}\t${it.value}\n" }) }

    /** Asks for one file. False when it is here already, or [hash] and [size] name nothing that can be asked for. */
    @Synchronized fun want(hash: String, size: Long): Boolean {
        if (!PdfCarry.isHash(hash) || size <= 0 || here(hash) != null) return false
        val w = wanted(); if (hash !in w) write(w + (hash to size)); return true
    }

    /** No longer asked for; the pieces that had come are deleted. */
    @Synchronized fun unwant(hash: String) { val w = wanted(); if (hash in w) write(w - hash); dropPieces(hash) }

    private fun pieceFiles(hash: String, size: Long): List<File> = (0 until PdfCarry.pieces(size)).map { File(carry, PdfCarry.piece(hash, it)) }
    private fun dropPieces(hash: String) { File(carry, PdfCarry.DIR).listFiles { f -> f.name.startsWith("$hash.") }?.forEach { it.delete() } }

    /** How many of its pieces are here, of how many. Null when it is not wanted. */
    fun progress(hash: String): Pair<Int, Int>? { val size = wanted()[hash] ?: return null; val l = pieceFiles(hash, size); return l.count { it.isFile } to l.size }

    private fun file(hash: String) = File(keep, "$hash.pdf")
    /** The PDF, when it is kept on this device. */
    fun here(hash: String): File? = if (PdfCarry.isHash(hash)) file(hash).takeIf { it.isFile } else null

    /** Every PDF kept here, with its size. */
    fun kept(): Map<String, Long> = keep.listFiles { f -> f.isFile && f.name.endsWith(".pdf") && PdfCarry.isHash(f.name.removeSuffix(".pdf")) }.orEmpty().associate { it.name.removeSuffix(".pdf") to it.length() }

    /** Removed from this device. It stays on the computer, and can be asked for again. */
    @Synchronized fun letGo(hash: String) { if (PdfCarry.isHash(hash)) { file(hash).delete(); File(keep, "$hash.pdf.part").delete() } }

    /**
     * Looks at what has come. A file whose pieces are all here is put together and checked: only one whose content is
     * what its name says is kept. Then its pieces are deleted and it is no longer wanted. One that came wrong, or that the
     * computer no longer lends (its pieces came empty), is said and no longer wanted, so nothing is fetched in a circle.
     */
    @Synchronized fun settle(): List<Settled> {
        val out = ArrayList<Settled>()
        for ((hash, size) in wanted()) {
            if (file(hash).isFile) { unwant(hash); out += Settled(hash, true); continue }
            val l = pieceFiles(hash, size)
            if (l.any { !it.isFile }) continue
            if (l.all { it.length() == 0L }) { unwant(hash); out += Settled(hash, false, "Your computer no longer offers this file."); continue }
            if (l.withIndex().any { (n, f) -> f.length() != PdfCarry.sizeOf(size, n) }) { unwant(hash); out += Settled(hash, false, "It did not arrive whole. Ask for it again."); continue }
            keep.mkdirs(); val part = File(keep, "$hash.pdf.part")
            part.outputStream().use { o -> for (f in l) f.inputStream().use { it.copyTo(o) } }
            if (PdfCarry.hash(part) != hash) { part.delete(); unwant(hash); out += Settled(hash, false, "What arrived is not the file your computer has. Ask for it again."); continue }
            if (!part.renameTo(file(hash))) { part.delete(); out += Settled(hash, false, "It could not be kept on this device."); continue }
            unwant(hash); out += Settled(hash, true)
        }
        return out
    }
}

/**
 * THE WORDS OF THE PDFS, FOR SEARCHING INSIDE THEM (docs/EUREFERENCES.md "Search inside the PDFs"). One plain text file a
 * PDF in `words/` beside the library, named by the PDF's content ([PdfCarry.hash]) and holding its words folded as the
 * search folds what is typed. Made the first time it is searched for, from the file where it is; the PDF is only read.
 */
class PdfWords(dir: File, private val save: (File, String) -> Unit) {
    private val at = File(dir, "words")
    private fun file(hash: String) = File(at, "$hash.txt")
    fun has(hash: String): Boolean = PdfCarry.isHash(hash) && file(hash).isFile
    /** [pages]: the words of each page as they stand in the file. A scan has none, and is kept as having none. */
    fun put(hash: String, pages: List<String>) { if (!PdfCarry.isHash(hash)) return; at.mkdirs(); save(file(hash), " " + Names.fold(pages.joinToString(" "))) }
    /** Which of [among] have every one of [folded] beginning a word in them: the rule of the search everywhere else. */
    fun find(folded: List<String>, among: Collection<String>): Set<String> =
        if (folded.isEmpty()) emptySet() else among.toSet().filter { h -> has(h) && runCatching { file(h).readText() }.getOrNull()?.let { t -> folded.all { t.contains(" $it") } } == true }.toSet()
}
