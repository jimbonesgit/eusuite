package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What a work is, and who said what of it (docs/EUREFERENCES.md; the fifth walk's findings 1 to 5, 7 to 9 and 15), on made-up works only. */
class WalkFiveCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-25T10:00:00Z"
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.writeText(t) }
    private fun Shelf.g(name: String, text: String, again: Boolean = false) = bringIn(Shelf.gathered(name, text), now, again)
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "", kind: String = "article") = "@$kind{$key,\n  title = {$title},\n  author = {$who},\n  year = {$year}$more\n}\n"
    private fun ris(title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "", ty: String = "JOUR") = "TY  - $ty\nAU  - $who\nTI  - $title\nPY  - $year\n${more}ER  - \n\n"
    private fun Shelf.about(id: String) = arrangement.of(id)

    private val zhome by lazy { tmp.newFolder("zotero-home") }
    private fun MadeUpZotero.read() = ZoteroData.read(ZoteroData.places(home).first(), File(tmp.root, "scratch").also { it.mkdirs() }).gathered

    // ── 1: a source takes back only what it said itself ──────────────────

    private fun differ(a: String, b: String): String { val x = a.lines(); val y = b.lines(); return (x - y.toSet()).take(6).toString() + " NOW " + (y - x.toSet()).take(6) }
    private fun arrangeMine(s: Shelf): List<String> {
        val f = s.newFolder("My folder").first; val some = listOf("OKAFOR19", "REPORT23", "BRANDT21", "THESIS22", "WEBPAGE1", "TANAKA18").map { k -> s.all().single { it.id.endsWith(k) }.id }
        s.arrange { a -> var x = a; for (i in some) x = x.with(i, x.of(i).let { it.copy(folders = it.folders + f.id, tags = it.tags + Tag("MINE"), notes = it.notes + Note("mine-" + i.takeLast(4), "MY NOTE on ${i.takeLast(4)}")) }); x.withLoose("", Loose(Note("alone", "A thought of my own"))) }
        s.keep(some[0], s.item(some[0])!!.work.copy(title = "MY TITLE"), now); return some
    }
    private fun mine(s: Shelf): String { val f = s.arrangement.folders.filter { it.name == "My folder" }.map { it.id }.toSet()
        return "in My folder ${s.all().count { i -> s.about(i.id).folders.any { it in f } }}, MINE ${s.all().count { s.about(it.id).tagged("MINE") }}, notes ${s.all().sumOf { i -> s.about(i.id).notes.count { "MY NOTE" in it.text } }}, title ${s.all().count { it.work.title == "MY TITLE" }}, alone ${s.arrangement.loose.count { it.note.text == "A thought of my own" }}" }
    private val allMine = "in My folder 6, MINE 6, notes 6, title 1, alone 1"

    @Test fun myOwnExportOnASecondComputerWithTheSameZoteroKeepsWhatIsMine() {
        val z = MadeUpZotero(zhome).build(); val s = shelf(); s.bringIn(z.read(), now); val some = arrangeMine(s); assertEquals(allMine, mine(s))
        val dir = tmp.newFolder(); var t = shelf(dir); t.g("mine.json", s.export(Out.EVERYTHING)); assertEquals(allMine, mine(t)); assertEquals(s.size, t.size)
        for (round in 1..3) { t.bringIn(z.read(), now); assertEquals("round $round", allMine, mine(t)); assertEquals(s.size, t.size); t = shelf(dir) }
        // what Zotero changes since still comes, but for the field that is mine, which is said
        z.open().use { c -> z.field(c, z.itemId.getValue(some[0].takeLast(8)), "title", "Zotero's new title"); z.field(c, z.itemId.getValue(some[0].takeLast(8)), "volume", "77"); z.field(c, z.itemId.getValue(some[1].takeLast(8)), "title", "Another new title") }
        val b = t.bringIn(z.read(), now)
        assertEquals("MY TITLE", t.item(some[0])!!.work.title); assertEquals("77", t.item(some[0])!!.work.volume); assertEquals("Another new title", t.item(some[1])!!.work.title); assertEquals(1, b.keptYours); assertTrue(b.yours.toString(), "MY TITLE" in b.yours.single())
        assertEquals(allMine, mine(t))
        // the same where Zotero had changed before the export ever met it: the file tells which fields are mine
        val u = shelf(); u.g("mine.json", s.export(Out.EVERYTHING)); val c = u.bringIn(z.read(), now); assertEquals("MY TITLE", u.item(some[0])!!.work.title); assertEquals("Another new title", u.item(some[1])!!.work.title); assertEquals(c.yours.toString(), 1, c.keptYours); assertEquals(allMine, mine(u))
    }

    @Test fun myOwnFileBroughtBackAsABackupIsNeverZoterosToTakeAway() {
        for (o in listOf(Out.EVERYTHING, Out.RDF, Out.BIBLATEX, Out.BIBTEX, Out.RIS, Out.CSL)) {
            val z = MadeUpZotero(tmp.newFolder()).build(); val s = shelf(); s.bringIn(z.read(), now); arrangeMine(s); val n = s.size; val before = s.export(Out.EVERYTHING)
            for (round in 1..3) {
                val b = s.g("mine." + o.ending, s.export(o)); assertEquals("$o $round: ${b.words()} ${b.yours} ${b.details} ${differ(before, s.export(Out.EVERYTHING))}", null, b.change); assertEquals("$o", before, s.export(Out.EVERYTHING))
                s.bringIn(z.read(), now); assertEquals("$o $round", allMine, mine(s)); assertEquals("$o", n, s.size); assertEquals("$o", before, s.export(Out.EVERYTHING))
            }
        }
    }

    @Test fun whatZoteroPutInAFolderItCanTakeOutAndWhatIPutThereItCannot() {
        val z = MadeUpZotero(zhome).build(); val s = shelf(); s.bringIn(z.read(), now); val uri = "http://zotero.org/users/1234567/items/"
        val zebra = s.arrangement.folders.single { it.name == "Zebra crossings" }.id
        // the report is in Zebra crossings by Zotero; Tanaka by me, and later by Zotero too
        s.arrange { a -> a.each(listOf(uri + "TANAKA18")) { it.copy(folders = it.folders + zebra) } }
        z.open().use { c -> z.put(c, "TANAKA18", "ZEBR0001") }; s.bringIn(z.read(), now)
        z.open().use { c -> z.exec(c, "DELETE FROM collectionItems WHERE collectionID = ?", z.collId.getValue("ZEBR0001")) }; s.bringIn(z.read(), now)
        assertFalse(zebra in s.about(uri + "REPORT23").folders); assertTrue("I put it there first", zebra in s.about(uri + "TANAKA18").folders)
    }

    // ── 2: Zotero's own items are works here, every one ──────────────────

    private fun crowded(z: MadeUpZotero) = z.open().use { c ->
        val doi = "10.5555/handbook.2001"
        z.item(c, "HANDBOOK", "book", mapOf("title" to "The made-up handbook of tides", "date" to "2001-00-00 2001", "DOI" to doi), listOf(Triple("editor", "Smith", "Ann")))
        for ((k, t, a) in listOf(Triple("CHAPAAAA", "Mud", "Lee"), Triple("CHAPBBBB", "Sand", "Marsh"), Triple("CHAPCCCC", "Silt", "Berg"))) { z.item(c, k, "bookSection", mapOf("title" to t, "bookTitle" to "The made-up handbook of tides", "date" to "2001-00-00 2001", "DOI" to doi), listOf(Triple("author", a, "X."))); z.tag(c, k, "tag of $t", 0); z.note(c, "NOTE$t".padEnd(8, 'X'), k, "<p>Note on $t</p>") }
        for ((k, i) in listOf("EDITOR01" to "1", "EDITOR02" to "2")) z.item(c, k, "journalArticle", mapOf("title" to "Editorial", "publicationTitle" to "Journal of Mud", "volume" to "4", "issue" to i, "date" to "2020-00-00 2020"), listOf(Triple("author", "Smith", "Ann")))
        for (v in 1..3) z.item(c, "VOLUME0$v", "book", mapOf("title" to "A history of the made-up coast", "volume" to "$v", "date" to "2001-00-00 2001"), listOf(Triple("author", "Berg", "Ada")))
        for (k in listOf("TWICE001", "TWICE002")) { z.item(c, k, "journalArticle", mapOf("title" to "A paper saved twice", "publicationTitle" to "Journal of Mud", "date" to "2015-00-00 2015"), listOf(Triple("author", "Moreau", "Ines"))); z.tag(c, k, "on $k", 0) }
        z.put(c, "CHAPAAAA", "ZEBR0001")
    }

    @Test fun everyItemOfZoterosIsAWorkHereWhateverItSharesWithAnother() {
        val z = MadeUpZotero(zhome).build(); crowded(z); val g = z.read(); val s = shelf(); val b = s.bringIn(g, now)
        assertEquals(g.works.size, s.size); assertEquals(0, b.twice + b.alreadyHere); assertEquals(g.works.size, s.zoteroHere().sumOf { it.second })
        val uri = "http://zotero.org/users/1234567/items/"
        assertEquals(listOf("tag of Mud"), s.about(uri + "CHAPAAAA").tags.map { it.name }); assertEquals(emptyList<Tag>(), s.about(uri + "HANDBOOK").tags); assertEquals(listOf("on TWICE002"), s.about(uri + "TWICE002").tags.map { it.name })
        assertNull(s.bringIn(z.read(), now).change)
        // the paper Zotero has twice is what Duplicates shows, and nothing else of them
        val d = Doubles.groups(s.placed()); assertEquals(listOf(setOf(uri + "TWICE001", uri + "TWICE002")), d.map { g2 -> g2.works.map { it.id }.toSet() }); assertTrue(d.single().sure)
        // merged by me it stays merged
        s.merge(uri + "TWICE001", listOf(uri + "TWICE002"), now); val n = s.size; repeat(2) { s.bringIn(z.read(), now); assertEquals(n, s.size) }
    }

    @Test fun whatAnEarlierVersionLeftOutComesWithItsOwnThingsAndIsSaid() {
        val z = MadeUpZotero(zhome).build(); crowded(z); val g = z.read(); val uri = "http://zotero.org/users/1234567/items/"; val left = listOf("CHAPAAAA", "CHAPBBBB", "CHAPCCCC", "EDITOR02", "VOLUME02", "VOLUME03", "TWICE002")
        // the library as that version left it: seven items joined with another, their tags, notes and folders on that one, and heard under their own names
        val dir = tmp.newFolder(); run { val s = shelf(dir)
            s.bringIn(Gathered(g.works.filter { it.key !in left }, g.folders, whole = true, loose = g.loose, looseWhole = true, covers = g.covers), now)
            s.arrange { a -> a.each(listOf(uri + "HANDBOOK")) { x -> x.copy(tags = x.tags + listOf("Mud", "Sand", "Silt").map { Tag("tag of $it", true) } + Tag("mine"), notes = x.notes + Note("n-mud", "Note on Mud", from = "zotero/NOTEMudX") + Note("n-sand", "Note on Sand, changed by me", from = "zotero/NOTESand") + Note("n-own", "My own"), folders = x.folders + a.folders.single { it.name == "Zebra crossings" }.id) } } }
        val f = File(dir, "brought.json"); val o = LinkedHashMap(LiveField.strings(Json.obj(Json.parse(f.readText()))!!)); o.remove("form"); o.remove("files"); o.remove("file-notes"); o.remove("old")
        val zebra = shelf(dir).arrangement.folders.single { it.name == "Zebra crossings" }.id; fun m(t: String) = Platform.sha256(t).take(6).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
        o["works"] = LiveField.strings(Json.obj(o["works"])!!) + (uri + "CHAPAAAA" to mapOf("folders" to listOf(zebra), "tags" to listOf("tag of Mud"), "notes" to mapOf("zotero/NOTEMudX" to m("Note on Mud")))) + (uri + "CHAPBBBB" to mapOf("tags" to listOf("tag of Sand"), "notes" to mapOf("zotero/NOTESand" to m("Note on Sand")))) + (uri + "CHAPCCCC" to mapOf("tags" to listOf("tag of Silt")))
        f.writeText(Json.write(o))
        val s = shelf(dir); assertEquals(g.works.size - 7, s.size)
        val b = s.bringIn(z.read(), now); assertEquals(g.works.size, s.size); assertEquals(7, b.missed); assertTrue(b.words(), "7 of them left out by an earlier version" in b.words()); assertTrue(b.details.toString(), b.details.count { it.startsWith("Left out by an earlier version, here now") } == 7)
        val h = s.about(uri + "HANDBOOK"); assertEquals(listOf("mine"), h.tags.map { it.name }); assertEquals("what I changed or wrote stays", setOf("Note on Sand, changed by me", "My own"), h.notes.map { it.text }.toSet()); assertFalse(zebra in h.folders)
        val mud = s.about(uri + "CHAPAAAA"); assertEquals(listOf("tag of Mud"), mud.tags.map { it.name }); assertEquals(listOf("Note on Mud"), mud.notes.map { it.text }); assertEquals(listOf(zebra), mud.folders)
        assertNull(s.bringIn(z.read(), now).change)
    }

    @Test fun chaptersAnEarlierVersionMergedIntoTheirBookByItselfStandAgainOnceAndWhatIMergeStaysMerged() {
        val z = MadeUpZotero(zhome).build(); crowded(z); val uri = "http://zotero.org/users/1234567/items/"; val dir = tmp.newFolder(); run { val s = shelf(dir); s.bringIn(z.read(), now); s.arrange { a -> a.each(listOf(uri + "CHAPAAAA")) { it.copy(notes = it.notes + Note("mine", "My note on mud")) } }; s.merge(uri + "HANDBOOK", listOf(uri + "CHAPAAAA", uri + "CHAPBBBB"), now); s.merge(uri + "TWICE001", listOf(uri + "TWICE002"), now) }
        val f = File(dir, "brought.json"); f.writeText(f.readText().replace("\"old\": false", "\"old\": true")); val s = shelf(dir); val n = s.size
        val b = s.bringIn(z.read(), now); assertEquals(b.words(), 2, b.missed); assertEquals(n + 2, s.size); assertTrue(s.about(uri + "CHAPAAAA").notes.any { it.text == "My note on mud" }); assertNull("the paper that is one work stays one", s.item(uri + "TWICE002"))
        s.merge(uri + "HANDBOOK", listOf(uri + "CHAPAAAA"), now); repeat(2) { s.bringIn(z.read(), now) }; assertNull(s.item(uri + "CHAPAAAA")); assertEquals(n + 1, s.size)
    }

    // ── 3: two devices ───────────────────────────────────────────────────

    private inner class Dev(val name: String, val home: File = tmp.newFolder()) {
        val carry = File(home, "carry"); var s = shelf(home); var sync = open(); var time = 1_800_000_000_000L
        fun open() = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { now }, { clock })
        fun again() { s = shelf(home); sync = open() }
        fun own() = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty()
    }
    private var clock = 1_800_000_000_000L
    private fun settle(vararg d: Dev) = repeat(4) { for (a in d) for (b in d) if (a !== b) for (f in a.own()) File(b.carry, "log").apply { mkdirs() }.let { f.copyTo(File(it, f.name), overwrite = true) }; for (x in d) { clock += 1000; x.sync.step() } }
    private fun said(s: Shelf) = s.all().map { i -> "${i.work.authors.map { it.family + " " + it.given }} ${i.work.year} ${i.work.title} vol ${i.work.volume} doi ${i.work.doi} ${i.csl["abstract"] ?: ""} notes ${s.about(i.id).notes.map { it.text }}" }.toSet()

    @Test fun twoDevicesWhoseFilesUseOneKeyForTwoWorksHaveTwoWorksWhicheverBeginsFirst() {
        for (order in 0..2) {
            val a = Dev("Desk$order"); val b = Dev("Laptop$order")
            a.s.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020, ",\n volume = {1},\n doi = {10.5555/salt}") + bib("both2001", "The same paper on both of the devices", "Lee, Bo", 2001)); b.s.g("b.bib", bib("smith2020", "Grain size and storm surges", "Smith, Carl", 2018, ",\n abstract = {About grain}", "book") + bib("both2001", "The same paper on both of the devices", "Lee, Bo", 2001, ",\n volume = {4}"))
            for ((d, w) in listOf(a to "salt", b to "grain")) d.s.arrange { x -> x.each(d.s.all().filter { it.work.key == "smith2020" }.map { it.id }) { it.copy(notes = listOf(Note("n-1", "about $w"))) } }
            // as a library from before: the works stand under the file's key
            for (d in listOf(a, b)) { val v = d.s.syncView(); d.s.synced(v.items.values.associate { i -> i.work.key to Shelf.Item(i.csl + ("id" to i.work.key)) }, v.arranged.copy(about = v.arranged.about.mapKeys { v.items.getValue(it.key).work.key }), emptyMap(), emptySet()); d.again() }
            when (order) { 0 -> { a.sync.step(); settle(a, b) }; 1 -> { b.sync.step(); clock += 5000; settle(b, a) }; else -> { a.sync.step(); clock += 5000; b.sync.step(); settle(a, b) } }
            assertEquals(said(a.s), said(b.s)); assertEquals(said(a.s).joinToString("\n"), 3, a.s.size)
            assertTrue(said(a.s).toString(), "[Smith Ann] 2020 Salt marsh accretion rates vol 1 doi 10.5555/salt  notes [about salt]" in said(a.s)); assertTrue(said(a.s).toString(), "[Smith Carl] 2018 Grain size and storm surges vol  doi  About grain notes [about grain]" in said(a.s))
            assertEquals("the one both had is one, with what each knew", "4", a.s.all().single { it.work.key == "both2001" }.work.volume)
            // later, both joined, a key meets again
            a.s.g("c.bib", bib("lee2001", "Mud of the made-up north", "Lee, Bo", 2001)); b.s.g("d.bib", bib("lee2001", "Counting gulls by ear", "Lee, Mina", 2001)); settle(a, b)
            assertEquals(5, a.s.size); assertEquals(said(a.s), said(b.s))
            val files = (a.own().toList() + b.own().toList()).map { it.length() }; settle(a, b); assertEquals("quiet", files, (a.own().toList() + b.own().toList()).map { it.length() })
        }
    }

    @Test fun devicesThatShareALibraryAlreadyKeepTheNamesTheyAgreedOn() {
        val a = Dev("Desk"); val v = a.s.also { it.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020)) }.syncView()
        a.s.synced(v.items.values.associate { "smith2020" to Shelf.Item(it.csl + ("id" to "smith2020")) }, v.arranged, emptyMap(), emptySet())
        // carried by a version from before: the row stands under the key, and its state says it has joined
        File(a.carry, "log").mkdirs(); File(a.carry, "log/olddevic.00001.jsonl").writeText(SyncLine("dev/olddevic", SyncFold.FLOOR + 5, "olddevic", mapOf("name" to "Desk")).text() + "\n" + SyncLine("w/smith2020", SyncFold.FLOOR + 6, "olddevic", SyncShape.work(a.s.all().single(), About(), null, null, TagNames(emptyMap()))).text() + "\n")
        File(a.home, "sync.json").writeText(Json.write(mapOf("device" to "olddevic", "joined" to true, "wrote" to 2))); a.again(); a.sync.step()
        assertEquals(listOf("smith2020"), a.s.all().map { it.id })
        // a second device joins it, with the same work from the same file: one, under that name
        val b = Dev("Laptop"); b.s.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020)); settle(a, b)
        assertEquals(1, a.s.size); assertEquals(1, b.s.size); assertEquals(a.s.all().single().id, b.s.all().single().id)
    }

    @Test fun aWorkDeletedBeforeTheDevicesAreJoinedStaysDeletedThoughTheOtherReadsTheSameZotero() {
        for (emptied in listOf(false, true)) {
            val z = MadeUpZotero(tmp.newFolder()).build(); val a = Dev("Desk$emptied"); val b = Dev("Laptop$emptied"); val id = "http://zotero.org/users/1234567/items/TANAKA18"
            a.s.bringIn(z.read(), now); a.s.remove(listOf(id), now); if (emptied) a.s.empty(); a.sync.step(); settle(a, b)
            assertNull(b.s.item(id)); val r = b.s.bringIn(z.read(), now); assertEquals(1, r.removedBefore); settle(a, b)
            for (d in listOf(a, b)) assertNull("${d.name} $emptied", d.s.item(id)); assertEquals(a.s.size, b.s.size)
            // and one that came to Zotero and was deleted on the desk between two carryings, which the laptop never had
            z.open().use { c -> z.item(c, "NEWLATE1", "book", mapOf("title" to "A late arrival"), listOf(Triple("author", "Haddad", "Rima"))) }; val late = "http://zotero.org/users/1234567/items/NEWLATE1"
            a.s.bringIn(z.read(), now); clock += 1000; a.sync.step(); a.s.remove(listOf(late), now); clock += 1000; a.sync.step(); settle(a, b); b.s.bringIn(z.read(), now); settle(a, b); for (d in listOf(a, b)) assertNull("${d.name} $emptied: late", d.s.item(late))
            // asked back on purpose it comes
            b.s.bringIn(z.read(), now, again = true); settle(a, b); assertNotNull(a.s.item(id))
        }
    }

    @Test fun whatAReadingTookAwayBeforeIsOfferedBackFromTheLines() {
        val a = Dev("Desk"); a.s.bringIn(MadeUpZotero(zhome).build().read(), now); val some = arrangeMine(a.s)
        a.s.arrange { x -> x.each(some) { o -> o.copy(notes = o.notes.map { n -> if (n.id.startsWith("mine-")) n.copy(from = n.id) else n }) } }; a.sync.step(); clock += 60_000; val whole = mine(a.s)
        // what the reading of a version from before did, all at one moment
        val f = a.s.arrangement.folders.single { it.name == "My folder" }.id
        a.s.arrange { x -> x.each(some) { o -> o.copy(notes = o.notes.filter { "MY NOTE" !in it.text }, folders = o.folders - f) } }; a.sync.note(); clock += 60_000   // (a note is named by its source when the devices meet: by its words here, not by the name it was given)
        // one note I took off myself since is among them: it cannot be told apart, so it is asked and not done
        val st = File(a.home, "sync.json"); st.writeText(st.readText().replace(Regex("\"mended\": \\d+"), "\"mended\": ${clock}")); a.again()
        val l = a.sync.lost(); assertEquals(mine(a.s) + " " + File(a.home, "carry/log").listFiles().orEmpty().flatMap { it.readLines() }.filter { "\"f/$f\"" in it }.joinToString(" | ") { it.take(260) }, 6, l.size); assertEquals(6, l.sumOf { it.notes.size }); assertEquals(6, l.sumOf { it.folders.size })
        val c = a.sync.settleLost(true)!!; assertEquals(whole, mine(a.s)); assertTrue(a.sync.lost().isEmpty()); a.s.undo(c); assertFalse(whole == mine(a.s))
        a.again(); assertTrue(a.sync.lost().isEmpty())
    }

    // ── 4 and 5: one work or two, from files ─────────────────────────────

    /** Brings the second after the first: how many works there are, and whether Duplicates asks about them. */
    private fun pair(a: String, b: String, name: String = "x.bib"): Pair<Int, String> { val s = shelf(); s.g(name, a); val r = s.g(name, b); val d = Doubles.groups(s.placed())
        if (s.size == 2) for (t in listOf(a, b)) { val again = s.g(name, t); assertNull("$t\nagain: ${again.words()} ${again.details}", again.change) }
        return s.size to (if (d.isEmpty()) "" else if (d.any { it.sure }) "sure" else "asked").also { if (s.size == 2 && it.isNotEmpty() && r.maybe + r.beside == 0) throw AssertionError("not said: ${r.words()}") } }

    @Test fun aKeyNeverReplacesAnotherWork() {
        fun two(what: String, a: String, b: String) { val (n, d) = pair(a, b); assertEquals(what, 2, n); assertEquals("$what is not in question", "", d) }
        fun asked(what: String, a: String, b: String) { val (n, d) = pair(a, b); assertEquals(what, 2, n); assertEquals("$what is the person's to say", "asked", d) }
        two("parts", bib("k", "Tidal memory in estuarine sediments, Part I"), bib("k", "Tidal memory in estuarine sediments, Part II"))
        two("volumes in the title", bib("k", "Handbook of made-up coasts, volume 1", kind = "book"), bib("k", "Handbook of made-up coasts, volume 2", kind = "book"))
        two("volumes in the field", bib("k", "Handbook of made-up coasts", more = ",\n volume={1}", kind = "book"), bib("k", "Handbook of made-up coasts", more = ",\n volume={2}", kind = "book"))
        two("annual reports", bib("k", "Annual report of the harbour trust 2019"), bib("k", "Annual report of the harbour trust 2020", year = 2020))
        two("editions", bib("k", "A field guide to made-up shores", year = 2001, more = ",\n edition={1}", kind = "book"), bib("k", "A field guide to made-up shores", year = 2018, more = ",\n edition={3}", kind = "book"))
        two("Introductions by two Smiths", bib("k", "Introduction", "Smith, Ann", more = ",\n booktitle={Mud}", kind = "incollection"), bib("k", "Introduction", "Smith, Carl", more = ",\n booktitle={Grain}", kind = "incollection"))
        two("an A. Smith and a C. Smith", bib("k", "Introduction to made-up tides", "Smith, A."), bib("k", "Introduction to made-up tides", "Smith, C. B."))
        two("a thesis and its article", bib("k", "Tidal memory in made-up sediments"), bib("k", "Tidal memory in made-up sediments", year = 2016, kind = "phdthesis"))
        two("an erratum", bib("k", "Tidal memory in sediments"), bib("k", "Erratum: Tidal memory in sediments"))
        two("第一巻と第二巻", bib("k", "架空の海岸の研究 第一巻", "田中, 玲"), bib("k", "架空の海岸の研究 第二巻", "田中, 玲"))
        asked("a reply", bib("k", "Estuarine sediments and sea level"), bib("k", "Estuarine sediments and sea level: a reply to Lee", year = 2020))
        asked("rats and cats", bib("k", "Effects of drought on rats"), bib("k", "Effects of drought on cats"))
        asked("nitrogen and nitrate", bib("k", "Effects of nitrogen on salt marsh growth"), bib("k", "Effects of nitrate on salt marsh growth", year = 2020))
        asked("a year put right", bib("k", "Tidal memory in estuarine sediments"), bib("k", "Tidal memory in estuarine sediments", year = 2020))
        asked("a letter put right", bib("k", "Tidal memory in estuarine sediments"), bib("k2", "Tidal memory in estuarine sediment"))
        asked("another subtitle and key", bib("k", "Tidal memory in estuarine sediments"), bib("k2", "Tidal memory in estuarine sediments: A made-up study"))
    }

    @Test fun whatIsCertainlyOneWorkIsOne() {
        val base = bib("okafor2019", "Tidal memory in estuarine sediments", "Okafor, Jane A. and Lindqvist, Per", more = ",\n journal={Journal of Coastal Studies},\n volume={12},\n pages={345--367}")
        fun one(what: String, b: String, a: String = base) = assertEquals(what, 1, pair(a, b).first)
        one("title case", bib("okafor2019", "Tidal Memory in Estuarine Sediments", "Okafor, Jane A. and Lindqvist, Per")); one("braces, another key", bib("x", "{T}idal memory in {E}stuarine sediments", "Okafor, Jane A. and Lindqvist, Per")); one("initials and one author", bib("okafor2019", "Tidal memory in estuarine sediments", "Okafor, J."))
        one("name order", bib("x", "Tidal memory in estuarine sediments", "Jane A. Okafor and Per Lindqvist")); one("the journal shortened", bib("x", "Tidal memory in estuarine sediments", "Okafor, J. and Lindqvist, P.", more = ",\n journal={J. Coast. Stud.},\n volume={12},\n pages={345-67}")); one("a letter put right, all else the same", base.replace("sediments", "sediment"))
        one("no year, one key", "@article{okafor2019,\n title={Tidal memory in estuarine sediments},\n author={Okafor, Jane A.}\n}\n")
        val d = ",\n doi={10.5555/jcs.2019.0345}"; one("the DOI as an address", bib("x", "Tidal memory", more = ",\n doi={https://doi.org/10.5555/JCS.2019.0345}"), bib("y", "Tidal memory", more = d)); one("one DOI, a subtitle", bib("x", "Tidal memory in estuarine sediments: a study", more = d), bib("y", "Tidal memory in estuarine sediments", more = d))
        one("accents", bib("x", "La mémoire des marées", "Lévesque, René"), bib("y", "La m{\\'e}moire des mar{\\'e}es", "L{\\'e}vesque, Ren{\\'e}"))
        one("a page nobody signed", "@online{x, title={Tide tables explained}, url={http://www.example.org/tides/}}", "@online{y, title={Tide tables explained}, url={https://example.org/tides}, urldate={2025-12-01}}")
        assertEquals("an ISBN written two ways", 1, pair("@book{a, title={The slow archive}, author={Tanaka, Hiro}, isbn={0-306-40615-2}}", "@book{b, title={The slow archive}, author={Tanaka, Hiro}, year=2018, isbn={978-0-306-40615-7}}").first)
    }

    @Test fun filesWithoutKeysGiveEveryWorkOfTheirs() {
        fun vol(v: Int, end: String = "PB  - Hull Press\n") = ris("A history of the made-up coast", year = 2001, more = "VL  - $v\n$end", ty = "BOOK")
        val three = vol(1) + vol(2) + vol(3); val s = shelf(); assertEquals("3 works added.", s.g("a.ris", three).words()); assertNull(s.g("a.ris", three).change); assertTrue(Doubles.groups(s.placed()).isEmpty())
        val e = shelf(); assertEquals(3, e.g("a.enw", (1..3).joinToString("\n") { "%0 Book\n%A Berg, Ada\n%T A history of the made-up coast\n%V $it\n%D 2001\n" }).added)
        val c = shelf(); assertEquals(3, c.g("a.json", "[" + (1..3).joinToString(",") { """{"id":$it,"type":"book","title":"A history of the made-up coast","volume":"$it","author":[{"family":"Berg","given":"Ada"}],"issued":{"date-parts":[[2001]]}}""" } + "]").added)
        assertEquals("two editions of one year", 2, pair(ris("A field guide to made-up shores", year = 2018, more = "ET  - 2\n", ty = "BOOK"), ris("A field guide to made-up shores", year = 2018, more = "ET  - 3\n", ty = "BOOK"), "x.ris").first)
        assertEquals("Editorial in two issues", 2 to "", pair(ris("Editorial", "Smith, Ann", 2020, "JO  - Journal of Mud\nVL  - 1\nIS  - 1\n"), ris("Editorial", "Smith, Ann", 2020, "JO  - Journal of Mud\nVL  - 1\nIS  - 2\n"), "x.ris"))
        // a book, and then its chapters, all with the book's DOI, in either kind of file; and Duplicates has nothing to say of them
        val doi = ",\n doi = {10.5555/book.2019}"
        for (i in 0..1) { val s2 = shelf(); if (i == 0) { s2.g("a.bib", bib("b", "The made-up handbook of tides", more = doi, kind = "book")); s2.g("b.bib", bib("c", "Sediment memory", "Okafor, Jane", more = "$doi,\n booktitle={The made-up handbook of tides}", kind = "incollection") + bib("d", "Mud", "Lee, Bo", more = "$doi,\n booktitle={The made-up handbook of tides}", kind = "incollection")) }
            else { s2.g("a.ris", ris("The made-up handbook of tides", more = "DO  - 10.5555/book.2019\n", ty = "BOOK")); s2.g("b.ris", ris("Sediment memory", "Okafor, Jane", more = "DO  - 10.5555/book.2019\n", ty = "CHAP") + ris("Mud", "Lee, Bo", more = "DO  - 10.5555/book.2019\n", ty = "CHAP")) }
            assertEquals(3, s2.size); assertTrue(Doubles.groups(s2.placed()).isEmpty()) }
        // two chapters by one author too
        assertEquals(2 to "", pair(bib("d", "Mud and what it keeps", "Lee, Bo", more = doi, kind = "incollection"), bib("e", "Silt of the northern shore", "Lee, Bo", more = doi, kind = "incollection")))
    }

    @Test fun keysThatChangedPlacesInANewerExportChangeNothingOfWhatIsMine() {
        val s = shelf(); val one = "Tidal memory in estuarine sediments, Part I"; val two = "Tidal memory in estuarine sediments, Part II"
        s.g("a.bib", bib("berg2019", one, more = ",\n volume={1}") + bib("berg2019a", two, more = ",\n volume={2}")); val id = s.all().single { it.work.title == one }.id; s.arrange { it.with(id, About(tags = listOf(Tag("MINE")))) }
        assertNull(s.g("a.bib", bib("berg2019", two, more = ",\n volume={2}") + bib("berg2019a", one, more = ",\n volume={1}")).change); assertEquals(2, s.size); assertEquals(one, s.item(id)!!.work.title); assertTrue(s.about(id).tagged("MINE"))
    }

    @Test fun aRecordThatFitsTwoUnlikeWorksJoinsNeither() {
        val s = shelf(); s.g("a.ris", ris("Letters from the made-up harbour office", more = "SP  - 3\n") + ris("Letters from the made-up harbour office", more = "SP  - 41\n")); assertEquals(2, s.size)
        val b = s.g("b.ris", ris("Letters from the made-up harbour office")); assertEquals(1, b.added); assertEquals(1, b.maybe); assertEquals(3, s.size); assertTrue(Doubles.groups(s.placed()).none { it.sure && it.works.size > 2 })
    }

    @Test fun theSameWorksSaidToBeTwoAreNotShownAgain() {
        val s = shelf(); s.g("a.bib", bib("k", "Effects of drought on rats") + bib("m", "Effects of drought on cats")); val (x, y) = s.all().map { it.id }
        assertEquals(1, Doubles.groups(s.placed(), s.arrangement.apart).size); s.notVersions(x, y); assertTrue(Doubles.groups(s.placed(), s.arrangement.apart).isEmpty())
    }

    @Test fun anEntryPutRightInTheFileIsAskedAboutAndNeverDecided() {
        val rest = (1..5).joinToString("") { bib("other$it", "Work of its own on shore number $it", "Lee, Bo", 2000 + it) }
        val t = "Tidal memory in estuarine sediments"
        fun over(what: String, more: String, vararg l: String) { val s = shelf(); s.g("mine.bib", more + l[0]); val id = s.all().first { it.work.key == "berg2019" }.id; s.arrange { a -> a.with(id, About(notes = listOf(Note("n", "mine")))) }; val n = s.size
            for (e in l.drop(1)) { val was = s.item(id)!!.csl; val b = s.g("mine.bib", more + e); assertEquals("$what: ${b.words()}", listOf(id), b.asks.map { it.old }); assertEquals(what, n + 1, s.size); assertEquals("nothing is decided", was, s.item(id)!!.csl); assertTrue(b.asks[0].lines.toString(), b.asks[0].lines.isNotEmpty())
                val two = s.export(Out.EVERYTHING); val c = s.putRight(b.asks.map { it.old to it.new }, now); assertEquals(what, n, s.size); assertTrue(s.bin().isEmpty()); val one = s.export(Out.EVERYTHING)
                val r = s.undo(c); assertEquals(two, s.export(Out.EVERYTHING)); s.undo(r); assertEquals(one, s.export(Out.EVERYTHING)) }
            assertEquals(what, Same.entry(Shelf.gathered("x.bib", l.last()).works.single().csl), Same.entry(s.item(id)!!.csl)); assertEquals(1, s.about(id).notes.size); val b = s.g("mine.bib", more + l.last()); assertNull(b.words(), b.change); s.g("mine.bib", more + l[l.size - 2]); assertEquals("an older export of it is that work too", n, s.size) }
        for (more in listOf(rest, "")) {
            over("a title, again and again", more, bib("berg2019", "Tidal memory in estuarin sediments"), bib("berg2019", t), bib("berg2019", "$t: a study"), bib("berg2019", "$t: a long study"))
            over("a year", more, bib("berg2019", t, year = 2018), bib("berg2019", t), bib("berg2019", t, year = 2020))
            over("a DOI", more, bib("berg2019", t, more = ", doi={10.5555/a}"), bib("berg2019", t, more = ", doi={10.5555/b}")); over("a kind", more, bib("berg2019", t), bib("berg2019", t, kind = "incollection"))
        }
        // a colleague's file with the same keys and works, and another paper under mine: two, whatever else is the same
        for ((a, b) in listOf(bib("berg2019", t) to bib("berg2019", "$t: methods"), bib("berg2019", "Effects of nitrogen on salt marsh growth") to bib("berg2019", "Effects of nitrate on salt marsh growth"), bib("berg2019", t, more = ", doi={10.5555/m1}") to bib("berg2019", t, more = ", doi={10.5555/m2}"))) {
            val s = shelf(); s.g("mine.bib", rest + a); val id = s.all().first { it.work.key == "berg2019" }.id; val was = s.item(id)!!.csl; s.g("theirs.bib", rest + b); assertEquals(b, 7, s.size); assertEquals(was, s.item(id)!!.csl) }
        // the old work is still in the file under another key: nothing to ask
        val r = shelf(); r.g("mine.bib", bib("berg2019", "Effects of drought on rats")); assertTrue(r.g("mine.bib", bib("berg2019", "Effects of drought on cats") + bib("berg2019a", "Effects of drought on rats", more = ", volume={3}")).asks.isEmpty()); assertEquals(2, r.size)
        r.g("mine.bib", bib("berg2019", "Counting gulls by ear")).let { assertTrue(it.asks.isEmpty()) }; assertEquals(3, r.size)
        // what the person changed here stays, also when they say it is the same work
        val m = shelf(); m.g("a.bib", bib("k", t, year = 2018)); val k = m.all().single().id; m.keep(k, m.item(k)!!.work.copy(title = "My own words"), now); val q = m.g("a.bib", bib("k", t, year = 2019)); assertEquals(1, q.asks.size); m.putRight(q.asks.map { it.old to it.new }, now); assertEquals("My own words", m.all().single().work.title); assertEquals(2019, m.all().single().work.year)
    }

    @Test fun aWorkWhoseTitleWasEditedInTheReleasedVersionIsAskedAbout() {
        val dir = tmp.newFolder(); File(dir, "library.json").writeText("""[{"id":"smith2020","type":"article-journal","title":"My own words for it","author":[{"family":"Smith","given":"Ann"}],"issued":{"date-parts":[[2020]]},"custom":{"eureferences":{"added":"2026-12-20T10:00:00Z","edited":true}}}]""")
        val s = shelf(dir); val b = s.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020, ", volume={3}")); assertEquals(b.words(), 1, b.asks.size); s.putRight(b.asks.map { it.old to it.new }, now)
        assertEquals(1, s.size); assertEquals("My own words for it", s.all().single().work.title); assertEquals("3", s.all().single().work.volume); assertNull(s.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020, ", volume={3}")).change); assertEquals(1, s.size)
    }

    @Test fun worksWhoseTitlesDifferOnlyInANumberAreEachTheirOwnInFilesAndOverTheCarry() {
        val roman = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"); val titles = (1..40).flatMap { listOf("Work $it", "Report $it", "Working paper no. $it on made-up tides") } + (1..12).map { "History of the made-up coast, Volume $it" } + roman.map { "Tidal memory, Part $it" }
        fun file(l: List<String>, key: String = "w", more: String = "") = l.withIndex().joinToString("") { (i, t) -> "@article{$key$i, title={$t}, author={Berg, Ada}$more}\n" }
        for (more in listOf("", ", year=2020")) {
            val a = Dev("Desk"); val b = Dev("Phone"); val one = a.s.g("a.bib", file(titles, more = more)); assertEquals(one.words(), titles.size, a.s.size); assertEquals("each its own key", titles.withIndex().associate { (i, t) -> "w$i" to t }, a.s.all().associate { it.work.key to it.work.title }); assertNull(a.s.g("a.bib", file(titles, more = more)).change)
            fun ids(d: Dev) = d.s.all().associate { it.id to it.work.title }
            // carried to a device that has none: the same works under the same ids, whatever they are called
            a.sync.step(); val mine = ids(a); assertEquals(titles.size, mine.size); settle(a, b); assertEquals(mine, ids(b)); assertEquals(mine, ids(a))
            // a title changed on one until it is another's to the letter: still two, under their own ids
            val x = b.s.all().single { it.work.title == "Report 7" }; b.s.keep(x.id, x.work.copy(title = "Report 8"), now); clock += 1000; b.sync.note(); settle(a, b); a.again(); b.again(); assertEquals(mine + (x.id to "Report 8"), ids(a)); assertEquals(ids(a), ids(b))
        }
        // both had brought the same file in for themselves: each number meets its own
        val a = Dev("Desk"); val b = Dev("Phone"); a.s.g("a.bib", file(titles, more = ", year=2020")); b.s.g("b.bib", file(titles.reversed(), "k", ", year=2020")); settle(a, b)
        for (d in listOf(a, b)) assertEquals(titles.sorted(), d.s.all().map { it.work.title }.sorted()); assertEquals(a.s.all().associate { it.id to it.work.title }, b.s.all().associate { it.id to it.work.title })
    }

    @Test fun doingAgainADeleteOfAWorkThatWasChangedSinceTakesNothingOffIt() {
        val s = shelf(); s.g("a.bib", bib("one", "Salt marsh accretion rates")); val id = s.all().single().id; s.arrange { it.with(id, About(notes = listOf(Note("n", "mine")))) }
        val gone = s.remove(listOf(id), now); val again = s.undo(gone); s.keep(id, s.item(id)!!.work.copy(volume = "9"), now); s.undo(again)
        assertEquals(1, s.size); assertEquals(1, s.about(id).notes.size); assertTrue(s.bin().isEmpty())
    }

    @Test fun anotherPublisherDegreeVersionTranslatorOrAddressIsAsked() {
        fun asked(what: String, a: String, b: String) = assertEquals(what, 2 to "asked", pair(a, b))
        val t = "Tidal memory of the coast"
        asked("two theses", bib("a", t, more = ", school={Hull}", kind = "phdthesis"), bib("b", t, more = ", school={Hull}", kind = "mastersthesis")); asked("two schools", bib("a", t, more = ", school={Hull}", kind = "phdthesis"), bib("b", t, more = ", school={Leeds}", kind = "phdthesis"))
        for (k in listOf("dataset", "software")) asked("$k 1 and 2", bib("a", t, more = ", version={1.0}", kind = k), bib("b", t, more = ", version={2.0}", kind = k))
        asked("publishers", bib("a", t, more = ", publisher={Quay}", kind = "book"), bib("b", t, more = ", publisher={Harbour}", kind = "book")); asked("translators", bib("a", t, more = ", translator={Lee, Bo}", kind = "book"), bib("b", t, more = ", translator={Marsh, Willa}", kind = "book"))
        asked("institutions", bib("a", t, more = ", institution={Quay Trust}", kind = "techreport"), bib("b", t, more = ", institution={Harbour Board}", kind = "techreport")); asked("addresses", bib("a", t, more = ", url={https://a.example/x}", kind = "online"), bib("b", t, more = ", url={https://b.example/y}", kind = "online"))
        asked("Wei and Weiming", bib("a", t, "Wang, Wei"), bib("b", t, "Wang, Weiming")); assertEquals("W. and Weiming", 1, pair(bib("a", t, "Wang, W."), bib("b", t, "Wang, Weiming")).first)
    }

    @Test fun aWorkEditedInTheReleasedVersionIsStillKnownForItsFiles() {
        val dir = tmp.newFolder(); val was = "Salt marsh accretion rates"; val m = Platform.sha256(Names.fold(was)).take(6).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
        File(dir, "library.json").writeText("""[{"id":"smith2020","citation-key":"smith2020","type":"article-journal","title":"My own words for it","author":[{"family":"Smith","given":"Ann"}],"issued":{"date-parts":[[2020]]},"custom":{"eureferences":{"added":"2026-12-20T10:00:00Z","edited":true,"came":"$m"}}}]""")
        val s = shelf(dir); s.g("a.bib", bib("smith2020", was, "Smith, Ann", 2020, ", volume={3}")); assertEquals(1, s.size); assertEquals("My own words for it", s.all().single().work.title); assertEquals("3", s.all().single().work.volume)
        s.g("b.bib", bib("smith2020", was, "Smith, Carl", 2020)); assertEquals("another person's is another", 2, s.size)
    }

    @Test fun whatWasDoneBeforeTheFirstSharingIsStillTakenBackAfterIt() {
        val a = Dev("Desk"); a.s.g("a.bib", bib("one", "Salt marsh accretion rates") + bib("two", "Counting gulls by ear", "Lee, Bo") + bib("three", "Harbour ledgers", "Okafor, Jane")); val v = a.s.syncView()
        a.s.synced(v.items.values.associate { i -> i.work.key to Shelf.Item(i.csl + ("id" to i.work.key)) }, v.arranged, emptyMap(), emptySet()); a.again()
        val tag = a.s.arrange { it.with("one", About(tags = listOf(Tag("wet")))) }; a.s.keep("two", a.s.item("two")!!.work.copy(title = "Mine"), now); val title = a.s.keptChange!!; val gone = a.s.remove(listOf("three"), now)
        a.sync.step(); assertTrue(a.s.all().none { it.id in setOf("one", "two") })
        val again = a.s.undo(gone); assertEquals(3, a.s.size); assertTrue(a.s.bin().isEmpty()); a.s.undo(again); assertEquals(2, a.s.size); assertEquals(1, a.s.bin().size); a.s.undo(a.s.remove(emptyList())); a.s.restore(a.s.bin().map { it.item.id })
        a.s.undo(title); assertEquals("Counting gulls by ear", a.s.all().single { it.work.key == "two" }.work.title); a.s.undo(tag); assertTrue(a.s.all().all { a.s.about(it.id).tags.isEmpty() }); assertEquals(3, a.s.size); assertEquals(3, a.s.all().map { it.id }.toSet().size)
        a.sync.note(); a.again(); assertEquals(3, a.s.size)
    }

    // ── 7 and 8: a file brings a work up to date field by field ──────────

    private val full = """[{"id":"okafor2019","type":"article-journal","title":"Tidal memory in estuarine sediments","author":[{"family":"Okafor","given":"Jane A."},{"family":"Lindqvist","given":"Per"}],"issued":{"date-parts":[[2019,3,4]]},"container-title":"Journal of Coastal Studies","volume":"12","issue":"3","page":"345-367","DOI":"10.5555/jcs.2019.0345","abstract":"A long abstract the person wants to keep.","URL":"https://example.org/a","ISSN":"1234-5678","language":"en","PMID":"99999999","note":"Read on the train"}]"""

    @Test fun aPoorerFileWipesNothingAndARicherOneAdds() {
        val s = shelf(); s.g("full.json", full); val was = s.all().single().csl
        val b = s.g("colleague.bib", "@article{okafor2019,\n title={Tidal memory in estuarine sediments},\n author={Okafor, J.},\n year=2019\n}\n"); assertEquals(1, s.size); assertNull(b.words() + b.details, b.change); assertEquals(was, s.all().single().csl)
        val t = shelf(); t.g("poor.ris", ris("Tidal memory in estuarine sediments", "Okafor, J.", more = "AU  - Lindqvist, P.\n")); val r = t.g("full.json", full); assertEquals(1, t.size); assertEquals(1, r.updated)
        val c = t.all().single().csl; for (k in listOf("DOI", "abstract", "volume", "issue", "page", "author", "issued", "PMID")) assertEquals(k, was[k], c[k]); assertTrue(r.details.toString(), r.details.any { it.startsWith("Brought up to date: Okafor") && "DOI" in it && "Abstract" in it })
        // the poor one again takes nothing back
        assertNull(t.g("poor.ris", ris("Tidal memory in estuarine sediments", "Okafor, J.")).change)
    }

    @Test fun aWorkChangedHereTakesTheRestAndKeepsWhatIsMineAndIsSaid() {
        val s = shelf(); fun file(title: String, more: String = "") = "@article{k, title={$title}, author={Berg, Ada}, year=2019, publisher={Hull Press}$more}"
        s.g("a.bib", file("Tidal memory in the estuary")); val id = s.all().single().id; s.keep(id, s.item(id)!!.work.copy(publisher = "My own press"), now)
        val b = s.g("a.bib", file("Tidal memory in the estuary", ", volume={9}, doi={10.5555/x}, abstract={New}")); assertEquals(1, b.updated); assertEquals(0, b.keptYours)
        assertEquals("My own press", s.item(id)!!.work.publisher); assertEquals("9", s.item(id)!!.work.volume); assertEquals("New", s.item(id)!!.csl["abstract"])
        val c = s.g("a.bib", file("Tidal memory in the estuary", ", volume={9}, doi={10.5555/x}, abstract={Newer}").replace("Hull Press", "Quay Books")); assertEquals(1, c.keptYours); val q = c.asks.single().lines; assertTrue(q.toString(), q.any { "My own press" in it && "Quay Books" in it }); assertEquals("a longer one says more, and is taken", "Newer", s.item(id)!!.csl["abstract"]); assertEquals("My own press", s.item(id)!!.work.publisher)
        // a title of my own does not close the work to its file, nor double it when the file's title changes too, with its DOI to know it by
        s.keep(id, s.item(id)!!.work.copy(title = "Mine"), now); assertEquals(0, s.g("a.bib", file("Tidal memory in the estuary: a study", ", volume={9}, doi={10.5555/x}, pages={1--9}")).added); assertEquals("Mine", s.item(id)!!.work.title); assertEquals("1–9", s.item(id)!!.work.pages)
        // a field I took out stays out
        s.keepCsl(id, s.item(id)!!.csl - "abstract", now); s.g("a.bib", file("Tidal memory in the estuary: a study", ", volume={9}, doi={10.5555/x}, abstract={Newer}")); assertNull(s.item(id)!!.csl["abstract"])
    }

    @Test fun twoNotesOfTwoPeopleOnOneWorkAreTwoNotes() {
        val s = shelf(); s.g("a.bib", bib("k", "Tidal memory in the estuary", more = ",\n annotation={What I think of it}")); s.g("b.bib", bib("k", "Tidal memory in the estuary", more = ",\n annotation={What a colleague thinks}"))
        assertEquals(1, s.size); assertEquals(setOf("What I think of it", "What a colleague thinks"), s.about(s.all().single().id).notes.map { it.text }.toSet())
    }

    @Test fun aZoteroThatWasGivenAnAccountKeepsItsItems() {
        fun z(at: String, title: String) = """[{"id":"http://zotero.org/users/${'$'}at/items/ABCD2345","type":"book","title":"${'$'}title","author":[{"family":"Berg","given":"Ada"}]}]"""
        val s = shelf(); s.g("a.json", z("local/aB3dE9fG", "A made-up book of tides")); s.g("b.json", z("1234567", "A made-up book of tides, put right")); assertEquals(1, s.size)
    }

    @Test fun whatWasDeletedStaysDeletedWhateverTheFileCallsItAndComesBackAsItWas() {
        val s = shelf(); val f = bib("k", "Tidal memory in the estuary"); s.g("a.bib", f); val id = s.all().single().id; s.arrange { it.with(id, About(notes = listOf(Note("n", "mine")))) }; s.remove(listOf(id), now)
        val b = s.g("a.bib", f.replace("{k,", "{other,")); assertEquals(1, b.removedBefore); assertEquals(0, s.size); assertTrue(b.details.toString(), b.details.any { it.startsWith("Left out because you deleted it here: Berg") })
        assertEquals("an unlike work under the deleted one's key comes", 1, s.g("b.bib", bib("k", "Counting gulls by ear", "Lee, Bo")).added)
        s.g("a.bib", f, again = true); assertEquals("with my note", listOf("mine"), s.about(id).notes.map { it.text })
        s.remove(listOf(id), now); s.empty(); assertEquals("and emptied out of the bin", 1, s.g("a.bib", f).removedBefore)
    }

    @Test fun aLibraryFromBeforeOpensAsItWasAndItsFilesStillKnowTheirWorks() {
        val dir = tmp.newFolder(); File(dir, "library.json").writeText("""[{"id":"smith2020","citation-key":"smith2020","type":"article-journal","title":"Salt marsh accretion rates","author":[{"family":"Smith","given":"Ann"}],"issued":{"date-parts":[[2020]]},"custom":{"eureferences":{"added":"2026-12-20T10:00:00Z","came":"abcdefabcdef"}}},
            {"id":"smith2020/2","citation-key":"smith2020","type":"article-journal","title":"Grain prices of a made-up town","author":[{"family":"Smith","given":"Carl"}],"issued":{"date-parts":[[2020]]},"custom":{"eureferences":{"added":"2026-12-20T10:00:00Z","came":"123456abcdef"}}}]""")
        val was = File(dir, "library.json").readText(); val s = shelf(dir); assertEquals(setOf("smith2020", "smith2020/2"), s.all().map { it.id }.toSet()); assertEquals(was, File(dir, "library.json").readText())
        assertNull(s.g("b.bib", bib("smith2020", "Grain prices of a made-up town", "Smith, Carl", 2020)).change)
        assertEquals(1, s.g("a.bib", bib("smith2020", "Salt marsh accretion rates", "Smith, Ann", 2020, ",\n volume={3}")).updated); assertEquals("3", s.item("smith2020")!!.work.volume); assertEquals(2, s.size)
    }
}
