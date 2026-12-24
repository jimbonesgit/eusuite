package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubTest {

    private fun epub(files: Map<String, String>): File {
        val f = File.createTempFile("eubooks-test", ".epub").apply { deleteOnExit() }
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("mimetype")); z.write("application/epub+zip".toByteArray()); z.closeEntry()
            for ((name, body) in files) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry() }
        }
        return f
    }

    private val container = """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
        <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private val opf = """<?xml version="1.0" encoding="UTF-8"?>
        <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
          <dc:title>Pride &amp; Prejudice</dc:title><dc:creator>Jane Austen</dc:creator><dc:language>en</dc:language>
        </metadata>
        <manifest>
          <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
          <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
          <item id="cov" href="images/cover%20art.jpg" media-type="image/jpeg" properties="cover-image"/>
          <item id="c0" href="text/cover.xhtml" media-type="application/xhtml+xml"/>
          <item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
          <item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
        </manifest>
        <spine toc="ncx"><itemref idref="c0"/><itemref idref="c1"/><itemref idref="c2" linear="no"/></spine>
        </package>"""

    private val cover = """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:xlink="http://www.w3.org/1999/xlink"><body>
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 800"><image width="600" height="800" xlink:href="../images/cover%20art.jpg"/></svg>
        </body></html>"""

    private val ch1 = """<?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title><style>p{color:red}</style></head><body>
        <h1 id="start">Chapter   I</h1>
        <p>It is a truth <em>universally</em> acknowledged,&#160;that a single man<a id="n1"/> in possession of a good fortune, must be in want of a wife.</p>
        <p>
            However little known
            the feelings<br/>or views of such a man
        </p>
        <ol><li>First</li><li><p>Second</p></li></ol>
        <table><tr><td>Mr.</td><td>Bennet</td></tr></table>
        <p id="later">See <a href="ch2.xhtml#note">the note</a>.</p>
        <script>alert(1)</script>
        </body></html>"""

    private val ch2 = """<?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml"><body><p>Before.</p><aside id="note"><p>The note’s words.</p></aside></body></html>"""

    private val nav = """<?xml version="1.0" encoding="utf-8"?>
        <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
        <nav epub:type="toc"><ol><li><a href="text/ch1.xhtml">Chapter I</a><ol><li><a href="text/ch1.xhtml#later">Later</a></li></ol></li>
        <li><a href="text/ch2.xhtml#note">Notes</a></li></ol></nav></body></html>"""

    private val ncx = """<?xml version="1.0" encoding="UTF-8"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>
        <navPoint id="a"><navLabel><text>From the NCX</text></navLabel><content src="text/ch1.xhtml"/></navPoint></navMap></ncx>"""

    private fun book(withNav: Boolean = true) = Epub.open(epub(buildMap {
        put("META-INF/container.xml", container)
        put("OEBPS/content.opf", if (withNav) opf else opf.replace(""" properties="nav"""", ""))
        put("OEBPS/nav.xhtml", nav); put("OEBPS/toc.ncx", ncx)
        put("OEBPS/text/cover.xhtml", cover); put("OEBPS/text/ch1.xhtml", ch1); put("OEBPS/text/ch2.xhtml", ch2)
        put("OEBPS/images/cover art.jpg", "GIF89a made-up picture")
    }))

    @Test fun packageAndChapters() {
        book().use { b ->
            assertEquals("Pride & Prejudice", b.title)
            assertEquals(listOf("Jane Austen"), b.authors)
            assertEquals("OEBPS/images/cover art.jpg", b.cover)
            assertEquals(3, b.chapters.size)
            // the cover page: its <svg><image> is the picture
            val pic = b.chapters[0].blocks.single() as Picture
            assertEquals("OEBPS/images/cover art.jpg", pic.src)
            assertNotNull(b.resource(pic.src))

            val c = b.chapters[1]
            val paras = c.blocks.filterIsInstance<Para>()
            assertEquals("Chapter I", paras[0].text)
            assertEquals(ParaKind.H1, paras[0].kind)
            val p1 = paras[1]
            assertTrue(p1.text.startsWith("It is a truth universally acknowledged, that a single man in possession"))
            val em = p1.styles.single { it.italic }
            assertEquals("universally", p1.text.substring(em.start, em.end))
            assertEquals("However little known the feelings\nor views of such a man", paras[2].text)
            assertEquals(listOf("1." to "First", "2." to "Second"), paras.filter { it.kind == ParaKind.ITEM }.map { it.marker to it.text })
            assertTrue(paras.any { it.text.startsWith("Mr.") && it.text.contains("Bennet") && !it.text.contains('\n') })
            assertTrue("the script never becomes text", c.text.indexOf("alert") < 0)
            assertTrue("nor the title or style", !c.text.contains("color:red") && !c.text.startsWith("One"))

            // ids land on their words
            assertEquals(c.text.indexOf("Chapter I"), c.ids["start"])
            assertEquals(c.text.indexOf(" in possession"), c.ids["n1"])
            assertEquals(c.text.indexOf("See the note"), c.ids["later"])
            val link = paras.first { it.text.startsWith("See") }.styles.single { it.href != null }
            assertEquals("OEBPS/text/ch2.xhtml#note", link.href)
            assertEquals(2 to b.chapters[2].text.indexOf("The note"), b.locate(link.href!!))

            // every block's start is where its text is
            for ((i, blk) in c.blocks.withIndex()) assertEquals(blk.text, c.text.substring(c.starts[i], c.starts[i] + blk.text.length))
        }
    }

    @Test fun contentsFromNavElseNcx() {
        book().use { b ->
            assertEquals(listOf("Chapter I", "Later", "Notes"), b.toc.map { it.title })
            assertEquals(listOf(0, 1, 0), b.toc.map { it.depth })
            assertEquals(b.chapters[1].text.indexOf("See the note"), b.toc[1].offset)
            assertEquals(2, b.toc[2].chapter)
        }
        book(withNav = false).use { b -> assertEquals(listOf("From the NCX"), b.toc.map { it.title }) }
    }

    @Test fun aKindleQuotePlacesIntoTheEpub() {
        book().use { b ->
            val clip = KindleClip(Kind.HIGHLIGHT, "It is a truth universally acknowledged, that a single man in possession of a good fortune",
                locStart = 7, source = MyClippings.SOURCE, seq = 0)
            val a = Placer.place(b.bookText(), KindleBook(b.title, "", listOf(clip)), "id").single()
            assertEquals(Placement.PLACED, a.placement)
            assertEquals(1, a.anchor!!.chapter)
            assertEquals(b.chapters[1].text.substring(a.anchor!!.start, a.anchor!!.end), a.anchor!!.exact)
            assertTrue(a.anchor!!.exact.endsWith("good fortune"))
        }
    }

    @Test fun notAnEpubSaysSo() {
        val f = File.createTempFile("eubooks-test", ".epub").apply { deleteOnExit(); writeText("plain text") }
        val e = runCatching { Epub.open(f) }.exceptionOrNull()
        assertTrue(e is BookException)
    }
}
