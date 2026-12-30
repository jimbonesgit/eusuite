package com.eumeter.eubooks.core

import java.io.File
import java.util.zip.ZipFile

/** The kinds of book file eubooks opens (docs/EUBOOKS.md §6). */
enum class BookKind(val label: String, val ext: String) {
    EPUB("EPUB", "epub"), PDF("PDF", "pdf"), MOBI("Kindle", "mobi"), FB2("FB2", "fb2"), FB2ZIP("FB2", "fb2.zip"),
    TXT("Text", "txt"), MARKDOWN("Markdown", "md"), HTML("Web page", "html"), DOCX("Word", "docx"), ODT("OpenDocument", "odt"),
    RTF("RTF", "rtf"), CBZ("Comic", "cbz"),
    KFX("Kindle", "kfx"), CB7("Comic", "cb7"), CBT("Comic", "cbt"), DOC("Word", "doc"),
}

/**
 * WHAT A FILE IS, AND ITS BOOK. A file is known by what is in it first and by
 * its name second, so a wrongly named one still opens. An EPUB is read as it
 * is; every other kind is written once as an EPUB of our own beside it
 * ([EpubWriter]); the person's file is never changed.
 */
object BookFiles {
    /** The names a library folder's books go by. */
    val EXTENSIONS = listOf("epub", "pdf", "mobi", "azw", "azw3", "azw4", "prc", "pdb", "fb2", "fb2.zip", "fbz", "txt", "text", "md", "markdown", "html", "htm", "xhtml", "docx", "docm", "odt", "rtf", "cbz", "kfx", "azw8", "kfx-zip", "cb7", "cbt", "doc")
    const val WORDS = "EPUB, PDF, Kindle (MOBI, AZW, AZW3, KFX), FB2, Word (.docx and .doc), OpenDocument, RTF, text, Markdown, web pages and comics (CBZ, CB7, CBT)"
    /** Said of every book with a lock on it: what it is, that no lock is ever touched, and what the person can do. */
    const val LOCKED = "This book is locked to the shop's own apps (DRM). eubooks opens no locks and takes none off, ever. What you can do: add a copy of the same book that has no lock " +
        "(one sold without, from the publisher or another shop) and your Kindle highlights go into it; or bring the highlights alone, and they are kept with their words, unplaced."

    fun named(name: String) = EXTENSIONS.any { name.endsWith(".$it", true) }
    /** [name] without its kind ("The Whale.fb2.zip" → "The Whale"). */
    fun plainName(name: String): String = EXTENSIONS.sortedByDescending { it.length }.firstOrNull { name.endsWith(".$it", true) }?.let { name.dropLast(it.length + 1) } ?: name
    fun extOf(name: String): String = name.substring(plainName(name).length)

