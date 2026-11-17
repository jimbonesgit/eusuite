package com.eumeter.ui.files.formats

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MiniXmlTest {
    @Test fun `tags, attributes, text, entities`() {
        val x = MiniXml("""<?xml version="1.0"?><!-- c --><a:root x="1" a:y='two &amp; &#65;&#x42;'>hi &lt;there&gt;<b/><![CDATA[<raw>]]></a:root>""")
        assertEquals(MiniXml.Type.START, x.next()); assertEquals("root", x.name); assertEquals("a:root", x.qname)
        assertEquals("1", x.attr("x")); assertEquals("two & AB", x.attr("y"))
        assertEquals(MiniXml.Type.TEXT, x.next()); assertEquals("hi <there>", x.text)
        assertEquals(MiniXml.Type.START, x.next()); assertTrue(x.empty); assertEquals(2, x.depth)
        assertEquals(MiniXml.Type.END, x.next()); assertEquals("b", x.name); assertEquals(1, x.depth)
        assertEquals(MiniXml.Type.TEXT, x.next()); assertEquals("<raw>", x.text)
        assertEquals(MiniXml.Type.END, x.next()); assertEquals(0, x.depth)
        assertEquals(MiniXml.Type.EOF, x.next())
    }

    @Test fun `a doctype is skipped whole and never read`() {
        val x = MiniXml("""<!DOCTYPE r [ <!ENTITY e SYSTEM "file:///etc/passwd"> ]><r>&e;</r>""")
        assertEquals(MiniXml.Type.START, x.next())
        x.next(); assertEquals("an unknown entity stays as written", "&e;", x.text)
    }

    @Test fun `offsets cover each event exactly`() {
        val src = "<a><b k=\"v\">t</b><c/></a>"
        val x = MiniXml(src)
        x.next(); x.next()
        assertEquals("<b k=\"v\">", src.substring(x.start, x.end))
        x.next(); assertEquals("t", src.substring(x.start, x.end))
        x.next(); assertEquals("</b>", src.substring(x.start, x.end))
        x.next(); assertEquals("<c/>", src.substring(x.start, x.end))
        x.next(); assertEquals("<c/>", src.substring(x.start, x.end))
    }

    @Test fun `skip, inner text and the tree`() {
        val x = MiniXml("<a><skip><deep>x</deep></skip><t>one<i>two</i></t></a>")
        x.next(); x.next(); x.skip()
        x.next(); assertEquals("t", x.name); assertEquals("onetwo", x.innerText())
        val n = MiniXml.tree("<r><k id='1'>a</k><k id='2'>b<z>c</z></k></r>")!!
        assertEquals(listOf("1", "2"), n.all("k").map { it.attr("id") })
        assertEquals("bc", n.all("k")[1].deepText())
        assertEquals(1, n.find("z").size)
    }

    @Test fun `bytes decode by mark, declaration, or as utf-8`() {
        assertEquals("<a>é</a>", MiniXml.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<a>é</a>".toByteArray()))
        assertEquals("<a>é</a>", MiniXml.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "<a>é</a>".toByteArray(Charsets.UTF_16LE)))
        val latin = "<?xml version='1.0' encoding='ISO-8859-1'?><a>é</a>"
        assertTrue(MiniXml.decode(latin.toByteArray(Charsets.ISO_8859_1)).endsWith("<a>é</a>"))
    }

    @Test fun `broken input ends, never hangs`() {
        for (bad in listOf("<a", "<a b=", "<a b='x", "</", "<!--", "<![CDATA[x", "<?x", "<!DOCTYPE", "a & b &; &#; &#xZZ;")) {
            val x = MiniXml(bad); var n = 0
            while (x.next() != MiniXml.Type.EOF) if (++n > 50) fail("looping on $bad")
        }
    }
}

