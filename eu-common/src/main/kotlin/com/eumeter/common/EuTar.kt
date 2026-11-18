package com.eumeter.common

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * THE FAMILY'S BACKUP STREAM: a plain POSIX tar (ustar, with a PAX header
 * for paths longer than ustar holds), uncompressed — any computer's `tar`
 * opens a restored backup, and eulock's chunking finds unchanged runs in it
 * (compressing first would scramble them; eulock compresses each piece
 * after cutting instead). docs/EULOCK_PROTECT.md.
 *
 * Written strictly as a stream: one entry at a time, each copied through a
 * small buffer, never held whole (data.json is ~12 MB, and holding the record
 * in memory has crashed the phone). A file's size is fixed when its entry
 * starts ([TarOut.file]): an append-only journal that grows meanwhile is
 * cut at that size, which is a consistent earlier state of it.
 *
 * The end is the format's own: two empty 512-byte blocks. [TarIn] refuses a
 * stream without them, so a backup cut off half-way is never taken for a
 * whole one.
 */
object EuTar {
    const val BLOCK = 512

    /** A path safe to write under a folder: relative, no "..", no empty parts, no NULs. */
    fun safePath(p: String): Boolean =
        p.isNotEmpty() && !p.startsWith("/") && !p.contains('\u0000') && !p.contains('\\') &&
            p.split('/').none { it.isEmpty() || it == "." || it == ".." }

    /**
     * Every file under [root] into [out], in a stable order (by path), so two
     * backups of an unchanged folder are the same bytes. [skip] gets each
     * relative path ("journal/a.jsonl", "media/") and leaves it out;
     * [replace] puts another file's bytes under a path (a database snapshot
     * in place of the live file). Returns the paths written.
     */
    fun writeTree(root: File, out: TarOut, prefix: String = "", skip: (String) -> Boolean = { false }, replace: Map<String, File> = emptyMap()): List<String> {
        val written = ArrayList<String>()
        fun walk(dir: File, rel: String) {
            val kids = dir.listFiles()?.sortedBy { it.name } ?: return
            for (f in kids) {
                val path = if (rel.isEmpty()) f.name else "$rel/${f.name}"
                if (SafeFile.isTemp(f.name)) continue
                if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) { if (!skip("$path/")) walk(f, path); continue }
                if (skip(path) || path in replace) continue
                if (out.file(prefix + path, f)) written += path
            }
        }
        walk(root, "")
        for ((path, f) in replace.toSortedMap()) if (f.isFile && out.file(prefix + path, f)) written += path
        return written
    }
}

/** Writes a tar stream. [finish] writes the end; without it a reader refuses the stream. */
class TarOut(private val out: OutputStream) : AutoCloseable {
    private val buf = ByteArray(64 * 1024)
    var finished = false; private set
    /** Entries whose source ended before its size (filled with zeros, so the stream stays whole). */
    val short = ArrayList<String>()

    /** [path] with exactly [size] bytes read from [input]. */
    fun entry(path: String, size: Long, mtimeMs: Long, input: InputStream) {
        require(EuTar.safePath(path)) { "unsafe path $path" }
        require(size >= 0)
        header(path, size, mtimeMs)
        var left = size
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
        if (left > 0) {
            short += path
            java.util.Arrays.fill(buf, 0)
            while (left > 0) { val n = minOf(buf.size.toLong(), left).toInt(); out.write(buf, 0, n); left -= n }
        }
        pad(size)
    }

    fun bytes(path: String, data: ByteArray, mtimeMs: Long = System.currentTimeMillis()) =
        entry(path, data.size.toLong(), mtimeMs, data.inputStream())

    /** A file as it is when opened: its size is read from the open file, so a replace-by-rename meanwhile can't tear it. */
    fun file(path: String, f: File): Boolean {
        val input = try { FileInputStream(f) } catch (_: IOException) { return false }
        input.use { entry(path, it.channel.size(), f.lastModified(), it) }
        return true
    }

    fun finish() {
        if (finished) return
        out.write(ByteArray(EuTar.BLOCK * 2))
        out.flush()
        finished = true
    }

    override fun close() { out.close() }

    private fun header(path: String, size: Long, mtimeMs: Long) {
        val name = path.toByteArray(Charsets.UTF_8)
        var ustarName = name
        var ustarPrefix = ByteArray(0)
        if (name.size > 100) {
            // ustar: prefix (155) + "/" + name (100); else a PAX record carries the path
            val cut = (1 until name.size).lastOrNull { i -> name[i] == '/'.code.toByte() && i <= 155 && name.size - i - 1 in 1..100 }
            if (cut != null) { ustarPrefix = name.copyOfRange(0, cut); ustarName = name.copyOfRange(cut + 1, name.size) }
            else {
                val rec = paxRecord("path", path)
                writeHeader("PaxHeaders/x".toByteArray(), ByteArray(0), rec.size.toLong(), mtimeMs, 'x')
                out.write(rec); pad(rec.size.toLong())
                ustarName = name.copyOfRange(name.size - 100, name.size)
            }
        }
        writeHeader(ustarName, ustarPrefix, size, mtimeMs, '0')
    }

