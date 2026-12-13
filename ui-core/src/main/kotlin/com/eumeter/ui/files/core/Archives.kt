package com.eumeter.ui.files.core

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * ZIP ARCHIVES — look inside, extract, make one. java.util.zip only (no
 * dependency), so phone and desktop share it. Extraction is guarded against
 * "zip slip" (an entry named ../../something can never land outside the
 * destination) and never overwrites: it goes into a fresh folder.
 */
object Archives {
    data class Entry(val path: String, val isDir: Boolean, val size: Long, val compressed: Long, val modified: Long) {
        val name: String get() = path.trimEnd('/').substringAfterLast('/')
        val parent: String get() = path.trimEnd('/').substringBeforeLast('/', "")
    }

    /** The kinds eufiles can open: zip (and zip-based), tar, tar.gz, and a lone .gz file. */
    enum class Kind { ZIP, TAR, TGZ, GZ }

    fun kindOf(name: String): Kind? {
        val n = name.lowercase()
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> Kind.TGZ
            n.endsWith(".tar") -> Kind.TAR
            n.endsWith(".gz") -> Kind.GZ
            FileKinds2.ext(n) in setOf("zip", "jar", "cbz", "epub") -> Kind.ZIP
            else -> null
        }
    }

    fun isArchive(name: String): Boolean = kindOf(name) != null

    fun list(archive: File): List<Entry> = when (kindOf(archive.name)) {
        Kind.TAR, Kind.TGZ -> tarStream(archive).use { t -> Tar.entries(t).map { Entry(it.name, it.isDir, it.size, it.size, it.modified) }.toList() }.let(::withFolders)
        Kind.GZ -> listOf(Entry(archive.name.dropLast(3), false, -1, archive.length(), archive.lastModified()))
        else -> ZipFile(archive).use { z ->
            z.entries().toList().map { e -> Entry(e.name.trimEnd('/'), e.isDirectory, e.size.coerceAtLeast(0), e.compressedSize.coerceAtLeast(0), e.time) }
        }.let(::withFolders)
    }

    private fun tarStream(f: File): java.io.InputStream =
        if (kindOf(f.name) == Kind.TGZ) java.util.zip.GZIPInputStream(f.inputStream().buffered()) else f.inputStream().buffered()

    /** Where an entry lands under [root] — never outside it (zip slip / tar slip). */
    private fun safeTarget(root: File, name: String): File {
        val target = File(root, name).canonicalFile
        if (target != root && !target.path.startsWith(root.path + File.separator)) error("This archive tries to put “$name” outside its folder — stopped.")
        return target
    }

    /** Archives often omit folder entries; add the implied ones so browsing works. */
    internal fun withFolders(entries: List<Entry>): List<Entry> {
        val have = entries.mapTo(HashSet()) { it.path }
        val implied = LinkedHashSet<String>()
        for (e in entries) {
            var p = e.parent
            while (p.isNotEmpty() && p !in have) { implied += p; p = p.substringBeforeLast('/', "") }
        }
        return entries + implied.map { Entry(it, true, 0, 0, 0) }
    }

    /** Direct children of [dir] inside the archive, folders first. */
    fun children(entries: List<Entry>, dir: String): List<Entry> =
        entries.filter { it.parent == dir && it.path.isNotEmpty() }.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))

    /**
     * Extracts into a NEW folder inside [destDir] named after the archive
     * ("photos.zip" → "photos", or "photos (2)" if taken), or only [only]
     * (entry paths; a folder takes everything under it). Returns the folder.
     */
    fun extract(zip: File, destDir: File, only: Set<String>? = null, onFile: (Int, String) -> Unit = { _, _ -> }): File {
        val kind = kindOf(zip.name)
        val base = zip.name.removeSuffix(".gz").removeSuffix(".tgz").removeSuffix(".tar").let { if (kind == Kind.ZIP) zip.nameWithoutExtension else it }
        if (kind == Kind.GZ) {                         // one file, unpacked beside the archive
            val out = File(destDir, FileWalk.freeName(destDir, base.ifEmpty { "file" }))
            java.util.zip.GZIPInputStream(zip.inputStream().buffered()).use { i -> out.outputStream().use { i.copyTo(it) } }
            onFile(1, out.name)
            return out
        }
        val out = File(destDir, FileWalk.freeName(destDir, base.ifEmpty { "archive" }))
        out.mkdirs()
        val root = out.canonicalFile
        var n = 0
        if (kind == Kind.TAR || kind == Kind.TGZ) {
            tarStream(zip).use { t ->
                for (e in Tar.entries(t)) {
                    if (only != null && only.none { e.name == it || e.name.startsWith("$it/") }) { e.skip(); continue }
                    val target = safeTarget(root, e.name)
                    if (e.isDir) { target.mkdirs(); continue }
                    if (!e.isFile) { e.skip(); continue }               // links and devices are never recreated
                    target.parentFile.mkdirs()
                    target.outputStream().use { e.copyTo(it) }
                    if (e.modified > 0) target.setLastModified(e.modified)
                    onFile(++n, e.name.substringAfterLast('/'))
                }
            }
            return out
        }
        ZipFile(zip).use { z ->
            for (e in z.entries()) {
                val name = e.name.trimEnd('/')
                if (only != null && only.none { name == it || name.startsWith("$it/") }) continue
                val target = File(out, name).canonicalFile
                if (target != root && !target.path.startsWith(root.path + File.separator)) error("This archive tries to put “$name” outside its folder — stopped.")
                if (e.isDirectory) { target.mkdirs(); continue }
                target.parentFile.mkdirs()
                z.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
                if (e.time > 0) target.setLastModified(e.time)
                onFile(++n, name.substringAfterLast('/'))
            }
        }
        return out
    }

    /**
     * ONE ENTRY, to look at: the file at [path] inside [archive] written to
     * [to] (overwritten), streamed — nothing but a buffer is held in memory.
     * Stops, deleting what it wrote, past [max] bytes UNPACKED: the listed
     * size is only what the archive claims, so the count is of what really
     * comes out. The archive itself is never touched.
     */
    fun readEntry(archive: File, path: String, to: File, max: Long): File {
        val name = path.substringAfterLast('/')
        to.delete()                                    // whatever was opened before never stands in for this one
        fun copy(input: InputStream) {
            to.parentFile?.mkdirs()
            var total = 0L
            val buf = ByteArray(64 * 1024)
            try {
                to.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        total += n
                        if (total > max) error("“$name” is too large to open from inside the archive — extract it instead.")
                        out.write(buf, 0, n)
                    }
                }
            } catch (t: Throwable) { to.delete(); throw t }
        }
        when (kindOf(archive.name)) {
            Kind.GZ -> java.util.zip.GZIPInputStream(archive.inputStream().buffered()).use(::copy)
            Kind.TAR, Kind.TGZ -> tarStream(archive).use { t ->
                val e = Tar.entries(t).firstOrNull { it.name == path && it.isFile } ?: error("“$name” isn't in this archive.")
                if (e.size > max) error("“$name” is too large to open from inside the archive — extract it instead.")
                copy(e.stream())
            }
            else -> ZipFile(archive).use { z ->
                val e = z.getEntry(path)?.takeIf { !it.isDirectory } ?: error("“$name” isn't in this archive.")
                z.getInputStream(e).use(::copy)
            }
        }
        return to
    }

    /** Packs [items] (files and folders) into [zip]; returns the number of files packed. */
    fun compress(items: List<File>, zip: File, onFile: (Int, String) -> Unit = { _, _ -> }): Int {
        var n = 0
        ZipOutputStream(zip.outputStream().buffered()).use { zos ->
            fun add(f: File, name: String) {
                if (IgnoredNames.ignored(f.name)) return
                // a link to a folder is not gone through (one that points above itself has no end); a link to a file packs the file
                if (f.isDirectory && java.nio.file.Files.isSymbolicLink(f.toPath())) return
                if (f.isDirectory) {
                    zos.putNextEntry(ZipEntry("$name/").also { it.time = f.lastModified() }); zos.closeEntry()
                    f.listFiles().orEmpty().forEach { add(it, "$name/${it.name}") }
                } else {
                    zos.putNextEntry(ZipEntry(name).also { it.time = f.lastModified() })
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                    onFile(++n, f.name)
                }
            }
            items.forEach { add(it, it.name) }
        }
        return n
    }
}