class ZipBytesTest {
    @Test fun `lists and reads entries, compressed and stored`() {
        val z = ZipBytes(zipOf("mimetype!" to "application/x", "a/b.txt" to "hello ".repeat(500), "c.bin" to byteArrayOf(1, 2, 3)))
        assertEquals(listOf("mimetype", "a/b.txt", "c.bin"), z.entries.map { it.name })
        assertTrue(z.entries[0].stored); assertFalse(z.entries[1].stored)
        assertEquals(3000L, z.entries[1].size)
        assertEquals("hello ".repeat(500), String(z.read("a/b.txt")!!))
        assertArrayEquals(byteArrayOf(1, 2, 3), z.read("c.bin"))
        assertNull(z.read("nope"))
    }

    @Test fun `an entry past the limit is refused, not cut`() {
        val z = ZipBytes(zipOf("big" to "x".repeat(100_000)))
        try { z.read("big", limit = 1000); fail("should refuse") } catch (e: FormatException) { assertTrue(e.message!!.contains("too large")) }
    }

    @Test fun `not a zip says so`() {
        try { ZipBytes("plain text".toByteArray()).entries; fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("zip")) }
    }

    @Test fun `replacing one entry keeps the rest, the order and what was stored`() {
        val original = zipOf("mimetype!" to "application/x", "one" to "1", "two" to "2".repeat(999))
        val z = ZipBytes(ZipBytes(original).with(mapOf("one" to "changed".toByteArray())))
        assertEquals(listOf("mimetype", "one", "two"), z.entries.map { it.name })
        assertTrue(z.entries[0].stored)
        assertEquals("changed", String(z.read("one")!!))
        assertEquals("2".repeat(999), String(z.read("two")!!))
    }

    @Test fun `paths resolve against the part that names them`() {
        assertEquals("word/media/a.png", ZipBytes.resolve("word/document.xml", "media/a.png"))
        assertEquals("media/a.png", ZipBytes.resolve("word/document.xml", "../media/a.png"))
        assertEquals("ppt/slides/s.xml", ZipBytes.resolve("ppt/presentation.xml", "slides/s.xml"))
        assertEquals("abs/x", ZipBytes.resolve("word/document.xml", "/abs/x"))
        assertEquals("OEBPS/ch1.xhtml", ZipBytes.resolve("OEBPS/content.opf", "ch1.xhtml#top"))
    }
}

class DocxTest {
    private fun p(text: String, pPr: String = "", rPr: String = "") = "<w:p>${if (pPr.isEmpty()) "" else "<w:pPr>$pPr</w:pPr>"}<w:r>${if (rPr.isEmpty()) "" else "<w:rPr>$rPr</w:rPr>"}<w:t xml:space=\"preserve\">$text</w:t></w:r></w:p>"

    @Test fun `paragraphs, headings and emphasis`() {
        val d = Docx.read(docx(
            p("The title", "<w:pStyle w:val=\"Title\"/>") + p("Part one", "<w:pStyle w:val=\"Heading2\"/>") +
            "<w:p><w:r><w:t xml:space=\"preserve\">plain </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>bold</w:t></w:r><w:r><w:rPr><w:b w:val=\"0\"/><w:i/><w:u w:val=\"single\"/></w:rPr><w:t> slanted</w:t></w:r></w:p>"))
        val ps = paras(d)
        assertEquals(listOf(1, 2, 0), ps.map { it.heading })
        assertEquals("plain bold slanted", ps[2].text)
        assertEquals(listOf(false, true, false), ps[2].spans.map { it.bold })
        assertTrue(ps[2].spans[2].italic && ps[2].spans[2].underline)
    }

    @Test fun `a heading named by its style's name or outline level`() {
        val styles = """<w:styles $W><w:style w:styleId="berschrift1"><w:name w:val="heading 1"/></w:style><w:style w:styleId="Deep"><w:basedOn w:val="Base"/></w:style><w:style w:styleId="Base"><w:pPr><w:outlineLvl w:val="2"/></w:pPr></w:style></w:styles>"""
        val d = Docx.read(docx(p("A", "<w:pStyle w:val=\"berschrift1\"/>") + p("B", "<w:pStyle w:val=\"Deep\"/>"), "word/styles.xml" to styles))
        assertEquals(listOf(1, 3), paras(d).map { it.heading })
    }