    private fun paxRecord(key: String, value: String): ByteArray {
        val body = " $key=$value\n".toByteArray(Charsets.UTF_8)
        var len = body.size + 1
        while (("$len".length + body.size) != len) len = "$len".length + body.size
        return "$len".toByteArray() + body
    }

    private fun writeHeader(name: ByteArray, prefix: ByteArray, size: Long, mtimeMs: Long, type: Char) {
        val h = ByteArray(EuTar.BLOCK)
        System.arraycopy(name, 0, h, 0, minOf(100, name.size))
        octal(h, 100, 8, 0b110_100_100)            // mode 0644
        octal(h, 108, 8, 0); octal(h, 116, 8, 0)   // uid, gid
        octal(h, 124, 12, size)
        octal(h, 136, 12, maxOf(0, mtimeMs / 1000))
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        h[156] = type.code.toByte()
        "ustar\u000000".toByteArray(Charsets.US_ASCII).copyInto(h, 257)
        System.arraycopy(prefix, 0, h, 345, minOf(155, prefix.size))
        val sum = h.sumOf { it.toInt() and 0xff }
        octal(h, 148, 7, sum.toLong()); h[155] = ' '.code.toByte()
        out.write(h)
    }

    private fun octal(h: ByteArray, at: Int, len: Int, v: Long) {
        val s = java.lang.Long.toOctalString(v).padStart(len - 1, '0')
        require(s.length <= len - 1) { "too large for tar: $v" }
        s.toByteArray(Charsets.US_ASCII).copyInto(h, at)
        h[at + len - 1] = 0
    }

    private fun pad(size: Long) {
        val r = (size % EuTar.BLOCK).toInt()
        if (r != 0) out.write(ByteArray(EuTar.BLOCK - r))
    }
}

/**
 * Reads a tar stream entry by entry; each entry's bytes are a bounded stream
 * ([Entry.data]) read before asking for the next. Throws on a damaged header
 * or a stream that ends without the tar's end blocks.
 */
class TarIn(private val input: InputStream) {
    class Entry(val path: String, val size: Long, val mtimeMs: Long, val data: InputStream)

    private var current: Bounded? = null
    var ended = false; private set

    fun next(): Entry? {
        current?.let { it.drain(); skipPad(it.size) }
        current = null
        var paxPath: String? = null
        while (true) {
            val h = ByteArray(EuTar.BLOCK)
            if (!readFully(h)) throw IOException("the backup ends without its last block (cut off)")
            if (h.all { it == 0.toByte() }) {
                val h2 = ByteArray(EuTar.BLOCK)
                if (!readFully(h2) || h2.any { it != 0.toByte() }) throw IOException("the backup's end is damaged")
                ended = true
                return null
            }
            if (!checksumOk(h)) throw IOException("a damaged header in the backup")
            val type = h[156].toInt().toChar()
            val size = parseOctal(h, 124, 12)
            val mtime = parseOctal(h, 136, 12) * 1000
            if (type == 'x') {
                val rec = ByteArray(size.toInt()); if (!readFully(rec)) throw IOException("cut off"); skipPad(size)
                paxPath = parsePax(rec)["path"]
                continue
            }
            val name = cstr(h, 0, 100)
            val prefix = if (String(h, 257, 5, Charsets.US_ASCII) == "ustar") cstr(h, 345, 155) else ""
            val path = paxPath ?: if (prefix.isEmpty()) name else "$prefix/$name"
            if (type != '0' && type != '\u0000') {   // directories, links: not ours; skip their bytes
                Bounded(input, size).drain(); skipPad(size); paxPath = null; continue
            }
            if (!EuTar.safePath(path)) throw IOException("an unsafe path in the backup: $path")
            val b = Bounded(input, size)
            current = b
            return Entry(path, size, mtime, b)
        }
    }

