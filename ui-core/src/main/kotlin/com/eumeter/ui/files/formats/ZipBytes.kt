package com.eumeter.ui.files.formats

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Told to the person as it is: every parser's "can't" goes through this. */
class FormatException(message: String) : Exception(message)

/**
 * A ZIP HELD IN MEMORY — what docx, xlsx, pptx, odt, ods, odp and epub all
 * are. java.util.zip only. Entries are unpacked on demand and bounded: one
 * entry never past [MAX_ENTRY], so a file built to unpack into gigabytes
 * stops with a plain message instead of taking the app down.
 */
class ZipBytes(private val bytes: ByteArray) {
    class Entry(val name: String, val isDir: Boolean, val size: Long, val compressed: Long, val modified: Long, val stored: Boolean,
                internal val headerAt: Int = -1)

    /** Every entry, in the archive's own order (from its directory at the end; a damaged one is read front to back instead). */
    val entries: List<Entry> by lazy {
        val out = runCatching { directory() }.getOrNull() ?: scan()
        if (out.isEmpty()) throw FormatException("This isn't a readable zip file.")
        out
    }

    private fun u16(i: Int) = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
    private fun u32(i: Int) = u16(i).toLong() or (u16(i + 2).toLong() shl 16)

    /** The central directory: names, true sizes and where each entry's data starts — nothing is unpacked to list. */
    private fun directory(): List<Entry>? {
        var eocd = -1
        var i = bytes.size - 22
        val stop = maxOf(0, bytes.size - 22 - 65_535)
        while (i >= stop) { if (u32(i) == 0x06054b50L) { eocd = i; break }; i-- }
        if (eocd < 0) return null
        val count = u16(eocd + 10)
        var at = u32(eocd + 16)
        if (count == 0xFFFF || at == 0xFFFFFFFFL) return null     // zip64: read front to back
        val out = ArrayList<Entry>(count)
        var p = at.toInt()
        repeat(count) {
            if (p + 46 > bytes.size || u32(p) != 0x02014b50L) return null
            val flags = u16(p + 8); val method = u16(p + 10)
            val dosTime = u16(p + 12); val dosDate = u16(p + 14)
            val csize = u32(p + 20); val usize = u32(p + 24)
            val nl = u16(p + 28); val el = u16(p + 30); val cl = u16(p + 32)
            val local = u32(p + 42)
            if (csize == 0xFFFFFFFFL || usize == 0xFFFFFFFFL || local == 0xFFFFFFFFL) return null
            val name = String(bytes, p + 46, nl, if (flags and 0x800 != 0) Charsets.UTF_8 else CP437)
            if (flags and 1 != 0) throw FormatException("This archive is locked with a password.")
            if (method != 0 && method != 8) return null
            out += Entry(name, name.endsWith("/"), usize, csize, dosToMillis(dosDate, dosTime), method == 0, local.toInt())
            p += 46 + nl + el + cl
            if (out.size > MAX_ENTRIES) throw FormatException("Too many entries to list here.")
        }
        return out
    }

    private fun scan(): List<Entry> {
        val out = ArrayList<Entry>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = try { z.nextEntry } catch (x: Exception) { null } ?: break
                out += Entry(e.name, e.isDirectory, e.size, e.compressedSize, e.time, e.method == ZipEntry.STORED)
                if (out.size > MAX_ENTRIES) throw FormatException("Too many entries to list here.")
            }
        }
        return out
    }

    private val byName: Map<String, Entry> by lazy { entries.associateBy { it.name } }

    fun has(name: String): Boolean = name in byName

    /** The entry [name] unpacked, or null when there is none. At most [limit] bytes: more is an error, never a silent cut. */
    fun read(name: String, limit: Int = MAX_ENTRY): ByteArray? {
        val e = byName[name] ?: return null
        fun tooLarge(): Nothing = throw FormatException("“${name.substringAfterLast('/')}” inside is too large to open here.")
        if (e.headerAt >= 0) {
            // straight to the entry's data: no walking through everything before it
            val h = e.headerAt
            if (h + 30 > bytes.size || u32(h) != 0x04034b50L) throw FormatException("This zip file is damaged.")
            val data = h + 30 + u16(h + 26) + u16(h + 28)
            val clen = e.compressed.toInt()
            if (data + clen > bytes.size) throw FormatException("This zip file is cut short.")
            if (e.size > limit) tooLarge()
            if (e.stored) return bytes.copyOfRange(data, data + clen)
            val inf = java.util.zip.Inflater(true)
            try {
                inf.setInput(bytes, data, clen)
                val out = ByteArrayOutputStream(e.size.toInt().coerceIn(32, 8 * 1024 * 1024))
                val buf = ByteArray(64 * 1024)
                while (!inf.finished()) {
                    val n = try { inf.inflate(buf) } catch (x: java.util.zip.DataFormatException) { throw FormatException("This zip file is damaged.") }
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    if (out.size() + n > limit) tooLarge()
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            } finally { inf.end() }
        }
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val ze = z.nextEntry ?: return null
                if (ze.name != name) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = z.read(buf); if (n < 0) break
                    if (out.size() + n > limit) tooLarge()
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        }
    }

    fun text(name: String): String? = read(name)?.let(MiniXml::decode)

    /**
     * The same archive with some entries' contents replaced — every other
     * entry carried over byte for byte, in the same order, stored ones kept
     * stored (an epub's or odt's `mimetype` must stay first and uncompressed).
     */
    fun with(replacements: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream(bytes.size + 1024)
        ZipOutputStream(out).use { zo ->
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val data = if (e.isDirectory) ByteArray(0) else replacements[e.name] ?: z.readBytes()
                    val ne = ZipEntry(e.name)
                    if (e.time >= 0) ne.time = e.time
                    if (e.method == ZipEntry.STORED) {
                        ne.method = ZipEntry.STORED; ne.size = data.size.toLong(); ne.compressedSize = data.size.toLong()
                        ne.crc = CRC32().apply { update(data) }.value
                    }
                    zo.putNextEntry(ne)
                    zo.write(data)
                    zo.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    companion object {
        private val CP437: java.nio.charset.Charset = runCatching { java.nio.charset.Charset.forName("IBM437") }.getOrDefault(Charsets.ISO_8859_1)

        /** A zip's own date and time fields (local time, two-second steps) as milliseconds. */
        private fun dosToMillis(date: Int, time: Int): Long = runCatching {
            java.util.GregorianCalendar(1980 + (date shr 9 and 0x7F), (date shr 5 and 0xF) - 1, date and 0x1F, time shr 11 and 0x1F, time shr 5 and 0x3F, (time and 0x1F) * 2).timeInMillis
        }.getOrDefault(0L)

        const val MAX_ENTRY = 96 * 1024 * 1024
        const val MAX_ENTRIES = 50_000
        fun looksLikeZip(bytes: ByteArray): Boolean = bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
            (bytes[2].toInt() == 3 || bytes[2].toInt() == 5 || bytes[2].toInt() == 7)

        /** [base]'s folder joined with [rel], dots resolved: "word/" + "../media/a.png" → "media/a.png". */
        fun resolve(base: String, rel: String): String {
            val clean = rel.substringBefore('#').substringBefore('?')
            if (clean.startsWith("/")) return clean.trimStart('/')
            val parts = ArrayList(base.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() })
            for (p in clean.split('/')) when (p) { "", "." -> {}; ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); else -> parts += p }
            return parts.joinToString("/")
        }
    }
}
