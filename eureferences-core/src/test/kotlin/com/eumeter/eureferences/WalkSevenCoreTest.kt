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

    private fun csl(title: String, who: String = "Berg, Ada", year: Int = 2019, id: String = "", type: String = "article-journal", more: Map<String, Any?> = emptyMap()) = linkedMapOf<String, Any?>("type" to type, "title" to title, "author" to listOf(mapOf("family" to who.substringBefore(","), "given" to who.substringAfter(", "))), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble())))).also { if (id.isNotEmpty()) it["id"] = id } + more
    private fun item(csl: Map<String, Any?>, uri: String) = LiveItem(mapOf("id" to 7.0, "uris" to listOf(uri), "itemData" to csl))
    private fun z(n: Int) = "http://zotero.org/users/1/items/ABCD${2222 + n}"
    private fun cited(shown: String, vararg i: LiveItem) = LiveCitation.of(i.toList(), Styled(shown))

    // ── 1: what two devices read from one Zotero is there once ───────────

    /** What a library holds of folders and notes, by what a person sees. */
    private fun seen(d: Dev): List<Any> { val a = d.s.arrangement; return listOf(a.folders.size, a.folders.map { a.path(it.id).joinToString("/") }.sorted(), a.loose.map { it.note.text }.sorted(), a.about.entries.associate { (k, x) -> k to listOf(x.folders.map { a.path(it).joinToString("/") }.sorted(), x.notes.map { it.text }.sorted(), x.tags.map { it.name }.sorted()) }.toSortedMap().toString()) }

    @Test fun twoDevicesThatEachReadTheSameZoteroHaveItsFoldersAndNotesOnce() {
        val z = MadeUpZotero(tmp.newFolder()).build(extra = 20, extraFolders = 8); val alone = Dev("One"); alone.s.bringIn(z.read(), now); val right = seen(alone)
        for (how in 0..2) { val a = Dev("Desk"); val b = Dev("Laptop")
            when (how) { 0 -> { a.s.bringIn(z.read(), now); b.s.bringIn(z.read(), now); settle(a, b) }                              // each read, then shared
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

}
