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
 */
object CarryLent {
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

    fun write(root: File, all: List<Lent>) {
        val text = all.joinToString("") { "${it.path}\t${it.size}\t${if (it.hollow) 1 else 0}\t${it.file.path}\n" }
        val f = File(root, FILE)
        if (!f.isFile && all.isEmpty() || f.isFile && f.readText() == text) return
        root.mkdirs(); SafeFile.writeText(f, text)
    }

    fun read(root: File): List<Lent> = runCatching { File(root, FILE).takeIf { it.isFile }?.readLines() }.getOrNull().orEmpty().mapNotNull { l ->
        val p = l.split('\t', limit = 4)
        if (p.size < 4 || piece(name(p[0], 0)) == null) null else Lent(p[0], p[1].toLongOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null, File(p[3]), p[2] == "1")
    }

    /** The pieces as they stand: relpath → "size:0". One whose file is not there as it was lent is not listed. */
    fun list(root: File): Map<String, String> = expand(read(root).filter { it.hollow || it.file.length() == it.size })

    /** The same for a list that came as words ([pack]). */
    fun expand(all: List<Lent>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (l in all) for (n in 0 until l.pieces) out[name(l.path, n)] = "${if (l.hollow) 0 else sizeOf(l.size, n)}:0"
        return out
    }

    /** One line a file instead of one a piece, for a door that takes little at a time. No place on the disk is said. */
    fun pack(root: File): String = read(root).filter { it.hollow || it.file.length() == it.size }.joinToString("\n") { "${it.path}\t${it.size}\t${if (it.hollow) 1 else 0}" }
    fun unpack(text: String?): List<Lent> = text.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t'); if (p.size < 3 || piece(name(p[0], 0)) == null) null else Lent(p[0], p[1].toLongOrNull()?.takeIf { it in 0..MAX } ?: return@mapNotNull null, File(""), p[2] == "1")
    }

    private fun sizeOf(size: Long, n: Int): Long = (size - n.toLong() * PIECE).coerceIn(0, PIECE.toLong())

    /** The bytes of a lent piece; null when [relpath] is none, or its file is no longer what was lent. */
    fun bytes(root: File, relpath: String): ByteArray? {
        val (path, n) = piece(relpath) ?: return null
        val l = read(root).firstOrNull { it.path == path && n < it.pieces } ?: return null
        if (l.hollow) return ByteArray(0)
        if (l.file.length() != l.size) return null
        return runCatching { RandomAccessFile(l.file, "r").use { f -> f.seek(n.toLong() * PIECE); ByteArray(sizeOf(l.size, n).toInt()).also { f.readFully(it) } } }.getOrNull()
    }

    private const val MAX = 4L shl 30
}
