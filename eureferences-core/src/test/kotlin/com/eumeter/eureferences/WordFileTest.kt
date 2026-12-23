package com.eumeter.eureferences

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Word documents with citations, built here in the shapes Word and Zotero write. The works are invented. */
class WordFileTest {
    private val ns = """xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006""""
    private val head = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private val types = """$head<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/></Types>"""
    private val rels = """$head<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

    private fun zip(vararg parts: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, d) in parts) { z.putNextEntry(ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }
    private fun unzip(b: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().toString(Charsets.UTF_8) } }
        return out
    }
    private fun doc(body: String, vararg more: Pair<String, String>) = WordFile.read(zip("[Content_Types].xml" to types, "_rels/.rels" to rels, "word/document.xml" to "$head<w:document $ns><w:body>$body<w:sectPr/></w:body></w:document>", *more))
    private fun r(s: String, look: String = "") = "<w:r>${if (look.isEmpty()) "" else "<w:rPr>$look</w:rPr>"}<w:t xml:space=\"preserve\">${Xml.escaped(s)}</w:t></w:r>"
    private fun p(vararg runs: String) = "<w:p><w:pPr><w:jc w:val=\"both\"/></w:pPr>${runs.joinToString("")}</w:p>"
    private fun f(code: String, shown: String, look: String = "") = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>${r(shown, look)}<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
    private fun xml(d: WordFile) = unzip(d.bytes()).getValue("word/document.xml")

    private val library = ListLibrary.ofCsl(CslJson.items(CslJson.write(BibTex.parse(Samples.BIB))))
    private fun item(uri: String, family: String, year: Int, title: String, more: String = "") = """{"id":12,"uris":["$uri"],"itemData":{"id":12,"type":"article-journal","title":"$title","container-title":"J. Water","volume":"3","page":"1-9","author":[{"family":"$family","given":"Ada"}],"issued":{"date-parts":[["$year"]]}}$more}"""
    private fun code(shown: String, vararg items: String, props: String = "") = """ ADDIN ZOTERO_ITEM CSL_CITATION {"citationID":"a1b2","properties":{"formattedCitation":"x","plainCitation":"$shown","noteIndex":0$props},"citationItems":[${items.joinToString(",")}],"schema":"${LiveField.SCHEMA}","theirs":7} """
    private val a = item("http://zotero.org/users/1234567/items/ABCD2345", "Adeyemi", 2019, "Tides and rivers")
    private val b = item("http://zotero.org/users/99/items/BBBB2345", "Berg", 2020, "Salt")
    private val listCode = LiveField.bibliographyCode()

    @Test fun aZoteroDocumentIsRead() {
        val d = doc(p(r("Rivers rise "), f(code("(Adeyemi, 2019)", a), "(Adeyemi, 2019)"), r(".")) + p(f(listCode, "Adeyemi, A. (2019). Tides.")))
        assertEquals("Rivers rise (Adeyemi, 2019).\nAdeyemi, A. (2019). Tides.\n", d.text)
        val c = d.citations.single()
        assertEquals(LiveField.Kind.ZOTERO, c.kind)
        assertEquals("Tides and rivers", c.live!!.items[0].work!!.title)
        assertFalse(c.changedByHand)
        assertTrue(d.hasLiveList)
        // a collaborator's work is usable without their library
        assertEquals("Adeyemi", d.library().works().single().authors.single().family)
    }

    @Test fun aCodeCutOverManyRunsIsRead() {
        val c = Xml.escaped(code("(Adeyemi, 2019)", a)); val at = c.indexOf("Tides") + 2
        val d = doc(p("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${c.substring(0, at)}</w:instrText></w:r><w:r><w:instrText>${c.substring(at)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>${r("(Adeyemi,")}${r(" 2019)")}<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"))
        assertEquals("Tides and rivers", d.citations.single().live!!.items[0].work!!.title)
        val out = d.restyled(Style.MLA).file
        assertEquals("(Adeyemi)\n", out.text)
        assertEquals("Tides and rivers", out.citations.single().live!!.items[0].work!!.title)
    }

    @Test fun otherManagersAreReadOrLeft() {
        val mendeley = """ADDIN CSL_CITATION {"citationItems":[{"id":"ITEM-1","itemData":{"id":"ITEM-1","type":"article","title":"Loess","author":[{"family":"Cho","given":"D."}],"issued":{"date-parts":[["2011"]]}},"uris":["http://www.mendeley.com/documents/?uuid=1"]}],"mendeley":{"formattedCitation":"(Cho 2011)"},"properties":{"noteIndex":0},"schema":"x"}"""
        val d = doc(p(f(mendeley, "(Cho 2011)"), f(" ADDIN EN.CITE <EndNote></EndNote>", "(Diaz 2001)")))
        assertEquals(listOf(LiveField.Kind.MENDELEY, LiveField.Kind.OTHER), d.citations.map { it.kind })
        val c = d.restyled(Style.APA7)
        assertEquals("(Cho, 2011)(Diaz 2001)\n", c.file.text)
        assertTrue(xml(c.file).contains("ADDIN CSL_CITATION {") && xml(c.file).contains("&quot;mendeley&quot;") || xml(c.file).contains("\"mendeley\""))
        assertTrue(c.left.any { "Diaz" in it })
    }

    @Test fun textTheOldProgramsGetTwiceAndTakenAwayTextAreReadOnce() {
        val d = doc(p(r("A"), "<mc:AlternateContent><mc:Choice>${r("B")}</mc:Choice><mc:Fallback>${r("B")}</mc:Fallback></mc:AlternateContent>", "<w:del><w:r><w:delText>gone</w:delText></w:r></w:del><w:moveFrom>${r("moved")}</w:moveFrom>", r("C")))
        assertEquals("ABC\n", d.text)
    }

    @Test fun plainCitationsBecomeLiveAndReadAsTheyDid() {
        // two in one run, one over several runs with its own italics, one with the name in the sentence
        val before = p(r("Mud keeps time (Okafor et al., 2019), and shelves too (Tanaka, 2018, p. 14). But "), r("(see Okafor ", "<w:b/>"), r("et al.", "<w:i/>"), r(", 2019)"), r(" and Tanaka (2018) differ."))
        val d = doc(before)
        val c = d.linked(library, Style.APA7)
        assertEquals(c.left.toString(), 4, c.file.citations.size)
        assertEquals(d.text, c.file.text)
        assertTrue(xml(c.file).contains("<w:rPr><w:i/></w:rPr><w:t xml:space=\"preserve\">et al.</w:t>"))
        val live = c.file.citations.map { it.live!! }
        assertEquals("(Okafor et al., 2019)", live[0].plain)
        assertEquals("p. 14", live[1].items[0].place()); assertEquals("14", live[1].items[0].json["locator"])
        assertEquals("see ", live[2].items[0].prefix)
        assertEquals("(2018)", c.file.citations[3].shown); assertTrue(live[3].items[0].suppressAuthor)
        assertTrue(c.file.citations.none { it.changedByHand })
        // the fields are found by the way Zotero in Word looks for them, and never by a bare number
        assertEquals(4, Regex(" ADDIN ZOTERO_ITEM CSL_CITATION \\{").findAll(xml(c.file)).count())
        for (i in live.flatMap { it.items }) { assertTrue(i.uris.isNotEmpty()); assertTrue(i.json["id"] is String) }
        assertEquals("apa", WordFile.read(c.file.bytes()).preferences!!.styleName)
        // and once more finds nothing left to do
        assertTrue(c.file.linked(library, Style.APA7).done.isEmpty())
    }

    @Test fun everythingElseStaysByteForByte() {
        val odd = "$head<w:styles $ns>\r\n <!-- > kept --></w:styles>"
        val d = doc(p(r("One (Tanaka, 2018).")) + "<w:p  w:x='1'><w:r><w:t>Two &#233; &amp; é</w:t></w:r></w:p>", "word/styles.xml" to odd)
        val c = d.linked(library, Style.APA7)
        val before = unzip(d.bytes()); val after = unzip(c.file.bytes())
        assertEquals(odd, after["word/styles.xml"])
        assertTrue(after.getValue("word/document.xml").contains("<w:p  w:x='1'><w:r><w:t>Two &#233; &amp; é</w:t></w:r></w:p>"))
        assertTrue(after.getValue("[Content_Types].xml").contains("/docProps/custom.xml")); assertTrue(after.getValue("_rels/.rels").contains("docProps/custom.xml"))
        assertEquals(before.keys + "docProps/custom.xml", after.keys)
        assertArrayEquals(d.bytes(), doc(p(r("One (Tanaka, 2018).")) + "<w:p  w:x='1'><w:r><w:t>Two &#233; &amp; é</w:t></w:r></w:p>", "word/styles.xml" to odd).bytes())
    }

    @Test fun whatIsNotSureIsLeftAndNamed() {
        val d = doc(p(r("Nobody has it (Quimby, 1999).")) + p(r("Half in a link (Tana"), "<w:hyperlink>${r("ka, 2018)")}</w:hyperlink>"))
        val c = d.linked(library, Style.APA7)
        assertTrue(c.done.isEmpty()); assertEquals(2, c.left.size)
        assertEquals(xml(d), xml(c.file))
    }

    private val okaforEntry = Formatter.entry(library.works().first { it.authors[0].family == "Okafor" }, Style.APA7)
    private val tanakaEntry = Formatter.entry(library.works().first { it.authors[0].family == "Tanaka" }, Style.APA7)

    @Test fun aListWhollyCitedBecomesLiveAndOneThatIsNotStays() {
        val all = doc(p(r("Mud (Okafor et al., 2019) and shelves (Tanaka, 2018).")) + p(r("References")) + p(r(okaforEntry)) + p(r(tanakaEntry))).linked(library, Style.APA7)
        assertTrue(all.left.toString(), all.file.hasLiveList)
        val some = doc(p(r("Mud (Okafor et al., 2019).")) + p(r("References")) + p(r(okaforEntry)) + p(r(tanakaEntry))).linked(library, Style.APA7)
        assertFalse(some.file.hasLiveList); assertEquals(1, some.file.citations.size)
        assertTrue(some.left.any { "stays plain text" in it && "Tanaka" in it })
        // the whole way: typed, live, another style
        val ieee = all.file.restyled(Style.IEEE)
        assertTrue(ieee.file.text, ieee.file.text.startsWith("Mud [1] and shelves [2].\nReferences\n[1]"))
        assertEquals("ieee", ieee.file.preferences!!.styleName)
        val back = ieee.file.restyled(Style.APA7).file
        assertEquals(all.file.text, back.text)
    }

    @Test fun restylingWritesCitationsAndListTogether() {
        val d = doc(p(r("X "), f(code("(Adeyemi, 2019; Berg, 2020)", a, b), "(Adeyemi, 2019; Berg, 2020)", "<w:sz w:val=\"22\"/>"), r(" y "), f(code("(Berg, 2020, p. 4)", item("http://zotero.org/users/99/items/BBBB2345", "Berg", 2020, "Salt", ""","locator":"4","label":"page"""")), "(Berg, 2020, p. 4)")) +
            p(f(listCode, "old")))
        val v = d.restyled(Style.VANCOUVER, NumberForm.SUPERSCRIPT)
        assertTrue(v.file.text, v.file.text.startsWith("X 1,2 y (2, p. 4)\n"))
        assertTrue(xml(v.file).contains("<w:sz w:val=\"22\"/><w:vertAlign w:val=\"superscript\"/>"))
        assertTrue(v.file.text.lines().size >= 3)
        val apa = v.file.restyled(Style.APA7).file
        assertFalse(xml(apa).contains("vertAlign"))
        assertTrue(apa.text.startsWith("X (Adeyemi, 2019; Berg, 2020) y (Berg, 2020, p. 4)\n"))
        // what we do not know of a field is kept
        assertEquals(7.0, (apa.citations[0].live!!.json["theirs"] as Number).toDouble(), 0.0)
        assertEquals("http://zotero.org/users/1234567/items/ABCD2345", apa.citations[0].live!!.items[0].uris[0])
    }

    @Test fun whatAPersonWroteByHandIsLeft() {
        val d = doc(p(f(code("(Adeyemi, 2019)", a), "(but see Adeyemi, 2019!)"), f(code("(Berg, 2020)", b, props = ",\"dontUpdate\":true"), "(Berg, 2020)")))
        assertTrue(d.citations[0].changedByHand)
        val c = d.restyled(Style.IEEE)
        assertTrue(c.done.isEmpty()); assertEquals(2, c.left.size); assertEquals(d.text, c.file.text)
    }

    @Test fun aFieldWithMoreInItThanTextIsLeft() {
        val c = Xml.escaped(code("(Adeyemi, 2019)", a))
        val d = doc(p("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>$c</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:ins>${r("(Adeyemi, 2019)")}</w:ins><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"))
        assertEquals(1, d.restyled(Style.IEEE).left.size)
        // a comment's mark inside stays
        val e = doc(p("<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText>$c</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:commentRangeStart w:id=\"3\"/>${r("(Adeyemi, 2019)")}<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"))
        assertTrue(xml(e.restyled(Style.IEEE).file).contains("<w:commentRangeStart w:id=\"3\"/>"))
    }

    @Test fun bookmarkDocumentsAreNotHalfChanged() {
        val x = LivePreferences.of(Style.APA7).xml.replace("value=\"Field\"", "value=\"Bookmark\"")
        val custom = """$head<Properties xmlns="p" xmlns:vt="http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes">${x.chunked(255).mapIndexed { i, s -> "<property pid=\"${i + 2}\" name=\"ZOTERO_PREF_${i + 1}\"><vt:lpwstr>${Xml.escaped(s)}</vt:lpwstr></property>" }.joinToString("")}</Properties>"""
        val c = doc(p(r("Shelves (Tanaka, 2018).")), "docProps/custom.xml" to custom).linked(library, Style.APA7)
        assertTrue(c.done.isEmpty()); assertTrue("bookmarks" in c.left.single())
    }

    @Test fun fieldsThatLostTheirSpacesAreMended() {
        val bare = doc(p(f(code("(Adeyemi, 2019)", a).trim(), "(Adeyemi, 2019)").replace(" xml:space=\"preserve\">ADDIN", ">ADDIN")) + p(f(listCode.trim(), "old")))
        assertFalse(xml(bare).contains(" ADDIN ZOTERO_"))
        val (out, n) = bare.mended()
        assertEquals(2, n)
        assertEquals(2, Regex("<w:instrText xml:space=\"preserve\"> ADDIN ZOTERO_[^<]* </w:instrText>").findAll(xml(out)).count())
        assertEquals(bare.text, out.text); assertEquals(0, out.mended().second)
    }

    @Test fun addressesAreTheOnesZoteroFinds() {
        fun of(id: String) = ZoteroAddress.of(Work(key = id, title = "T"), mapOf("id" to id))
        assertEquals("http://zotero.org/users/13514722/items/V5D7Z3EL", of("13514722/V5D7Z3EL"))
        assertEquals("http://zotero.org/groups/77/items/V5D7Z3EL", of("https://www.zotero.org/groups/77/items/V5D7Z3EL"))
        assertEquals("http://zotero.org/users/local/aB3/items/V5D7Z3EL", of("http://zotero.org/users/local/aB3/items/V5D7Z3EL"))
        assertTrue(of("0/V5D7Z3EL").startsWith("http://eureferences.invalid/")); assertTrue(of("12").startsWith("http://eureferences.invalid/"))
        assertNull(ZoteroAddress.key("12")); assertNotNull(ZoteroAddress.key("0/V5D7Z3EL"))
    }

    @Test fun textPastAsciiIsWrittenAsZoteroKeepsIt() = assertEquals("(M\\uc0\\u252{}ller, 1\\uc0\\u8211{}2 \\{x\\} \\i{}J\\i0{})", LiveField.rtf(Styled("(Müller, 1–2 {x} J)", listOf(17..17))))

    @Test fun whatIsNotADocumentIsRefused() {
        for (bytes in listOf("hello".toByteArray(), ByteArray(0), zip("a" to "b"))) try { WordFile.read(bytes); fail() } catch (e: WordFile.NotWord) { }
        try { WordFile.read(zip("word/document.xml" to "<!DOCTYPE x [<!ENTITY a \"b\">]><w:document/>")); fail() } catch (e: WordFile.NotWord) { }
    }

    /**
     * Real files made by Mendeley and EndNote, where they are on this machine: Collabora's own test documents, in the
     * sources euoffice is built from (beside this repo, `../euoffice-collabora`; elsewhere with
     * -Peuoffice.collabora=<folder>). The build names the folder (`euoffice.collabora`), because a test's home is
     * not the person's. Where the sources are not fetched this is skipped, and says so.
     */
    @Test fun realFilesOfOtherManagersAreRead() {
        val sources = System.getProperty("euoffice.collabora")
        org.junit.Assume.assumeTrue("the build did not say where Collabora's sources are", sources != null)
        val root = File(sources, "src/engine/sw/qa/extras")
        for ((path, kind) in listOf("ooxmlimport/data/tdf85523.docx" to LiveField.Kind.MENDELEY, "uiwriter/data/tdf131963.docx" to LiveField.Kind.OTHER)) {
            val file = File(root, path); org.junit.Assume.assumeTrue("Collabora's sources are not fetched here: $file", file.exists())
            val d = WordFile.read(file.readBytes())
            assertTrue(path, d.citations.any { it.kind == kind })
            Xml.mustPair(d.body.xml)
            d.restyled(Style.APA7)
        }
    }
}