    @Test fun `bullets, numbers and nested levels`() {
        val numbering = """<w:numbering $W><w:abstractNum w:abstractNumId="0"><w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/></w:lvl></w:abstractNum>
            <w:abstractNum w:abstractNumId="1"><w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/></w:lvl><w:lvl w:ilvl="1"><w:numFmt w:val="lowerLetter"/></w:lvl></w:abstractNum>
            <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num><w:num w:numId="2"><w:abstractNumId w:val="1"/></w:num></w:numbering>"""
        fun li(t: String, id: Int, lvl: Int = 0) = p(t, "<w:numPr><w:ilvl w:val=\"$lvl\"/><w:numId w:val=\"$id\"/></w:numPr>")
        val d = Docx.read(docx(li("dot", 1) + li("one", 2) + li("inner a", 2, 1) + li("inner b", 2, 1) + li("two", 2) + li("inner again", 2, 1), "word/numbering.xml" to numbering))
        assertEquals(listOf("•", "1.", "a.", "b.", "2.", "a."), paras(d).map { it.marker })
        assertEquals(listOf(0, 0, 1, 1, 0, 1), paras(d).map { it.indent })
    }

    @Test fun `tables, links, tabs, breaks and a page break`() {
        val body = "<w:tbl><w:tblPr/><w:tr><w:tc>${p("a1")}</w:tc><w:tc>${p("b1")}${p("b1 more")}</w:tc></w:tr><w:tr><w:tc>${p("a2")}</w:tc></w:tr></w:tbl>" +
            "<w:p><w:hyperlink r:id=\"rId9\"><w:r><w:t>site</w:t></w:r></w:hyperlink><w:r><w:tab/><w:t>x</w:t><w:br/><w:t>y</w:t><w:br w:type=\"page\"/></w:r></w:p>"
        val d = Docx.read(docx(body, "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="rId9" Target="https://example.org/" TargetMode="External"/></Relationships>"""))
        val blocks = d.sections[0].blocks
        assertEquals(listOf(listOf("a1", "b1\nb1 more"), listOf("a2", "")), (blocks[0] as Block.Table).rows)
        val para = blocks[1] as Block.Para
        assertEquals("site\tx\ny", para.text)
        assertEquals("https://example.org/", para.spans[0].link)
        assertTrue(blocks[2] is Block.Rule)
    }

    @Test fun `pictures come from the package, deleted and hidden text does not show`() {
        val png = byteArrayOf(1, 2, 3, 4)
        val body = "<w:p><w:r><w:drawing><a:blip r:embed=\"rId5\"/></w:drawing></w:r><w:r><w:t>kept</w:t></w:r><w:del><w:r><w:delText>gone</w:delText></w:r></w:del><w:r><w:rPr><w:vanish/></w:rPr><w:t>hidden</w:t></w:r></w:p>"
        val d = Docx.read(docx(body, "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="rId5" Target="media/pic.png"/></Relationships>""", "word/media/pic.png" to png))
        val blocks = d.sections[0].blocks
        assertEquals("kept", (blocks[0] as Block.Para).text)
        val img = blocks[1] as Block.Image
        assertEquals("pic.png", img.name); assertArrayEquals(png, img.bytes)
    }

    @Test fun `only uniform, plain paragraphs are offered for editing`() {
        val body = p("simple") +                                                                                  // yes
            "<w:p><w:r><w:t>two </w:t></w:r><w:proofErr w:type=\"spellStart\"/><w:r><w:t>runs</w:t></w:r></w:p>" +      // yes: same (no) formatting
            "<w:p><w:r><w:t>mixed </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>bold</w:t></w:r></w:p>" +                  // no: two formattings
            "<w:p><w:hyperlink r:id=\"x\"><w:r><w:t>link</w:t></w:r></w:hyperlink></w:p>" +                              // no: a link
            "<w:p><w:r><w:t>a</w:t></w:r><w:bookmarkStart w:id=\"1\"/><w:r><w:t>b</w:t></w:r></w:p>" +                   // no: a bookmark between runs
            "<w:p><w:bookmarkStart w:id=\"2\"/><w:r><w:t>marked</w:t></w:r><w:bookmarkEnd w:id=\"2\"/></w:p>" +          // yes: bookmarks around, not between
            "<w:p><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:t>3</w:t></w:r></w:p>" +                        // no: a field
            "<w:p/>"                                                                                                     // no: nothing to edit
        assertEquals(listOf(true, true, false, false, false, true, false, false), paras(Docx.read(docx(body))).map { it.editKey >= 0 })
    }

    @Test fun `an edit changes that paragraph's text and nothing else in the package`() {
        val styles = "<w:styles $W/>"
        val pic = ByteArray(5000) { (it * 7).toByte() }
        val body = p("First", "<w:pStyle w:val=\"Heading1\"/>", "<w:b/><w:sz w:val=\"28\"/>") + p("Second paragraph.") +
            "<w:p><w:r><w:t>mixed </w:t></w:r><w:r><w:rPr><w:i/></w:rPr><w:t>stays</w:t></w:r></w:p>"
        val original = docx(body, "word/styles.xml" to styles, "word/media/p.bin" to pic, "docProps/app.xml" to "<x/>")
        val before = paras(Docx.read(original))
        val edited = Docx.withEdits(original, mapOf(before[1].editKey to "Second, rewritten & <tagged>\tend\nnew line"))
        val after = paras(Docx.read(edited))
        assertEquals(listOf("First", "Second, rewritten & <tagged>\tend\nnew line", "mixed stays"), after.map { it.text })
        assertEquals("the heading is still a heading", 1, after[0].heading)
        assertTrue("…and still bold", after[0].spans[0].bold)
        val a = ZipBytes(original); val b = ZipBytes(edited)
        assertEquals(a.entries.map { it.name }, b.entries.map { it.name })
        for (e in a.entries) if (e.name != "word/document.xml") assertArrayEquals(e.name, a.read(e.name), b.read(e.name))
        // in the document part, everything outside the edited runs is the same characters
        val x1 = String(a.read("word/document.xml")!!); val x2 = String(b.read("word/document.xml")!!)
        val head = x1.commonPrefixWith(x2); val tail = x1.commonSuffixWith(x2)
        assertTrue(head.contains("<w:t xml:space=\"preserve\">First</w:t>"))
        assertTrue(tail.contains("mixed ") && tail.endsWith("</w:document>"))
    }

    @Test fun `an edited paragraph keeps its run formatting`() {
        val original = docx(p("old", rPr = "<w:rFonts w:ascii=\"Courier\"/><w:b/><w:color w:val=\"FF0000\"/>"))
        val key = paras(Docx.read(original))[0].editKey
        val edited = Docx.withEdits(original, mapOf(key to "new"))
        val xml = String(ZipBytes(edited).read("word/document.xml")!!)
        assertTrue(xml.contains("<w:r><w:rPr><w:rFonts w:ascii=\"Courier\"/><w:b/><w:color w:val=\"FF0000\"/></w:rPr><w:t xml:space=\"preserve\">new</w:t></w:r>"))
    }

    @Test fun `editing twice, and several paragraphs at once`() {
        val original = docx(p("a") + p("b") + p("c"))
        val keys = paras(Docx.read(original)).map { it.editKey }
        val once = Docx.withEdits(original, mapOf(keys[0] to "A", keys[2] to "a much longer third paragraph"))
        val twice = Docx.withEdits(once, mapOf(paras(Docx.read(once))[1].editKey to ""))
        assertEquals(listOf("A", "", "a much longer third paragraph"), paras(Docx.read(twice)).map { it.text })
    }

    @Test fun `no change returns the very same bytes`() {
        val original = docx(p("same"))
        assertTrue(original === Docx.withEdits(original, mapOf(paras(Docx.read(original))[0].editKey to "same")))
    }

    @Test fun `a paragraph that is not editable is refused`() {
        val original = docx("<w:p><w:r><w:t>a </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>b</w:t></w:r></w:p>")
        try { Docx.withEdits(original, mapOf(0 to "x")); fail() } catch (e: FormatException) { assertNotNull(e.message) }
    }

    @Test fun `a document not stored as utf-8 opens but offers no editing`() {
        val xml = """<?xml version="1.0" encoding="UTF-16"?><w:document $W><w:body>${p("héllo")}</w:body></w:document>"""
        val original = zipOf("word/document.xml" to (byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + xml.toByteArray(Charsets.UTF_16LE)))
        val ps = paras(Docx.read(original))
        assertEquals("héllo", ps[0].text); assertEquals(-1, ps[0].editKey)
        try { Docx.withEdits(original, mapOf(0 to "x")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("UTF-8")) }
    }

    @Test fun `text boxes are read, once`() {
        val body = "<w:p><w:r><mc:AlternateContent><mc:Choice><w:drawing><wps:txbx><w:txbxContent>${p("in the box")}</w:txbxContent></wps:txbx></w:drawing></mc:Choice>" +
            "<mc:Fallback><w:pict><w:txbxContent>${p("in the box")}</w:txbxContent></w:pict></mc:Fallback></mc:AlternateContent></w:r></w:p>" + p("after")
        assertEquals(listOf("in the box", "after"), paras(Docx.read(docx(body))).map { it.text })
    }

    @Test fun `something that is not a docx says so`() {
        try { Docx.read(zipOf("hello.txt" to "hi")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("Word")) }
        try { Docx.read("not a zip".toByteArray()); fail() } catch (e: FormatException) { }
    }

    @Test fun `saved as text and as markdown`() {
        val d = Docx.read(docx(p("Title", "<w:pStyle w:val=\"Heading1\"/>") +
            "<w:p><w:r><w:t xml:space=\"preserve\">some </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>bold</w:t></w:r><w:r><w:t xml:space=\"preserve\"> and 2*3</w:t></w:r></w:p>" +
            "<w:tbl><w:tr><w:tc>${p("h1")}</w:tc><w:tc>${p("h2")}</w:tc></w:tr><w:tr><w:tc>${p("a|b")}</w:tc><w:tc>${p("c")}</w:tc></w:tr></w:tbl>"))
        assertEquals("Title\n\nsome bold and 2*3\nh1\th2\na|b\tc\n", d.toText())
        assertEquals("# Title\n\nsome **bold** and 2\\*3\n\n| h1 | h2 |\n| --- | --- |\n| a\\|b | c |\n", d.toMarkdown())
    }
}

class OdfTest {
    private val ns = "xmlns:office=\"o\" xmlns:text=\"t\" xmlns:table=\"tb\" xmlns:style=\"s\" xmlns:fo=\"f\" xmlns:draw=\"d\" xmlns:xlink=\"x\""

    @Test fun `odt - headings, emphasis, lists, tables, spaces`() {
        val content = """<office:document-content $ns><office:automatic-styles>
            <style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style>
            <text:list-style style:name="L2"><text:list-level-style-number text:level="1"/></text:list-style>
            </office:automatic-styles><office:body><office:text>
            <text:h text:outline-level="2">Heading</text:h>
            <text:p>plain <text:span text:style-name="T1">bold</text:span><text:s text:c="3"/>x<text:tab/>y<text:line-break/>z <text:a xlink:href="https://e.org">link</text:a></text:p>
            <text:list><text:list-item><text:p>dot</text:p><text:list><text:list-item><text:p>inner</text:p></text:list-item></text:list></text:list-item></text:list>
            <text:list text:style-name="L2"><text:list-item><text:p>one</text:p></text:list-item><text:list-item><text:p>two</text:p></text:list-item></text:list>
            <table:table><table:table-row><table:table-cell><text:p>a</text:p></table:table-cell><table:table-cell><text:p>b</text:p></table:table-cell></table:table-row></table:table>
            </office:text></office:body></office:document-content>"""
        val d = Odf.readText(zipOf("mimetype!" to "application/vnd.oasis.opendocument.text", "content.xml" to content))
        val ps = paras(d)
        assertEquals(2, ps[0].heading)
        assertEquals("plain bold   x\ty\nz link", ps[1].text)
        assertTrue(ps[1].spans.first { it.text == "bold" }.bold)
        assertEquals("https://e.org", ps[1].spans.last().link)
        assertEquals(listOf("•" to 0, "•" to 1, "1." to 0, "2." to 0), ps.drop(2).map { it.marker to it.indent })
        assertEquals(listOf(listOf("a", "b")), d.sections[0].blocks.filterIsInstance<Block.Table>()[0].rows)
    }

    @Test fun `odt - a paragraph styled on a heading style is a heading`() {
        val content = """<office:document-content $ns><office:automatic-styles>
            <style:style style:name="P1" style:family="paragraph" style:parent-style-name="Heading_20_1"/><style:style style:name="P2" style:family="paragraph" style:parent-style-name="Standard"/>
            </office:automatic-styles><office:body><office:text><text:p text:style-name="P1">Top</text:p><text:p text:style-name="P2">body</text:p><text:p text:style-name="Heading_20_3">named</text:p></office:text></office:body></office:document-content>"""
        assertEquals(listOf(1, 0, 3), paras(Odf.readText(zipOf("content.xml" to content))).map { it.heading })
    }

    @Test fun `ods - sheets, repeated cells, and filler that is not a million rows`() {
        val content = """<office:document-content $ns><office:body><office:spreadsheet>
            <table:table table:name="First"><table:table-row><table:table-cell><text:p>name</text:p></table:table-cell><table:table-cell table:number-columns-repeated="2"><text:p>x</text:p></table:table-cell><table:table-cell table:number-columns-repeated="1000"/></table:table-row>
            <table:table-row table:number-rows-repeated="2"><table:table-cell office:value-type="float" office:value="1.5"><text:p>1.5</text:p></table:table-cell></table:table-row>
            <table:table-row table:number-rows-repeated="1048570"><table:table-cell table:number-columns-repeated="1024"/></table:table-row></table:table>
            <table:table table:name="Second"><table:table-row><table:table-cell><text:p>only</text:p></table:table-cell></table:table-row></table:table>
            </office:spreadsheet></office:body></office:document-content>"""
        val sheets = Odf.readSheets(zipOf("content.xml" to content))
        assertEquals(listOf("First", "Second"), sheets.map { it.name })
        assertEquals(listOf(listOf("name", "x", "x"), listOf("1.5", "", ""), listOf("1.5", "", "")), sheets[0].rows)
        assertEquals(listOf(listOf("only")), sheets[1].rows)
    }

    @Test fun `odp - a section per slide`() {
        val content = """<office:document-content $ns><office:body><office:presentation>
            <draw:page draw:name="p1"><draw:frame><draw:text-box><text:p>Welcome</text:p></draw:text-box></draw:frame></draw:page>
            <draw:page draw:name="p2"><draw:frame><draw:text-box><text:list><text:list-item><text:p>point</text:p></text:list-item></text:list></draw:text-box></draw:frame></draw:page>
            </office:presentation></office:body></office:document-content>"""
        val d = Odf.readSlides(zipOf("content.xml" to content))
        assertEquals(listOf("Slide 1", "Slide 2"), d.sections.map { it.title })
        assertEquals("Welcome", (d.sections[0].blocks[0] as Block.Para).text)
        assertEquals("•", (d.sections[1].blocks[0] as Block.Para).marker)
    }

    @Test fun `not an opendocument file says so`() {
        try { Odf.readText(zipOf("x" to "y")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("OpenDocument")) }
    }
}

class XlsxTest {
    private fun book(vararg sheets: Pair<String, String>, strings: String = "", styles: String = "", pr: String = ""): ByteArray {
        val parts = ArrayList<Pair<String, Any>>()
        parts += "xl/workbook.xml" to "<workbook>$pr<sheets>" + sheets.mapIndexed { i, s -> "<sheet name=\"${s.first}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>"
        parts += "xl/_rels/workbook.xml.rels" to "<Relationships>" + sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } + "</Relationships>"
        sheets.forEachIndexed { i, s -> parts += "xl/worksheets/sheet${i + 1}.xml" to "<worksheet><sheetData>${s.second}</sheetData></worksheet>" }
        if (strings.isNotEmpty()) parts += "xl/sharedStrings.xml" to "<sst>$strings</sst>"
        if (styles.isNotEmpty()) parts += "xl/styles.xml" to "<styleSheet>$styles</styleSheet>"
        return zipOf(*parts.toTypedArray())
    }

    @Test fun `strings, numbers, booleans, inline text, gaps`() {
        val rows = """<row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
            <row r="3"><c r="A3"><v>0.30000000000000004</v></c><c r="B3" t="b"><v>1</v></c><c r="C3" t="inlineStr"><is><t>in</t></is></c><c r="D3" t="str"><f>A1&amp;"x"</f><v>calc</v></c><c r="E3"><v>1200000</v></c></row>"""
        val s = Xlsx.read(book("Data" to rows, strings = "<si><t>Name</t></si><si><r><t>Ri</t></r><r><t>ch</t></r><rPh><t>phon</t></rPh></si>"))
        assertEquals("Data", s[0].name)
        assertEquals(listOf(listOf("Name", "", "Rich", "", ""), listOf("", "", "", "", ""), listOf("0.3", "TRUE", "in", "calc", "1200000")), s[0].rows)
    }

    @Test fun `dates, times and percentages wear their formats`() {
        val styles = """<numFmts><numFmt numFmtId="164" formatCode="yyyy\-mm\-dd hh:mm"/><numFmt numFmtId="165" formatCode="0.0&quot; days&quot;"/></numFmts>
            <cellXfs><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="164"/><xf numFmtId="9"/><xf numFmtId="165"/><xf numFmtId="20"/></cellXfs>"""
        val rows = """<row r="1"><c r="A1" s="1"><v>46343</v></c><c r="B1" s="2"><v>46343.395833333336</v></c><c r="C1" s="3"><v>0.125</v></c><c r="D1" s="4"><v>2.5</v></c><c r="E1" s="5"><v>0.75</v></c><c r="F1" s="1"><v>59</v></c><c r="G1" s="1"><v>61</v></c></row>"""
        val r = Xlsx.read(book("S" to rows, styles = styles))[0].rows[0]
        assertEquals(listOf("2026-11-17", "2026-11-17 09:30", "12.5%", "2.5", "18:00", "1900-02-28", "1900-03-01"), r)
    }

    @Test fun `the 1904 date system`() {
        val rows = """<row r="1"><c r="A1" s="1"><v>0</v></c><c r="B1" s="1"><v>44881</v></c></row>"""
        val r = Xlsx.read(book("S" to rows, styles = "<cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"14\"/></cellXfs>", pr = "<workbookPr date1904=\"1\"/>"))[0].rows[0]
        assertEquals(listOf("1904-01-01", "2026-11-17"), r)
    }

    @Test fun `several sheets, in the workbook's order`() {
        val s = Xlsx.read(book("Zed" to "<row r=\"1\"><c r=\"A1\"><v>1</v></c></row>", "Alpha" to "<row r=\"1\"><c r=\"A1\"><v>2</v></c></row>"))
        assertEquals(listOf("Zed", "Alpha"), s.map { it.name })
    }

    @Test fun `a long sheet is cut and says so`() {
        val rows = (1..50).joinToString("") { "<row r=\"$it\"><c r=\"A$it\"><v>$it</v></c></row>" }
        val s = Xlsx.read(book("S" to rows), maxRows = 10)[0]
        assertEquals(10, s.rows.size); assertTrue(s.truncated)
    }

    @Test fun `helpers`() {
        assertEquals(0, Xlsx.columnOf("A1")); assertEquals(25, Xlsx.columnOf("Z9")); assertEquals(26, Xlsx.columnOf("AA10")); assertEquals(702, Xlsx.columnOf("AAA1"))
        assertTrue(Xlsx.isDateFormat("dd/mm/yyyy")); assertTrue(Xlsx.isDateFormat("[$-409]h:mm AM/PM"))
        assertFalse(Xlsx.isDateFormat("0.00")); assertFalse(Xlsx.isDateFormat("0 \"days\"")); assertFalse(Xlsx.isDateFormat("[Red]0"))
        assertEquals(Triple(1970L, 1, 1), Xlsx.civil(0)); assertEquals(Triple(2000L, 2, 29), Xlsx.civil(11016))
    }

    @Test fun `not a workbook says so`() {
        try { Xlsx.read(zipOf("x" to "y")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("Excel")) }
    }
}

class PptxTest {
    private val rels = """<Relationships><Relationship Id="rId1" Target="slides/slide2.xml"/><Relationship Id="rId2" Target="slides/slide1.xml"/></Relationships>"""
    private fun sp(text: String, ph: String?) = "<p:sp><p:nvSpPr><p:nvPr>${ph?.let { if (it.isEmpty()) "<p:ph idx=\"1\"/>" else "<p:ph type=\"$it\"/>" } ?: ""}</p:nvPr></p:nvSpPr><p:txBody>$text</p:txBody></p:sp>"
    private fun ap(text: String, pPr: String = "", rPr: String = "") = "<a:p>$pPr<a:r>$rPr<a:t>$text</a:t></a:r></a:p>"

