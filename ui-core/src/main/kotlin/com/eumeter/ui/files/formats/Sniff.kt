package com.eumeter.ui.files.formats

import com.eumeter.ui.files.core.Archives
import com.eumeter.ui.files.core.Tar
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream

/**
 * WHAT IS THIS FILE, REALLY? — by its first bytes, for the files whose name
 * says nothing (or lies): the kind in plain words, a hex view, and the
 * readable strings inside it.
 */
object Sniff {
    private fun ByteArray.has(at: Int, vararg sig: Int): Boolean = size >= at + sig.size && sig.indices.all { (this[at + it].toInt() and 0xFF) == sig[it] }
    private fun ByteArray.ascii(at: Int, s: String): Boolean = size >= at + s.length && s.indices.all { this[at + it].toInt() == s[it].code }

    /** The kind of file these first bytes belong to, in plain words; null when nothing is recognised. */
    fun guess(b: ByteArray): String? = when {
        b.has(0, 0x89, 0x50, 0x4E, 0x47) -> "PNG image"
        b.has(0, 0xFF, 0xD8, 0xFF) -> "JPEG image"
        b.ascii(0, "GIF8") -> "GIF image"
        b.ascii(0, "%PDF") -> "PDF document"
        b.ascii(0, "PK\u0003\u0004") || b.ascii(0, "PK\u0005\u0006") -> "Zip archive (or a document built on one)"
        b.has(0, 0x1F, 0x8B) -> "Gzip-compressed file"
        b.ascii(0, "7z¼¯") || b.has(0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> "7-Zip archive"
        b.ascii(0, "Rar!") -> "RAR archive"
        b.ascii(0, "BZh") -> "Bzip2-compressed file"
        b.has(0, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00) -> "XZ-compressed file"
        b.has(0, 0x28, 0xB5, 0x2F, 0xFD) -> "Zstandard-compressed file"
        b.ascii(257, "ustar") -> "Tar archive"
        Cfb.looksLike(b) -> "Old Microsoft Office document (.doc, .xls or .ppt)"
        b.ascii(0, "SQLite format 3") -> "SQLite database"
        b.has(0, 0x7F, 0x45, 0x4C, 0x46) -> "Program (ELF, for Linux or Android)"
        b.ascii(0, "MZ") -> "Program (for Windows)"
        b.has(0, 0xCA, 0xFE, 0xBA, 0xBE) -> "Compiled Java class (or a universal Mac program)"
        b.has(0, 0xCF, 0xFA, 0xED, 0xFE) || b.has(0, 0xFE, 0xED, 0xFA, 0xCF) -> "Program (for Mac)"
        b.ascii(0, "dex\n") -> "Android program code (dex)"
        b.ascii(0, "RIFF") && b.ascii(8, "WAVE") -> "WAV audio"
        b.ascii(0, "RIFF") && b.ascii(8, "AVI ") -> "AVI video"
        b.ascii(0, "RIFF") && b.ascii(8, "WEBP") -> "WebP image"
        b.ascii(4, "ftyp") -> if (b.ascii(8, "heic") || b.ascii(8, "mif1") || b.ascii(8, "avif")) "HEIF / AVIF image" else if (b.ascii(8, "M4A")) "M4A audio" else "MP4-family video or audio"
        b.ascii(0, "OggS") -> "Ogg audio or video"
        b.ascii(0, "fLaC") -> "FLAC audio"
        b.ascii(0, "ID3") || b.has(0, 0xFF, 0xFB) || b.has(0, 0xFF, 0xF3) -> "MP3 audio"
        b.has(0, 0x1A, 0x45, 0xDF, 0xA3) -> "Matroska / WebM video"
        b.ascii(0, "BM") && b.size > 14 -> "BMP image"
        b.has(0, 0x49, 0x49, 0x2A, 0x00) || b.has(0, 0x4D, 0x4D, 0x00, 0x2A) -> "TIFF image"
        b.has(0, 0x00, 0x00, 0x01, 0x00) -> "Icon"
        b.ascii(0, "wOFF") || b.ascii(0, "wOF2") -> "Web font"
        b.has(0, 0x00, 0x01, 0x00, 0x00, 0x00) || b.ascii(0, "OTTO") || b.ascii(0, "ttcf") -> "Font"
        b.ascii(0, "bplist") -> "Apple property list (binary)"
        b.ascii(0, "{\\rtf") -> "Rich text"
        b.has(0, 0xFF, 0xFE) || b.has(0, 0xFE, 0xFF) -> "Text (UTF-16)"
        b.ascii(0, "#!") -> "Script"
        b.ascii(0, "<?xml") -> "XML"
        b.ascii(0, "-----BEGIN ") -> "Key or certificate (PEM text)"
        else -> null
    }

    /**
     * Do these bytes read as text? No NUL, and next to no control characters
     * — so a file with no telling name (README, Dockerfile, .gitignore, a
     * config) opens as the text it is, in any 8-bit encoding.
     */
    fun looksLikeText(b: ByteArray): Boolean {
        if (b.isEmpty()) return false
        val n = minOf(b.size, 64 * 1024)
        var odd = 0
        for (i in 0 until n) {
            val c = b[i].toInt() and 0xFF
            if (c == 0) return false
            if ((c < 0x20 && c != 0x09 && c != 0x0A && c != 0x0D && c != 0x0C && c != 0x1B) || c == 0x7F) odd++
        }
        return odd * 100 <= n
    }

    /** One line of a hex view: offset, sixteen bytes, and their readable characters. */
    fun hexRow(b: ByteArray, at: Int): String {
        val sb = StringBuilder(80)
        sb.append("%08x  ".format(at))
        for (i in 0 until 16) {
            if (at + i < b.size) sb.append("%02x ".format(b[at + i].toInt() and 0xFF)) else sb.append("   ")
            if (i == 7) sb.append(' ')
        }
        sb.append(' ')
        for (i in 0 until 16) { if (at + i >= b.size) break; val c = b[at + i].toInt() and 0xFF; sb.append(if (c in 0x20..0x7E) c.toChar() else '.') }
        return sb.toString()
    }

    /** The runs of readable text inside [b] ([min] characters or more), 8-bit and UTF-16, in the order they appear. */
    fun strings(b: ByteArray, min: Int = 5, max: Int = 20_000): List<String> {
        val out = ArrayList<Pair<Int, String>>()
        val sb = StringBuilder()
        var start = 0
        fun readable(c: Int) = c in 0x20..0x7E || c == 0x09
        for (i in 0..b.size) {
            val c = if (i < b.size) b[i].toInt() and 0xFF else -1
            if (c >= 0 && readable(c)) { if (sb.isEmpty()) start = i; sb.append(c.toChar()) }
            else { if (sb.length >= min) out += start to sb.toString(); sb.setLength(0) }
            if (out.size >= max) break
        }
        // UTF-16LE: a readable byte, then a zero, repeated
        var i = 0
        while (i + 1 < b.size && out.size < max) {
            if (readable(b[i].toInt() and 0xFF) && b[i + 1].toInt() == 0) {
                val s = i; val w = StringBuilder()
                while (i + 1 < b.size && readable(b[i].toInt() and 0xFF) && b[i + 1].toInt() == 0) { w.append((b[i].toInt() and 0xFF).toChar()); i += 2 }
                if (w.length >= min) out += s to w.toString()
            } else i++
        }
        return out.sortedBy { it.first }.map { it.second.trim() }.filter { it.length >= min }
    }
}

/**
 * ARCHIVES HELD IN MEMORY (zip, tar, tar.gz, a lone .gz) — listed, and one
 * entry at a time read out to look at. java.util.zip and the family's own
 * tar reader; nothing is unpacked to disk.
 */
object ArchiveBytes {
    fun kind(name: String, bytes: ByteArray): Archives.Kind? = Archives.kindOf(name) ?: when {
        ZipBytes.looksLikeZip(bytes) -> Archives.Kind.ZIP
        bytes.size > 262 && String(bytes, 257, 5, Charsets.ISO_8859_1) == "ustar" -> Archives.Kind.TAR
        bytes.size > 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte() -> Archives.Kind.GZ
        else -> null
    }

