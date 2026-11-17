package com.eumeter.ui.files.formats

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HtmlDocTest {
    private fun paras(html: String) = HtmlDoc.read(html).blocks.filterIsInstance<Block.Para>()

    @Test fun `headings, paragraphs, emphasis, links, collapsed space`() {
        val r = HtmlDoc.read("<html><head><title> My\n page </title><style>p{color:red}</style></head><body><h1>Top</h1>\n<p>one   <b>bold</b>\n <i>slant</i> <a href='https://e.org/x'>go</a> &amp; &eacute;&#8212;</p><script>alert('x')</script><p>two</p></body></html>")
        assertEquals("My page", r.title)
        val ps = r.blocks.filterIsInstance<Block.Para>()
        assertEquals(listOf("Top", "one bold slant go & é—", "two"), ps.map { it.text })
        assertEquals(1, ps[0].heading)
        assertTrue(ps[1].spans.first { it.text == "bold" }.bold)
        assertEquals("https://e.org/x", ps[1].spans.first { it.text == "go" }.link)
    }

    @Test fun `scripts, styles and script links never become text or links`() {
        val ps = paras("<p>a<script>document.write('<p>evil</p>')</script>b <a href=\"javascript:alert(1)\">c</a></p><noscript>n</noscript><iframe src='https://x'>f</iframe>")
        assertEquals(listOf("ab c"), ps.map { it.text })
        assertTrue(ps[0].spans.all { it.link == null })
    }

    @Test fun `lists, nested and numbered`() {
        val ps = paras("<ul><li>a<ul><li>a1</li></ul></li><li>b</li></ul><ol start='3'><li>c</li><li><p>d</p></li></ol>")
        assertEquals(listOf("a", "a1", "b", "c", "d"), ps.map { it.text })
        assertEquals(listOf("•", "•", "•", "3.", "4."), ps.map { it.marker })
        assertEquals(listOf(0, 1, 0, 0, 0), ps.map { it.indent })
    }

    @Test fun `quotes, preformatted text, line breaks, rules`() {
        val b = HtmlDoc.read("<blockquote>said</blockquote><pre>  keep\n   this</pre><p>a<br>b</p><hr><p>after</p>").blocks
        assertTrue((b[0] as Block.Para).quote)
        assertEquals("  keep\n   this", (b[1] as Block.Para).text); assertTrue((b[1] as Block.Para).pre)
        assertEquals("a\nb", (b[2] as Block.Para).text)
        assertTrue(b[3] is Block.Rule)
    }

    @Test fun `tables as tables, a layout box as text`() {
        val b = HtmlDoc.read("<table><tr><th>h1</th><th>h2</th></tr><tr><td>a <b>b</b></td><td>c<br>d</td></tr></table><table><tr><td><p>just</p><p>layout</p></td></tr></table>").blocks
        assertEquals(listOf(listOf("h1", "h2"), listOf("a b", "c\nd")), (b[0] as Block.Table).rows)
        assertEquals(listOf("just", "layout"), b.drop(1).map { (it as Block.Para).text })
    }

    @Test fun `pictures only when their bytes are handed over`() {
        val asked = ArrayList<String>()
        val b = HtmlDoc.read("<p>x</p><img src='pic.png' alt='A pic'><img src='https://tracker.example/p.gif' alt=''><img src='gone.png' alt='Gone'>") { src -> asked += src; if (src == "pic.png") byteArrayOf(1) else null }.blocks
        assertEquals(listOf("pic.png", "https://tracker.example/p.gif", "gone.png"), asked)
        assertEquals(1, b.filterIsInstance<Block.Image>().size)
        assertEquals("[Gone]", (b.last() as Block.Para).text)
    }

    @Test fun `broken markup still reads`() {
        assertEquals(listOf("a < b", "c"), paras("<p>a < b<p>c<b").map { it.text })
        assertEquals(listOf("x"), paras("<div title='a > b'>x</div>").map { it.text })
    }

    @Test fun `bytes decode by meta charset`() {
        val latin = "<html><head><meta charset=\"iso-8859-1\"></head><body>café</body></html>".toByteArray(Charsets.ISO_8859_1)
        assertTrue(HtmlDoc.decode(latin).contains("café"))
        assertTrue(HtmlDoc.decode("<p>café</p>".toByteArray(Charsets.UTF_8)).contains("café"))
        assertTrue(HtmlDoc.decode("<p>café</p>".toByteArray(Charsets.ISO_8859_1)).contains("café"))
    }
}