    /** What [file] is, or a [BookException] that says in plain words why it can't be read. */
    fun kind(file: File, name: String = file.name): BookKind {
        val head = file.inputStream().use { s -> val b = ByteArray(4096); var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) }
        if (head.isEmpty()) throw BookException("This file is empty.")
        val ascii = String(head, Charsets.ISO_8859_1)
        val ext = name.substringAfterLast('.', "").lowercase()
        // a PDF may begin with a little of something else
        if (ascii.take(1024).contains("%PDF-")) return BookKind.PDF
        if (ascii.startsWith("PK\u0003\u0004") || ascii.startsWith("PK\u0005\u0006")) return zipped(file, ext)
        if (head.size >= 68 && ascii.substring(60, 68) in setOf("BOOKMOBI", "TEXtREAd")) return BookKind.MOBI
        if (ascii.startsWith("{\\rtf")) return BookKind.RTF
        if (Kfx.isContainer(head)) return BookKind.KFX
        if (ascii.startsWith("7z\u00BC\u00AF\u0027\u001C")) return BookKind.CB7
        if (ascii.startsWith("\u00D0\u00CF\u0011\u00E0")) return BookKind.DOC
        if (head.size >= 263 && ascii.substring(257, 262) == "ustar" && ext in setOf("cbt", "tar")) return BookKind.CBT
        when {
            Kfx.isLocked(head) -> throw BookException(LOCKED)
            ext in setOf("kfx", "azw8", "kfx-zip") -> throw BookException("This file is named as a Kindle KFX book and isn't one inside, so it can't be read.")
            ascii.startsWith("TPZ") || ext == "tpz" || ext == "azw1" -> throw BookException("This is a Kindle Topaz file, an old form eubooks can't read. The same book as AZW3, MOBI or EPUB opens.")
            ascii.startsWith("Rar!") || ext == "cbr" -> throw BookException("This comic is packed as RAR (CBR), which eubooks can't unpack. It opens CBZ, CB7 and CBT: unpack it and pack the pictures as a zip named .cbz.")
            ascii.startsWith("AT&TFORM") -> throw BookException("This is a DjVu file. eubooks can't read DjVu yet; saved as a PDF it opens.")
            ascii.startsWith("ITOLITLS") -> throw BookException("This is a Microsoft LIT book. eubooks can't read LIT yet; as EPUB it opens.")
            ascii.startsWith("ITSF") -> throw BookException("This is a Windows help file (CHM). eubooks can't read CHM yet.")
        }
        // words: what their beginning says they are
        val words = Epub.decode(head).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (Regex("(?i)<fictionbook[\\s>]").containsMatchIn(words)) return BookKind.FB2
        if (ext == "fb2") return BookKind.FB2
        if (Regex("(?i)^(<\\?xml[^>]*>\\s*)?(<!--.*?-->\\s*)*(<!doctype html|<html[\\s>])", RegexOption.DOT_MATCHES_ALL).containsMatchIn(words) || ext in setOf("html", "htm", "xhtml")) return BookKind.HTML
        if (ext in setOf("md", "markdown")) return BookKind.MARKDOWN
        val zeros = head.count { it == 0.toByte() }
        val wide = head.size > 2 && (head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() || head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte())
        if (ext in setOf("txt", "text") && (zeros == 0 || wide)) return BookKind.TXT
        if (ext !in EXTENSIONS || zeros > 0 && !wide) throw BookException("eubooks doesn't know this kind of file. It opens $WORDS.")
        throw BookException("This file's contents aren't what its name says (.$ext), so it can't be read.")
    }

    private fun zipped(file: File, ext: String): BookKind {
        val names = try { ZipFile(file).use { z -> z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.take(20_000).toList() } } catch (e: Exception) { throw BookException("This file is damaged: it begins as a zip and can't be opened as one.") }
        val low = names.map { it.lowercase() }
        val pictures = low.count { it.substringAfterLast('.') in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp") }
        return when {
            "meta-inf/container.xml" in low -> BookKind.EPUB
            "word/document.xml" in low -> BookKind.DOCX
            "content.xml" in low && "meta-inf/manifest.xml" in low && ext !in setOf("ods", "odp") -> BookKind.ODT
            low.any { it.endsWith(".fb2") } -> BookKind.FB2ZIP
            ext == "kfx-zip" || low.any { it.endsWith(".kfx") || it.endsWith(".azw8") || it.endsWith(".azw.res") || it.endsWith(".azw.md") } -> BookKind.KFX
            ext == "cbz" || pictures > 0 && pictures >= low.size * 0.8 -> BookKind.CBZ
            ext == "epub" -> throw BookException("This isn't an EPUB: it has no META-INF/container.xml.")
            else -> throw BookException("This zip doesn't hold a book eubooks knows. It opens $WORDS.")
        }
    }

    /**
     * Writes [file] as a book of our own at [out]. [name]: the file's own name,
     * for a book that doesn't say what it is called. An EPUB needs none of this.
     */
    fun convert(file: File, name: String, out: File, pdf: PdfOpener?) {
        val called = plainName(name).replace('_', ' ').trim()
        val kind = kind(file, name)
        try {
            when (kind) {
                BookKind.EPUB -> file.inputStream().use { i -> cantWrite { Outward(out.outputStream()) }.use { o -> i.copyTo(o) } }
                BookKind.PDF -> pdf(file, called, out, pdf)
                BookKind.KFX -> Kfx.convert(file, out, called)
                BookKind.MOBI -> Mobi.convert(file, out, called)?.let { inner ->
                    // a Kindle book that is a PDF inside ("print replica"): kept beside the book, for its own pages
                    val own = innerPdf(out)
                    out.parentFile?.mkdirs(); cantWrite { own.writeBytes(inner) }
                    try { pdf(own, called, out, pdf) } catch (e: Throwable) { own.delete(); throw e }
                }
                else -> EpubWriter.write(out) { w ->
                    when (kind) {
                        BookKind.FB2 -> PlainBooks.fb2(small(file), called, w)
                        BookKind.FB2ZIP -> PlainBooks.fb2(ZipFile(file).use { z -> z.getInputStream(z.entries().asSequence().first { it.name.endsWith(".fb2", true) }).use { bounded(it) } }, called, w)
                        BookKind.TXT -> PlainBooks.txt(small(file), called, w)
                        BookKind.MARKDOWN -> PlainBooks.markdown(small(file), called, w)
                        BookKind.HTML -> PlainBooks.html(small(file), called, w)
                        BookKind.DOCX -> PlainBooks.docx(file, called, w)
                        BookKind.ODT -> PlainBooks.odt(file, called, w)
                        BookKind.RTF -> PlainBooks.rtf(small(file), called, w)
                        BookKind.DOC -> PlainBooks.txt(OldWord.paragraphs(small(file)).joinToString("\n\n").toByteArray(), called, w)
                        BookKind.CB7 -> PlainBooks.cb7(file, called, w)
                        BookKind.CBT -> PlainBooks.cbt(file, called, w)
                        else -> PlainBooks.cbz(file, called, w)
                    }
                    if (w.title.isBlank()) w.title = called
                }
            }
        } catch (e: BookException) { out.delete(); throw e }
        catch (e: CantWrite) { out.delete(); throw e }
        catch (e: OutOfMemoryError) { out.delete(); throw BookException("This book is too large for this device's memory.") }
        catch (e: StackOverflowError) { out.delete(); throw BookException("This ${kind.label} file is nested deeper than a book is, and can't be read.") }
        catch (e: Exception) { out.delete(); throw BookException("eubooks could not read this ${kind.label} file: it may be damaged, or made in a way eubooks doesn't know (${e.message ?: e.javaClass.simpleName}).") }
    }

    /** Where the PDF found inside a Kindle file is kept, beside the book made of it. */
    fun innerPdf(out: File) = File(out.parentFile, plainName(out.name) + ".pdf")

    /** Kinds eubooks knows and can't open; their names are known so the person is told why, and what does open. */
    val KNOWN_NOT = listOf("azw1", "tpz", "cbr", "rar", "djvu", "djv", "lit", "chm")

    private fun pdf(file: File, name: String, out: File, opener: PdfOpener?) {
        val o = opener ?: throw BookException("PDFs can't be opened here.")
        o.open(file).use { src -> EpubWriter.write(out) { w ->
            // (the file was opened: what fails from here on is eubooks' own reading, and it says so)
            try { PdfBook.write(src, name, w) } catch (e: BookException) { throw e } catch (e: CantWrite) { throw e } catch (e: OutOfMemoryError) { throw e }
            catch (e: Throwable) { throw BookException("eubooks could not make a book of this PDF. The fault is in eubooks, not in the file: its original pages can still be read in your PDF reader (${e.message ?: e.javaClass.simpleName}).") } } }
    }

    private fun small(f: File): ByteArray { if (f.length() > MAX) throw BookException("This file is too large to open (${f.length() / 1_000_000} MB)."); return f.readBytes() }
    private fun bounded(s: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(1 shl 16)
        while (true) { val n = s.read(buf); if (n < 0) return out.toByteArray(); out.write(buf, 0, n); if (out.size() > MAX) throw BookException("This file is too large to open.") }
    }
    private const val MAX = 128L * 1024 * 1024
}