    private fun tar(kind: Archives.Kind, bytes: ByteArray): java.io.InputStream =
        if (kind == Archives.Kind.TGZ) GZIPInputStream(ByteArrayInputStream(bytes)) else ByteArrayInputStream(bytes)

    fun list(name: String, bytes: ByteArray): List<Archives.Entry> = when (val k = kind(name, bytes) ?: throw FormatException("This isn't an archive that can be opened here.")) {
        Archives.Kind.ZIP -> Archives.withFolders(ZipBytes(bytes).entries.map { Archives.Entry(it.name.trimEnd('/'), it.isDir, it.size.coerceAtLeast(0), it.compressed.coerceAtLeast(0), it.modified) }.filter { it.path.isNotEmpty() })
        Archives.Kind.TAR, Archives.Kind.TGZ -> try {
            Archives.withFolders(tar(k, bytes).use { t -> Tar.entries(t).map { Archives.Entry(it.name, it.isDir, it.size, it.size, it.modified) }.toList() })
        } catch (e: Exception) { throw FormatException(if (e is FormatException) e.message!! else "This archive can't be read (${e.message ?: "it may be cut short"}).") }
        Archives.Kind.GZ -> listOf(Archives.Entry(inner(name), false, -1, bytes.size.toLong(), 0))
    }

    /** What a lone .gz holds: its own name without the ending. */
    private fun inner(name: String): String = name.substringAfterLast('/').let { if (it.lowercase().endsWith(".gz")) it.dropLast(3) else "$it (unpacked)" }.ifEmpty { "file" }

