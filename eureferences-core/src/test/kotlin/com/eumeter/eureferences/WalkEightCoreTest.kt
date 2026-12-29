package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** THE EIGHTH WALK OF 2026-12-27, KEPT, by its findings' numbers (1, 4 and 5 are in [FirstMeetingTest], 2 in [HandWordsTest]). Every work, name and address here is made up. */
class WalkEightCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-27T10:00:00Z"
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.parentFile.mkdirs(); f.writeText(t) }
    private fun Shelf.g(name: String, text: String) = bringIn(Shelf.gathered(name, text), now)
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "", kind: String = "article") = "@$kind{$key, title={$title}, author={$who}, year=$year$more}\n"
    private fun csl(title: String, who: String = "Berg, Ada", year: Int = 2019, id: String = "", type: String = "article-journal", more: Map<String, Any?> = emptyMap()) = linkedMapOf<String, Any?>("type" to type, "title" to title, "author" to listOf(mapOf("family" to who.substringBefore(","), "given" to who.substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble())))).also { if (id.isNotEmpty()) it["id"] = id } + more
    private fun z(n: Int) = "http://zotero.org/users/1/items/ABCD${2222 + n}"
    private fun cited(shown: String, vararg i: LiveItem) = LiveCitation.of(i.toList(), Styled(shown))
    private fun LiveItem.with(vararg more: Pair<String, Any?>) = LiveItem(json + more)

    // ── 4, 5: what a thing is comes from what its source says it is ─────────────────────────

    private var clock = 1_800_000_000_000L
    private inner class Dev(val name: String, val home: File = tmp.newFolder()) {
        val carry = File(home, "carry"); val s = shelf(home); val sync = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { now }, { clock })
        fun own() = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty()
    }
    private fun settle(vararg d: Dev) = repeat(4) { for (a in d) for (b in d) if (a !== b) for (f in a.own()) File(b.carry, "log").apply { mkdirs() }.let { f.copyTo(File(it, f.name), overwrite = true) }; for (x in d) { clock += 1000; x.sync.step() } }
    /** A made-up Zotero as it is read whole: two collections called "Reading" side by side, a work in each, and one under "Coast". */
    private fun zotero() = Gathered(listOf(Gathered.One(csl("Mud and memory", id = z(1)), folders = listOf("zotero/AAAA1111")), Gathered.One(csl("Another shore", "Lee, Bo", id = z(2)), folders = listOf("zotero/BBBB2222")), Gathered.One(csl("The third tide", "Moreau, Ines", id = z(3)), folders = listOf("zotero/CCCC3333"))),
        listOf(Gathered.Holder("zotero/AAAA1111", "Reading"), Gathered.Holder("zotero/BBBB2222", "Reading"), Gathered.Holder("zotero/CCCC3333", "Coast")), whole = true, covers = setOf("http://zotero.org/users/1/items/"))
    private fun inFolders(s: Shelf) = s.arrangement.let { a -> a.folders.filter { it.find == null }.map { f -> a.path(f.id).joinToString("/") + ": " + s.all().filter { f.id in a.of(it.id).folders }.map { it.work.title }.sorted() }.sorted() }

    @Test fun twoOfZoterosCollectionsWithOneNameAreTwoFoldersAloneAndTogether() {
        val want = listOf("Coast: [The third tide]", "Reading: [Another shore]", "Reading: [Mud and memory]")
        val a = Dev("Desk"); a.s.bringIn(zotero(), now); assertEquals(want, inFolders(a.s)); a.s.bringIn(zotero(), now); assertEquals("read again", want, inFolders(a.s))
        val b = Dev("Laptop"); b.s.bringIn(zotero(), now); settle(a, b); assertEquals(want, inFolders(a.s)); assertEquals(want, inFolders(b.s))
        a.s.bringIn(zotero(), now); b.s.bringIn(zotero(), now); settle(a, b); assertEquals("read again after the meeting", want, inFolders(a.s)); assertEquals(want, inFolders(b.s))
    }

    @Test fun aSavedSearchInsideAFolderBothDevicesHadFindsTheSameAfterTheyMeet() {
        fun found(s: Shelf) = s.arrangement.let { a -> a.folders.filter { it.find != null }.associate { f -> f.name to Placed.test(f, a, false).let { t -> s.all().filter { t(Placed(it.csl, it.work, a.of(it.id))) }.map { it.work.title }.sorted() } } }
        // ("made": a folder the person made on each device, which no source names: the two are one by where they stand, and the search asks in the one that stays)
        for (source in listOf("zotero", "file", "made")) for (both in listOf(false, true)) {
            val a = Dev("Desk"); val b = Dev("Laptop")
            val groups = if (source == "made") "" else ", groups={Coast}"
            for (d in listOf(a, b)) if (source == "zotero") d.s.bringIn(zotero(), now) else d.s.g("lib.bib", bib("k1", "Mud and memory", more = groups) + bib("k2", "Another shore", "Lee, Bo", more = groups) + bib("k3", "The third tide", "Moreau, Ines"))
            if (source == "made") for (d in listOf(a, b)) { val f = d.s.newFolder("Coast").first.id; for (i in d.s.all()) if (i.work.title != "The third tide") d.s.arrange { x -> x.with(i.id, x.of(i.id).copy(folders = listOf(f))) } }
            fun search(d: Dev, name: String) { val coast = d.s.arrangement.folders.single { it.name == "Coast" }.id; d.s.newFolder(name, coast, Find(folder = coast)) }
            search(a, "All of the coast"); if (both) search(b, "The coast, from the laptop")
            val before = found(a.s).getValue("All of the coast"); assertTrue("$source: $before", before.isNotEmpty())
            // (the folders the person made meet one after the other: the laptop begins when the desk's lines are there, and its own "Coast" is the desk's)
            if (source == "made") { clock += 1000; a.sync.step(); for (f in a.own()) File(b.carry, "log").apply { mkdirs() }.let { f.copyTo(File(it, f.name), overwrite = true) } }
            settle(a, b)
            for (d in listOf(a, b)) { assertEquals("$source, on ${d.name}: the search finds what it found", before, found(d.s)["All of the coast"]); if (both) assertEquals(before, found(d.s)["The coast, from the laptop"])
                assertEquals("$source, on ${d.name}: one Coast", 1, d.s.arrangement.folders.count { it.name == "Coast" }) }
        }
    }

    // ── 1: what was done before the first sharing holds, as it was found (the generated cases are in FirstMeetingTest) ──

    /** [how] 0: both begin at once, neither knowing of the other. 1: Desk first. 2: Laptop first. */
    private fun meet(a: Dev, b: Dev, how: Int) { when (how) { 0 -> { a.sync.step(); b.sync.step() }; 1 -> a.sync.step(); else -> b.sync.step() }; settle(a, b) }
    private fun titles(s: Shelf) = s.all().map { it.work.title + " " + it.work.year }.sorted()

    @Test fun whatWasDoneOnOneDeviceBeforeTheFirstSharingHoldsOnBoth() {
        val file = bib("k1", "Mud and memory", year = 2009, more = ", keywords={red}, groups={Coast}") + bib("k2", "Another shore", "Lee, Bo") + bib("k3", "The third tide", "Moreau, Ines")
        for (how in 0..2) {
            // two works of a file merged
            run { val a = Dev("Desk"); val b = Dev("Laptop"); a.s.g("lib.bib", file); b.s.g("lib.bib", file)
                val ids = a.s.all().associate { it.work.title to it.id }
                a.s.merge(ids.getValue("Mud and memory"), listOf(ids.getValue("Another shore")), now); val want = titles(a.s); assertEquals(2, want.size)
                meet(a, b, how); assertEquals("merged, order $how, on Desk", want, titles(a.s)); assertEquals("merged, order $how, on Laptop", want, titles(b.s)) }
            // an entry put right through its question
            run { val a = Dev("Desk"); val b = Dev("Laptop"); a.s.g("lib.bib", file); b.s.g("lib.bib", file)
                a.s.g("lib.bib", file.replace("year=2009", "year=2019")); a.s.questions().let { q -> if (q.isNotEmpty()) a.s.answer(q, true, now) }; val want = titles(a.s); assertTrue(want.toString(), "Mud and memory 2019" in want && want.size == 3)
                meet(a, b, how); assertEquals("put right, order $how, on Desk", want, titles(a.s)); assertEquals("put right, order $how, on Laptop", want, titles(b.s)) }
            // a tag and a folder taken off
            run { val a = Dev("Desk"); val b = Dev("Laptop"); a.s.g("lib.bib", file); b.s.g("lib.bib", file)
                val id = a.s.all().single { it.work.title == "Mud and memory" }.id; assertTrue(a.s.arrangement.of(id).let { it.tags.isNotEmpty() && it.folders.isNotEmpty() })
                a.s.arrange { x -> x.with(id, x.of(id).copy(tags = emptyList(), folders = emptyList())) }
                meet(a, b, how); for (d in listOf(a, b)) { val w = d.s.all().single { it.work.title == "Mud and memory" }; val x = d.s.arrangement.of(w.id); assertTrue("taken off, order $how, on ${d.name}: ${x.tags} ${x.folders}", x.tags.isEmpty() && x.folders.isEmpty()) } }
            // a note of Zotero's changed
            run { val a = Dev("Desk"); val b = Dev("Laptop")
                val zot = Gathered(listOf(Gathered.One(csl("Mud and memory", id = z(1)), notes = listOf(Note("", "As Zotero has it", from = "zotero/NNNN1111")))), whole = true, covers = setOf("http://zotero.org/users/1/items/"))
                a.s.bringIn(zot, now); b.s.bringIn(zot, now); val id = a.s.all().single().id; a.s.keepNote(id, a.s.arrangement.of(id).notes.single(), "As I have it now", now)
                meet(a, b, how); for (d in listOf(a, b)) assertEquals("a note changed, order $how, on ${d.name}", listOf("As I have it now"), d.s.arrangement.of(d.s.all().single().id).notes.map { it.text }) }
        }
    }

    // ── 3a: two works in one citation, then made one ─────────────────────────────

    @Test fun twoWorksOfOneCitationMadeOneAreWrittenOnceAndComeBack() {
        val s = shelf(); s.bringIn(listOf(csl("Mud and memory", id = z(1)), csl("Another shore", id = z(2)), csl("The third tide", "Moreau, Ines", id = z(3))), now)
        fun cite(n: Int) = s.library().let { l -> LiveItem.of(l.at(z(n))!!, l) }
        val doc = listOf(cited("x", cite(1), cite(2).with("locator" to "4", "label" to "page")), cited("x", cite(2), cite(1)), cited("x", cite(1).with("locator" to "4"), cite(2).with("locator" to "9")), cited("x", cite(1).with("prefix" to "see"), cite(2), cite(3)))
        val styles = Styles(StyleFolder(null))
        for (style in listOf<Hand>(Style.APA7, Style.IEEE, styles.hand("apa"), styles.hand("ieee"))) {
            val before = LiveStyle.plan(doc, style, library = s.library()).out.map { it.text!! }
            val c = s.merge(z(1), listOf(z(2)), now); val p = LiveStyle.plan(doc, style, library = s.library()); val t = p.out.map { it.text!! }
            assertEquals("$style: $t", 1, Regex("Berg").findAll(t[0]).count() + Regex("\\[1").findAll(t[0]).count()); assertTrue(t[0], "4" in t[0])
            assertEquals("$style: $t", 1, Regex("Berg").findAll(t[1]).count() + Regex("\\[1").findAll(t[1]).count())
            assertTrue("two pages of one work stay two: ${t[2]}", "4" in t[2] && "9" in t[2])
            assertTrue("the one with words stays: ${t[3]}", "see" in t[3] && "Moreau" in t[3] + p.lines.joinToString { it.text })
            assertEquals(2, p.lines.size)
            // every field keeps what it had, and reads as before once the two are parted again
            val written = p.out.map { it.citation!! }; assertEquals(doc.map { d -> d.items.size }, written.map { it.items.size }); s.undo(c)
            assertEquals(before, LiveStyle.plan(written, style, library = s.library()).out.map { it.text!! })
        }
    }

    // ── 3c: a key is not an address ──────────────────────────────────────

    @Test fun aCoAuthorsCitationUnderAKeyOfMineIsNotRewrittenAsMine() {
        // theirs: a plain file, where "berg2019" is "Mud in Gent"; mine has "Mud in Kent" under the same key, in a file and in a library of our own
        val theirs = ListLibrary.of("theirs.bib", bib("berg2019", "Mud in Gent")); val doc = listOf(cited("(Berg, 2019)", LiveItem.of(theirs.works().single(), theirs)))
        assertTrue(doc[0].items[0].uris.toString(), doc[0].items[0].uris.any { "/keys/" in it })
        val s = shelf(); s.g("mine.bib", bib("berg2019", "Mud in Kent"))
        for ((name, mine) in listOf("a file" to ListLibrary.of("mine.bib", bib("berg2019", "Mud in Kent")), "a library" to s.library())) {
            val p = LiveStyle.plan(doc, Style.APA7, library = mine); assertTrue("$name: ${p.lines[0].text}", "Mud in Gent" in p.lines[0].text); assertEquals("Mud in Gent", p.out[0].citation!!.items[0].work!!.title)
            assertEquals("$name: ${p.said}", 1, p.said.size); assertTrue(p.said[0], "same key" in p.said[0] && "Mud in Gent" in p.said[0] && "Mud in Kent" in p.said[0])
            // and their two citations and mine are two works in one document, not one
            val both = doc + cited("(Berg, 2019)", LiveItem.of(mine.works().single(), mine)); assertEquals(name, 2, LiveStyle.plan(both, Style.APA7, library = mine).lines.size)
        }
        // the same work, to the letter, is mine: nothing is said
        val same = ListLibrary.of("mine.bib", bib("berg2019", "Mud in Gent")); assertTrue(LiveStyle.plan(doc, Style.APA7, library = same).said.isEmpty())
    }

    @Test fun myOwnCitationFollowsMyLibraryThroughTheCoatsItWore() {
        // cited from my file; the file then became a library of our own, and the title was put right there: the library remembers the entry it was given
        val file = bib("berg2019", "Mud in Gent"); val old = ListLibrary.of("mine.bib", file); val doc = listOf(cited("(Berg, 2019)", LiveItem.of(old.works().single(), old)))
        val s = shelf(); s.g("mine.bib", file); val id = s.all().single().id; s.keep(id, s.item(id)!!.work.copy(title = "Mud in Ghent"), now)
        val p = LiveStyle.plan(doc, Style.APA7, library = s.library()); assertTrue(p.lines[0].text + p.said, "Mud in Ghent" in p.lines[0].text)
        assertEquals(listOf("1 citation of “Mud in Gent” says what your library says now: “Mud in Ghent” (title changed there)."), p.said)
    }

    // ── 3b: a line of the list changed by hand is asked about first ───────────────────

    private fun word(body: String): WordFile = WordFile.read(packed(body))
    private fun packed(body: String): ByteArray { val out = java.io.ByteArrayOutputStream(); java.util.zip.ZipOutputStream(out).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>", "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
        "word/document.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$body<w:sectPr/></w:body></w:document>")) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }; return out.toByteArray() }
    private fun docx(vararg c: LiveCitation): WordFile {
        fun f(code: String, shown: String) = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>${Xml.escaped(shown)}</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
        return word(c.joinToString("") { "<w:p>${f(LiveField.code(it), it.plain)}</w:p>" } + "<w:p>${f(LiveField.bibliographyCode(), "Berg")}</w:p>")
    }
    /** The same document with [old] typed over as [new] in its text, as a person does in Word. */
    private fun WordFile.typed(old: String, new: String): WordFile { val x = body.xml.substringAfter("<w:body>").substringBefore("<w:sectPr/>"); val at = x.lastIndexOf(old); assertTrue(old, at >= 0); return word(x.substring(0, at) + new + x.substring(at + old.length)) }

    @Test fun aLineOfTheListChangedByHandIsAskedAboutBeforeTheListIsWrittenAgain() {
        val a = LiveItem(mapOf("id" to 1.0, "uris" to listOf(z(1)), "itemData" to csl("Mud and memory"))); val b = LiveItem(mapOf("id" to 2.0, "uris" to listOf(z(2)), "itemData" to csl("Another shore", "Lee, Bo")))
        val styles = Styles(StyleFolder(null))
        for (style in listOf<Hand>(Style.APA7, styles.hand("apa"))) for (other in listOf<Hand>(Style.IEEE, styles.hand("ieee"))) {
            // a list Zotero wrote says nothing of what it was written as: it is written, as before, and from then on it says
            val first = docx(cited("x", a), cited("x", b)).restyled(style); assertTrue(first.done.toString(), first.done.any { "reference list written" in it }); assertTrue(first.left.toString(), first.left.isEmpty())
            // untouched: written again in another style, and again in the first
            val again = first.file.restyled(other); assertTrue(again.left.toString(), again.left.isEmpty()); assertTrue(again.done.toString(), again.done.any { "reference list written" in it })
            assertTrue(again.file.restyled(style).left.isEmpty())
            // a word typed into one line: the list is left, the line is named, the citations are written all the same
            val hand = first.file.typed("Mud and memory", "Mud and memory, which I read twice"); val left = hand.restyled(other)
            assertEquals(left.left.toString(), 1, left.left.size); assertTrue(left.left[0], left.left[0].startsWith("The list has a line changed by hand") && "which I read twice" in left.left[0])
            assertTrue(left.done.toString(), left.done.any { "citations written" in it } && left.done.none { "reference list written" in it }); assertTrue("which I read twice" in left.file.body.xml)
            // a line of the person's own beside the others is theirs too
            val more = first.file.typed("Another shore", "Another shore</w:t></w:r></w:p><w:p><w:r><w:t>Okoro, C. (2020). A work I added myself.")
            if ("A work I added myself" in more.restyled(other).file.body.xml) { /* inside the field: named */ assertTrue(more.restyled(other).left.any { "changed by hand" in it }) }
            // when the person says so, it is written, and says what it is written as from then on
            val over = hand.restyled(other, listOver = true); assertTrue(over.left.toString(), over.left.isEmpty()); assertFalse("which I read twice" in over.file.body.xml); assertTrue(over.file.restyled(style).left.isEmpty())
        }
        // the same through the editors' rules: the list's code and what it reads as now come from the editor
        val r = EditorRules { ListLibrary(emptyList()) to emptyList() }; val codes = listOf(cited("x", a), cited("x", b)).map { LiveField.code(it).trim() }
        fun ask(vararg more: Pair<String, Any?>) = r.answer(mapOf("op" to "restyle", "style" to "APA7", "codes" to codes) + more).also { assertEquals(it.toString(), true, it["ok"]) }["list"] as Map<*, *>
        val wrote = ask(); val code = wrote["code"].toString(); val plain = wrote["plain"].toString(); assertEquals(false, wrote["keep"]); assertEquals(2, LiveField.listWrote(code)!!.size)
        assertEquals("Zotero's own three settings stand as they were", LiveField.bibliographyCode().trim().substringBefore("}"), code.substringBefore(",\"eureferences\""))
        assertEquals(false, ask("listCode" to code, "listNow" to plain.replace("\n", "\r"))["keep"]); assertEquals(false, ask("listCode" to LiveField.bibliographyCode(), "listNow" to "anything at all")["keep"])
        val typed = ask("listCode" to code, "listNow" to plain.replace("Mud and memory", "Mud and memory, which I read twice")); assertEquals(true, typed["keep"]); assertEquals(1, (typed["byHand"] as List<*>).size)
        assertEquals(false, ask("listCode" to code, "listNow" to plain.replace("Mud and memory", "Mud and memory, which I read twice"), "listOver" to true)["keep"])
    }

    // ── 7: pasted lists in French, German and Japanese ────────────────────────────

    @Test fun whatStandsInBracketsAfterATitleIsNoPartOfItAndTheFrenchFormIsRead() {
        fun read(l: String) = RefList.parse(l).work
        fun said(w: Work) = listOf(w.type, w.authors.joinToString("; ") { it.family + ", " + it.given }, w.year, w.title, w.edition, w.volume, w.place, w.publisher).joinToString(" | ")
        assertEquals("book | Durand, C. | 2019 | La mer inventée | 2 | 3 |  | Éditions du Rivage", said(read("Durand, C. (2019). La mer inventée (2e éd., vol. 3). Éditions du Rivage.")))
        assertEquals("book | Weber, K. | 2018 | Schlick und Erinnerung | 3 | 2 |  | Verlag am Deich", said(read("Weber, K. (2018). Schlick und Erinnerung (3. Aufl., Bd. 2). Verlag am Deich.")))
        assertEquals("book | Durand, C. | 2019 | La mer inventée |  | 3 |  | Éditions du Rivage", said(read("Durand, C. (2019). La mer inventée (Vol. 3). Éditions du Rivage.")))
        assertEquals("book | Durand, Claire | 2019 | La mer inventée |  |  | Paris | Éditions du Rivage", said(read("DURAND Claire, La mer inventée, Paris, Éditions du Rivage, 2019, 250 p.")))
        assertEquals("book | Durand, Claire; Moreau, Inès | 2019 | La mer inventée, deux fois | 2 |  | Paris | Éditions du Rivage", said(read("DURAND Claire et MOREAU Inès, La mer inventée, deux fois, 2e éd., Paris, Éditions du Rivage, 2019, 250 p.")))
        assertEquals("thesis | Durand, C. | 2019 | La mer inventée |  |  |  | Université de Nantes", said(read("Durand, C. (2019). La mer inventée [Thèse de doctorat, Université de Nantes]. HAL.")))
        assertEquals("thesis | Weber, K. | 2018 | Schlick und Erinnerung |  |  |  | Universität Kiel", said(read("Weber, K. (2018). Schlick und Erinnerung [Dissertation, Universität Kiel]. MACAU.")))
        for (l in listOf("森彩 (2019)『岸辺の地図』（第2版）港出版", "森彩『岸辺の地図』（第2版）港出版、2019年")) read(l).let { w -> assertEquals(l, "book | 岸辺の地図 | 2 | 港出版", listOf(w.type, w.title, w.edition, w.publisher).joinToString(" | ")) }
        for (l in listOf("森彩編『岸辺の地図』港出版、2019年", "森彩編 (2019)『岸辺の地図』港出版", "森彩編『岸辺の地図』港出版", "森彩編『岸辺の地図』")) read(l).let { w -> assertEquals(l, "book | 岸辺の地図 | ", listOf(w.type, w.title, w.container).joinToString(" | ")) }
        // what is no such form is read as before: a journal's "12(3)" is no volume of a book, and capitals alone make no French entry
        read("Berg, A. (2019). Mud and memory. Journal of Shores, 12(3), 45–67.").let { w -> assertEquals("article | Mud and memory | Journal of Shores | 12 | 3", listOf(w.type, w.title, w.container, w.volume, w.issue).joinToString(" | ")) }
        read("NASA Technical Reports. Mud on the moon. Houston: NASA, 2019.").let { w -> assertEquals("Mud on the moon", w.title) }
    }

    // ── 2, in euoffice: the saved file says whose words a citation's are ─────────────────

    /**
     * Nobody can type inside a live citation of a .docx in euoffice (its engine refuses it), so words typed into one were typed
     * in Word and are in the file when it is opened: the panel names the file, and each field's own text in it is the answer,
     * exactly. Where the file cannot be read, the text answers as before.
     */
    @Test fun theSavedFileSaysWhoseWordsACitationsAreAndTheTextWhereItCannot() {
        val a = LiveItem(mapOf("id" to 1.0, "uris" to listOf(z(1)), "itemData" to csl("Mud and memory"))); val b = LiveItem(mapOf("id" to 2.0, "uris" to listOf(z(2)), "itemData" to csl("Another shore", "Lee, Bo"))); val c = LiveItem(mapOf("id" to 3.0, "uris" to listOf(z(3)), "itemData" to csl("The third tide", "Okoro, Chi", 2020)))
        val x = cited("(Berg, 2019)", a); val y = cited("(Lee, 2019)", b); val new = cited("(Okoro, 2020)", c)
        fun f(code: String, shown: String) = "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\">${Xml.escaped(code)}</w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>${Xml.escaped(shown)}</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
        val dir = tmp.newFolder(); val desk = EditorDesk(tmp.newFolder())
        fun again(codes: List<LiveCitation>, vararg more: Pair<String, Any?>) = desk.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to codes.map { LiveField.code(it).trim() }) + more).let { r -> assertEquals(r.toString(), true, r["ok"]); (r["left"] as List<*>).map { it.toString() } to (r["fields"] as List<*>).map { (it as Map<*, *>)["shown"].toString() } }
        // one citation copied, so one code stands twice, and the second of them changed in Word; its old words typed by hand before each
        val doc = File(dir, "thesis.docx").also { it.writeBytes(packed(listOf(x to "(Berg, 2019)", y to "(Lee, 2019)", x to "(Berg, 2019, my own words)").joinToString("") { (k, shown) -> "<w:p><w:r><w:t xml:space=\"preserve\">I typed ${k.plain} myself. </w:t></w:r>${f(LiveField.code(k), shown)}</w:p>" })) }
        val text = "I typed (Berg, 2019) myself\\. (Berg, 2019)\n\nI typed (Lee, 2019) myself\\. (Lee, 2019)\n\nI typed (Berg, 2019) myself\\. (Berg, 2019, my own words)\n"
        again(listOf(x, y, x), "path" to doc.path, "md" to text).let { (left, shown) ->
            assertEquals(left.toString(), 1, left.size); assertTrue(left[0], left[0].startsWith("\"(Berg, 2019, my own words)\"") && "changed by hand" in left[0])
            assertNotEquals("the first of the two is written again", "(Berg, 2019)", shown[0]); assertNotEquals("(Lee, 2019)", shown[1]); assertEquals("the second is left, and given as it stands", "(Berg, 2019, my own words)", shown[2]) }
        // WHAT IS LEFT IS GIVEN AS IT STANDS NOW (euoffice writes every citation at once, the left ones too: "[2, my own words]" was named
        // as left and stood as "[2]" afterwards). From the file, and from an editor that says what each reads as ("now"): its present words,
        // marked as left and known. From the whole text alone: marked as not known, so that such an editor writes nothing over it.
        fun fields(vararg more: Pair<String, Any?>) = (desk.answer(mapOf("op" to "restyle", "style" to "IEEE", "codes" to listOf(x, y, x).map { LiveField.code(it).trim() }) + more)["fields"] as List<*>).map { it as Map<*, *> }
        for (f in listOf(fields("path" to doc.path, "md" to text), fields("now" to listOf("(Berg, 2019)", "(Lee, 2019)", "(Berg, 2019, <my> own words)")))) {
            val mine = f[2]; val words = mine["shown"].toString(); assertTrue(words, words.startsWith("(Berg, 2019, ") && words.endsWith("own words)"))
            assertEquals(true, mine["left"]); assertEquals(true, mine["known"]); assertEquals(true, mine["same"]); assertEquals(LiveField.code(x).trim(), mine["code"].toString().trim())
            assertEquals(words.replace("<", "&lt;").replace(">", "&gt;"), mine["html"]); assertEquals(listOf(mapOf("t" to words)), mine["runs"])
            assertTrue(f.take(2).none { it["left"] == true || it["same"] == true })
        }
        fields("md" to "Mud (Berg, 2019)\\. Maps (Lee, 2019)\\. Mud again (Berg, 2019, my own words)\\.").let { f -> assertEquals(true, f[2]["left"]); assertEquals(false, f[2]["known"]); assertTrue(f.take(2).none { it["left"] == true }) }
        // one put in since the file was saved is not in it: a program wrote it, and it is written again with the rest
        again(listOf(x, y, x, new), "path" to doc.path, "md" to text + "\nAnd (Okoro, 2020)\\.\n").let { (left, shown) -> assertEquals(left.toString(), 1, left.size); assertNotEquals("(Okoro, 2020)", shown[3]) }
        // a file that is not there, one that is no document, one the door would not name: the text answers
        val hand = "Mud stays (Berg, 2019, my own words)\\. Maps lie (Lee, 2019)\\."; val plain = "Mud stays (Berg, 2019)\\. Maps lie (Lee, 2019)\\."
        val broken = File(dir, "broken.docx").also { it.writeText("no document at all") }
        for (path in listOf(File(dir, "gone.docx").path, broken.path, dir.path)) {
            again(listOf(x, y), "path" to path, "md" to hand).let { (left, shown) -> assertEquals("$path: $left", 1, left.size); assertTrue(left[0], "changed by hand" in left[0]); assertEquals("(Berg, 2019)", shown[0]); assertNotEquals("(Lee, 2019)", shown[1]) }
            assertTrue(path, again(listOf(x, y), "path" to path, "md" to plain).first.isEmpty())
        }
    }

    // ── 6: one DOI is one version ───────────────────────────────────────

    @Test fun aPreprintUnderOneDoiAndTitleIsOneWorkWhateverOneSideLeavesOut() {
        val zotero = csl("Silt and the long shore", type = "article", more = mapOf("DOI" to "10.5555/prep.77", "genre" to "Preprint", "publisher" to "Shore Archive"))
        val file = csl("Silt and the long shore", more = mapOf("DOI" to "10.5555/prep.77", "container-title" to "Journal of Shores"))
        val a = Same.Side(zotero); val b = Same.Side(file); assertNotEquals("one of them shows the sign of a preprint", a.preprint, b.preprint)
        assertEquals(Same.Is.SAME, Same.judge(a, b)); assertEquals(Same.Is.SAME, Same.judge(b, a))
        // another title under it, or another DOI, is not made one by this
        assertNotEquals(Same.Is.SAME, Same.judge(a, Same.Side(file + ("title" to "Silt and the long shore: a reply")))); assertNotEquals(Same.Is.SAME, Same.judge(a, Same.Side(file + ("DOI" to "10.5555/jos.12"))))
        // a library born of a file, then Zotero's own saying of the same preprint: one work, and nothing asked
        val s = shelf(); s.g("a.bib", "@article{silt, title={Silt and the long shore}, author={Berg, Ada}, year=2019, doi={10.5555/prep.77}, journal={Journal of Shores}}\n")
        s.bringIn(listOf(zotero + ("id" to z(1))), now); assertEquals(s.all().map { it.work.title }.toString(), 1, s.all().size)
        // (nobody is asked whether they are two. That one says "journal article" and the other "preprint" is a field that differs, asked about like any other, nothing ticked)
        assertTrue(s.askedPairs().isEmpty()); assertTrue(s.questions().joinToString { it.title + " " + it.lines }, s.questions().all { q -> q.new.isEmpty() && q.lines.all { it.startsWith("Type:") } })
    }
}