/**
 * A TAR READER — enough of the format for real archives: ustar names with
 * their prefix, GNU long names ('L'), and pax "path=" records ('x'/'g').
 * Entries must be consumed (or skipped) in order; the stream is shared.
 */
object Tar {
    class TarEntry internal constructor(val name: String, val size: Long, val modified: Long, private val type: Char, private val input: java.io.InputStream) {
        val isDir: Boolean get() = type == '5' || name.endsWith("/")
        val isFile: Boolean get() = type == '0' || type == '\u0000' || type == '7'
        internal var remaining = size
        fun copyTo(out: java.io.OutputStream) {
            val buf = ByteArray(64 * 1024)
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) error("The archive ends early.")
                out.write(buf, 0, n); remaining -= n
            }
        }
        fun skip() = copyTo(Discard)
        /** This entry's bytes as a stream that ends where the entry does (the archive's stream stays open). */
        fun stream(): java.io.InputStream = object : java.io.InputStream() {
            override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0) return -1
                val n = input.read(b, off, minOf(len.toLong(), remaining).toInt())
                if (n < 0) error("The archive ends early.")
                remaining -= n
                return n
            }
        }
    }

    /** Android 8–12 have neither InputStream.skipNBytes nor OutputStream.nullOutputStream — these stand in. */
    private object Discard : java.io.OutputStream() { override fun write(b: Int) {}; override fun write(b: ByteArray, off: Int, len: Int) {} }
    private fun skipFully(i: java.io.InputStream, n: Long) {
        var left = n
        while (left > 0) { val k = i.skip(left); if (k <= 0) { if (i.read() < 0) return; left-- } else left -= k }
    }

    private fun readFully(i: java.io.InputStream, b: ByteArray): Boolean {
        var off = 0
        while (off < b.size) { val n = i.read(b, off, b.size - off); if (n < 0) return off == 0 && false; off += n }
        return true
    }

    private fun str(b: ByteArray, off: Int, len: Int): String {
        var end = off; while (end < off + len && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun octal(b: ByteArray, off: Int, len: Int): Long {
        if (b[off].toInt() and 0x80 != 0) {            // base-256 for huge sizes
            var v = 0L; for (i in off + 1 until off + len) v = (v shl 8) or (b[i].toLong() and 0xff); return v
        }
        return str(b, off, len).trim().ifEmpty { "0" }.toLong(8)
    }

    fun entries(input: java.io.InputStream): Sequence<TarEntry> = sequence {
        val header = ByteArray(512)
        var longName: String? = null
        var last: TarEntry? = null
        while (true) {
            last?.let { prev -> prev.skip(); val pad = (512 - prev.size % 512) % 512; skipFully(input, pad) }
            last = null
            if (!readFully(input, header)) break
            if (header.all { it == 0.toByte() }) break        // end of archive
            val type = header[156].toInt().toChar()
            val size = octal(header, 124, 12)
            val prefix = if (str(header, 257, 6).startsWith("ustar")) str(header, 345, 155) else ""
            var name = str(header, 0, 100).let { if (prefix.isNotEmpty()) "$prefix/$it" else it }
            if (type == 'L' || type == 'x' || type == 'g') {     // a name/attributes record for the NEXT entry
                val data = java.io.ByteArrayOutputStream()
                val rec = TarEntry("", size, 0, '0', input); rec.copyTo(data)
                skipFully(input, (512 - size % 512) % 512)
                val text = String(data.toByteArray(), Charsets.UTF_8)     // (ByteArrayOutputStream.toString(Charset) is Android 13+)
                if (type == 'L') longName = text.trimEnd('\u0000')
                else if (type == 'x') Regex("\\d+ path=([^\n]*)\n").find(text)?.let { longName = it.groupValues[1] }
                continue
            }
            longName?.let { name = it; longName = null }
            val e = TarEntry(name.trimEnd('/').removePrefix("./"), size, octal(header, 136, 12) * 1000, type, input)
            if (e.name.isEmpty()) { last = e; continue }
            last = e
            yield(e)
        }
    }
}

/** The extension, lowercased (kept here so this file needs nothing from outside core). */
internal object FileKinds2 { fun ext(name: String) = name.substringAfterLast('.', "").lowercase() }

/** SHA-256 of a stream, hex. Reads it all — use only when sizes already match. */
object Hashing {
    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * DUPLICATES — the same content in more than one place. Cheap first (files
 * of equal size), then exact (a hash only for those): a 50,000-file folder
 * reads only the handful of files whose sizes collide.
 */
object Duplicates {
    class Group(val size: Long, val hash: String, val places: List<Catalog.Place>) {
        /** Space freed by keeping just one. */
        val spare: Long get() = size * (places.size - 1)
    }

    /** Files that share a size with another (≥ [minSize]), grouped. */
    fun candidates(inventories: List<Inventory>, minSize: Long = 1024): List<List<Catalog.Place>> =
        inventories.flatMap { inv -> inv.files.filter { it.size >= minSize }.map { Catalog.Place(inv, it) } }
            .groupBy { it.entry.size }.values.filter { it.size > 1 }

    /** Confirms candidates by content; biggest saving first. [hash] returns null when a file can't be read. */
    fun confirm(candidates: List<List<Catalog.Place>>, hash: (Catalog.Place) -> String?, onHashed: (Int) -> Unit = {}): List<Group> {
        var done = 0
        return candidates.flatMap { group ->
            group.mapNotNull { p -> hash(p)?.let { it to p }.also { onHashed(++done) } }
                .groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }
                .map { (h, ps) -> Group(group[0].entry.size, h, ps) }
        }.sortedByDescending { it.spare }
    }
}
