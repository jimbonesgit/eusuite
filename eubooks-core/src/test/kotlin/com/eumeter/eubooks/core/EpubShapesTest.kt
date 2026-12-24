package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Every shape a book's names and cover come in, on made-up EPUBs (Jim, 2026-12-23: a book stood as "test" by "test",
 * some covers were not found, some authors were dropped). The pictures are a few bytes that begin as a JPEG or a PNG does.
 */
class EpubShapesTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 1, 2, 3)
    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0, 0, 13)

    private fun epub(opfMeta: String, manifest: String = "", spineAttr: String = "", guide: String = "", files: Map<String, Any> = emptyMap(), version: String = "3.0", dir: String = "OEBPS/"): File {
        val f = File.createTempFile("eubooks-shape", ".epub").apply { deleteOnExit() }
        ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            put("mimetype", "application/epub+zip".toByteArray())
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="${dir}content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray())
            put("${dir}content.opf", """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="$version" xmlns:opf="http://www.idpf.org/2007/opf">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">$opfMeta</metadata>
                <manifest><item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>$manifest</manifest>
                <spine$spineAttr>${if ("id=\"front\"" in manifest) "<itemref idref=\"front\"/>" else ""}<itemref idref="c1"/></spine>$guide</package>""".toByteArray())
            if ("ch1.xhtml" !in files.keys.map { it.substringAfterLast('/') }) put("${dir}ch1.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Chapter 1</h1><p>${"The river ran on past the stone. ".repeat(40)}</p></body></html>""".toByteArray())
            for ((n, b) in files) put(if (n.startsWith("/")) n.drop(1) else dir + n, if (b is ByteArray) b else b.toString().toByteArray())
        }
        return f
    }

    private fun named(f: File, name: String = "the-file.epub") = Epub.open(f).use { it.named(name) }
    private fun cover(f: File) = Epub.open(f).use { it.cover }

    // ── names ───────────────────────────────────────────────────────────────

    private fun ncx(title: String, author: String = "") = """<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><docTitle><text>$title</text></docTitle>${if (author.isEmpty()) "" else "<docAuthor><text>$author</text></docAuthor>"}<navMap><navPoint id="a"><navLabel><text>One</text></navLabel><content src="ch1.xhtml"/></navPoint></navMap></ncx>"""
    private val ncxItem = """<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>"""

    @Test fun testByTestWithTheRealNamesInTheContentsFile() {
        val n = named(epub("<dc:title>test</dc:title><dc:creator>test</dc:creator>", ncxItem, " toc=\"ncx\"", files = mapOf("toc.ncx" to ncx("The Salt Road", "Mara Venn")), version = "2.0"))
        assertEquals("The Salt Road", n.title); assertEquals(BookNames.From.CONTENTS, n.from)
        assertEquals(listOf("Mara Venn"), n.authors); assertEquals("test", n.said)
    }

    @Test fun testByTestWithOnlyATitlePage() {
        val front = """<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>The Salt Road</h1><p>Mara Venn</p></body></html>"""
        val n = named(epub("<dc:title>test</dc:title><dc:creator>test</dc:creator>", """<item id="front" href="title.xhtml" media-type="application/xhtml+xml"/>""", files = mapOf("title.xhtml" to front)))
        assertEquals("The Salt Road", n.title); assertEquals(BookNames.From.TITLE_PAGE, n.from)
        assertEquals(emptyList<String>(), n.authors)   // an author is never guessed from a title page
    }

    @Test fun testByTestWithNothingElseTakesTheFilesName() {
        val n = named(epub("<dc:title>test</dc:title><dc:creator>test</dc:creator>"), "Mara Venn - The Salt Road.epub")
        assertEquals("Mara Venn - The Salt Road", n.title); assertEquals(BookNames.From.FILE, n.from)
        // a first chapter's heading is not a title page
        assertEquals("the-file", named(epub("<dc:title>Untitled</dc:title>")).title)
    }

    @Test fun aSeriesIsReadWhereTheBookNamesOne() {
        fun series(meta: String) = Epub.open(epub("<dc:title>The Second Tide</dc:title>$meta")).use { it.series }
        // EPUB 3: belongs-to-collection with its place
        assertEquals(BookNames.Series("Tides", "2"), series("""<meta property="belongs-to-collection" id="c1">Tides</meta><meta refines="#c1" property="collection-type">series</meta><meta refines="#c1" property="group-position">2</meta>"""))
        assertEquals(BookNames.Series("Tides", ""), series("""<meta property="belongs-to-collection" id="c1">Tides</meta>"""))
        // a collection that is a set and not a series is not one
        assertEquals(null, series("""<meta property="belongs-to-collection" id="c1">Complete Works</meta><meta refines="#c1" property="collection-type">set</meta>"""))
        // calibre's own
        assertEquals(BookNames.Series("Tides", "3"), series("""<meta name="calibre:series" content="Tides"/><meta name="calibre:series_index" content="3.0"/>"""))
        assertEquals(BookNames.Series("Tides", "2.5"), series("""<meta name="calibre:series" content="Tides"/><meta name="calibre:series_index" content="2.5"/>"""))
        assertEquals(null, series(""))
    }

    @Test fun epub3MainTitleAmongSeveralAndRefinedCreators() {
        val n = named(epub("""<dc:title id="t2">A History of the Coast</dc:title><meta refines="#t2" property="title-type">subtitle</meta>
            <dc:title id="t1">The Salt Road</dc:title><meta refines="#t1" property="title-type">main</meta>
            <dc:creator id="c1">Reed, Tom</dc:creator><meta refines="#c1" property="role" scheme="marc:relators">trl</meta>
            <dc:creator id="c2">Mara Venn</dc:creator><meta refines="#c2" property="role" scheme="marc:relators">aut</meta><meta refines="#c2" property="file-as">Venn, Mara</meta>
            <dc:language>en</dc:language>"""))
        assertEquals("The Salt Road", n.title); assertEquals(listOf("Mara Venn"), n.authors); assertEquals(listOf("Venn, Mara"), n.sort)
        Epub.open(epub("""<dc:title id="t2">A History</dc:title><meta refines="#t2" property="title-type">subtitle</meta><dc:title id="t1">The Salt Road</dc:title><meta refines="#t1" property="title-type">main</meta>""")).use {
            assertEquals("A History", it.details.subtitle)
        }
    }

    @Test fun epub2RolesAndFileAs() {
        val n = named(epub("""<dc:title>THE SALT ROAD</dc:title><dc:creator opf:role="aut" opf:file-as="Venn, Mara">Venn, Mara</dc:creator><dc:creator opf:role="ill">Ann Pike</dc:creator>""", version = "2.0"))
        assertEquals("The Salt Road", n.title); assertEquals("THE SALT ROAD", n.said)
        assertEquals(listOf("Mara Venn"), n.authors)
    }

    @Test fun authorsThatWereDropped() {
        // an empty element that has only its file-as
        assertEquals(listOf("Mara Venn"), named(epub("""<dc:title>Salt</dc:title><dc:creator opf:file-as="Venn, Mara"></dc:creator>""")).authors)
        // only in a <meta>
        assertEquals(listOf("Mara Venn"), named(epub("""<dc:title>Salt</dc:title><meta property="dcterms:creator">Mara Venn</meta>""")).authors)
        assertEquals(listOf("Mara Venn"), named(epub("""<dc:title>Salt</dc:title><meta name="author" content="Mara Venn"/>""")).authors)
        // only in the contents file
        assertEquals(listOf("Mara Venn"), named(epub("<dc:title>Salt</dc:title>", ncxItem, " toc=\"ncx\"", files = mapOf("toc.ncx" to ncx("Salt", "Venn, Mara")))).authors)
        // a contributor said to be the author
        assertEquals(listOf("Mara Venn"), named(epub("""<dc:title>Salt</dc:title><dc:contributor opf:role="aut">Mara Venn</dc:contributor>""")).authors)
        // two in one field
        assertEquals(listOf("Mara Venn", "Ilse Brandt"), named(epub("""<dc:title>Salt</dc:title><dc:creator>Venn, Mara; Brandt, Ilse</dc:creator>""")).authors)
    }

    @Test fun rightToLeftIsRead() {
        Epub.open(epub("<dc:title>Salt</dc:title>", spineAttr = " page-progression-direction=\"rtl\"")).use { assertEquals(true, it.rtl) }
        Epub.open(epub("<dc:title>Salt</dc:title>")).use { assertEquals(false, it.rtl) }
    }

    // ── covers ──────────────────────────────────────────────────────────────

    private val t = "<dc:title>Salt</dc:title>"

    @Test fun epub3CoverImageProperty() {
        assertEquals("OEBPS/img/front.jpg", cover(epub(t, """<item id="x" href="img/front.jpg" media-type="image/jpeg" properties="cover-image"/>""", files = mapOf("img/front.jpg" to jpeg))))
    }

    @Test fun epub2MetaCoverByIdAndByPath() {
        assertEquals("OEBPS/img/front.jpg", cover(epub("""$t<meta name="cover" content="pic"/>""", """<item id="pic" href="img/front.jpg" media-type="image/jpeg"/>""", files = mapOf("img/front.jpg" to jpeg))))
        // the common mistake: the path where the id belongs
        assertEquals("OEBPS/img/front.jpg", cover(epub("""$t<meta name="cover" content="img/front.jpg"/>""", """<item id="pic" href="img/front.jpg" media-type="image/jpeg"/>""", files = mapOf("img/front.jpg" to jpeg))))
        // the meta's two attributes the other way round, and an id in other capitals
        assertEquals("OEBPS/img/front.jpg", cover(epub("""$t<meta content="PIC" name="cover"/>""", """<item id="pic" href="img/front.jpg" media-type="image/jpeg"/>""", files = mapOf("img/front.jpg" to jpeg))))
    }

    @Test fun metaCoverThatPointsAtAPage() {
        val page = """<html xmlns="http://www.w3.org/1999/xhtml"><body><div><img src="../pics/Front%20Cover.JPG" alt=""/></div></body></html>"""
        assertEquals("OEBPS/pics/Front Cover.JPG", cover(epub("""$t<meta name="cover" content="cv"/>""", """<item id="cv" href="text/cover.xhtml" media-type="application/xhtml+xml"/>""",
            files = mapOf("text/cover.xhtml" to page, "pics/Front Cover.JPG" to jpeg))))
    }

    @Test fun guideReferenceToACoverPageWithAnSvgWrapper() {
        val page = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:xlink="http://www.w3.org/1999/xlink"><body><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 800"><image width="600" height="800" xlink:href="images/c.png"/></svg></body></html>"""
        assertEquals("OEBPS/images/c.png", cover(epub(t, """<item id="cv" href="titlepage.xhtml" media-type="application/xhtml+xml"/>""",
            guide = """<guide><reference type="cover" title="Cover" href="titlepage.xhtml#top"/></guide>""", files = mapOf("titlepage.xhtml" to page, "images/c.png" to png), version = "2.0")))
    }

    @Test fun landmarkInTheNavigationPage() {
        val nav = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="ch1.xhtml">One</a></li></ol></nav>
            <nav epub:type="landmarks"><ol><li><a epub:type="cover" href="front.xhtml">Cover</a></li></ol></nav></body></html>"""
        val page = """<html xmlns="http://www.w3.org/1999/xhtml"><body><img src="a/b/the-picture.jpeg"/></body></html>"""
        assertEquals("OEBPS/a/b/the-picture.jpeg", cover(epub(t, """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="fr" href="front.xhtml" media-type="application/xhtml+xml"/>""",
            files = mapOf("nav.xhtml" to nav, "front.xhtml" to page, "a/b/the-picture.jpeg" to jpeg))))
    }

    @Test fun firstPageOfTheBookIsOnePicture() {
        val page = """<html xmlns="http://www.w3.org/1999/xhtml"><body><p><img src="img/x1.jpg"/></p></body></html>"""
        assertEquals("OEBPS/img/x1.jpg", cover(epub(t, """<item id="front" href="p0.xhtml" media-type="application/xhtml+xml"/><item id="i" href="img/x1.jpg" media-type="image/jpeg"/>""",
            files = mapOf("p0.xhtml" to page, "img/x1.jpg" to jpeg))))
    }

    @Test fun aFileSimplyNamedCover() {
        // in the manifest under an id that says nothing, with an odd kind
        assertEquals("OEBPS/Images/COVER.JPEG", cover(epub(t, """<item id="img001" href="Images/COVER.JPEG" media-type="application/octet-stream"/>""", files = mapOf("Images/COVER.JPEG" to jpeg))))
        // not in the manifest at all, in another folder than the package
        assertEquals("cover.png", cover(epub(t, files = mapOf("/cover.png" to png))))
        // an id that says cover
        assertEquals("OEBPS/i/001.jpg", cover(epub(t, """<item id="cover-image" href="i/001.jpg" media-type="image/jpeg"/>""", files = mapOf("i/001.jpg" to jpeg))))
    }

    @Test fun whatIsNamedMustBeAPicture() {
        // the named cover is missing, or is no picture: the next way is tried, never a broken one shown
        assertEquals("OEBPS/cover.jpg", cover(epub("""$t<meta name="cover" content="gone"/>""", """<item id="gone" href="img/gone.jpg" media-type="image/jpeg"/>""", files = mapOf("cover.jpg" to jpeg))))
        assertEquals("OEBPS/cover.jpg", cover(epub(t, """<item id="x" href="img/notes.jpg" media-type="image/jpeg" properties="cover-image"/>""", files = mapOf("img/notes.jpg" to "just words", "cover.jpg" to jpeg))))
        // an SVG drawing as the cover: the picture it holds
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><image xlink:href="art/real.png"/></svg>"""
        assertEquals("OEBPS/art/real.png", cover(epub(t, """<item id="x" href="cover.svg" media-type="image/svg+xml" properties="cover-image"/>""", files = mapOf("cover.svg" to svg, "art/real.png" to png))))
        // truly none
        assertNull(cover(epub(t)))
        assertNull(cover(epub(t, """<item id="i" href="img/figure1.jpg" media-type="image/jpeg"/>""", files = mapOf("img/figure1.jpg" to jpeg))))
    }

    @Test fun everyKindOfPictureIsKnownByItsBytes() {
        val webp = "RIFF".toByteArray() + byteArrayOf(1, 2, 3, 4) + "WEBPVP8 ".toByteArray()
        val gif = "GIF89a".toByteArray() + ByteArray(8)
        for (b in listOf(jpeg, png, webp, gif)) assertEquals(true, Epub.isPicture(b))
        assertEquals(false, Epub.isPicture("<svg/>".toByteArray())); assertEquals(false, Epub.isPicture(ByteArray(0)))
        assertEquals("OEBPS/c.webp", cover(epub(t, """<item id="x" href="c.webp" media-type="image/webp" properties="cover-image"/>""", files = mapOf("c.webp" to webp))))
    }
}
