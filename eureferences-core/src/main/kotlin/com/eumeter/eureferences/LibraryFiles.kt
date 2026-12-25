package com.eumeter.eureferences

import java.io.File

// A library kept as a file (the JVM's side of Library.kt, which is also compiled to JavaScript for the add-ons).

/**
 * Writes the library to [file] by its ending: .bib or .bibtex as BibTeX, anything else as CSL-JSON (the file
 * [load] reads back work for work, and the one Zotero and most reference managers import).
 */
fun ListLibrary.save(file: File) = file.writeText(ListLibrary.write(file.name, works()))

/** Reads a library file by what it holds: .bib, .json (CSL-JSON), .ris; an unknown ending is tried by its content. */
fun ListLibrary.Companion.load(file: File): ListLibrary = of(file.name, file.readText())

/**
 * A file of references as text, whatever it was written in: UTF-8 (with or without its mark), UTF-16 by its mark, and
 * for what is neither, Windows-1252, which older EndNote and JabRef on Windows write ("Lefèvre" would otherwise come in
 * as "Lef?vre"). What is no text at all is refused in words. [said]: what the person is told when it was not UTF-8.
 */
object FileText {
    class Read(val text: String, val said: String? = null)
    class NotText(message: String) : java.io.IOException(message)

    fun read(file: File): Read = read(file.readBytes(), file.name)

    fun read(bytes: ByteArray, name: String): Read {
        fun has(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it].toInt() and 0xFF == b[it] }
        if (has(0xEF, 0xBB, 0xBF)) return Read(String(bytes, 3, bytes.size - 3, Charsets.UTF_8))
        if (has(0xFF, 0xFE)) return Read(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE))
        if (has(0xFE, 0xFF)) return Read(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE))
        // UTF-16 without its mark (Windows' "Unicode" saving of some programs): every other byte of plain letters is 0
        val head = minOf(bytes.size, 4096) and 1.inv(); var even = 0; var odd = 0; for (i in 0 until head) if (bytes[i].toInt() == 0) { if (i and 1 == 0) even++ else odd++ }
        if (head >= 8 && odd > head / 4 && even < head / 40) return Read(String(bytes, Charsets.UTF_16LE), "“$name” is written in UTF-16 without the mark that says so: it was read as UTF-16 (little-endian), by the look of it.")
        if (head >= 8 && even > head / 4 && odd < head / 40) return Read(String(bytes, Charsets.UTF_16BE), "“$name” is written in UTF-16 without the mark that says so: it was read as UTF-16 (big-endian), by the look of it.")
        if (bytes.take(4096).count { it.toInt() == 0 } > 0) throw NotText("“$name” is not a text file (it may be a document, a picture or an archive). A library is a .bib, .ris, .json or .rdf file, or an export of EndNote's (.enw, .xml) or PubMed's (.nbib).")
        strict(bytes, Charsets.UTF_8)?.let { return Read(it) }
        // not UTF-8, and its letters above the plain ones stand in runs, as whole words do: Cyrillic, in Windows' writing of it or
        // in KOI8-R (which has the small letters where Windows has the capitals). An accent in a Western name stands alone.
        var high = 0; var inRuns = 0; var upper = 0; var run = 0
        fun close() { if (run >= 3) inRuns += run; run = 0 }
        for (b in bytes) { val v = b.toInt() and 0xFF; if (v >= 0xC0) { high++; run++; if (v >= 0xE0) upper++ } else close() }; close()
        if (high >= 6 && inRuns * 10 >= high * 6) {
            val koi = upper * 2 < high; val set = if (koi) "KOI8-R" else "windows-1251"
            runCatching { String(bytes, charset(set)) }.getOrNull()?.let { return Read(it, "“$name” is not written in UTF-8: it was read as ${if (koi) "KOI8-R" else "Windows-1251"} (Cyrillic), by the look of its letters. If names look wrong, save it as UTF-8 and bring it in again.") }
        }
        // else the Windows writing of Western Europe, and where a byte has no letter there, Latin-1, which has one for every byte
        val text = strict(bytes, charset("windows-1252")) ?: String(bytes, Charsets.ISO_8859_1)
        return Read(text, "“$name” is not written in UTF-8: it was read as Windows-1252 (Western European), as older programs on Windows write. If names with accents look wrong, save it as UTF-8 and bring it in again.")
    }

    private fun strict(bytes: ByteArray, set: java.nio.charset.Charset): String? = try {
        set.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) { null }
}