    private fun parsePax(rec: ByteArray): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        while (i < rec.size) {
            var sp = i; while (sp < rec.size && rec[sp] != ' '.code.toByte()) sp++
            val len = String(rec, i, sp - i, Charsets.US_ASCII).toIntOrNull() ?: break
            if (len <= 0 || i + len > rec.size) break
            val kv = String(rec, sp + 1, i + len - sp - 1, Charsets.UTF_8).trimEnd('\n')
            val eq = kv.indexOf('='); if (eq > 0) out[kv.substring(0, eq)] = kv.substring(eq + 1)
            i += len
        }
        return out
    }

    private fun cstr(h: ByteArray, at: Int, len: Int): String {
        var end = at; while (end < at + len && h[end] != 0.toByte()) end++
        return String(h, at, end - at, Charsets.UTF_8)
    }

    private fun parseOctal(h: ByteArray, at: Int, len: Int): Long {
        val s = String(h, at, len, Charsets.US_ASCII).trim { it == ' ' || it == '\u0000' }
        return if (s.isEmpty()) 0 else s.toLong(8)
    }

    private fun checksumOk(h: ByteArray): Boolean {
        val want = runCatching { parseOctal(h, 148, 8) }.getOrNull() ?: return false
        var sum = 0L
        for (i in h.indices) sum += if (i in 148 until 156) ' '.code else (h[i].toInt() and 0xff)
        return sum == want
    }

    private fun skipPad(size: Long) {
        val r = (size % EuTar.BLOCK).toInt()
        if (r != 0 && !readFully(ByteArray(EuTar.BLOCK - r))) throw IOException("cut off")
    }

    private fun readFully(b: ByteArray): Boolean {
        var o = 0
        while (o < b.size) { val n = input.read(b, o, b.size - o); if (n < 0) return false; o += n }
        return true
    }

    private class Bounded(private val input: InputStream, val size: Long) : InputStream() {
        private var left = size
        override fun read(): Int {
            if (left <= 0) return -1
            val c = input.read(); if (c < 0) throw IOException("cut off"); left--; return c
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = input.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw IOException("the backup is cut off inside a file")
            left -= n; return n
        }
        fun drain() { val tmp = ByteArray(8192); while (read(tmp, 0, tmp.size) >= 0) {} }
        override fun close() {}
    }
}

/**
 * RESTORING AN APP'S OWN DATA without pulling it out from under the running
 * app: [stage] unpacks a backup into a folder beside the data and only marks
 * it ready once the whole stream was read and its end found; [applyPending],
 * called when the app starts (before it opens anything), sets the present
 * data ASIDE (renamed, never deleted) and moves the restored data in.
 *
 * [roots]: the tar's top-level folder names and where each lives
 * ("files" → the app's files, "databases" → its databases…). Anything in the
 * backup under another name is refused.
 */
object EuRestoreStage {
    private const val INCOMING = "incoming"
    private const val READY = "ready"

    /** Unpacks [input] under [stageDir]/ready; throws (leaving nothing ready) on any fault. */
    fun stage(stageDir: File, roots: Set<String>, input: InputStream): Int {
        val incoming = File(stageDir, INCOMING)
        incoming.deleteRecursively(); incoming.mkdirs()
        var count = 0
        try {
            val tar = TarIn(input)
            while (true) {
                val e = tar.next() ?: break
                val top = e.path.substringBefore('/')
                if (top !in roots || !e.path.contains('/')) throw IOException("the backup holds ${e.path}, which isn't this app's")
                val f = File(incoming, e.path)
                f.parentFile.mkdirs()
                f.outputStream().use { e.data.copyTo(it) }
                if (e.mtimeMs > 0) f.setLastModified(e.mtimeMs)
                count++
            }
            if (!tar.ended) throw IOException("the backup is cut off")
            val ready = File(stageDir, READY)
            ready.deleteRecursively()
            if (!incoming.renameTo(ready)) throw IOException("couldn't set the restored data ready")
            return count
        } catch (e: Exception) {
            incoming.deleteRecursively()
            throw e
        }
    }

    fun pending(stageDir: File): Boolean = File(stageDir, READY).isDirectory

    /**
     * Moves the ready data in: each present root to [stageDir]/before-<time>/<name>,
     * then the restored one into its place. Returns where the old data went, or null when nothing was pending.
     */
    fun applyPending(stageDir: File, roots: Map<String, File>, now: Long = System.currentTimeMillis()): File? {
        val ready = File(stageDir, READY)
        if (!ready.isDirectory) return null
        val before = File(stageDir, "before-$now").apply { mkdirs() }
        for ((name, dir) in roots) {
            val restored = File(ready, name)
            if (!restored.isDirectory) continue
            if (dir.exists() && !dir.renameTo(File(before, name))) {
                // a rename across disks: copy aside, then clear
                dir.copyRecursively(File(before, name), overwrite = true); dir.deleteRecursively()
            }
            dir.parentFile?.mkdirs()
            if (!restored.renameTo(dir)) { restored.copyRecursively(dir, overwrite = true); restored.deleteRecursively() }
        }
        ready.deleteRecursively()
        return before
    }
}