class EpubTest {
    private fun book(vararg extra: Pair<String, Any>) = zipOf(
        "mimetype!" to "application/epub+zip",
        "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
        "OEBPS/content.opf" to """<package><metadata><dc:title>The Book</dc:title><dc:creator>A. Writer</dc:creator></metadata>
            <manifest><item id="c2" href="text/ch%202.xhtml" media-type="application/xhtml+xml"/><item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
            <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="img" href="img/p.png" media-type="image/png"/></manifest>
            <spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
        "OEBPS/toc.ncx" to """<ncx><navMap><navPoint><navLabel><text>The Beginning</text></navLabel><content src="text/ch1.xhtml#start"/></navPoint></navMap></ncx>""",
        "OEBPS/text/ch1.xhtml" to "<html><body><h1>One</h1><p>First chapter.</p><img src=\"../img/p.png\" alt=\"plate\"/></body></html>",
        "OEBPS/text/ch 2.xhtml" to "<html><body><p>Second chapter.</p></body></html>",
        "OEBPS/img/p.png" to byteArrayOf(7, 7, 7),
        *extra,
    )

    @Test fun `chapters in spine order, named by the contents list, pictures from the book`() {
        val d = Epub.read(book())
        assertEquals("The Book — A. Writer", d.title)
        assertTrue(d.paged)
        assertEquals(listOf("The Beginning", "Part 2"), d.sections.map { it.title })
        val one = d.sections[0].blocks
        assertEquals(listOf("One", "First chapter."), one.filterIsInstance<Block.Para>().map { it.text })
        assertArrayEquals(byteArrayOf(7, 7, 7), one.filterIsInstance<Block.Image>()[0].bytes)
        assertEquals("Second chapter.", (d.sections[1].blocks[0] as Block.Para).text)
    }

    @Test fun `a copy-protected book says so`() {
        val enc = """<encryption><EncryptedData><CipherData><CipherReference URI="OEBPS/text/ch1.xhtml"/></CipherData></EncryptedData></encryption>"""
        try { Epub.read(book("META-INF/encryption.xml" to enc)); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("copy-protected")) }
    }

    @Test fun `obfuscated fonts are not protection`() {
        val enc = """<encryption><EncryptedData><CipherData><CipherReference URI="OEBPS/fonts/f.otf"/></CipherData></EncryptedData></encryption>"""
        assertEquals(2, Epub.read(book("META-INF/encryption.xml" to enc)).sections.size)
    }

    @Test fun `not a book says so`() {
        try { Epub.read(zipOf("x" to "y")); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("e-book")) }
    }
}

class RtfTest {
    private fun read(body: String) = Rtf.read(("{\\rtf1\\ansi\\ansicpg1252{\\fonttbl{\\f0 Arial;}}{\\colortbl;\\red0\\green0\\blue0;}" + body + "}").toByteArray(Charsets.ISO_8859_1))
    private fun texts(d: RichDoc) = paras(d).map { it.text }

    @Test fun `paragraphs and emphasis, tables of fonts left out`() {
        val d = read("\\pard plain \\b bold\\b0  and {\\i slanted} done\\par second\\par")
        assertEquals(listOf("plain bold and slanted done", "second"), texts(d))
        val s = paras(d)[0].spans
        assertTrue(s.first { it.text == "bold" }.bold)
        assertTrue(s.first { it.text == "slanted" }.italic)
        assertFalse(s.last().italic)
    }

    @Test fun `escaped characters, code page bytes and unicode with its fallback`() {
        val d = read("caf\\'e9 \\{x\\} \\\\ \\u8364?5 \\u-10179?\\u-8704? \\emdash\\~end\\line next\\tab t\\par")
        assertEquals("café {x} \\ €5 😀 — end\nnext\tt", texts(d)[0])
    }

    @Test fun `another code page`() {
        val d = Rtf.read("{\\rtf1\\ansi\\ansicpg1251 \\'cf\\'f0\\'e8\\'e2\\'e5\\'f2\\par}".toByteArray(Charsets.ISO_8859_1))
        assertEquals("Привет", texts(d)[0])
    }

    @Test fun `tables, headings, pictures left out and said`() {
        val d = read("\\pard\\outlinelevel0 Title\\par\\trowd\\pard\\intbl a\\cell b\\cell\\row\\pard\\intbl c\\cell d\\cell\\row\\pard after{\\pict\\pngblip 89504e47}\\par{\\*\\generator Thing;}")
        val b = d.sections[0].blocks
        assertEquals(1, (b[0] as Block.Para).heading)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), (b[1] as Block.Table).rows)
        assertEquals("after", (b[2] as Block.Para).text)
        assertEquals(listOf("Pictures and drawn objects aren't shown."), d.notes)
    }

    @Test fun `a field shows its result, not its code - and a link keeps where it leads`() {
        val d = read("see {\\field{\\*\\fldinst HYPERLINK \"https://e.org\"}{\\fldrslt the site}} now, page {\\field{\\*\\fldinst PAGE}{\\fldrslt 3}}\\par")
        assertEquals(listOf("see the site now, page 3"), texts(d))
        assertEquals(listOf(null, "https://e.org", null), paras(d)[0].spans.map { it.link })
    }

    @Test fun `headings by the file's own list of styles`() {
        val d = Rtf.read(("{\\rtf1\\ansi{\\stylesheet{\\s0\\f0 Normal;}{\\s1\\sbasedon0\\b\\fs36 Heading 1;}{\\s2\\sbasedon0\\b Heading 2;}{\\s15\\qc Title;}}" +
            "\\pard\\s15 The Title\\par\\pard\\s1\\b One\\par\\pard\\s0\\plain body\\par\\pard\\s2 Two\\par}").toByteArray(Charsets.ISO_8859_1))
        assertEquals(listOf(1, 1, 0, 2), paras(d).map { it.heading })
        assertEquals(listOf("The Title", "One", "body", "Two"), texts(d))
    }

    @Test fun `not rtf says so, and broken rtf ends`() {
        try { Rtf.read("hello".toByteArray()); fail() } catch (e: FormatException) { }
        Rtf.read("{\\rtf1 unclosed {\\b text \\'e".toByteArray())
        Rtf.read("{\\rtf1 \\bin999999 x}".toByteArray())
    }
}

class DocLegacyTest {
    /** A minimal OLE2 file: 512-byte sectors, one FAT sector, one directory sector, then each stream (padded to 4096 bytes). */
    private fun cfb(vararg streams: Pair<String, ByteArray>): ByteArray {
        val per = 8
        val total = 2 + streams.size * per
        val buf = ByteBuffer.allocate(512 * (1 + total)).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()))
        buf.putShort(0x18, 0x3E); buf.putShort(0x1A, 3); buf.putShort(0x1C, 0xFFFE.toShort()); buf.putShort(0x1E, 9); buf.putShort(0x20, 6)
        buf.putInt(0x2C, 1); buf.putInt(0x30, 1); buf.putInt(0x38, 4096); buf.putInt(0x3C, -2); buf.putInt(0x40, 0); buf.putInt(0x44, -2); buf.putInt(0x48, 0)
        for (k in 0 until 109) buf.putInt(0x4C + 4 * k, if (k == 0) 0 else -1)
        // FAT (sector 0)
        val fat = 512
        for (k in 0 until 128) buf.putInt(fat + 4 * k, -1)
        buf.putInt(fat, -3); buf.putInt(fat + 4, -2)
        streams.indices.forEach { s -> for (k in 0 until per) { val sec = 2 + s * per + k; buf.putInt(fat + 4 * sec, if (k == per - 1) -2 else sec + 1) } }
        // directory (sector 1)
        fun entry(i: Int, name: String, type: Int, start: Int, size: Int) {
            val at = 1024 + 128 * i
            val n = name.toByteArray(Charsets.UTF_16LE)
            for (k in n.indices) buf.put(at + k, n[k])
            buf.putShort(at + 0x40, (n.size + 2).toShort()); buf.put(at + 0x42, type.toByte())
            buf.putInt(at + 0x44, -1); buf.putInt(at + 0x48, -1); buf.putInt(at + 0x4C, -1)
            buf.putInt(at + 0x74, start); buf.putInt(at + 0x78, size)
        }
        entry(0, "Root Entry", 5, -2, 0)
        streams.forEachIndexed { s, (name, data) ->
            entry(s + 1, name, 2, 2 + s * per, 4096)
            val at = 512 * (1 + 2 + s * per)
            for (k in data.indices) buf.put(at + k, data[k])
        }
        return buf.array()
    }

    private fun wordDoc(first: String, second: String): ByteArray {
        val wd = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        wd.putShort(0, 0xA5EC.toShort()); wd.putShort(2, 0x00C1); wd.putShort(0x0A, 0x0200)
        wd.putInt(0x4C, first.length + second.length)
        wd.putInt(0x1A2, 0); wd.putInt(0x1A6, 33)
        val a = first.toByteArray(charset("windows-1252")); val b = second.toByteArray(Charsets.UTF_16LE)
        for (k in a.indices) wd.put(0x800 + k, a[k])
        for (k in b.indices) wd.put(0x900 + k, b[k])
        val t = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        t.put(0, 2); t.putInt(1, 28)
        t.putInt(5, 0); t.putInt(9, first.length); t.putInt(13, first.length + second.length)
        t.putInt(17 + 2, (0x800 * 2) or 0x40000000)          // piece 1: 8-bit text
        t.putInt(25 + 2, 0x900)                              // piece 2: UTF-16
        return cfb("WordDocument" to wd.array(), "1Table" to t.array())
    }

    @Test fun `text comes out by the piece table, 8-bit and unicode pieces alike`() {
        val d = DocLegacy.read(wordDoc("Hello café\r", "wörld ✓\rlast line\r"))
        assertEquals(listOf("Hello café", "wörld ✓", "last line"), paras(d).map { it.text })
        assertTrue(d.notes[0].contains("Old Word format"))
    }

    @Test fun `marks become structure - rows, breaks, fields`() {
        val b = DocLegacy.blocks("before\ra\u0007b\u0007\u0007c\u0007d\u0007\u0007after \u0013 HYPERLINK \"x\" \u0014shown\u0015 text\u000Bsame para\r\u0001\u0008page two\u000C")
        assertEquals("before", (b[0] as Block.Para).text)
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), (b[1] as Block.Table).rows)
        assertEquals("after shown text\nsame para", (b[2] as Block.Para).text)
        assertEquals("page two", (b[3] as Block.Para).text)
        assertTrue(b[4] is Block.Rule)
    }

    @Test fun `an old workbook or deck is named for what it is`() {
        try { DocLegacy.read(cfb("Workbook" to ByteArray(10))); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains(".xls")) }
        try { DocLegacy.read(cfb("PowerPoint Document" to ByteArray(10))); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains(".ppt")) }
    }

    @Test fun `a locked document and a non-office file say so`() {
        val locked = wordDoc("x\r", "y\r").also { it[512 * 3 + 0x0B] = (it[512 * 3 + 0x0B].toInt() or 0x01).toByte() }
        try { DocLegacy.read(locked); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("password")) }
        try { DocLegacy.read(ByteArray(600)); fail() } catch (e: FormatException) { }
    }

    @Test fun `the container lists its streams`() {
        assertEquals(listOf("WordDocument", "1Table"), Cfb(wordDoc("a\r", "b\r")).names)
    }
}

class EmlTest {
    private fun mail(s: String) = Eml.read(s.replace("\n", "\r\n").toByteArray(Charsets.ISO_8859_1))

    @Test fun `a plain mail - headers decoded, folded lines joined, paragraphs`() {
        val m = mail("From: =?UTF-8?B?Sm9zw6k=?= <jose@example.org>\nTo: a@example.org,\n b@example.org\nSubject: =?iso-8859-1?Q?caf=E9_time?=\n =?iso-8859-1?Q?_again?=\nDate: Tue, 17 Nov 2026 09:30:00 +0000\nContent-Type: text/plain; charset=utf-8\nContent-Transfer-Encoding: quoted-printable\n\nHello =E2=9C=93 soft=\n break\n\n> quoted line\n> second\n")
        assertEquals(listOf("From" to "José <jose@example.org>", "To" to "a@example.org, b@example.org", "Date" to "Tue, 17 Nov 2026 09:30:00 +0000", "Subject" to "café time again"), m.headers)
        val ps = m.body.filterIsInstance<Block.Para>()
        assertEquals(listOf("Hello ✓ soft break", "> quoted line\n> second"), ps.map { it.text })
        assertTrue(ps[1].quote)
        assertTrue(m.attachments.isEmpty())
    }

    @Test fun `multipart - the plain part is the body, files are attachments`() {
        val m = mail("From: x@y\nSubject: files\nMIME-Version: 1.0\nContent-Type: multipart/mixed; boundary=\"BB\"\n\npreamble\n--BB\nContent-Type: multipart/alternative; boundary=AA\n\n--AA\nContent-Type: text/plain\n\nthe text\n--AA\nContent-Type: text/html\n\n<p>the <b>html</b></p>\n--AA--\n--BB\nContent-Type: application/pdf; name=\"report.pdf\"\nContent-Disposition: attachment; filename=\"report.pdf\"\nContent-Transfer-Encoding: base64\n\nJVBERi0x\nLjQ=\n--BB\nContent-Type: text/plain\nContent-Disposition: attachment; filename=notes.txt\n\nattached text\n--BB--\n")
        assertEquals("the text", (m.body[0] as Block.Para).text)
        assertEquals(listOf("report.pdf", "notes.txt"), m.attachments.map { it.name })
        assertEquals("%PDF-1.4", String(m.attachments[0].bytes))
        assertEquals("application/pdf", m.attachments[0].mime)
    }

    @Test fun `html only - read as a document, with pictures carried in the mail`() {
        val m = mail("From: x@y\nSubject: h\nContent-Type: multipart/related; boundary=R\n\n--R\nContent-Type: text/html; charset=utf-8\n\n<h1>Hi</h1><p>text <img src=\"cid:pic1\" alt=\"p\"> <img src=\"https://t.example/px.gif\"></p><script>bad()</script>\n--R\nContent-Type: image/png\nContent-ID: <pic1>\nContent-Transfer-Encoding: base64\n\nAQID\n--R--\n")
        assertEquals("Hi", (m.body[0] as Block.Para).text)
        assertArrayEquals(byteArrayOf(1, 2, 3), m.body.filterIsInstance<Block.Image>()[0].bytes)
        assertEquals("image/png", m.attachments[0].mime)
    }

    @Test fun `decoders`() {
        assertEquals("hi there", String(Eml.base64("aGkg\r\ndGhlcmU")))
        assertEquals("a=b c", String(Eml.quotedPrintable("a=3Db=\r\n_c", underscoreIsSpace = true)))
        assertEquals("plain", Eml.decodeWords("plain"))
        assertEquals("=?bogus-charset?B?eA==?=", Eml.decodeWords("=?bogus-charset?B?eA==?="))
    }

    @Test fun `not a mail says so`() {
        try { Eml.read("just some text\nwith lines\n".toByteArray()); fail() } catch (e: FormatException) { }
    }
}

class CardsTest {
    @Test fun `events, with folded lines, escapes, zones, all-day, alarms inside`() {
        val ics = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nSUMMARY:Team \\, lunch\r\nDTSTART;TZID=Europe/London:20261117T123000\r\nDTEND:20261117T133000Z\r\nLOCATION:The café\\; upstairs\r\nDESCRIPTION:Line one\\nline two that is\r\n  folded\r\nORGANIZER;CN=Ann Lee:mailto:ann@example.org\r\nATTENDEE;CN=\"Bo: B\":mailto:bo@example.org\r\nATTENDEE:mailto:cy@example.org\r\nRRULE:FREQ=WEEKLY\r\nBEGIN:VALARM\r\nDESCRIPTION:ring\r\nEND:VALARM\r\nEND:VEVENT\r\nBEGIN:VTODO\r\nSUMMARY:Pay\r\nDUE;VALUE=DATE:20261201\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        val cards = Cards.readIcs(ics)
        assertEquals(listOf("Team , lunch" to "Event", "Pay" to "Task"), cards.map { it.title to it.kind })
        assertEquals(listOf(
            "Starts" to "2026-11-17 12:30 (Europe/London)", "Ends" to "2026-11-17 13:30 UTC", "Repeats" to "FREQ=WEEKLY", "Where" to "The café; upstairs",
            "Organiser" to "Ann Lee <ann@example.org>", "With" to "Bo: B <bo@example.org>\ncy@example.org", "Notes" to "Line one\nline two that is folded"), cards[0].fields)
        assertEquals(listOf("Due" to "2026-12-01"), cards[1].fields)
    }

    @Test fun `contacts - names, phones by kind, addresses, old quoted-printable cards`() {
        val vcf = "BEGIN:VCARD\nVERSION:3.0\nN:Lee;Ann;;Dr.;\nFN:Dr. Ann Lee\nORG:Example Co;Research\nTITLE:Lead\nitem1.TEL;TYPE=CELL,VOICE:+44 7700 900000\nTEL;TYPE=work:020 7946 0000\nEMAIL;TYPE=INTERNET;TYPE=HOME:ann@example.org\nADR;TYPE=home:;;1 High St;Town;;AB1 2CD;UK\nBDAY:19800229\nNOTE:likes\\, tea\nEND:VCARD\nBEGIN:VCARD\nVERSION:2.1\nN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=BCrgen\nTEL;CELL:123\nEND:VCARD\n"
        val cards = Cards.readVcf(vcf)
        assertEquals(listOf("Dr. Ann Lee", "Jürgen Müller"), cards.map { it.title })
        assertEquals(listOf(
            "Organisation" to "Example Co, Research", "Role" to "Lead", "Phone (cell)" to "+44 7700 900000", "Phone (work)" to "020 7946 0000",
            "E-mail (home)" to "ann@example.org", "Address (home)" to "1 High St\nTown\nAB1 2CD\nUK", "Birthday" to "1980-02-29", "Notes" to "likes, tea"), cards[0].fields)
        assertEquals(listOf("Phone (cell)" to "123"), cards[1].fields)
    }

    @Test fun `times as written`() {
        assertEquals("2026-11-17 09:30:15", Cards.whenText("20261117T093015", null))
        assertEquals("2026-11-17", Cards.whenText("2026-11-17", null))
        assertEquals("next week", Cards.whenText("next week", null))
    }

    @Test fun `wrong kinds say so`() {
        try { Cards.readIcs("hello"); fail() } catch (e: FormatException) { }
        try { Cards.readVcf("BEGIN:VCALENDAR\nEND:VCALENDAR"); fail() } catch (e: FormatException) { }
    }
}

class SniffAndArchivesTest {
    private fun tar(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, content) in files) {
            val h = ByteArray(512)
            val data = content.toByteArray()
            name.toByteArray().copyInto(h)
            "%011o".format(data.size).toByteArray().copyInto(h, 124)
            "%011o".format(1_700_000_000).toByteArray().copyInto(h, 136)
            h[156] = if (name.endsWith("/")) '5'.code.toByte() else '0'.code.toByte()
            "ustar".toByteArray().copyInto(h, 257)
            out.write(h); out.write(data); out.write(ByteArray((512 - data.size % 512) % 512))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Test fun `kinds by their first bytes`() {
        assertEquals("PNG image", Sniff.guess(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D)))
        assertEquals("PDF document", Sniff.guess("%PDF-1.7".toByteArray()))
        assertTrue(Sniff.guess(zipOf("a" to "b"))!!.startsWith("Zip"))
        assertEquals("Tar archive", Sniff.guess(tar("a.txt" to "x")))
        assertEquals("SQLite database", Sniff.guess("SQLite format 3\u0000".toByteArray()))
        assertNull(Sniff.guess(byteArrayOf(1, 2, 3)))
        assertNull(Sniff.guess(ByteArray(0)))
    }

    @Test fun `a hex row and the strings inside`() {
        val b = "Hello, world!\u0000\u0001\u0002binary".toByteArray(Charsets.ISO_8859_1) + "W\u0000i\u0000d\u0000e\u0000 \u0000t\u0000e\u0000x\u0000t\u0000".toByteArray(Charsets.ISO_8859_1)
        assertEquals("00000000  48 65 6c 6c 6f 2c 20 77  6f 72 6c 64 21 00 01 02  Hello, world!...", Sniff.hexRow(b, 0))
        assertEquals("00000010  62 69 6e 61 72 79 57 00  69 00 64 00 65 00 20 00  binaryW.i.d.e. .", Sniff.hexRow(b, 16))
        assertTrue(Sniff.hexRow(b, 32).startsWith("00000020  74 00 65 00 78 00 74 00  "))
        assertEquals(listOf("Hello, world!", "binaryW", "Wide text"), Sniff.strings(b))
    }

    @Test fun `zip - listed with implied folders, an entry read out`() {
        val z = zipOf("docs/a.txt" to "alpha", "docs/deep/b.txt" to "beta", "top.txt" to "t")
        val l = ArchiveBytes.list("x.zip", z)
        assertEquals(setOf("docs", "docs/deep", "docs/a.txt", "docs/deep/b.txt", "top.txt"), l.map { it.path }.toSet())
        assertEquals(5L, l.first { it.path == "docs/a.txt" }.size)
        assertEquals("beta", String(ArchiveBytes.read("x.zip", z, "docs/deep/b.txt", 100)))
    }

    @Test fun `tar and tar-gz`() {
        val t = tar("dir/" to "", "dir/one.txt" to "1", "two.txt" to "22")
        assertEquals(setOf("dir", "dir/one.txt", "two.txt"), ArchiveBytes.list("a.tar", t).map { it.path }.toSet())
        assertEquals("22", String(ArchiveBytes.read("a.tar", t, "two.txt", 100)))
        assertEquals("1", String(ArchiveBytes.read("a.tgz", gz(t), "dir/one.txt", 100)))
        assertEquals(3, ArchiveBytes.list("a.tar.gz", gz(t)).size)
    }

    @Test fun `a lone gz holds one file, named without the ending`() {
        val g = gz("inside".toByteArray())
        assertEquals(listOf("notes.txt"), ArchiveBytes.list("notes.txt.gz", g).map { it.path })
        assertEquals("inside", String(ArchiveBytes.read("notes.txt.gz", g, "notes.txt", 100)))
    }

    @Test fun `an archive with a wrong name is known by its bytes, an entry too big is refused`() {
        val z = zipOf("big.txt" to "x".repeat(5000))
        assertEquals(1, ArchiveBytes.list("mystery.bin", z).size)
        try { ArchiveBytes.read("mystery.bin", z, "big.txt", 100); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("too large")) }
        try { ArchiveBytes.read("a.tar", tar("big" to "y".repeat(5000)), "big", 100); fail() } catch (e: FormatException) { assertTrue(e.message!!.contains("too large")) }
        try { ArchiveBytes.list("nothing.bin", byteArrayOf(1, 2, 3)); fail() } catch (e: FormatException) { }
    }
}

class FormatsTest {
    private val ole = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(), 0, 0)

    @Test fun `what a file is decides before what it is called`() {
        assertEquals(DocFormat.DOCX, Formats.of("report.bin", null, zipOf("word/document.xml" to "<x/>")))
        assertEquals(DocFormat.XLSX, Formats.of("report.docx", null, zipOf("xl/workbook.xml" to "<x/>")))
        assertEquals(DocFormat.PPTX, Formats.of("x", null, zipOf("ppt/presentation.xml" to "<x/>")))
        assertEquals(DocFormat.ODS, Formats.of("x.zip", null, zipOf("mimetype!" to "application/vnd.oasis.opendocument.spreadsheet", "content.xml" to "<x/>")))
        assertEquals(DocFormat.ODT, Formats.of("x", null, zipOf("mimetype!" to "application/vnd.oasis.opendocument.text-template")))
        assertEquals(DocFormat.EPUB, Formats.of("x", null, zipOf("mimetype!" to "application/epub+zip")))
        assertEquals(DocFormat.RTF, Formats.of("letter.doc", null, "{\\rtf1 hi}".toByteArray()))
        assertEquals(DocFormat.DOC, Formats.of("letter.rtf", null, ole))
        assertEquals(DocFormat.XLS, Formats.of("book.xls", null, ole))
        assertEquals(DocFormat.PPT, Formats.of("deck", "application/vnd.ms-powerpoint", ole))
    }

    @Test fun `a plain zip, or a name that promises what the bytes are not, is not a document`() {
        assertEquals(DocFormat.UNKNOWN, Formats.of("photos.zip", "application/zip", zipOf("a.jpg" to "x")))
        assertEquals(DocFormat.UNKNOWN, Formats.of("fake.docx", null, "just text".toByteArray()))
        assertEquals(DocFormat.UNKNOWN, Formats.of("fake.doc", null, "just text".toByteArray()))
        assertEquals("…but a docx whose main part sits elsewhere is still tried", DocFormat.DOCX, Formats.of("odd.docx", null, zipOf("_rels/.rels" to "<x/>")))
    }

    @Test fun `text is known by reading as text`() {
        assertTrue(Sniff.looksLikeText("FROM alpine\nRUN echo hi\n".toByteArray()))
        assertTrue(Sniff.looksLikeText("café, naïve — latin-1 too".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(Sniff.looksLikeText(byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 8)))
        assertFalse(Sniff.looksLikeText(ByteArray(0)))
        assertFalse(Sniff.looksLikeText(ByteArray(200) { (it % 7).toByte() }))
    }

    @Test fun `csv written back reads back the same`() {
        val rows = listOf(listOf("name", "note"), listOf("a,b", "say \"hi\""), listOf("two\nlines", " padded "), listOf("", "plain"))
        assertEquals(rows, com.eumeter.ui.files.Csv.parse(com.eumeter.ui.files.Csv.write(rows), ','))
    }
}