    /** The entry at [path], unpacked — at most [limit] bytes, or it is refused. */
    fun read(name: String, bytes: ByteArray, path: String, limit: Int): ByteArray {
        fun tooLarge(): Nothing = throw FormatException("“${path.substringAfterLast('/')}” is too large to open from inside the archive — extract it first.")
        fun copy(input: java.io.InputStream): ByteArray {
            val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; if (out.size() + n > limit) tooLarge(); out.write(buf, 0, n) }
            return out.toByteArray()
        }
        return when (val k = kind(name, bytes) ?: throw FormatException("This isn't an archive that can be opened here.")) {
            Archives.Kind.ZIP -> ZipBytes(bytes).let { z -> z.read(path, limit) ?: z.read("$path/", limit) } ?: throw FormatException("That entry isn't in the archive.")
            Archives.Kind.GZ -> try { GZIPInputStream(ByteArrayInputStream(bytes)).use(::copy) } catch (e: java.io.IOException) { throw FormatException("This compressed file can't be read (${e.message ?: "damaged"}).") }
            Archives.Kind.TAR, Archives.Kind.TGZ -> tar(k, bytes).use { t ->
                for (e in Tar.entries(t)) if (e.name == path) {
                    if (e.size > limit) tooLarge()
                    return@use ByteArrayOutputStream(e.size.toInt()).also { e.copyTo(it) }.toByteArray()
                }
                throw FormatException("That entry isn't in the archive.")
            }
        }
    }
}

/** Which reader a document, workbook, deck or book goes to. */
enum class DocFormat { DOCX, ODT, RTF, DOC, EPUB, XLSX, ODS, PPTX, ODP, XLS, PPT, UNKNOWN }

object Formats {
    /**
     * By what the file IS before what it is called: an old-Office container,
     * rich text, or a zip whose parts say which document it holds; the name
     * and mime type decide only when the bytes don't.
     */
    fun of(name: String, mime: String?, bytes: ByteArray): DocFormat {
        val ext = name.substringAfterLast('.', "").lowercase()
        val m = mime.orEmpty().lowercase()
        if (Cfb.looksLike(bytes)) return when {
            ext == "xls" || m == "application/vnd.ms-excel" -> DocFormat.XLS
            ext == "ppt" || ext == "pps" || m == "application/vnd.ms-powerpoint" -> DocFormat.PPT
            else -> DocFormat.DOC
        }
        if (bytes.size > 5 && String(bytes, 0, 5, Charsets.ISO_8859_1) == "{\\rtf") return DocFormat.RTF
        if (ZipBytes.looksLikeZip(bytes)) {
            val zip = runCatching { ZipBytes(bytes).also { it.entries } }.getOrNull()
            if (zip != null) {
                val kind = runCatching { zip.read("mimetype", 200)?.let { String(it, Charsets.ISO_8859_1).trim() } }.getOrNull().orEmpty()
                return when {
                    zip.has("word/document.xml") -> DocFormat.DOCX
                    zip.has("xl/workbook.xml") -> DocFormat.XLSX
                    zip.has("ppt/presentation.xml") -> DocFormat.PPTX
                    kind == "application/epub+zip" || zip.has("META-INF/container.xml") -> DocFormat.EPUB
                    kind.startsWith("application/vnd.oasis.opendocument.text") -> DocFormat.ODT
                    kind.startsWith("application/vnd.oasis.opendocument.spreadsheet") -> DocFormat.ODS
                    kind.startsWith("application/vnd.oasis.opendocument.presentation") -> DocFormat.ODP
                    else -> byName(ext, m).takeIf { it in ZIPPED } ?: DocFormat.UNKNOWN
                }
            }
        }
        // not a container at all: only the formats that aren't one can still apply
        return byName(ext, m).takeIf { it !in ZIPPED && it != DocFormat.DOC && it != DocFormat.XLS && it != DocFormat.PPT } ?: DocFormat.UNKNOWN
    }

    private val ZIPPED = setOf(DocFormat.DOCX, DocFormat.ODT, DocFormat.EPUB, DocFormat.XLSX, DocFormat.ODS, DocFormat.PPTX, DocFormat.ODP)

    private fun byName(ext: String, m: String): DocFormat = when {
        ext in setOf("docx", "docm", "dotx") || m.contains("wordprocessingml") -> DocFormat.DOCX
        ext == "odt" || ext == "ott" || m == "application/vnd.oasis.opendocument.text" -> DocFormat.ODT
        ext == "rtf" || m.endsWith("/rtf") || m == "text/richtext" -> DocFormat.RTF
        ext == "doc" || ext == "dot" || m == "application/msword" -> DocFormat.DOC
        ext == "epub" || m == "application/epub+zip" -> DocFormat.EPUB
        ext == "xlsx" || ext == "xlsm" || m.contains("spreadsheetml") -> DocFormat.XLSX
        ext == "ods" || m == "application/vnd.oasis.opendocument.spreadsheet" -> DocFormat.ODS
        ext in setOf("pptx", "ppsx", "pptm") || m.contains("presentationml") -> DocFormat.PPTX
        ext == "odp" || m == "application/vnd.oasis.opendocument.presentation" -> DocFormat.ODP
        ext == "xls" || m == "application/vnd.ms-excel" -> DocFormat.XLS
        ext == "ppt" || ext == "pps" || m == "application/vnd.ms-powerpoint" -> DocFormat.PPT
        else -> DocFormat.UNKNOWN
    }
}
