package com.eumeter.common

import java.io.File
import java.io.RandomAccessFile

/**
 * LARGE FILES IN A CARRY FOLDER WITHOUT A SECOND COPY OF THEM (2026-12-20, docs/EUSUITE.md §4; eubooks' books).
 *
 * A carry file is at most half a megabyte, and a carry folder is a copy of what an app keeps. A library of books is
 * neither small nor worth keeping twice. So the app writes one list into its carry folder, [FILE]: this file of mine
 * stands for those pieces. eusync then sees the pieces (`<path>.00000`, `.00001`, …) and reads each one straight out of
 * the app's own file. What arrives from another device is written as ordinary pieces; the app puts them together,
 * checks them, keeps the result in its library, lends that, and takes the pieces away.
 *
 * A piece never changes: its path names its content (a hash). So its standing says its size and no time, and a piece
 * that became part of a library file is not read and sent again.
 *
 * Nothing is deleted from a carry folder by being missing somewhere (eusync's carry mode), so a file taken away
 * everywhere is made HOLLOW: its pieces go on as empty ones.
 *
 * THE LIST IS BELIEVED ONLY SO FAR (2026-12-25, docs/EUSYNC_SPEC.md §17). It says "read these bytes there", and until
 * then a list put into the record's storage by someone else came down like any file and was obeyed: eusync read and
 * uploaded any file of the account. Now it is the app's own word twice over: no list comes from outside ([CarryNames]),
 * and whoever reads one says which app's it is and so where its files can be ([From]), asked again at every read.
 */
object CarryLent {
    /** WHERE AN APP'S LENT FILES CAN BE. Known to the reader from which app it is, never from the list. */
    sealed class From {
        /** The app lends nothing: a list found in its folder is nobody's, and is removed ([clean]). */
        object Nothing : From()
        /** Files of [dir], the app's library, themselves: no link that leads out of it, no way round through `..`. */
        class Folder(val dir: File) : From()
        /**
         * eureferences on a computer: the person links PDFs wherever they stand (Zotero's folder, a folder of papers), so
         * no one folder holds them. A file is read only if it IS a PDF and its content is what its pieces are named by:
         * a list can then name nothing whose content is not known already.
         */
        object Pdfs : From()

        /** [l] may stand in a list here (its file need not be there just now). Nothing is read but a PDF's first bytes. */
        internal fun takes(l: Lent): Boolean = when (this) {
            is Nothing -> false
            is Folder -> l.hollow || runCatching { l.file.path.split('/').none { it == ".." } && l.file.canonicalPath.startsWith(dir.canonicalPath + File.separator) }.getOrDefault(false)
            is Pdfs -> l.hollow || !l.file.exists() || l.file.isFile && Known.pdf(l.file)
        }
        /** The bytes of [l]'s file may leave: [takes], and for [Pdfs] the content is what the name says. */
        internal fun gives(l: Lent): Boolean = takes(l) && l.file.isFile && (this !is Pdfs || Known.hash(l.file) == l.path.substringAfterLast('/'))

        companion object {
            /** On a computer, by the app's name in [EuApps]: [home] is the person's home. */
            fun onComputer(app: EuApps.App, home: File): From = when (app) {
                EuApps.EUBOOKS -> Folder(File(home, "Documents/eubooks"))
                EuApps.EUREFERENCES -> Pdfs
                else -> Nothing
            }
            /** On a phone, by the app's package: [files] is that app's own private folder. */
            fun onPhone(pkg: String, files: File): From = if (pkg == EuApps.EUBOOKS.androidPackage) Folder(File(files, "books")) else Nothing
        }
    }

