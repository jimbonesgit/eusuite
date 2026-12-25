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
        if (bytes.take(4096).count { it.toInt() == 0 } > 0) throw NotText("“$name” is not a text file (it may be a document, a picture or an archive). A library is a .bib, .ris, .json or .rdf file.")
        strict(bytes, Charsets.UTF_8)?.let { return Read(it) }
        // not UTF-8: the Windows writing of Western Europe, and where a byte has no letter there, Latin-1, which has one for every byte
        val text = strict(bytes, charset("windows-1252")) ?: String(bytes, Charsets.ISO_8859_1)
        return Read(text, "“$name” is not written in UTF-8: it was read as Windows-1252 (Western European), as older programs on Windows write. If names with accents look wrong, save it as UTF-8 and bring it in again.")
    }

    private fun strict(bytes: ByteArray, set: java.nio.charset.Charset): String? = try {
        set.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (e: java.nio.charset.CharacterCodingException) { null }
}
