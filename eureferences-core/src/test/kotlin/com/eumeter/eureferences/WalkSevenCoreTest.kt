package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** THE SEVENTH WALK OF 2026-12-26, KEPT, by its findings' numbers. Every work, name and address here is made up. */
class WalkSevenCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-26T10:00:00Z"
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.parentFile.mkdirs(); f.writeText(t) }
    private fun Shelf.g(name: String, text: String) = bringIn(Shelf.gathered(name, text), now)
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "", kind: String = "article") = "@$kind{$key, title={$title}, author={$who}, year=$year$more}\n"
    private inner class Dev(val name: String, val home: File = tmp.newFolder()) {
        val carry = File(home, "carry"); var s = shelf(home); var sync = open(); var time = 1_800_000_000_000L
        fun open() = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { now }, { clock })
        fun again() { s = shelf(home); sync = open() }
        fun own() = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty()
    }
    private var clock = 1_800_000_000_000L
    private fun settle(vararg d: Dev) = repeat(4) { for (a in d) for (b in d) if (a !== b) for (f in a.own()) File(b.carry, "log").apply { mkdirs() }.let { f.copyTo(File(it, f.name), overwrite = true) }; for (x in d) { clock += 1000; x.sync.step() } }
    private fun MadeUpZotero.read() = ZoteroData.read(ZoteroData.places(home).first(), File(tmp.root, "scratch").also { it.mkdirs() }).gathered
    private fun same(a: Dev, b: Dev) = assertEquals(a.s.export(Out.EVERYTHING).let(::order), b.s.export(Out.EVERYTHING).let(::order))
    private fun order(t: String) = Json.list(Json.parse(t)).map { Same.line(Json.obj(it)!! - "abstract") }.map { it.length }.sorted()

    // ── 1: what two devices read from one Zotero is there once ───────────

    /** What a library holds of folders and notes, by what a person sees. */
    private fun seen(d: Dev): List<Any> { val a = d.s.arrangement; return listOf(a.folders.size, a.folders.map { a.path(it.id).joinToString("/") }.sorted(), a.loose.map { it.note.text }.sorted(), a.about.entries.associate { (k, x) -> k to listOf(x.folders.map { a.path(it).joinToString("/") }.sorted(), x.notes.map { it.text }.sorted(), x.tags.map { it.name }.sorted()) }.toSortedMap().toString()) }

    @Test fun twoDevicesThatEachReadTheSameZoteroHaveItsFoldersAndNotesOnce() {
        val z = MadeUpZotero(tmp.newFolder()).build(extra = 20, extraFolders = 8); val alone = Dev("One"); alone.s.bringIn(z.read(), now); val right = seen(alone)
        for (how in 0..2) { val a = Dev("Desk"); val b = Dev("Laptop")
            when (how) { 0 -> { a.s.bringIn(z.read(), now); b.s.bringIn(z.read(), now); fun ids(d: Dev) = d.s.arrangement.let { x -> x.folders.map { it.id } + x.about.values.flatMap { it.notes }.map { it.id } + x.loose.map { it.note.id } }.sorted()
                    assertEquals("named alike before either heard of the other", ids(a), ids(b)); settle(a, b) }                              // each read, then shared
                1 -> { a.sync.step(); settle(a, b); a.s.bringIn(z.read(), now); b.s.bringIn(z.read(), now); settle(a, b) }           // shared, then each read before the other's lines came
                else -> { a.s.bringIn(z.read(), now); a.sync.step(); settle(a, b); b.s.bringIn(z.read(), now); settle(a, b) } }
            for (d in listOf(a, b)) assertEquals("$how ${d.name}", right, seen(d)); a.s.bringIn(z.read(), now); b.s.bringIn(z.read(), now); settle(a, b); for (d in listOf(a, b)) assertEquals("read again: $how ${d.name}", right, seen(d)) }
    }

    @Test fun aLibraryThatIsDoubledAlreadyIsMendedAndNothingTypedIsLost() {
        val z = MadeUpZotero(tmp.newFolder()).build(extra = 20, extraFolders = 8); val alone = Dev("One"); alone.s.bringIn(z.read(), now); val right = seen(alone)
        val a = Dev("Desk"); val b = Dev("Laptop"); for (d in listOf(a, b)) { d.s.bringIn(z.read(), now); chance(d) }
        // as it was left: each device's own ids for one Zotero, and what the person did to either of the two
        val fa = a.s.arrangement.folders.first { it.parent.isEmpty() && a.s.arrangement.inside(it.id).isNotEmpty() }; a.s.arrange { x -> x.copy(folders = x.folders.map { if (it.id == fa.id) it.copy(name = "MY NAME") else it }) }
        val id = b.s.all().first { b.s.arrangement.of(it.id).folders.isEmpty() }.id; val name = b.s.arrangement.folders.first { it.parent.isEmpty() && it.name != fa.name }; b.s.arrange { x -> x.with(id, x.of(id).copy(folders = listOf(name.id))) }
        val noted = b.s.arrangement.about.entries.first { (_, x) -> x.notes.any { it.from.startsWith("zotero/") } }.key; b.s.arrange { x -> x.with(noted, x.of(noted).let { o -> o.copy(notes = o.notes.map { n -> if (n.from.startsWith("zotero/")) n.copy(text = n.text + " AND MINE") else n }) }) }
        settle(a, b, a, b); assertEquals(seen(a), seen(b)); val n = a.s.arrangement
        assertEquals("the folders are there once", (right[0] as Int), n.folders.size); assertEquals(1, n.folders.count { it.name == "MY NAME" }); assertTrue(n.folders.none { it.name == fa.name && it.parent.isEmpty() })
        assertEquals(listOf(name.name), n.of(id).folders.map { n.folder(it)!!.name }); assertEquals("the note that was written on is the one that stays", 1, n.of(noted).notes.count { " AND MINE" in it.text }); assertEquals(alone.s.arrangement.of(noted).notes.size, n.of(noted).notes.size)
        // quiet afterwards, also when both read again
        val files = (a.own().toList() + b.own()).map { it.length() }; settle(a, b); assertEquals(files, (a.own().toList() + b.own()).map { it.length() }); a.s.bringIn(z.read(), now); b.s.bringIn(z.read(), now); settle(a, b); assertEquals(n.folders.size, a.s.arrangement.folders.size); assertEquals(seen(a), seen(b))
    }
    /** The ids a version before this one gave: by chance, on each device. */
    private fun chance(d: Dev) { val dir = d.home; for (f in listOf("arrangement.json", "brought.json")) { val x = File(dir, f); x.writeText(Regex("([fn]-)z([0-9a-f]{16})").replace(x.readText()) { it.groupValues[1] + Platform.sha256(d.name + it.value).take(4).joinToString("") { b -> ((b.toInt() and 0xff) + 0x100).toString(16).substring(1) } }) }; d.again() }

    @Test fun whatWasTakenOffOnOneDeviceStaysOffWhenTheOtherFirstReadsZotero() {
        val z = MadeUpZotero(tmp.newFolder()).build(extra = 20, extraFolders = 8); val a = Dev("Desk"); val b = Dev("Laptop"); a.s.bringIn(z.read(), now); a.sync.step(); settle(a, b)
        val r = a.s.arrangement; val w = r.about.entries.first { (_, x) -> x.folders.isNotEmpty() && x.tags.isNotEmpty() }.key; val noted = r.about.entries.first { it.value.notes.isNotEmpty() }.key; val folder = r.folders.last { r.inside(it.id).isEmpty() && it.id !in r.of(w).folders }
        a.s.arrange { x -> x.with(w, x.of(w).copy(folders = emptyList(), tags = emptyList())).let { y -> y.with(noted, y.of(noted).copy(notes = emptyList())) }.without(folder.id).copy(loose = emptyList()) }; settle(a, b); val was = seen(a); assertEquals(was, seen(b))
        b.s.bringIn(z.read(), now); settle(a, b); assertEquals(was, seen(b)); assertEquals(was, seen(a)); a.s.bringIn(z.read(), now); settle(a, b); assertEquals(was, seen(a))
    }

    // ── 2: words typed inside a citation, wherever its own words stand again ──

    private fun csl(title: String, who: String = "Berg, Ada", year: Int = 2019, id: String = "", type: String = "article-journal", more: Map<String, Any?> = emptyMap()) = linkedMapOf<String, Any?>("type" to type, "title" to title, "author" to listOf(mapOf("family" to who.substringBefore(","), "given" to who.substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble())))).also { if (id.isNotEmpty()) it["id"] = id } + more
    private fun item(csl: Map<String, Any?>, uri: String) = LiveItem(mapOf("id" to 7.0, "uris" to listOf(uri), "itemData" to csl))
    private fun z(n: Int) = "http://zotero.org/users/1/items/ABCD${2222 + n}"
    private fun cited(shown: String, vararg i: LiveItem) = LiveCitation.of(i.toList(), Styled(shown))

    @Test fun wordsTypedInACitationAreSeenThoughItsOwnWordsStandElsewhere() {
        fun left(style: String, codes: List<LiveCitation>, md: String): List<String> { val r = EditorRules { ListLibrary(emptyList()) to emptyList() }.answer(mapOf("op" to "restyle", "style" to style, "codes" to codes.map { LiveField.code(it).trim() }, "md" to md)); assertEquals(r.toString(), true, r["ok"]); return (r["left"] as List<*>).map { it.toString() } }
        val a = item(csl("Mud and memory"), z(1)); val b = item(csl("Another shore", "Lee, Bo"), z(2)); val list = "\n\n## References\n\n\\[1\\] A\\. Berg, Mud and memory\\.\n\n\\[2\\] B\\. Lee, Another shore\\.\n"
        val n = listOf(cited("[1]", a), cited("[2]", b))
        assertEquals("only in the list does [1] stand", 1, left("APA7", n, "Mud stays \\[1, my own words\\]\\. Maps lie \\[2\\]\\.$list").size); assertTrue(left("APA7", n, "Mud stays \\[1\\]\\. Maps lie \\[2\\]\\.$list").isEmpty())
        assertTrue("more of them than were cited, and nothing written in one", left("APA7", n, "Mud stays \\[1\\], as \\[1\\] and \\[1\\] say\\. Maps lie \\[2\\]\\.$list").isEmpty())
        // (a bracket no program wrote that speaks of their numbers may be either of them with a number typed in: the text cannot say, and both are left; the eighth walk, 2)
        assertEquals(2, left("APA7", n, "Mud stays \\[1\\], as \\[1\\] and \\[1, 2\\] say\\. Maps lie \\[2\\]\\.$list").size)
        val y = listOf(cited("(Berg, 2019)", a), cited("(Lee, 2019)", b))
        assertEquals("the same words stand in the text as typed", 1, left("IEEE", y, "As (Berg, 2019) said, mud stays (see Berg, 2019, on salt)\\. Maps lie (Lee, 2019)\\. And (Berg, 2019) again\\.").size); assertTrue(left("IEEE", y, "As (Berg, 2019) said, mud stays (Berg, 2019)\\. Maps lie (Lee, 2019)\\.").isEmpty())
        assertTrue("12 is not 1", left("APA7", listOf(cited("[1]", a)), "Mud \\[1\\]\\. In \\[1\\], and in \\[12, see there\\]\\.").isEmpty())
    }

    // ── 3: what the library changes in a document is said, and can be taken back ──

    @Test fun aWorkMadeOneWithAnotherIsFollowedInADocumentAndSaidAndComesBack() {
        val s = shelf(); s.bringIn(listOf(csl("Mud and memory", id = z(1)), csl("Another shore", "Lee, Bo", id = z(2)), csl("The third tide", "Moreau, Ines", id = z(3))), now)
        fun lib() = s.library()
        fun cite(n: Int) = lib().let { l -> LiveItem.of(l.at(z(n))!!, l) }
        val doc = listOf(cited("(Berg, 2019)", cite(1)), cited("(Lee, 2019)", cite(2)), cited("(Lee, 2019)", cite(2))); assertTrue(LiveStyle.plan(doc, Style.APA7, library = lib()).said.isEmpty())
        val c = s.merge(z(1), listOf(z(2)), now); val p = LiveStyle.plan(doc, Style.APA7, library = lib()); assertEquals(listOf("(Berg, 2019)", "(Berg, 2019)", "(Berg, 2019)"), p.out.map { it.text }); assertEquals(1, p.lines.size)
        assertEquals(p.said.toString(), 1, p.said.size); assertTrue(p.said[0], p.said[0].startsWith("2 citations of “Another shore” read as “Mud and memory” now, because the two were made one in your library."))
        // the citation keeps the work it was made with, so it reads as before when the merge is taken back
        val written = p.out.map { it.citation!! }; assertEquals(doc.map { d -> d.items.map { it.json } }, written.map { d -> d.items.map { it.json } }); s.undo(c)
        val back = LiveStyle.plan(written, Style.APA7, library = lib()); assertEquals(listOf("(Berg, 2019)", "(Lee, 2019)", "(Lee, 2019)"), back.out.map { it.text }); assertTrue(back.said.isEmpty())
    }

    @Test fun whatWasCorrectedInTheLibraryReachesTheCitationsAndIsSaid() {
        for (how in listOf("zotero", "ours", "doi", "key")) { val s = shelf(); val more = if (how == "doi") ", doi={10.5555/m}" else ""
            if (how == "zotero") s.bringIn(listOf(csl("Mud and memry", id = z(1))), now) else s.g("a.bib", bib("berg", "Mud and memry", more = more)); val id = s.all().single().id
            fun lib(): ReferenceLibrary = if (how == "zotero" || how == "ours") s.library() else ListLibrary.of("x.bib", bib("berg", s.item(id)!!.work.title, year = s.item(id)!!.work.year!!, more = more))
            val doc = lib().let { l -> listOf(cited("(Berg, 2019)", LiveItem.of(l.works().single(), l))) }; s.keep(id, s.item(id)!!.work.copy(title = "Mud and memory"), now)
            // (a key is only a file's name for a work, the eighth walk, 3c: with nothing but the key to go by, the citation is left as the document has it, and that is said)
            if (how == "key") { val p = LiveStyle.plan(doc, Style.APA7, library = lib()); assertTrue(p.lines[0].text, "Mud and memry" in p.lines[0].text); assertEquals(p.said.toString(), 1, p.said.size); assertTrue(p.said[0], "same key" in p.said[0]); continue }
            val p = LiveStyle.plan(doc, Style.APA7, library = lib()); assertTrue(how + p.lines[0].text + doc[0].items[0].uris + lib().let { l -> l.byDoi("10.5555/m")?.let { w -> ZoteroAddress.agree(LiveItem.of(w, l), doc[0].items[0]) } }, "Mud and memory" in p.lines[0].text); assertEquals("$how ${p.said}", listOf("1 citation of “Mud and memry” says what your library says now: “Mud and memory” (title changed there)."), p.said)
            // it is carried by the citation from now on, and is no news the next time, with or without the library
            val again = p.out.map { it.citation!! }; assertEquals(how, "Mud and memory", again[0].items[0].work!!.title); assertTrue(LiveStyle.plan(again, Style.APA7, library = lib()).said.isEmpty()); assertTrue("Mud and memory" in LiveStyle.plan(again, Style.APA7).lines[0].text)
            val r = EditorRules { lib() to emptyList() }.answer(mapOf("op" to "restyle", "style" to "APA7", "codes" to doc.map { LiveField.code(it).trim() })); assertEquals(1, (r["said"] as List<*>).size); assertEquals("the field is written though its text is the same", false, ((r["fields"] as List<*>)[0] as Map<*, *>)["same"])
            // one that a person changed by hand is left whole, and nothing is said of it
            val hand = EditorRules { lib() to emptyList() }.answer(mapOf("op" to "restyle", "style" to "APA7", "codes" to doc.map { LiveField.code(it).trim() }, "now" to listOf("(Berg, my words)"))); assertTrue((hand["said"] as List<*>).isEmpty()); assertEquals(1, (hand["left"] as List<*>).size) }
    }

    // ── 4: what a person deleted or made one stays so ───────────────────

    @Test fun whatWasDeletedOrMergedInALibraryOfFilesStaysSoWhenZoteroIsRead() {
        for (asFile in listOf(false, true)) for (forGood in listOf(false, true)) for (shared in listOf(false, true)) { val dir = tmp.newFolder(); val a = Dev("Desk", dir)
            File(dir, "library.json").writeText(Json.write((1..6).map { csl("The made-up drift of shore number $it", "Author$it, Ada", id = "k$it") + ("citation-key" to "k$it") + ("custom" to mapOf("eureferences" to mapOf("added" to "2026-12-20T10:00:00Z"))) })); a.again()
            a.s.remove(listOf("k1", "k2"), now); a.s.merge("k3", listOf("k4"), now); if (forGood) a.s.empty(listOf("k1", "k2")); a.s.keep("k5", a.s.item("k5")!!.work.copy(title = "My own words for it"), now)
            val b = Dev("Laptop"); if (shared) { a.sync.step(); settle(a, b) }; val at = if (shared) b else a
            val items = (1..6).map { csl("The made-up drift of shore number $it", "Author$it, Ada", id = z(it)) + ("citation-key" to "k$it") } + csl("Counting gulls by ear", "Lee, Bo", id = z(7)); fun read() = if (asFile) at.s.bringIn(items, now) else at.s.bringIn(Gathered(items.map { Gathered.One(it, Json.text(it["id"])) }, whole = true, covers = setOf("http://zotero.org/users/1/items/")), now)
            val r = read(); if (shared) settle(a, b)
            for (d in if (shared) listOf(a, b) else listOf(a)) { val t = d.s.all().map { it.work.title }.sorted(); val said = "file $asFile good $forGood shared $shared ${d.name} ${r.words()} $t ${at.s.goneThere()}"
                assertTrue(said, t.none { it.endsWith(" 1") || it.endsWith(" 2") || it.endsWith(" 4") }); assertEquals(said, 1, t.count { it.endsWith(" 3") }); assertEquals(said, 1, t.count { it.endsWith(" 6") }); assertTrue(said, "Counting gulls by ear" in t); assertTrue(said, "My own words for it" in t && t.any { it.endsWith(" 5") }) }
            assertEquals(r.words(), 1, r.maybe + r.asks.size); assertEquals(1, at.s.askedPairs().size + at.s.questions().size); assertTrue(r.words(), "because you deleted" in r.words())
            val again = read(); assertEquals(0, again.added); assertNull(again.words(), again.change) }
    }

    @Test fun aPreprintOnAServerNobodyKnowsIsAskedAboutAndNotDoubledInSilence() {
        val s = shelf(); s.g("a.bib", "@misc{p, title={Drift in made-up rivers}, author={Berg, Ada}, year=2019}\n"); val b = s.bringIn(listOf(csl("Drift in made-up rivers", id = z(1), type = "article", more = mapOf("publisher" to "Mudrxiv", "genre" to "Preprint"))), now)
        assertTrue(b.words(), b.maybe == 1 || s.size == 1); if (s.size == 2) assertEquals(1, Doubles.groups(s.placed(), s.arrangement.apart, s.askedPairs()).size)
        assertEquals("the article is another version still", Same.Is.TWO, Same.judge(Same.Side(csl("Drift in made-up rivers", more = mapOf("container-title" to "J of Mud"))), Same.Side(csl("Drift in made-up rivers", type = "article", more = mapOf("publisher" to "bioRxiv", "DOI" to "10.1101/2019.01.01.1")))))
    }

    // ── 5: mine and more is not mine said more fully ─────────────────────

    @Test fun aFileThatSaysMineAndMoreIsAsked() {
        val s = shelf(); s.g("mine.bib", bib("mine", "Tidal memory in estuarine sediments", "Okafor, J. and Berg, Ada", more = ", doi={10.5555/t}, publisher={Quay}")); val id = s.all().single().id; val was = s.item(id)!!.csl
        for ((k, x) in listOf(bib("theirs", "Tidal memory in estuarine sediments: erratum", "Okafor, J. and Berg, Ada", more = ", doi={10.5555/t}"), bib("theirs", "Tidal memory in estuarine sediments", "Okafor, J. and Berg, Ada and Lee, Bo", more = ", doi={10.5555/t}"), bib("theirs", "Tidal memory in estuarine sediments", "Okafor, J. and Berg, Ada", more = ", doi={10.5555/t}, publisher={Quay Books and Sons}")).withIndex()) {
            val b = s.g("theirs$k.bib", x); assertEquals(b.words(), was, s.item(id)!!.csl); assertEquals(b.words(), 0, b.updated); assertTrue(b.words(), b.asks.isNotEmpty() || s.size == 2); b.change?.let(s::undo) }
        // the same said more fully is taken: a whole first name, a day, a journal's whole name
        val b = s.g("fuller.bib", bib("theirs", "Tidal memory in estuarine sediments", "Okafor, Jane A. and Berg, Ada", more = ", month=3, doi={10.5555/t}")); assertEquals(b.words(), 1, b.updated); assertEquals("Jane A.", s.item(id)!!.work.authors[0].given)
    }

    // ── 7: kept twice is kept once ───────────────────────────────────────

    @Test fun whatIsKeptTwiceIsThereOnce() {
        val s = shelf(); s.g("a.bib", bib("k", "Mud and memory")); val id = s.all().single().id
        repeat(2) { s.keepNote(id, Note("", ""), "half a note", now, "n-abcdefgh"); s.keepNote("", Note("", ""), "alone", now, "n-abcdefgi") }; assertEquals(1, s.arrangement.of(id).notes.size); assertEquals(1, s.arrangement.loose.size)
        val f = Shelf.freshId(); repeat(2) { s.keepCsl(null, csl("A new one"), now, fresh = f) }; assertEquals(2, s.size); assertEquals("A new one", s.item(f)!!.work.title)
    }

    // ── 8: before the libraries met, and taken back after ────────────────

    @Test fun whatWasDoneBeforeTheFirstSharingHoldsAndNoWorkStandsTwiceWhenItIsTakenBack() {
        for (order in 0..1) { val a = Dev("Desk"); val b = Dev("Laptop"); val f = bib("one", "Mud and memory") + bib("two", "Counting gulls by ear", "Lee, Bo") + bib("three", "The third tide", "Moreau, Ines"); a.s.g("a.bib", f); b.s.g("a.bib", f)
            fun id(d: Dev, k: String) = d.s.all().single { it.work.key == k }.id
            a.s.keep(id(a, "one"), a.s.item(id(a, "one"))!!.work.copy(title = "Mine altogether"), now); val title = a.s.keptChange!!; val gone = a.s.remove(listOf(id(a, "two")), now); b.s.keepNote(id(b, "three"), Note("", ""), "KEEP", now)
            if (order == 0) { a.sync.step(); settle(a, b) } else { b.sync.step(); settle(b, a) }
            for (d in listOf(a, b)) assertEquals("$order ${d.name}", listOf("Mine altogether", "The third tide"), d.s.all().map { it.work.title }.sorted())
            val u1 = a.s.undo(gone); val u2 = a.s.undo(title); settle(a, b); for (d in listOf(a, b)) assertEquals("$order taken back, ${d.name}", listOf("Counting gulls by ear", "Mud and memory", "The third tide"), d.s.all().map { it.work.title }.sorted())
            a.s.undo(u2); a.s.undo(u1); settle(a, b); for (d in listOf(a, b)) { assertEquals("$order done again, ${d.name}", listOf("Mine altogether", "The third tide"), d.s.all().map { it.work.title }.sorted()); assertEquals(listOf("KEEP"), d.s.all().flatMap { d.s.arrangement.of(it.id).notes }.map { it.text }) } }
    }

    // ── 9: more of what lists in French, German and Japanese say ─────────

    @Test fun moreListsInFrenchGermanAndJapaneseAreReadForWhatTheySay() {
        val wrong = ArrayList<String>()
        fun is1(line: String, who: String, year: Int?, title: String, container: String = "", publisher: String = "", edition: String = "", volume: String = "", pages: String = "") { val w = RefList.parse(line).work
            val got = listOf(w.authors.joinToString("; ") { if (it.given.isEmpty()) it.family else "${it.family}, ${it.given}" }, w.year, w.title, w.container, w.publisher, w.edition, w.volume, w.pages); if (got != listOf(who, year, title, container, publisher, edition, volume, pages)) wrong += "$line\n     read $got" }
        is1("Girard, E. (2014). Le banc. Dans P. Martin (dir.), Estuaires imaginaires (p. 12-34). Presses de l’Estuaire.", "Girard, E.", 2014, "Le banc", container = "Estuaires imaginaires", publisher = "Presses de l’Estuaire", pages = "12–34")
        is1("Durand, C. (2011). La mer inventée (2e éd.). Éditions du Quai.", "Durand, C.", 2011, "La mer inventée", publisher = "Éditions du Quai", edition = "2")
        is1("Moreau, I. (2016). Une rivière. 3e édition revue. Éditions du Quai.".replace(" revue", ""), "Moreau, I.", 2016, "Une rivière", publisher = "Éditions du Quai", edition = "3")
        is1("Weber, A. (2013). Die erfundene Küste. 2., überarb. Aufl. Hamburg: Hafen Verlag.", "Weber, A.", 2013, "Die erfundene Küste", publisher = "Hafen Verlag", edition = "2")
        is1("Weber, A. (2013). Die erfundene Küste (3., vollst. überarb. und erw. Auflage). Hafen Verlag.", "Weber, A.", 2013, "Die erfundene Küste", publisher = "Hafen Verlag", edition = "3")
        is1("Weber, Anna (Hrsg.) Die erfundene Küste. Hamburg: Hafen Verlag, 2013.", "Weber, Anna", 2013, "Die erfundene Küste", publisher = "Hafen Verlag")
        is1("Weber, A., Kern, B. (Hrsg.). Die erfundene Küste. Hamburg: Hafen Verlag, 2013.", "Weber, A.; Kern, B.", 2013, "Die erfundene Küste", publisher = "Hafen Verlag")
        is1("田中弘（2018）「遅い書庫」『記録学雑誌』vol.5, no.2, pp.10-22", "田中弘", 2018, "遅い書庫", container = "記録学雑誌", volume = "5", pages = "10–22")
        is1("田中弘 (2018). 遅い書庫. 記録学雑誌, vol. 5, no. 2, pp. 10-22.", "田中弘", 2018, "遅い書庫", container = "記録学雑誌", volume = "5", pages = "10–22")
        is1("田中弘（編）（2015）『岸辺の地図』港出版", "田中弘", 2015, "岸辺の地図", publisher = "港出版")
        is1("田中弘・佐藤花子編（2015）『岸辺の地図』第2版，港出版", "田中弘; 佐藤花子", 2015, "岸辺の地図", publisher = "港出版", edition = "2")
        is1("田中弘編『岸辺の地図』港出版，2015年", "田中弘", 2015, "岸辺の地図", publisher = "港出版")
        is1("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.", "Tanaka, H.", 2018, "The slow archive: Notes on keeping", publisher = "Harbour Lane Press", edition = "2")
        is1("Lee, B. (2019). 12 rules and edits. Quay.", "Lee, B.", 2019, "12 rules and edits", publisher = "Quay")
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }
}