    /** What was learnt of a file by reading it, while its size and time stay as they were. */
    private object Known {
        private val pdfs = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        private val hashes = java.util.concurrent.ConcurrentHashMap<String, String>()
        private fun key(f: File) = "${f.length()}:${f.lastModified()}:${f.path}"
        private fun <T : Any> of(m: java.util.concurrent.ConcurrentHashMap<String, T>, f: File, read: () -> T): T? {
            val k = key(f); m[k]?.let { return it }
            val v = runCatching(read).getOrNull() ?: return null
            if (m.size > 50_000) m.clear()
            // (written while it was read: not kept, asked again)
            if (key(f) == k) m[k] = v
            return v
        }
        fun pdf(f: File): Boolean = of(pdfs, f) { String(f.inputStream().use { i -> val b = ByteArray(1024); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) }, Charsets.ISO_8859_1).contains("%PDF-") } == true
        /** As the apps name content: the first 32 hex digits of its SHA-256. As a stream. */
        fun hash(f: File): String? = of(hashes, f) {
            val md = java.security.MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 16)
            f.inputStream().use { i -> while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            md.digest().take(16).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        }
    }

    const val FILE = ".lent"
    const val PIECE = 500 * 1024

    /** [path]: what the pieces are called ("files/<hash>"). [file]: where the bytes are. [hollow]: taken away; the pieces are empty. */
    data class Lent(val path: String, val size: Long, val file: File, val hollow: Boolean = false) {
        val pieces: Int get() = pieces(size)
    }

    fun pieces(size: Long): Int = ((size + PIECE - 1) / PIECE).toInt().coerceAtLeast(1)
    fun name(path: String, n: Int): String = "$path.%05d".format(java.util.Locale.ROOT, n)

    private val NAME = Regex("""(.*/[0-9a-f]{32})\.(\d{5})""")
    /** "files/<hash>.00003" → ("files/<hash>", 3); null for any other file. */
    fun piece(relpath: String): Pair<String, Int>? = NAME.matchEntire(relpath)?.let { it.groupValues[1] to it.groupValues[2].toInt() }
    /** How a piece stands: its size alone. Null for a file that is no piece. */
    fun stat(relpath: String, size: Long): String? = if (piece(relpath) == null) null else "$size:0"

    /** The app says what it lends. What does not lie where its lent files can be ([from]) is not written down. */
    fun write(root: File, all: List<Lent>, from: From) {
        val text = all.filter(from::takes).joinToString("") { "${it.path}\t${it.size}\t${if (it.hollow) 1 else 0}\t${it.file.path}\n" }
        val f = File(root, FILE)
        if (!f.isFile && text.isEmpty() || f.isFile && f.readText() == text) return
        root.mkdirs(); SafeFile.writeText(f, text)
    }

    /** The list as it stands, not yet judged ([From]). */
    fun read(root: File): List<Lent> = runCatching { File(root, FILE).takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().mapNotNull { l ->
        val p = l.split('\t', limit = 4)
        if (p.size < 4 || piece(name(p[0], 0)) == null || !CarryNames.carried(p[0])) null else Lent(p[0], p[1].toLongOrNull()?.takeIf { it in 0..MAX } ?: return@mapNotNull null, File(p[3]), p[2] == "1")
    }

    /** What of the list holds: it may be lent ([from]) and stands as it was lent. */
    private fun standing(root: File, from: From): List<Lent> = if (from is From.Nothing) emptyList() else read(root).filter { from.takes(it) && (it.hollow || it.file.length() == it.size) }

    /**
     * A LIST THAT IS NOT THE APP'S, FOUND HERE (a device that took one from the storage before 2026-12-25): the lines that
     * point where the app's files cannot be are taken out, and the whole list where the app lends nothing. Only the list
     * is changed, never a file it names. How many lines went; 0 is the usual answer and writes nothing.
     */
    fun clean(root: File, from: From): Int {
        val f = File(root, FILE); if (!f.exists()) return 0
        if (from is From.Nothing || !f.isFile) { val n = read(root).size; return if (f.deleteRecursively()) maxOf(n, 1) else 0 }
        val lines = runCatching { f.readLines() }.getOrNull()?.filter { it.isNotEmpty() } ?: return 0
        val good = read(root).filter(from::takes)
        if (good.size == lines.size) return 0
        SafeFile.writeText(f, good.joinToString("") { "${it.path}\t${it.size}\t${if (it.hollow) 1 else 0}\t${it.file.path}\n" })
        return lines.size - good.size
    }

    /** The pieces as they stand: relpath → "size:0". One whose file is not there as it was lent is not listed. */
    fun list(root: File, from: From): Map<String, String> = expand(standing(root, from))

    /** The same for a list that came as words ([pack]). */
    fun expand(all: List<Lent>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (l in all) for (n in 0 until l.pieces) out[name(l.path, n)] = "${if (l.hollow) 0 else sizeOf(l.size, n)}:0"
        return out
    }

    /** One line a file instead of one a piece, for a door that takes little at a time. No place on the disk is said. */
    fun pack(root: File, from: From): String = standing(root, from).joinToString("\n") { "${it.path}\t${it.size}\t${if (it.hollow) 1 else 0}" }
    fun unpack(text: String?): List<Lent> = text.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t'); if (p.size < 3 || piece(name(p[0], 0)) == null || !CarryNames.carried(p[0])) null else Lent(p[0], p[1].toLongOrNull()?.takeIf { it in 0..MAX } ?: return@mapNotNull null, File(""), p[2] == "1")
    }

    private fun sizeOf(size: Long, n: Int): Long = (size - n.toLong() * PIECE).coerceIn(0, PIECE.toLong())

    /** The bytes of a lent piece; null when [relpath] is none, its file is no longer what was lent, or it is not where the app's files are ([from], asked at every read). */
    fun bytes(root: File, relpath: String, from: From): ByteArray? {
        if (from is From.Nothing) return null
        val (path, n) = piece(relpath) ?: return null
        val l = read(root).firstOrNull { it.path == path && n < it.pieces } ?: return null
        if (l.hollow) return ByteArray(0)
        if (l.file.length() != l.size || !from.gives(l)) return null
        return runCatching { RandomAccessFile(l.file, "r").use { f -> f.seek(n.toLong() * PIECE); ByteArray(sizeOf(l.size, n).toInt()).also { f.readFully(it) } } }.getOrNull()
    }

    private const val MAX = 4L shl 30
}
