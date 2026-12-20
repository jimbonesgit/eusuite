package com.eumeter.eubooks.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Every kind of book file, made up here, opened as the reader opens it. PDF: PdfBookTest, and eubooks-desktop's with a real PDF library. */
class BookKindsTest {
    private fun <T> read(name: String, b: ByteArray, use: (Epub) -> T): T {
        val f = KindleFiles.file(name, b); val out = File(f.path + ".epub").apply { deleteOnExit() }
        val before = f.readBytes()
        BookFiles.convert(f, name, out, null)
        assertArrayEquals("the person's file is never changed", before, f.readBytes())
        return Epub.open(out).use(use)
    }
    private fun words(b: Epub) = b.chapters.map { it.text }
    private fun zip(vararg f: Pair<String, String>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, t) in f) { z.putNextEntry(ZipEntry(n)); z.write(if (n.endsWith(".png")) KindleFiles.png else t.toByteArray()); z.closeEntry() } } }.toByteArray()
    private fun fails(name: String, b: ByteArray): String = try { BookFiles.convert(KindleFiles.file(name, b), name, File.createTempFile("eubooks", "out").apply { deleteOnExit() }, null); fail("opened"); "" } catch (e: BookException) { e.message!! }

    private fun kindle(b: Epub) {
        assertEquals("The Keeper's Book", b.title); assertEquals(listOf("Ada Example"), b.authors); assertEquals("en", b.language)
        assertEquals(listOf("First Light", "Second Light"), b.toc.map { it.title })
        for (t in b.toc) assertTrue("${t.title} lands on its words", b.chapters[t.chapter].text.startsWith(t.title, t.offset))
        assertArrayEquals(KindleFiles.png, b.resource(b.cover!!))
        assertTrue(b.chapters.flatMap { it.blocks }.any { it is Picture && b.resource(it.src) != null })
        assertTrue(b.chapters.flatMap { it.blocks }.filterIsInstance<Para>().count { it.kind in ParaKind.H1..ParaKind.H6 } == 2)
    }

    @Test fun `MOBI, in its three packings`() {
        for (c in listOf(1, 2, 17480)) read("a.mobi", KindleFiles.mobi6(c)) { b ->
            kindle(b)
            val ch = b.chapters[b.toc[0].chapter]
            assertTrue(ch.text.contains("The lamp was lit, and the caf\u00e9 closed.1"))
            val link = ch.blocks.filterIsInstance<Para>().flatMap { it.styles }.first { it.href != null }.href!!
            val (k, o) = b.locate(link)!!
            assertTrue("the note's link lands on the note", b.chapters[k].text.startsWith("1. The lamp is made up.", o))
            assertTrue(b.chapters.last().blocks.filterIsInstance<Para>().any { p -> p.styles.any { it.italic && p.text.substring(it.start, it.end) == "Nobody at all." } })
        }
    }
    @Test fun `AZW3`() = read("a.azw3", KindleFiles.kf8()) { b ->
        kindle(b); assertEquals(2, b.chapters.size)
        val p = b.chapters[0].blocks.filterIsInstance<Para>().first { it.text == "The lamp was lit." }
        assertTrue("the sheet's slanted class", p.styles.any { it.italic })
        val link = b.chapters[0].blocks.filterIsInstance<Para>().flatMap { it.styles }.first { it.href != null }.href!!
        assertEquals(1 to 0, b.locate(link))
    }
    @Test fun `a locked Kindle book says so`() { assertTrue(fails("a.azw", KindleFiles.mobi6(2, locked = true)).contains("DRM")) }
    @Test fun `a cut-off or scrambled Kindle book never crashes`() {
        val r = java.util.Random(7)
        for (good in listOf(KindleFiles.mobi6(2), KindleFiles.mobi6(17480), KindleFiles.kf8())) repeat(150) { i ->
            val b = if (i % 3 == 0) good.copyOf(1 + r.nextInt(good.size - 1)) else good.copyOf().also { x -> repeat(1 + r.nextInt(12)) { x[70 + r.nextInt(x.size - 70)] = r.nextInt(256).toByte() } }
            try { read("a.mobi", b) { e -> words(e) } } catch (e: BookException) { assertTrue(e.message!!.isNotBlank()) }
        }
    }

    @Test fun `text, with its chapters and its wrapped lines`() = read("Two Lamps.txt", "CHAPTER I\n\nThe lamp was lit that evening as on every other evening,\nand the harbour slept under it until long after midnight.\n\nNobody came, though the keeper waited by the window and\nlistened to the tide going out over the stones.\n\nCHAPTER II\n\nMorning.\n".toByteArray()) { b ->
        assertEquals("Two Lamps", b.title); assertEquals(listOf("CHAPTER I", "CHAPTER II"), b.toc.map { it.title })
        assertTrue(b.chapters[0].text.contains("as on every other evening, and the harbour slept under it until long after midnight.\nNobody came,"))
    }
    @Test fun `text of an old machine`() = read("a.txt", "Le caf\u00e9 \u00e9tait ferm\u00e9.".toByteArray(charset("windows-1252"))) { b -> assertEquals("Le caf\u00e9 \u00e9tait ferm\u00e9.", b.chapters[0].text.trim()) }
    @Test fun `Markdown`() = read("a.md", "# One\n\nSome *slanted* and **bold** words.\n\n- a\n- b\n\n# Two\n\n> Said.\n\n```\nx < y\n```\n".toByteArray()) { b ->
        assertEquals(listOf("One", "Two"), b.toc.map { it.title })
        val p = b.chapters[0].blocks.filterIsInstance<Para>().first { it.text.startsWith("Some") }
        assertEquals("Some slanted and bold words.", p.text); assertTrue(p.styles.any { it.italic } && p.styles.any { it.bold })
        assertEquals(2, b.chapters[0].blocks.count { it is Para && it.kind == ParaKind.ITEM })
        assertTrue(b.chapters[1].blocks.any { it is Para && it.kind == ParaKind.PRE && it.text.contains("x < y") })
    }
    @Test fun `a web page, unclosed tags, nothing run`() = read("a.html", "<!doctype html><title>Lamps &amp; Co</title><script>bad()</script><h1>One</h1><p>First<p>Second<br>line<h1>Two</h1><p>Third".toByteArray()) { b ->
        assertEquals("Lamps & Co", b.title); assertEquals(listOf("One", "Two"), b.toc.map { it.title }); assertFalse(words(b).joinToString().contains("bad"))
    }
    private val fb2 = """<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns:l="http://www.w3.org/1999/xlink"><description><title-info><author><first-name>Ada</first-name><last-name>Example</last-name></author><book-title>Lamps</book-title><coverpage><image l:href="#c"/></coverpage><lang>en</lang></title-info></description>
        <body><section><title><p>One</p></title><p>Lit.<a l:href="#n1" type="note">1</a></p><section><title><p>Inner</p></title><p>Deep.</p></section></section><section><title><p>Two</p></title><p><emphasis>Out.</emphasis></p></section></body>
        <body name="notes"><section id="n1"><title><p>1</p></title><p>Made up.</p></section></body><binary id="c" content-type="image/png">${java.util.Base64.getEncoder().encodeToString(KindleFiles.png)}</binary></FictionBook>"""
    @Test fun `FB2, plain and zipped`() { for (z in listOf(false, true)) read(if (z) "a.fb2.zip" else "a.fb2", if (z) zip("a.fb2" to fb2) else fb2.toByteArray()) { b ->
        assertEquals("Lamps", b.title); assertEquals(listOf("Ada Example"), b.authors); assertNotNull(b.resource(b.cover!!))
        assertEquals(listOf("One", "Inner", "Two"), b.toc.map { it.title }.take(3)); assertEquals(1, b.toc[1].depth)
        val link = b.chapters[0].blocks.filterIsInstance<Para>().flatMap { it.styles }.first { it.href != null }.href!!
        val (c, o) = b.locate(link)!!; assertTrue(b.chapters[c].text.substring(o).contains("Made up."))
    } }
    @Test fun `Word`() = read("a.docx", zip("word/document.xml" to """<w:document><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>One</w:t></w:r></w:p><w:p><w:r><w:t xml:space="preserve">Some </w:t></w:r><w:r><w:rPr><w:i/></w:rPr><w:t>slanted</w:t></w:r><w:r><w:t> &lt;words&gt;.</w:t></w:r></w:p><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Two</w:t></w:r></w:p><w:p><w:r><w:t>End.</w:t></w:r></w:p></w:body></w:document>""", "docProps/core.xml" to "<a><dc:title>Lamps</dc:title><dc:creator>Ada Example</dc:creator></a>")) { b ->
        assertEquals("Lamps", b.title); assertEquals(listOf("One", "Two"), b.toc.map { it.title }); assertTrue(words(b)[0].contains("Some slanted <words>."))
    }
    @Test fun `OpenDocument`() = read("a.odt", zip("META-INF/manifest.xml" to "<m/>", "content.xml" to """<office:document-content><office:body><office:text><text:h text:outline-level="1">One</text:h><text:p>Some<text:s text:c="1"/>words.</text:p><text:h text:outline-level="1">Two</text:h><text:p>End.</text:p></office:text></office:body></office:document-content>""")) { b ->
        assertEquals(listOf("One", "Two"), b.toc.map { it.title }); assertTrue(words(b)[0].contains("Some words."))
    }
    @Test fun `RTF, its accents and its footnote`() = read("a.rtf", """{\rtf1\ansi\ansicpg1252{\fonttbl{\f0 Times;}}{\info{\title Lamps}{\author Ada Example}}\pard\outlinelevel0 One\par\pard Le caf\'e9, \i slanted\i0 \u8212?ok.{\super\chftn}{\footnote\pard\plain Made up.}\par\pard\outlinelevel0 Two\par\pard End.\par}""".toByteArray()) { b ->
        assertEquals("Lamps", b.title); assertEquals(listOf("One", "Two", "Notes"), b.toc.map { it.title })
        assertTrue(words(b)[0], words(b)[0].contains("Le caf\u00e9, slanted\u2014ok.1")); assertTrue(words(b).last().contains("Made up."))
    }
    @Test fun `a comic, its pages in their order`() = read("a.cbz", zip("p10.png" to "", "p2.png" to "", "p1.png" to "")) { b ->
        assertTrue(b.fixed); assertEquals(3, b.chapters.size); assertTrue(b.chapters.all { it.blocks.singleOrNull() is Picture }); assertNotNull(b.cover)
    }

    @Test fun `a file is known by what is in it, not by its name`() {
        read("wrong.pdf.txt", fb2.toByteArray()) { assertEquals("Lamps", it.title) }
        assertEquals(BookKind.MOBI, BookFiles.kind(KindleFiles.file("a.epub", KindleFiles.mobi6(1)), "a.epub"))
    }
    @Test fun `what can't be opened says why`() {
        assertTrue(fails("a.kfx", "CONT\u0002\u0000xx".toByteArray(Charsets.ISO_8859_1)).contains("KFX"))
        assertTrue(fails("a.cbr", "Rar!xxx".toByteArray()).contains("CBZ"))
        assertTrue(fails("a.xyz", byteArrayOf(0, 1, 2, 0)).contains("It opens EPUB"))
        assertTrue(fails("a.epub", ByteArray(0)).contains("empty"))
    }
    @Test fun `the same file gives the same book, byte for byte`() {
        val f = KindleFiles.file("a.azw3", KindleFiles.kf8()); val a = File(f.path + "1"); val b = File(f.path + "2")
        BookFiles.convert(f, "a.azw3", a, null); Thread.sleep(2100); BookFiles.convert(f, "a.azw3", b, null)
        assertArrayEquals(a.readBytes(), b.readBytes()); a.delete(); b.delete()
    }
    @Test fun `names`() { assertEquals("The Whale", BookFiles.plainName("The Whale.fb2.zip")); assertTrue(BookFiles.named("a.AZW3")); assertFalse(BookFiles.named("a.jpg")) }
}
