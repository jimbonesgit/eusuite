package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** THE SIXTH WALK OF 2026-12-26, KEPT, by its findings' numbers. Every work, name and address here is made up. */
class WalkSixCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-26T10:00:00Z"
    private val styles = Styles(StyleFolder(null))
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.parentFile.mkdirs(); f.writeText(t) }
    private fun Shelf.g(name: String, text: String) = bringIn(Shelf.gathered(name, text), now)
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "", kind: String = "article") = "@$kind{$key, title={$title}, author={$who}, year=$year$more}\n"

    // ── 1: in a document, an address is the work ─────────────────────────

    private fun csl(type: String, title: String, who: String, more: Map<String, Any?> = emptyMap(), year: Int = 2019) = linkedMapOf<String, Any?>("type" to type, "title" to title, "author" to listOf(mapOf("family" to who.substringBefore(","), "given" to who.substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble())))) + more
    private var n = 0
    private fun item(csl: Map<String, Any?>, uri: String = "http://zotero.org/users/1234567/items/ABCD${2222 + n++}") = LiveItem(mapOf("id" to 7.0, "uris" to listOf(uri), "itemData" to csl))
    private fun cited(i: LiveItem, shown: String = "x") = LiveCitation.of(listOf(i), Styled(shown))
    private val book = mapOf("container-title" to "The made-up shore", "DOI" to "10.5555/shore", "publisher" to "Quay")
    /** Pairs that are like one another and are two works, each under an address of its own. */
    private val alike = listOf(
        "two chapters under their book's DOI" to (csl("chapter", "Mud and its keepers", "Berg, Ada", book) to csl("chapter", "Rivers in maps", "Moreau, Ines", book)),
        "a paper and the reply to it" to (csl("article-journal", "Tidal memory in estuarine sediments", "Berg, Ada") to csl("article-journal", "Tidal memory in estuarine sediments: a reply to Lee", "Berg, Ada")),
        "two volumes" to (csl("book", "History of the made-up coast", "Berg, Ada", mapOf("volume" to "1")) to csl("book", "History of the made-up coast", "Berg, Ada", mapOf("volume" to "2"))),
        "two editorials" to (csl("article-journal", "Editorial", "Berg, Ada", mapOf("issue" to "1")) to csl("article-journal", "Editorial", "Berg, Ada", mapOf("issue" to "2"))),
        "two people's introductions" to (csl("chapter", "Introduction", "Smith, Ann", mapOf("container-title" to "Mud")) to csl("chapter", "Introduction", "Smith, Carl", mapOf("container-title" to "Salt"))),
        "C and C++" to (csl("book", "Programming in C", "Berg, Ada") to csl("book", "Programming in C++", "Berg, Ada")),
        "one work twice in Zotero" to (csl("book", "Programming in C", "Berg, Ada") to csl("book", "Programming in C", "Berg, Ada")),
    )
    private val hands: List<Hand> get() = listOf(Style.APA7, Style.IEEE, Style.CHICAGO, Style.MLA, styles.hand("apa"), styles.hand("ieee"), styles.hand("chicago-author-date"))

    @Test fun twoAddressesAreTwoWorksInEveryStyle() {
        for ((what, pair) in alike) for (h in hands) {
            val a = item(pair.first); val b = item(pair.second); val p = LiveStyle.plan(listOf(cited(a), cited(b), cited(a)), h); val said = "$what, ${h.label}: ${p.out.map { it.text }} ${p.lines.map { it.text }}"
            assertEquals(said, 2, p.lines.size); assertEquals(said, p.out[0].text, p.out[2].text); assertEquals(said, setOf(a.work!!.title, b.work!!.title), p.works.map { it.title }.toSet())
            // told apart in the text wherever the style can: by a number, a letter, another name, a title (MLA has nothing more to say of two whose titles are one)
            if (h != Style.MLA) assertTrue(said, p.out[0].text != p.out[1].text)
            if (a.work!!.authors[0].family != b.work!!.authors[0].family && !h.numeric) assertTrue(said, a.work!!.authors[0].family in p.out[0].text!! && b.work!!.authors[0].family in p.out[1].text!!)
        }
    }

    @Test fun oneAddressIsOneWorkHoweverItIsWrittenAndWhateverWasCorrected() {
        val was = csl("article-journal", "Tidal memry", "Berg, Ada"); val now = csl("article-journal", "Tidal memory of the coast", "Berg, Ada", year = 2020); val at = "http://zotero.org/users/1234567/items/ABCD2345"
        for (h in hands) for (other in listOf(at, "https://www.zotero.org/users/1234567/items/ABCD2345")) assertEquals(h.label, 1, LiveStyle.plan(listOf(cited(item(was, at)), cited(item(now, other))), h).lines.size)
        // under a DOI's page, or what this program once made up for a work without one, only what agrees is one
        fun two(uri: String, a: Map<String, Any?>, b: Map<String, Any?>) = LiveStyle.plan(listOf(cited(item(a, uri)), cited(item(b, uri))), Style.APA7).lines.size
        for (uri in listOf("https://doi.org/10.5555/shore", "http://eureferences.invalid/items/ABCD2345")) {
            for ((what, pair) in alike.dropLast(2)) assertEquals("$what $uri", 2, two(uri, pair.first, pair.second))
            assertEquals(1, two(uri, was, was)); assertEquals("a letter put right", 1, two(uri, was, was + ("title" to "Tidal memory")))
        }
    }

    @Test fun theLibraryCitesEachWorkUnderAnAddressOfItsOwnAndKnowsWhatThePersonMadeOne() {
        val s = shelf(); s.g("a.bib", bib("berg", "Mud and its keepers", more = ", booktitle={Shore}, doi={10.5555/shore}", kind = "incollection") + bib("moreau", "Rivers in maps", "Moreau, Ines", more = ", booktitle={Shore}, doi={10.5555/shore}", kind = "incollection") + bib("s1", "Introduction", "Smith, Ann") + bib("s2", "Introduction", "Smith, Carl"))
        fun cite(key: String, lib: ListLibrary = s.library()) = LiveItem.of(lib.works().single { it.key == key }, lib)
        val all = listOf("berg", "moreau", "s1", "s2").map { cite(it) }; assertEquals(4, all.map { it.uris.first() }.toSet().size)
        for (h in hands) { val p = LiveStyle.plan(all.map { cited(it) }, h, library = s.library()); assertEquals(h.label, 4, p.lines.size); if (h == Style.APA7) assertEquals("(Moreau, 2019)", p.out[1].text) }
        // a title corrected in the library: still that work, and written as the library has it now
        val before = cite("s1"); val id = s.all().single { it.work.key == "s1" }.id; s.keep(id, s.item(id)!!.work.copy(title = "An introduction to mud"), now); val after = cite("s1")
        for (l in listOf(listOf(before, after), listOf(after, before))) { val p = LiveStyle.plan(l.map { cited(it) }, Style.APA7, library = s.library()); assertEquals(1, p.lines.size); assertTrue(p.lines[0].text, "An introduction to mud" in p.lines[0].text); assertEquals("(Smith, 2019)", p.out[0].text) }
        // cited before this version wrote such addresses
        val old = LiveItem(before.json + ("uris" to listOf(ZoteroAddress.of(before.work!!, null)))); assertEquals(1, LiveStyle.plan(listOf(cited(old), cited(before)), Style.APA7).lines.size)
        // made one by the person: both addresses are that work from now on; taken back, they are two again
        val a = cite("berg"); val b = cite("moreau"); val made = s.merge(s.all().single { it.work.key == "berg" }.id, listOf(s.all().single { it.work.key == "moreau" }.id), now)
        assertEquals(1, LiveStyle.plan(listOf(cited(a), cited(b)), Style.APA7, library = s.library()).lines.size); assertEquals("without the library, by the addresses a new citation carries", 1, LiveStyle.plan(listOf(cited(cite("berg")), cited(b)), Style.APA7).lines.size)
        s.undo(made); assertEquals(2, LiveStyle.plan(listOf(cited(a), cited(b)), Style.APA7, library = s.library()).lines.size)
    }

    private fun docx(vararg c: LiveCitation, list: String = "Berg"): WordFile {
        fun f(code: String, shown: String) = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>${Xml.escaped(shown)}</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
        return word(c.joinToString("") { "<w:p>${f(LiveField.code(it), it.plain)}</w:p>" } + "<w:p>${f(LiveField.bibliographyCode(), list)}</w:p>")
    }
    private fun word(body: String): WordFile { val out = ByteArrayOutputStream(); ZipOutputStream(out).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>", "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
        "word/document.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body<w:sectPr/></w:body></w:document>")) { z.putNextEntry(ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }; return WordFile.read(out.toByteArray()) }

    @Test fun aWordDocumentThatWasWrittenWrongIsPutRightByWritingItAgain() {
        val (a, b) = alike[0].second.let { item(it.first) to item(it.second) }
        // as the version before left it: both read Berg, and each field still carries its own work
        for (h in listOf(Style.APA7, styles.hand("apa"))) { val d = docx(cited(a, "(Berg, 2019)"), cited(b, "(Berg, 2019)")); val c = d.restyled(h); val r = c.file; assertTrue(c.done.toString(), c.done.any { "\"(Berg, 2019)\" named another work" in it && "(Moreau, 2019)" in it })
            assertEquals(h.label, listOf("(Berg, 2019)", "(Moreau, 2019)"), r.citations.map { it.shown }); assertTrue(r.text, "Mud and its keepers" in r.text && "Rivers in maps" in r.text)
            assertEquals("what the citation carries is untouched", d.citations.map { c -> c.live!!.items.map { it.json } }, r.citations.map { c -> c.live!!.items.map { it.json } }) }
    }

    @Test fun euofficeAndTheAddOnsWriteEachWorkUnderItsOwnName() {
        val (a, b) = alike[0].second; val lib = ListLibrary.ofCsl(listOf(a + ("id" to "http://zotero.org/users/1/items/AAAA2222"), b + ("id" to "http://zotero.org/users/1/items/BBBB2222")))
        for (st in listOf(null, styles)) { val r = EditorRules(styles = { st }) { lib to emptyList() }
            val first = r.answer(mapOf("op" to "cite", "style" to "APA7", "ids" to listOf("http://zotero.org/users/1/items/AAAA2222"))); val second = r.answer(mapOf("op" to "cite", "style" to "APA7", "ids" to listOf("http://zotero.org/users/1/items/BBBB2222"), "codes" to listOf(first["code"])))
            fun found(vararg codes: String) = (r.answer(mapOf("op" to "check", "text" to "A.", "codes" to codes.toList()))["findings"] as List<*>).filter { (it as Map<*, *>)["kind"] == "READS_AS_ANOTHER" }.size
            assertEquals(0, found(first["code"].toString(), second["code"].toString())); assertEquals(1, found(first["code"].toString(), second["code"].toString().replace("Moreau, 2019", "Berg, 2019")))
            assertEquals("(Berg, 2019)", first["shown"]); assertEquals("(Moreau, 2019)", second["shown"])
            val all = r.answer(mapOf("op" to "restyle", "style" to "APA7", "codes" to listOf(first["code"], second["code"]))); assertEquals(listOf("(Berg, 2019)", "(Moreau, 2019)"), (all["fields"] as List<*>).map { (it as Map<*, *>)["shown"] }); assertEquals(2, (all["list"] as Map<*, *>)["count"]) }
    }

    @Test fun aCitationIsPointedAtThePublishedVersionOfItsOwnPreprintOnly() {
        val pre = csl("article", "Drift in made-up rivers", "Berg, Ada", mapOf("publisher" to "bioRxiv", "DOI" to "10.1101/2019.01.01.1", "id" to "http://zotero.org/users/1/items/PREP2222"), 2019)
        val pub = csl("article-journal", "Drift in made-up rivers", "Berg, Ada", mapOf("container-title" to "J of Mud", "DOI" to "10.5555/drift", "id" to "http://zotero.org/users/1/items/PUBL2222"), 2020)
        val s = shelf(); s.bringIn(listOf(pre, pub), now); s.linkVersions("http://zotero.org/users/1/items/PREP2222", "http://zotero.org/users/1/items/PUBL2222", "hand", now); val index = PublishedCites(s.library())
        assertTrue(index.any); assertEquals(1, index.cited(cited(item(pre, "http://zotero.org/users/1/items/PREP2222"))).size)
        assertTrue("a colleague's own item, however alike", index.cited(cited(item(pre, "http://zotero.org/users/9/items/CCCC2222"))).isEmpty()); assertNull(index.of(cited(item(pre + ("title" to "Drift in made-up rivers: a reply"), "http://zotero.org/users/9/items/CCCC2223"))))
    }

    @Test fun aTypedEntryIsNotTakenForAnotherChapterOfItsBook() {
        val lib = ListLibrary.ofCsl(listOf(alike[0].second.first + ("id" to "a")))
        val e = alike[0].second.second.let { CslJson.sourced(listOf(it)).first().first }; assertNull("only the book's DOI is the same", Works.known(e, lib))
        val both = ListLibrary.ofCsl(listOf(alike[0].second.first + ("id" to "a"), alike[0].second.second + ("id" to "b"))); assertEquals("Rivers in maps", Works.known(e, both)!!.title)
        val text = "Maps lie (Moreau, 2019).\n\nReferences\n\nMoreau, I. (2019). Rivers in maps. In The made-up shore. Quay. https://doi.org/10.5555/shore\n"
        for (x in Corrections.propose(text, lib, Style.APA7, null)) assertFalse(x.newText, "Berg" in x.newText || "keepers" in x.newText)
        assertTrue(Matcher.check(text + "\nBerg, A. (2019). Mud and its keepers. In The made-up shore. Quay. https://doi.org/10.5555/shore\n", both).issues(IssueKind.DUPLICATE_ENTRY).isEmpty())
        // a typed list is not made live over an entry that only looks like a cited work
        val reply = alike[1].second; assertFalse(Works.surely(CslJson.sourced(listOf(reply.second)).first().first, CslJson.sourced(listOf(reply.first)).first().first))
    }
}