    @Test fun `slides in presentation order, titles first, bullets, notes, pictures, tables`() {
        val slideA = "<p:sld><p:cSld><p:spTree>" + sp(ap("a point") + ap("deeper", "<a:pPr lvl=\"1\"/>") + ap("unbulleted", "<a:pPr><a:buNone/></a:pPr>"), "") + sp(ap("The Title"), "title") +
            sp(ap("free ", rPr = "<a:rPr b=\"1\"/>") , null) + sp(ap("7"), "sldNum") + "<p:pic><p:blipFill><a:blip r:embed=\"rId7\"/></p:blipFill></p:pic>" +
            "<p:graphicFrame><a:tbl><a:tr><a:tc><a:txBody>${ap("c1")}</a:txBody></a:tc><a:tc><a:txBody>${ap("c2")}</a:txBody></a:tc></a:tr></a:tbl></p:graphicFrame></p:spTree></p:cSld></p:sld>"
        val d = Pptx.read(zipOf(
            "ppt/presentation.xml" to "<p:presentation><p:sldIdLst><p:sldId id=\"256\" r:id=\"rId2\"/><p:sldId id=\"257\" r:id=\"rId1\"/></p:sldIdLst></p:presentation>",
            "ppt/_rels/presentation.xml.rels" to rels,
            "ppt/slides/slide1.xml" to slideA,
            "ppt/slides/slide2.xml" to "<p:sld>" + sp(ap("Second"), "ctrTitle") + "</p:sld>",
            "ppt/slides/_rels/slide1.xml.rels" to """<Relationships><Relationship Id="rId7" Target="../media/i.png"/><Relationship Id="rId8" Type="http://x/notesSlide" Target="../notesSlides/n1.xml"/></Relationships>""",
            "ppt/media/i.png" to byteArrayOf(9, 9),
            "ppt/notesSlides/n1.xml" to "<p:notes>" + sp(ap("say this"), "body") + sp(ap("1"), "sldNum") + "</p:notes>",
        ))
        assertEquals(listOf("Slide 1", "Slide 2"), d.sections.map { it.title })
        val b = d.sections[0].blocks
        val ps = b.filterIsInstance<Block.Para>()
        assertEquals(listOf("The Title", "a point", "deeper", "unbulleted", "free ", "Notes", "say this"), ps.map { it.text })
        assertEquals(2, ps[0].heading)
        assertEquals(listOf("•", "•", null, null), ps.subList(1, 5).map { it.marker })
        assertEquals(1, ps[2].indent)
        assertTrue(ps[4].spans[0].bold); assertTrue(ps[6].spans[0].italic)
        assertArrayEquals(byteArrayOf(9, 9), b.filterIsInstance<Block.Image>()[0].bytes)
        assertEquals(listOf(listOf("c1", "c2")), b.filterIsInstance<Block.Table>()[0].rows)
        assertEquals("Second", (d.sections[1].blocks[0] as Block.Para).text)
    }

    @Test fun `a deck without a slide list falls back to the slide files' numbers`() {
        val d = Pptx.read(zipOf("ppt/slides/slide10.xml" to "<p:sld>" + sp(ap("ten"), "title") + "</p:sld>", "ppt/slides/slide2.xml" to "<p:sld>" + sp(ap("two"), "title") + "</p:sld>"))
        assertEquals(listOf("two", "ten"), d.sections.map { (it.blocks[0] as Block.Para).text })
    }

    @Test fun `not a deck says so`() {
        try { Pptx.read(zipOf("x" to "y")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("PowerPoint")) }
    }
}
