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
            for ((what, pair) in alike.dropLast(1)) assertEquals("$what $uri", 2, two(uri, pair.first, pair.second))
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
        // under the DOI's page alone: that preprint where all agrees, and no other
        val f = shelf(); f.g("p.bib", "@misc{p, title={Drift in made-up rivers}, author={Berg, Ada}, year=2019, publisher={bioRxiv}, doi={10.1101/2019.01.01.1}}\n" + bib("q", "Drift in made-up rivers", year = 2020, more = ", journal={J of Mud}, doi={10.5555/drift}")); val (x, y) = f.all().sortedBy { it.work.year }; f.linkVersions(x.id, y.id, "hand", now)
        val by = PublishedCites(f.library()); val own = LiveItem.of(f.library().works().first { it.year == 2019 }, f.library()); val page = own.json + ("uris" to listOf("https://doi.org/10.1101/2019.01.01.1"))
        assertEquals(1, by.cited(cited(LiveItem(page))).size); assertTrue(by.cited(cited(LiveItem(page + ("itemData" to own.csl!! + ("title" to "Something else altogether, by its side"))))).isEmpty())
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

    // ── 2, 4: a note never goes where nobody sees it, and never over a newer one ──

    private fun two(): Pair<Shelf, List<String>> { val s = shelf(); s.g("a.bib", bib("a", "Tidal memory in the made-up estuary") + bib("b", "Counting gulls by ear", "Lee, Bo")); return s to listOf("a", "b").map { k -> s.all().single { it.work.key == k }.id } }
    private fun Shelf.about(id: String) = arrangement.of(id)
    private val Shelf.texts get() = arrangement.about.filterKeys { item(it) != null }.values.flatMap { it.notes }.map { it.text } + arrangement.loose.map { it.note.text }

    @Test fun aNoteWrittenWhileItsWorkWentIsNeverPutUnderIt() {
        val (s, w) = two(); val (a, b) = w
        s.merge(a, listOf(b), now); val r = s.keepNote(b, Note("", ""), "MINE", now) as Shelf.Kept.Done; assertEquals("the work it was made one with", a, r.id); assertEquals(listOf("MINE"), s.about(a).notes.map { it.text }); s.undo(r.change); assertTrue(s.texts.isEmpty())
        val gone = s.remove(listOf(a), now); assertTrue((s.keepNote(a, Note("", ""), "MINE", now) as Shelf.Kept.Gone).binned); assertTrue(s.arrangement.about.isEmpty())
        // nor by any other act on a work that is no longer there: it changes nothing, and says so
        assertTrue(s.arrange { it.with(a, About(notes = listOf(Note("x", "lost")), tags = listOf(Tag("lost")))) }.nothing); assertTrue(s.arrangement.about.isEmpty())
        s.undo(gone); assertTrue(s.keepNote(a, Note("", ""), "MINE", now) is Shelf.Kept.Done); assertEquals(listOf("MINE"), s.texts); s.remove(listOf(a), now); s.empty(); assertFalse((s.keepNote(a, Note("", ""), "MINE", now) as Shelf.Kept.Gone).binned)
    }

    @Test fun aNoteBegunFromOlderWordsNeverTakesThePlaceOfNewerOnes() {
        val (s, w) = two(); val a = w[0]; s.keepNote(a, Note("", ""), "FIRST", now); val began = s.about(a).notes.single(); s.keepNote("", Note("", ""), "ALONE", now); val loose = s.arrangement.loose.single().note
        // the laptop wrote on
        s.keepNote(a, began, "FIRST and what the laptop wrote", now); s.keepNote("", loose, "ALONE and more", now)
        val o = s.keepNote(a, began, "FIRST and half a word", now) as Shelf.Kept.Other; assertEquals("FIRST and what the laptop wrote", o.stands.text); assertTrue(s.keepNote("", loose, "ALONE, half", now) is Shelf.Kept.Other); assertTrue("nor deleted by an empty one", s.keepNote(a, began, "", now) is Shelf.Kept.Other)
        assertEquals(setOf("FIRST and what the laptop wrote", "ALONE and more"), s.texts.toSet())
        // both kept, or mine: the person's word
        s.keepNote(a, Note("", ""), "FIRST and half a word", now); assertEquals(2, s.about(a).notes.size); s.keepNote(a, o.stands, "FIRST and half a word", now); assertEquals(listOf("FIRST and half a word", "FIRST and half a word"), s.about(a).notes.map { it.text })
        // deleted elsewhere meanwhile: what was written is a note all the same
        s.arrange { it.with(a, About()) }; s.keepNote(a, began, "STILL HERE", now); assertEquals(listOf("STILL HERE"), s.about(a).notes.map { it.text })
    }

    // ── 3: a form holds what it began from ───────────────────────────────

    @Test fun aFormThatIsKeptLeavesWhatCameMeanwhile() {
        val (s, w) = two(); val (a, b) = w; val began = s.item(a)!!.csl
        s.keepCsl(a, began + mapOf("DOI" to "10.5555/t", "volume" to "12", "abstract" to "From the laptop"), now)
        val r = s.keepForm(a, began, began + ("title" to "MY TITLE"), now) as Shelf.Kept.Done; val csl = s.item(a)!!.csl; assertEquals(listOf("MY TITLE", "10.5555/t", "12", "From the laptop"), listOf("title", "DOI", "volume", "abstract").map { csl[it] })
        s.undo(r.change); assertEquals("Tidal memory in the made-up estuary", s.item(a)!!.work.title); assertEquals("12", s.item(a)!!.work.volume)
        // the same field on both sides: nothing is written, and it is named
        val c = s.keepForm(a, began, began + mapOf("volume" to "99", "title" to "MY TITLE"), now) as Shelf.Kept.Clash; assertEquals(listOf("volume"), c.fields); assertEquals("12", s.item(a)!!.work.volume); assertEquals("Tidal memory in the made-up estuary", s.item(a)!!.work.title)
        // a field emptied here, and one both changed to the same
        s.keepForm(a, s.item(a)!!.csl, s.item(a)!!.csl - "abstract", now); assertNull(s.item(a)!!.csl["abstract"]); assertTrue(s.keepForm(a, began, began + ("volume" to "12"), now) is Shelf.Kept.Done)
        // made one with another, or deleted, meanwhile
        s.merge(b, listOf(a), now); assertEquals(b, (s.keepForm(a, began, began + ("publisher" to "Quay"), now) as Shelf.Kept.Done).id); assertEquals("Quay", s.item(b)!!.work.publisher); s.remove(listOf(b), now); val n = s.size; assertTrue((s.keepForm(b, began, began, now) as Shelf.Kept.Gone).binned); assertEquals(n, s.size)
    }

    // ── 11: taking back takes back what it can, and says what it cannot ──

    @Test fun undoTakesBackItsOwnFieldsThoughOthersWereChangedSince() {
        val (s, w) = two(); val a = w[0]; s.keep(a, s.item(a)!!.work.copy(title = "MINE"), now); val c = s.keptChange!!; s.keepCsl(a, s.item(a)!!.csl + ("volume" to "12"), now)
        val again = s.undo(c); assertEquals(0, s.undoLeft); assertEquals("Tidal memory in the made-up estuary", s.item(a)!!.work.title); assertEquals("12", s.item(a)!!.work.volume); s.undo(again); assertEquals("MINE", s.item(a)!!.work.title); assertEquals("12", s.item(a)!!.work.volume)
        // the very field: it stays, and it is said
        s.keepCsl(a, s.item(a)!!.csl + ("title" to "THE LAPTOP'S"), now); assertTrue(s.undo(c).nothing); assertEquals(1, s.undoLeft); assertEquals("THE LAPTOP'S", s.item(a)!!.work.title)
        // what is arranged about it: the tag goes, the note that came since stays
        val t = s.arrange { x -> x.with(a, x.of(a).copy(tags = listOf(Tag("wet")))) }; s.keepNote(a, Note("", ""), "SINCE", now); s.undo(t); assertEquals(0, s.undoLeft); assertTrue(s.about(a).tags.isEmpty()); assertEquals(listOf("SINCE"), s.about(a).notes.map { it.text })
        // and on the work it was made one with since
        val u = s.arrange { x -> x.with(w[1], x.of(w[1]).copy(tags = listOf(Tag("dry")))) }; s.merge(a, listOf(w[1]), now); assertTrue(s.about(a).tagged("dry")); s.undo(u); assertFalse(s.about(a).tagged("dry"))
    }

    // ── 8: a key says nothing of whose file it is ────────────────────────

    @Test fun aFileThatSaysOtherwiseUnderMyKeyIsAskedAndTakesNoPlace() {
        val s = shelf(); val mine = bib("okafor2019", "Tidal memory in estuarine sediments", "Okafor, Jane A. and Berg, Ada and Lee, Bo", more = ", publisher={Hull Press}, address={Hull}, journal={J of Mud}, volume={3}"); s.g("mine.bib", mine); val id = s.all().single().id; val was = s.item(id)!!.csl
        val b = s.g("theirs.bib", bib("okafor2019", "TIDAL MEMORY IN ESTUARINE SEDIMENTS", "Okafor, Jane A. and Berg, A. and Moreau, I.", more = ", publisher={Quay Books}, address={Leeds}, journal={J of Mud}, volume={3}, doi={10.5555/t}"))
        assertEquals(b.words(), 1, s.size); assertEquals("what it adds is added, and nothing is replaced", was + ("DOI" to "10.5555/t"), s.item(id)!!.csl); assertFalse(b.asks.single().lines.any { "TIDAL" in it }); assertTrue(b.asks.single().lines.toString(), b.asks.single().lines.any { "Hull Press" in it && "Quay Books" in it })
        // the same file again asks nothing more; after a restart the question is there still, once
        assertNull(s.g("theirs.bib", bib("okafor2019", "TIDAL MEMORY IN ESTUARINE SEDIMENTS", "Okafor, Jane A. and Berg, A. and Moreau, I.", more = ", publisher={Quay Books}, address={Leeds}, journal={J of Mud}, volume={3}, doi={10.5555/t}")).change); assertEquals(1, s.questions().size)
        val yes = s.answer(s.questions(), true, now); assertEquals("Quay Books", s.item(id)!!.work.publisher); assertTrue(s.questions().isEmpty()); s.undo(yes); assertEquals("Hull Press", s.item(id)!!.work.publisher); assertEquals(1, s.questions().size)
        val no = s.answer(s.questions(), false, now); assertTrue(s.questions().isEmpty()); assertFalse(no.nothing); s.undo(no); assertEquals(1, s.questions().size)
        // an entry with the item's own address is that item, by whoever sends it
        val z = shelf(); val item = mapOf<String, Any?>("id" to "http://zotero.org/users/1/items/AAAA2222", "type" to "book", "title" to "Ledgers", "publisher" to "Hull Press"); z.bringIn(listOf(item), now); z.bringIn(listOf(item + ("publisher" to "Quay Books")), now); assertEquals("Quay Books", z.all().single().work.publisher)
    }

    // ── 5: signs that mean something ─────────────────────────────────────

    @Test fun titlesThatDifferByASignAreNeverCertainlyOne() {
        val pairs = listOf("Programming in C" to "Programming in C++", "Programming in C++" to "Programming in C#", "Counting CD4+ cells" to "Counting CD4- cells", "A loss of 5% a year" to "A loss of 5‰ a year", "Drift at −5 degrees" to "Drift at 5 degrees", "Counting to 10² gulls" to "Counting to 102 gulls", "On x<sub>1</sub> and mud" to "On x<sup>1</sup> and mud", "Report 3 of the shore" to "Report 4 of the shore")
        for ((x, y) in pairs) { fun one(t: String, id: String) = csl("article-journal", t, "Berg, Ada") + ("id" to id)
            val s = shelf(); s.bringIn(listOf(one(x, "a")), now); val was = s.all().single().csl; s.bringIn(listOf(one(y, "a")), now); assertEquals("$x, $y: two files, one key", 2, s.size); assertEquals(was, s.item(s.all().first { it.csl["title"] == x }.id)!!.csl)
            val g = Doubles.groups(listOf(one(x, "a"), one(y, "b")).map { Placed(it, CslJson.sourced(listOf(it)).first().first, About()) }); assertTrue("$x, $y: never by Merge all", g.none { it.sure })
            assertFalse(Works.same(CslJson.sourced(listOf(one(x, "a"))).first().first, CslJson.sourced(listOf(one(y, "a"))).first().first) && Same.signs(x) != Same.signs(y)) }
        // what is only written otherwise is one still
        for ((x, y) in listOf("The made-up shore: a pre- and post-war history" to "The Made-Up Shore – a pre- and post-war history", "Mud, salt & gulls" to "Mud, Salt, and Gulls", "C++ for shores" to "C＋＋ for shores", "Tides (1990-2000)" to "Tides (1990–2000)", "“Mud” – a study" to "\"Mud\": a study"))
            if (Names.fold(x) == Names.fold(y)) assertEquals("$x | $y", Same.Is.SAME, Same.judge(Same.Side(csl("article-journal", x, "Berg, Ada")), Same.Side(csl("article-journal", y, "Berg, Ada"))))
        // a chemist's title that lost its lowered figure on the way is one where the DOI says so, and is asked about where nothing does
        fun h2o(t: String, doi: String) = Same.Side(csl("article-journal", t, "Berg, Ada", if (doi.isEmpty()) emptyMap() else mapOf("DOI" to doi)))
        assertEquals(Same.Is.SAME, Same.judge(h2o("H<sub>2</sub>O and mud", "10.5555/h"), h2o("H2O and mud", "10.5555/h"))); assertEquals(Same.Is.MAYBE, Same.judge(h2o("H<sub>2</sub>O and mud", ""), h2o("H2O and mud", "")))
    }

    // ── 6: a group holds only what may be every other in it ──────────────

    @Test fun volumesKnownToDifferNeverStandInOneGroup() {
        val s = shelf(); s.bringIn((1..3).map { csl("book", "History of the made-up coast", "Berg, Ada", mapOf("volume" to "$it", "id" to "v$it")) } + (csl("book", "History of the made-up coast", "Berg, Ada") + ("id" to "all")), now); assertEquals(4, s.size)
        val g = Doubles.groups(s.placed(), s.arrangement.apart, s.askedPairs()); assertEquals("the one without a volume with each of the others", 3, g.size)
        for (x in g) { assertFalse(x.sure); assertEquals(2, x.works.size); assertTrue(x.works.map { it.work.volume }.filter { it.isNotEmpty() }.distinct().size == 1) }
        for (seed in 1..40) { val r = java.util.Random(seed.toLong()); val l = (0 until 12).map { n -> csl("book", listOf("History of the made-up coast", "History of the made-up coasts")[r.nextInt(2)], listOf("Berg, Ada", "Berg, A.", "Berg, Bo")[r.nextInt(3)], listOfNotNull(if (r.nextBoolean()) "volume" to "${r.nextInt(3)}" else null, if (r.nextBoolean()) "edition" to "${r.nextInt(2)}" else null).toMap(), 2018 + r.nextInt(2)) + ("id" to "w$n") }.map { Placed(it, CslJson.sourced(listOf(it)).first().first, About()) }
            val sides = l.associate { it.id to Same.Side(it.csl, it.work) }; val shown = HashSet<Set<String>>()
            for (x in Doubles.groups(l)) for (p in x.works) for (q in x.works) if (p.id < q.id) { shown += setOf(p.id, q.id); val j = Same.judge(sides.getValue(p.id), sides.getValue(q.id)); assertTrue("seed $seed", j != Same.Is.TWO && (!x.sure || j == Same.Is.SAME)) }
            for (p in l) for (q in l) if (p.id < q.id && Same.judge(sides.getValue(p.id), sides.getValue(q.id)) != Same.Is.TWO) assertTrue("seed $seed: every likely pair is shown", setOf(p.id, q.id) in shown) }
    }

    // ── 7: every question is there until it is answered ──────────────────

    @Test fun everyQuestionIsStillThereAfterARestartWithTheSameCount() {
        val dir = tmp.newFolder(); val s = shelf(dir); fun file(y: Int) = (1..300).joinToString("") { bib("k$it", "On the made-up drift of shore number $it", "Author$it, Ada", year = y) }
        s.g("a.bib", file(2009)); val b = s.g("a.bib", file(2019)); assertEquals(600, s.size); assertEquals(b.words(), 300, b.asks.size)
        for (x in listOf(s, shelf(dir))) assertEquals(300, x.questions().size)
        // likely ones without a key, each in a group, also where hundreds share a beginning
        val t = shelf(); t.g("a.ris", (1..260).joinToString("") { "TY  - JOUR\nAU  - Berg, Ada\nTI  - The made-up drift of the long shore, station ${"abcdefghijklmnopqrstuvwxyz"[it % 26]}${"abcdefghijklmnopqrstuvwxyz"[it / 26]}\nPY  - 2019\nVL  - 3\nER  - \n" }); val n = t.size
        val c = t.g("b.ris", "TY  - JOUR\nAU  - Berg, Ada\nTI  - The made-up drift of the long shore, station bb\nPY  - 2019\nVL  - 4\nER  - \n"); if (c.maybe > 0) { assertEquals(n + 1, t.size); val fresh = t.all().maxByOrNull { it.work.volume }!!.id; assertTrue(Doubles.groups(t.placed(), t.arrangement.apart, t.askedPairs()).any { g -> g.works.any { it.id == fresh } }) }
        // answered, it is gone for good
        val u = shelf(dir); u.answer(u.questions().take(100), false, now); u.answer(u.questions().take(100), true, now); assertEquals(100, shelf(dir).questions().size); assertEquals(500, u.size)
    }

    // ── 10: one work cited before and after its title was corrected ──────

    @Test fun aCorrectedTitleIsNoSecondWork() {
        for (plain in listOf(false, true)) { val s = shelf(); s.g("a.bib", bib("berg", "Tidal memry of the made-up coast")); val id = s.all().single().id
            fun lib(): ReferenceLibrary = if (plain) ListLibrary.of("x.bib", bib("berg", s.item(id)!!.work.title)) else s.library()
            fun cite() = lib().let { l -> LiveItem.of(l.works().single(), l) }
            val a = cite(); s.keep(id, s.item(id)!!.work.copy(title = "Tidal memory of the made-up coast"), now); val b = cite()
            for (h in hands) { val p = LiveStyle.plan(listOf(cited(a), cited(b)), h, library = lib())
                // (from a plain file there is only the key to go by, and a key is a file's name for a work and nobody else's: the two stay two, and it is said. The eighth walk, 3c)
                if (plain) { assertEquals("${h.label} $plain", 2, p.lines.size); assertTrue(p.said.toString(), p.said.any { "same key" in it }); continue }
                assertEquals("${h.label} $plain", 1, p.lines.size); assertEquals(p.out[0].text, p.out[1].text); assertFalse(p.out[0].text!!, "a)" in p.out[0].text!!) } }
        // two people's files that share a key and nothing else are two
        val l1 = ListLibrary.of("x.bib", bib("berg", "Tidal memory of the made-up coast")); val l2 = ListLibrary.of("y.bib", bib("berg", "Counting gulls by ear"))
        assertEquals(2, LiveStyle.plan(listOf(cited(LiveItem.of(l1.works()[0], l1)), cited(LiveItem.of(l2.works()[0], l2))), Style.APA7).lines.size)
    }

    // ── 9: words typed by hand in a citation are the person's ───────────

    @Test fun wordsTypedInACitationAreKeptThroughEveryRestyle() {
        val a = cited(item(csl("article-journal", "Mud and memory", "Berg, Ada")), "(Berg, 2019a)"); val b = cited(item(csl("article-journal", "Another shore", "Berg, Ada")), "(Berg, 2019b)"); val codes = listOf(a, b).map { LiveField.code(it).trim() }; val r = EditorRules(styles = { styles }) { ListLibrary(emptyList()) to emptyList() }
        fun again(vararg more: Pair<String, Any?>) = r.answer(mapOf("op" to "restyle", "style" to "APA7", "codes" to codes) + more).let { x -> assertEquals(x.toString(), true, x["ok"]); (x["fields"] as List<*>).map { (it as Map<*, *>)["same"] to it["shown"] } to (x["left"] as List<*>).map { it.toString() } }
        val (all, none) = again("now" to listOf("(Berg, 2019a)", "(Berg,\u00a02019b)")); assertEquals(listOf("(Berg, 2019b)", "(Berg, 2019a)"), all.map { it.second }); assertTrue(none.isEmpty())
        for (how in listOf(arrayOf<Pair<String, Any?>>("now" to listOf("(Berg, 2019a, my own words)", "(Berg, 2019b)")), arrayOf("md" to "Mud stays (Berg, 2019a, my own words)\\. Maps lie (Berg, 2019b)\\."))) { val (f, left) = again(*how); assertEquals(true, f[0].first); assertEquals("(Berg, 2019a)", f[1].second); assertTrue(left.toString(), "changed by hand" in left.single()) }
        // what cannot be seen is not taken for changed: a part of the document, a citation in a footnote
        assertTrue(again("md" to "Mud", "cut" to true).second.isEmpty())
    }

    @Test fun euofficeOffersEveryChapterOfZoterosThoughOneOfThemIsInTheLibrary() {
        val (a, b) = alike[0].second; val dir = tmp.newFolder(); shelf(dir).bringIn(listOf(a + ("id" to "http://zotero.org/users/1/items/AAAA2222")), now)
        val answer = listOf("AAAA2222" to a, "BBBB2222" to b).joinToString(",", "[", "]") { (k, c) -> Json.line(mapOf("key" to k, "version" to 3.0, "library" to mapOf("type" to "user", "id" to 1.0), "csljson" to (c + ("id" to "http://zotero.org/users/1/items/$k")))) }
        val desk = EditorDesk(dir, zotero = { ZoteroAnswer(200, answer, 2) }); val r = desk.answer(mapOf("op" to "search", "zotero" to true, "q" to "")); assertEquals(r.toString(), 2.0, (r["total"] as Number).toDouble(), 0.0)
    }

    // ── 13: lists as they are written in French, German and Japanese ────

    @Test fun listsInFrenchGermanAndJapaneseAreReadForWhatTheySay() {
        fun read(line: String) = RefList.parse(line).work
        val wrong = ArrayList<String>()
        fun is1(line: String, who: String, year: Int?, title: String, container: String = "", publisher: String = "", volume: String = "", pages: String = "") { val w = read(line)
            val got = listOf(w.authors.joinToString("; ") { if (it.given.isEmpty()) it.family else "${it.family}, ${it.given}" }, w.year, w.title, w.container, w.publisher, w.volume, w.pages); if (got != listOf(who, year, title, container, publisher, volume, pages)) wrong += "$line\n     read $got" }
        is1("Martin, P. et Bernard, L. (dir.) (2012). Estuaires imaginaires. Presses de l’Estuaire.", "Martin, P.; Bernard, L.", 2012, "Estuaires imaginaires", publisher = "Presses de l’Estuaire")
        is1("Durand, C. (s. d.). La mer inventée. Éditions du Quai.", "Durand, C.", null, "La mer inventée", publisher = "Éditions du Quai")
        is1("Lefèvre, A., Petit, J. et Roux, M. (dirs.). (2018). Vases et vasières. Rennes : Presses du Large.".replace(" :", ":"), "Lefèvre, A.; Petit, J.; Roux, M.", 2018, "Vases et vasières", publisher = "Presses du Large")
        is1("Blanc, S. (2015). « Le sel et la mémoire ». Annales du littoral, n° 4, p. 12-30.", "Blanc, S.", 2015, "Le sel et la mémoire", container = "Annales du littoral", pages = "12–30")
        is1("Girard, E. (2014). Le banc. In P. Martin (dir.), Estuaires imaginaires (pp. 12-34). Presses de l’Estuaire.", "Girard, E.", 2014, "Le banc", container = "Estuaires imaginaires", publisher = "Presses de l’Estuaire", pages = "12–34")
        is1("Weber, A. u. Kern, B. (2011). Schlick und Gedächtnis. Hafen Verlag.", "Weber, A.; Kern, B.", 2011, "Schlick und Gedächtnis", publisher = "Hafen Verlag")
        is1("Weber, A. (Hrsg.): Die erfundene Küste. Hamburg: Hafen Verlag, 2013.", "Weber, A.", 2013, "Die erfundene Küste", publisher = "Hafen Verlag")
        is1("Kern, Bernd/Weber, Anna (Hg.) (2017): Wattgeschichten. Kiel: Hafen Verlag.", "Kern, Bernd; Weber, Anna", 2017, "Wattgeschichten", publisher = "Hafen Verlag")
        is1("Vogel, M. (o. J.). Das stille Watt. Hafen Verlag.", "Vogel, M.", null, "Das stille Watt", publisher = "Hafen Verlag")
        is1("Schulz, T. (2010): Salz im Wind. In: Zeitschrift für Küsten, Jg. 12, H. 3, S. 45-67.", "Schulz, T.", 2010, "Salz im Wind", container = "Zeitschrift für Küsten", volume = "12", pages = "45–67")
        is1("Braun, K. (2009). Der Priel. In: A. Weber (Hrsg.): Die erfundene Küste. Hamburg: Hafen Verlag, S. 12-34.", "Braun, K.", 2009, "Der Priel", container = "Die erfundene Küste", publisher = "Hafen Verlag", pages = "12–34")
        is1("森 彩 (2019). 干潟の記憶. 海岸研究, 12(3), 45-67.", "森, 彩", 2019, "干潟の記憶", container = "海岸研究", volume = "12", pages = "45–67")
        is1("森, 彩 (2019). 干潟の記憶. 海岸研究.", "森, 彩", 2019, "干潟の記憶", container = "海岸研究")
        is1("森彩・田中弘（2018）「遅い書庫」『記録学雑誌』第5巻第2号，pp. 10-22．", "森彩; 田中弘", 2018, "遅い書庫", container = "記録学雑誌", volume = "5", pages = "10–22")
        is1("田中 弘 編 (2015). 岸辺の地図. 東京: 港出版.", "田中, 弘", 2015, "岸辺の地図", publisher = "港出版")
        is1("佐藤 花子, 鈴木 一郎 (2020). 塩と潮. 沿岸学会誌, 8, 101-115.", "佐藤, 花子; 鈴木, 一郎", 2020, "塩と潮", container = "沿岸学会誌", volume = "8", pages = "101–115")
        assertEquals("the editor of a chapter's book", "Martin", read("Girard, E. (2014). Le banc. In P. Martin (dir.), Estuaires imaginaires (pp. 12-34). Presses de l’Estuaire.").editors.single().family)
        // and English ones as before
        is1("Novak, E. (Ed.). (2016). The made-up shore. Quay Books.", "Novak, E.", 2016, "The made-up shore", publisher = "Quay Books"); is1("Eddy, M. (2016). Editing the shore. Quay Books.", "Eddy, M.", 2016, "Editing the shore", publisher = "Quay Books")
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }
}
