package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The CSL styles at work, on invented works: what each kind writes, the person's own styles, and a document moved between them. What Zotero's own program writes is compared in [CslOracleTest]. */
class StylesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val styles = Styles(StyleFolder(null))
    private val bib = """
        @article{okafor, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--67}, doi = {10.5555/jcs.2019.0345}}
        @book{tanaka, author = {Tanaka, Hiro}, title = {The slow archive: Notes on keeping}, year = {2018}, publisher = {Harbour Lane Press}, address = {Leeds}, edition = {2}}
    """.trimIndent()
    private val lib = ListLibrary.ofCsl(CslJson.items(CslJson.write(BibTex.parse(bib))))
    private val okafor = lib.works()[0]; private val tanaka = lib.works()[1]
    private fun CslHand.cite(vararg s: CslHand.Said, notes: List<Int> = emptyList()) = compose(s.map { listOf(it) }, notes = notes, source = lib::source).citations.map { CslHand.plain(it) }
    private fun CslHand.line(w: Work) = show(w, lib.source(w)).entry!!.text

    @Test fun eachKindOfStyle() {
        assertEquals(listOf("(Okafor et al., 2019, p. 46)", "(see Tanaka, 2018)", "(2018)"), styles.hand("apa").cite(CslHand.Said(okafor, "46", "page"), CslHand.Said(tanaka, prefix = "see "), CslHand.Said(tanaka, withoutNames = true)))
        assertEquals(listOf("(Okafor et al. 46)", "(Tanaka)"), styles.hand("modern-language-association").cite(CslHand.Said(okafor, "46", "page"), CslHand.Said(tanaka)))
        assertEquals(listOf("[1]", "[2]", "[1]"), styles.hand("ieee").cite(CslHand.Said(okafor), CslHand.Said(tanaka), CslHand.Said(okafor)))
        assertEquals("Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345", styles.hand("apa").line(okafor))
        val notes = styles.hand("chicago-notes-bibliography"); assertTrue(notes.note)
        val n = notes.cite(CslHand.Said(tanaka, "14", "page"), CslHand.Said(okafor), CslHand.Said(tanaka, "20", "page"), notes = listOf(1, 2, 3))
        assertEquals("Hiro Tanaka, The Slow Archive: Notes on Keeping, 2nd ed. (Harbour Lane Press, 2018), 14.", n[0]); assertEquals("Tanaka, The Slow Archive: Notes on Keeping, 20.", n[2])
    }

    @Test fun everyShippedStyleAndLanguageReads() {
        assertEquals(15, styles.all().size); assertEquals(63, styles.languages.size)
        for (s in styles.all()) { val h = styles.hand(s.id); assertTrue(s.id, CslHand.plain(h.show(okafor, lib.source(okafor)).inText).isNotBlank()); assertTrue(s.id + " says whose it is", s.rights.contains("Creative Commons")) }
        for (l in styles.languages) assertTrue(l, styles.hand("apa", l).line(tanaka).contains("2018"))
        assertEquals("(Okafor et al., 2019, S. 46)", styles.hand("apa", "de-DE").cite(CslHand.Said(okafor, "46", "page"))[0])
    }

    @Test fun oldNamesAndRenamedOnesAreFound() {
        for ((old, now) in Styles.OLD) assertEquals(now, styles.hand(old).id)
        assertEquals("nlm-citation-sequence", styles.hand("http://www.zotero.org/styles/vancouver").id); assertNull(styles.handOrNull("no-such-style"))
    }

    @Test fun lookingForAStyle() {
        val all = styles.all(); assertEquals("ieee", Styles.find(all, "ieee", emptyList()).first().id); assertEquals("ieee", Styles.find(all, "", listOf("ieee", "apa")).first().id)
        assertTrue(Styles.find(all, "footnotes", emptyList()).isNotEmpty()); assertTrue(Styles.find(all, "psychology", emptyList()).any { it.id == "apa" }); assertTrue(Styles.find(all, "zzz", emptyList()).isEmpty())
    }

    private fun edited(id: String, act: StyleEdit.() -> Unit): CslHand { val e = StyleEdit(styles.hand(id).style.root); e.act(); return styles.of("x", CslStyle.parse(e.xml())) }

    private fun has(line: String, how: String, part: String) = assertTrue("$part / $line", if (how == "startsWith") line.startsWith(part) else part in line)

    @Test fun eachPlainChoiceIsWrittenAndReadBack() {
        val was = styles.hand("apa").line(okafor)
        assertEquals("(Okafor, Lindqvist, & Marchetti, 2019)", edited("apa") { namesInText = 0 to 0 }.cite(CslHand.Said(okafor))[0]); assertEquals("(Okafor, Lindqvist, and Marchetti, 2019)", edited("apa") { namesInText = 0 to 0; andInText = "text" }.cite(CslHand.Said(okafor))[0])
        has(edited("apa") { namesInList = 2 to 1 }.line(okafor), "startsWith", "Okafor, J. A. et al."); has(edited("apa") { andInList = "text" }.line(okafor), "contains", "and Marchetti"); has(edited("apa") { firstNames = "full" }.line(okafor), "startsWith", "Okafor, Jane A.")
        has(edited("apa") { capitals = "title" }.line(okafor), "contains", "Tidal Memory in Estuarine Sediments"); has(edited("apa") { quotes = "yes" }.line(okafor), "contains", "“Tidal memory in estuarine sediments"); assertFalse(edited("apa") { doi = false }.line(okafor).contains("10.5555"))
        assertTrue(styles.hand("apa").show(tanaka, lib.source(tanaka)).entry!!.html().contains("<i>")); assertFalse(edited("apa") { italics = "no" }.show(tanaka, lib.source(tanaka)).entry!!.html().contains("<i>The slow"))
        assertFalse(edited("apa") { hanging = false }.style.hanging); assertEquals("(1)", edited("ieee") { numbers = "ROUND" }.cite(CslHand.Said(okafor))[0])
        val order = edited("apa") { order = "year" }.compose(emptyList(), lib.works(), source = lib::source).entries.map { it.first }; assertEquals(listOf(okafor, tanaka), order)
        // nothing chosen: the style writes what it wrote, and every choice reads back as what was chosen
        assertEquals(was, edited("apa") {}.line(okafor)); val e = StyleEdit(styles.hand("apa").style.root)
        e.namesInText = 4 to 1; e.namesInList = 7 to 3; e.andInText = "text"; e.firstNames = "."; e.capitals = "title"; e.quotes = "yes"; e.doi = false; e.dates = "year"; e.hanging = false; e.dashes = true
        val b = StyleEdit(CslStyle.parse(e.xml()).root); assertEquals(listOf(4 to 1, 7 to 3, "text", ".", "title", "yes", false, "year", false, true), listOf(b.namesInText, b.namesInList, b.andInText, b.firstNames, b.capitals, b.quotes, b.doi, b.dates, b.hanging, b.dashes))
    }

    @Test fun everyChoiceOnEveryStyleStillWrites() {
        val acts = listOf<StyleEdit.() -> Unit>({ namesInText = 2 to 1 }, { namesInList = 0 to 0 }, { andInText = "symbol" }, { andInList = "none" }, { firstNames = "-" }, { capitals = "sentence" }, { quotes = "no" }, { italics = "no" }, { dates = "year" }, { doi = true }, { doi = false }, { url = true }, { url = false }, { hanging = true }, { order = "names" }, { order = "cited" }, { dashes = true }, { numbers = "SUPERSCRIPT" })
        for (s in styles.all()) for ((i, a) in acts.withIndex()) { val h = try { edited(s.id, a) } catch (e: Exception) { throw AssertionError("${s.id}, choice $i: ${e.message}", e) }; if (h.listed) assertTrue("${s.id} $i", h.line(tanaka).contains("2018")) }
    }

    @Test fun anOwnStyleIsKeptUnderItsOwnNameWithTheMakersOfTheOneBefore() {
        val dir = tmp.newFolder(); val folder = StyleFolder(dir); val s = Styles(folder); val e = StyleEdit(s.hand("apa").style.root); e.andInText = "text"; e.own("Harbour & Sons", "harbour", "2026-12-20")
        folder.keepMine("harbour", e.xml()); s.forget(); val h = s.hand("harbour"); assertEquals("Harbour & Sons", h.label); assertEquals("mine", s.all().first { it.id == "harbour" }.where); assertTrue(File(dir, "styles/mine/harbour.csl").isFile)
        assertTrue(s.text("harbour")!!.contains("Creative Commons")); assertFalse(h.address == s.hand("apa").address); assertNotNull(folder.remove("harbour")); s.forget(); assertNull(s.handOrNull("harbour"))
    }

    private fun small(title: String, id: String, more: String = "", body: String = "<citation><layout><text variable=\"title\"/></layout></citation>") = "<?xml version=\"1.0\"?>\n<style xmlns=\"http://purl.org/net/xbiblio/csl\" class=\"in-text\" version=\"1.0\">\n<info><title>$title</title><id>http://example.org/styles/$id</id>$more<updated>2026-01-01T00:00:00+00:00</updated></info>\n$body\n</style>"

    @Test fun stylesFromFilesAndStylesThatStandForOthers() {
        val folder = StyleFolder(tmp.newFolder()); val s = Styles(folder)
        folder.add(small("Titles alone", "titles-alone"), "x"); assertEquals("The slow archive: Notes on keeping", s.hand("titles-alone").cite(CslHand.Said(tanaka))[0])
        folder.add(small("A journal of psychology", "a-journal", "<link href=\"http://www.zotero.org/styles/apa\" rel=\"independent-parent\"/>", ""), "x"); assertEquals("(Tanaka, 2018)", s.hand("a-journal").cite(CslHand.Said(tanaka))[0]); assertEquals("A journal of psychology", s.hand("a-journal").label)
        folder.add(small("An orphan", "orphan", "<link href=\"http://www.zotero.org/styles/not-here\" rel=\"independent-parent\"/>", ""), "x")
        try { s.hand("orphan"); fail() } catch (e: Styles.Unusable) { assertTrue(e.message!!, e.message!!.contains("not-here")) }
        for (bad in listOf("", "hello", "<style><info></style>", "{\"a\": 1}")) try { folder.add(bad, "x"); fail(bad) } catch (e: Styles.Unusable) { assertTrue(e.message!!.isNotBlank()) }
        try { CslStyle.parse(small("Broken", "b", body = "<citation>\n<layout><text variable=\"title\"></layout></citation>")); fail() } catch (e: XmlTree.Bad) { assertTrue(e.message!!, e.message!!.contains("line 5")) }
    }

    // ── a document ───────────────────────────────────────────────────────

    private val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
    private fun paper(): WordFile {
        val out = ByteArrayOutputStream(); val body = listOf("Mud remembers (Okafor et al., 2019, p. 46).", "Archives forget (Tanaka, 2018), and again (Tanaka, 2018, p. 20).", "References").joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">$it</w:t></w:r></w:p>" }
        val list = lib.works().sortedBy { it.authors[0].family }.joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${Xml.escaped(styles.hand("apa").line(it))}</w:t></w:r></w:p>" }
        ZipOutputStream(out).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>", "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/document.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document $w><w:body>$body$list<w:sectPr/></w:body></w:document>")) { z.putNextEntry(ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }
        return WordFile.read(out.toByteArray())
    }
    private fun parts(d: WordFile): Map<String, String> { val m = LinkedHashMap<String, String>(); java.util.zip.ZipInputStream(d.bytes().inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; m[e.name] = z.readBytes().toString(Charsets.UTF_8) } }; return m }
    /** Every part still well formed. */
    private fun sound(d: WordFile) { for ((n, x) in parts(d)) if (n.endsWith(".xml") || n.endsWith(".rels")) javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(x.byteInputStream()).also { assertNotNull(n, it.documentElement) } }

    @Test fun aPaperGoesToFootnotesAndBack() {
        val live = paper().linked(lib, styles.hand("apa")).file; assertEquals(3, live.citations.count { it.live != null }); sound(live)
        val notes = WordFile.read(live.restyled(styles.hand("chicago-notes-bibliography")).file.bytes()); sound(notes); val p = parts(notes)
        assertTrue(p.keys.toString(), "word/footnotes.xml" in p); assertEquals(3, Regex("<w:footnoteReference ").findAll(p.getValue("word/document.xml")).count())
        assertTrue(p.getValue("[Content_Types].xml").contains("footnotes")); assertTrue(p.getValue("word/_rels/document.xml.rels").contains("footnotes"))
        assertEquals(3, notes.citations.count { it.live != null }); assertFalse(notes.text, notes.text.lines()[0].contains("2019"))
        val said = notes.citations.map { it.shown }; assertTrue(said.toString(), said[0].startsWith("Jane A. Okafor et al., “Tidal Memory in Estuarine Sediments")); assertTrue(said.toString(), said[2].contains("20"))
        val back = WordFile.read(notes.restyled(styles.hand("apa")).file.bytes()); sound(back); assertEquals(3, back.citations.count { it.live != null })
        assertEquals("Mud remembers (Okafor et al., 2019, p. 46).", back.text.lines()[0]); assertFalse(parts(back).getValue("word/document.xml").contains("footnoteReference"))
        assertTrue(back.preferences!!.toString(), back.preferences!!.styleName == "apa")
    }

    @Test fun correctionsFollowAnyStyle() {
        val text = "Mud remembers (Okafor, Lindqvist and Marchetti, 2019).\n\nReferences\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345\n"
        val l = Corrections.propose(text, lib, styles.hand("apa"), null); assertTrue(l.map { it.styled().text }.toString(), l.any { "Okafor et al., 2019" in it.styled().text }); assertTrue("the entry is right as it is", l.none { it.start > text.indexOf("References") })
    }

    // ── what an editor asks ──────────────────────────────────────────────

    @Test fun anEditorCitesSeveralWithPlacesInAnyStyle() {
        val r = EditorRules(styles = { styles }) { lib to emptyList() }; fun id(x: Work) = Json.text(lib.source(x)!!["id"])
        val l = r.answer(mapOf("op" to "styles", "csl" to true, "q" to "chicago", "max" to 2.0)); assertEquals(2, (l["styles"] as List<*>).size); assertEquals(15, l["total"])
        assertEquals(6, (r.answer(mapOf("op" to "styles"))["styles"] as List<*>).size)
        val c = r.answer(mapOf("op" to "cite", "csl" to true, "style" to "apa", "cites" to listOf(mapOf("id" to id(tanaka), "place" to "3", "label" to "chapter", "prefix" to "see"), mapOf("id" to id(okafor), "suppress" to true))))
        assertEquals(c.toString(), true, c["ok"]); assertTrue(c.toString(), c.toString().contains("see Tanaka, 2018, Chapter 3"))
        val bad = r.answer(mapOf("op" to "cite", "csl" to true, "style" to "nothing-such", "ids" to listOf(id(tanaka)))); assertEquals(false, bad["ok"]); assertTrue(bad["error"].toString().contains("not here"))
    }
}
