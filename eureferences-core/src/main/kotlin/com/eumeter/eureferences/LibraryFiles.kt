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
        val (set, said) = guess(bytes, name)
        return Read(String(bytes, set), said)
    }

    /** The writing of text that is not UTF-8, by the look of its letters, and what the person is told of it. */
    private fun guess(bytes: ByteArray, name: String): Pair<java.nio.charset.Charset, String> {
        // its letters above the plain ones stand in runs, as whole words do: Cyrillic, in Windows' writing of it or
        // in KOI8-R (which has the small letters where Windows has the capitals). An accent in a Western name stands alone.
        var high = 0; var inRuns = 0; var upper = 0; var run = 0
        fun close() { if (run >= 3) inRuns += run; run = 0 }
        for (b in bytes) { val v = b.toInt() and 0xFF; if (v >= 0xC0) { high++; run++; if (v >= 0xE0) upper++ } else close() }; close()
        if (high >= 6 && inRuns * 10 >= high * 6) {
            val koi = upper * 2 < high; val set = if (koi) "KOI8-R" else "windows-1251"
            runCatching { charset(set) }.getOrNull()?.let { return it to "“$name” is not written in UTF-8: it was read as ${if (koi) "KOI8-R" else "Windows-1251"} (Cyrillic), by the look of its letters. If names look wrong, save it as UTF-8 and bring it in again." }
        }
        // else the Windows writing of Western Europe, and where a byte has no letter there, Latin-1, which has one for every byte
        return (if (strict(bytes, charset("windows-1252")) != null) charset("windows-1252") else Charsets.ISO_8859_1) to
            "“$name” is not written in UTF-8: it was read as Windows-1252 (Western European), as older programs on Windows write. If names with accents look wrong, save it as UTF-8 and bring it in again."
    }

    /** What a file too large to hold is written in, found by going through it once: as [read] says of the same file (what is not UTF-8 is judged by its first four million letters). */
    fun writing(file: File): Pair<java.nio.charset.Charset, String?> {
        val some = file.inputStream().use { i -> val b = ByteArray(minOf(file.length(), 4L shl 20).toInt()); var n = 0; while (n < b.size) { val k = i.read(b, n, b.size - n); if (k < 0) break; n += k }; if (n == b.size) b else b.copyOf(n) }
        fun has(vararg b: Int) = some.size >= b.size && b.indices.all { some[it].toInt() and 0xFF == b[it] }
        if (has(0xEF, 0xBB, 0xBF)) return Charsets.UTF_8 to null
        if (has(0xFF, 0xFE)) return Charsets.UTF_16LE to null
        if (has(0xFE, 0xFF)) return Charsets.UTF_16BE to null
        if (some.take(4096).any { it.toInt() == 0 }) return read(some.copyOf(minOf(some.size, 4096) and 1.inv()), file.name).let { (if ("big-endian" in it.said.orEmpty()) Charsets.UTF_16BE else Charsets.UTF_16LE) to it.said }
        val plain = file.inputStream().use { i -> val d = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            val r = java.io.InputStreamReader(i, d); val b = CharArray(1 shl 16); try { while (r.read(b) >= 0) { }; true } catch (e: java.nio.charset.CharacterCodingException) { false } }
        return if (plain) Charsets.UTF_8 to null else guess(some, file.name)
    }

    private fun strict(bytes: ByteArray, set: java.nio.charset.Charset): String? = try {
        set.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) { null }
}
