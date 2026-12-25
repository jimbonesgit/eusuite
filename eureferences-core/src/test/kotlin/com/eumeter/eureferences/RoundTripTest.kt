package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random

/**
 * NOTHING LOST, MIXED OR DOUBLED ON ANY WAY OUT AND BACK (docs/EUREFERENCES.md "What a work is"), over many made-up
 * libraries: each format out and in again three times, into the library itself and into an empty one; two devices in
 * every order; Zotero read again after each. What is counted is counted exactly.
 */
class RoundTripTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-25T10:00:00Z"
    private fun shelf(dir: File = tmp.newFolder()) = Shelf(dir) { f, t -> f.writeText(t) }
    private var clock = 1_800_000_000_000L

    /** Works made to look alike: parts, volumes, editions, issues of one name, a book and its chapters under one DOI, two people of one family name and year, works without an author, a year or a title of any use. */
    private fun works(r: Random, n: Int): List<Map<String, Any?>> {
        val out = ArrayList<Map<String, Any?>>(); val topics = listOf("salt marsh", "tidal memory", "estuarine sediment", "harbour ledgers", "gulls & herons", "50% of tides", "l'été à Saint-Malo", "Übergezeiten", "潮汐の記憶と記録", "Приливы и память")
        fun who(k: Int) = listOf(mapOf("family" to "Smith", "given" to "Ann"), mapOf("family" to "Smith", "given" to "Carl"), mapOf("family" to "Okafor", "given" to "Jane A."), mapOf("family" to "Lévesque", "given" to "René"), mapOf("family" to "Müller", "given" to "Jörg P."), mapOf("family" to "田中", "given" to "玲"), mapOf("literal" to "World Health Organization"), mapOf("family" to "van der Berg", "given" to "Ada"))[k % 8]
        fun date(y: Int, m: Int = 0, d: Int = 0) = mapOf("date-parts" to listOf(listOf(y, m, d).filter { it > 0 }.map { it.toDouble() }))
        var k = 0
        fun add(type: String, title: String, vararg f: Pair<String, Any?>) { val m = LinkedHashMap<String, Any?>(); m["type"] = type; m["title"] = title; for ((a, b) in f) if (b != null) m[a] = b; out += m; k++ }
        while (out.size < n) { val t = topics[r.nextInt(topics.size)]; val y = 1990 + r.nextInt(30); val w = listOf(who(r.nextInt(8))) + (if (r.nextBoolean()) listOf(who(r.nextInt(6))) else emptyList()); val id = k
            when (r.nextInt(9)) {
                0 -> for (v in 1..3) add("book", "A history of the made-up $t", "author" to w.take(1), "issued" to date(y), "volume" to "$v", "publisher" to "Hull Press")
                1 -> for (i in 1..2) add("article-journal", "Editorial", "author" to w.take(1), "issued" to date(y), "container-title" to "Journal of $t", "volume" to "${4 + id}", "issue" to "$i")
                2 -> { val doi = "10.5555/book.$id"; add("book", "The made-up handbook of $t $id", "editor" to w.take(1), "issued" to date(y), "DOI" to doi, "ISBN" to "978-0-00-0$id".take(13)); for (c in listOf("Mud", "Sand", "Silt")) add("chapter", "$c of the $t", "author" to listOf(who(c.length + id)), "issued" to date(y), "container-title" to "The made-up handbook of $t $id", "DOI" to doi, "page" to "${c.length}1-${c.length}9") }
                3 -> for (p in listOf("Part I", "Part II")) add("article-journal", "On the $t of made-up coasts, $p", "author" to w, "issued" to date(y, 3), "container-title" to "Journal of Mud", "volume" to "$id", "page" to if (p == "Part I") "1-9" else "10-19", "abstract" to "First.\n\nSecond of $p.")
                4 -> for (e in listOf(1, 3)) add("book", "A field guide to $t", "author" to w.take(1), "issued" to date(y + e), "edition" to "$e", "publisher" to "Quay Books", "publisher-place" to "Lund")
                5 -> for (s in 0..1) add("article-journal", "Counting $t by ear in $id", "author" to listOf(who(s)), "issued" to date(y, 5, 6), "container-title" to "Shore Letters", "page" to "${s * 10 + 1}-${s * 10 + 4}", "DOI" to "10.5555/ear.$id.$s", "URL" to "https://example.org/a_b/$id?x=1&s=$s", "ISSN" to "1234-5678", "language" to "en")
                6 -> { add("webpage", "Tide tables explained, $t", "URL" to "https://example.org/tides/$id", "accessed" to date(2025, 12, 1), "container-title" to "Made-up Tides"); add("report", "Annual report $y of the $t trust", "issued" to date(y), "number" to "$id", "publisher" to "Shore Trust") }
                7 -> { add("thesis", "Memory and $t number $id", "author" to w.take(1), "issued" to date(y), "publisher" to "University of Somewhere", "genre" to "PhD thesis"); add("article-journal", "Memory and $t number $id", "author" to w.take(1), "issued" to date(y + 1), "container-title" to "Journal of Mud") }
                else -> { add("article-newspaper", "Notes from the $t", "author" to w.take(1), "issued" to date(y, 1 + r.nextInt(12), 1 + r.nextInt(28)), "container-title" to "The Made-up Times", "page" to "$id"); add("document", "Field notes $id"); add("paper-conference", "A made-up talk on $t, $id", "author" to w, "issued" to date(y), "container-title" to "Proceedings of the Shore Meeting") }
            } }
        // keys as people have them: many the same
        return out.distinctBy { Same.entry(it) }.mapIndexed { i, m -> val f = Json.obj(Json.list(m["author"]).firstOrNull()); if (r.nextInt(4) == 0) m else m + ("citation-key" to (Json.text(f?.get("family")).filter { it.code < 128 && it.isLetter() }.lowercase().ifEmpty { "anon" } + (CslJson.year(m["issued"]).first ?: "")) + "x$i") }
    }
    private fun library(seed: Int, n: Int = 40, addresses: Boolean = false): Shelf {
        val r = Random(seed.toLong()); val s = shelf(); val l = works(r, n).mapIndexed { i, m -> if (addresses) m + ("id" to "http://zotero.org/users/77/items/" + i.toString().padStart(8, 'A')) else m }
        val b = s.bringIn(Gathered(l.map { Gathered.One(it, "") }), now); assertEquals("seed $seed: ${b.words()}", l.size, s.size)
        val f = s.newFolder("Thesis").first; val g = s.newFolder("Chapter 1", f.id).first
        s.arrange { a -> a.copy(about = s.all().withIndex().associate { (i, x) -> x.id to About(if (i % 3 == 0) listOf(g.id) else if (i % 5 == 0) listOf(f.id) else emptyList(), if (i % 4 == 0) listOf(Tag("wet"), Tag("no. $i")) else emptyList(), if (i % 6 == 0) listOf(Note("n$i", "A note on $i\nin two lines & more", now)) else if (i % 7 == 0) listOf(Note("a$i", "One of $i", now), Note("b$i", "Two of $i", now)) else emptyList(), if (i % 8 == 0) listOf(Linked("/home/made/up/$i.pdf", "")) else emptyList()) }.filterValues { !it.isEmpty }) }
        return s
    }
    /** Everything of a library that a person has, whatever its works are called inside. */
    private fun counted(s: Shelf): String { val a = s.arrangement
        return s.all().map { i -> val x = a.of(i.id); Same.entry(i.csl) + " | " + x.folders.map { a.path(it).joinToString("/") }.sorted() + x.tags.map { it.name }.sorted() + x.notes.map { it.text }.sorted() + x.files.map { it.path }.sorted() }.sorted().joinToString("\n") }

    @Test fun ourOwnFilesOfEveryKindComeBackIntoTheLibraryAsNoNews() {
        for (seed in 1..12) { val s = library(seed); val was = counted(s)
            for (round in 1..3) for (o in Out.values()) { val b = s.bringIn(Shelf.gathered("x." + o.ending, s.export(o)), now); assertNull("seed $seed $o round $round: ${b.words()} ${b.yours.take(3)} ${b.details.take(5)}", b.change); assertEquals("seed $seed $o", was, counted(s)) } }
    }

    @Test fun ourOwnFilesOfEveryKindMakeTheSameLibraryElsewhere() {
        for (seed in 1..12) { val s = library(seed)
            for (o in Out.values()) { var from = s; var first = ""
                for (round in 1..3) { val t = shelf(); val b = t.bringIn(Shelf.gathered("x." + o.ending, from.export(o)), now); assertEquals("seed $seed $o round $round: ${b.words()} ${b.details.take(6)}", s.size, t.size); assertEquals("$o ${b.details}", 0, b.twice)
                    fun notes(x: Shelf) = x.all().sumOf { x.arrangement.of(it.id).notes.size }
                    fun tags(x: Shelf) = x.all().sumOf { x.arrangement.of(it.id).tags.size }
                    fun filed(x: Shelf) = x.all().sumOf { x.arrangement.of(it.id).folders.size }
                    fun files(x: Shelf) = x.all().sumOf { x.arrangement.of(it.id).files.size }
                    if (o != Out.CSL) { assertEquals("seed $seed $o: tags", tags(s), tags(t)); assertEquals("seed $seed $o: files", files(s), files(t)); assertEquals("seed $seed $o: notes", notes(s), notes(t)) }
                    if (o == Out.EVERYTHING || o == Out.RDF || o == Out.BIBLATEX || o == Out.BIBTEX) assertEquals("seed $seed $o: filings", filed(s), filed(t))
                    if (o == Out.EVERYTHING) assertEquals("seed $seed", counted(s), counted(t))
                    // what a format cannot hold is lost once and not a little more each time
                    if (round == 1) first = counted(t) else assertEquals("seed $seed $o round $round", first, counted(t)); from = t } } }
    }

    @Test fun oneLibraryThroughEveryFormatInTurnIsStillThatLibrary() {
        for (seed in 21..26) { val s = library(seed); val t = shelf(); t.bringIn(Shelf.gathered("x.json", s.export(Out.EVERYTHING)), now); val was = counted(t)
            for (o in listOf(Out.RIS, Out.BIBLATEX, Out.RDF, Out.BIBTEX, Out.CSL, Out.EVERYTHING, Out.RIS)) { val b = t.bringIn(Shelf.gathered("x." + o.ending, s.export(o)), now); assertEquals("seed $seed $o ${b.words()} ${b.details.take(5)} ${b.yours.take(5)}", was, counted(t)) } }
    }

    private inner class Dev(val s: Shelf, val home: File, val name: String) { val carry = File(home, "carry"); val sync = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { now }, { clock }); fun own() = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty() }
    private fun carry(vararg d: Dev) { for (a in d) for (b in d) if (a !== b) for (f in a.own()) f.copyTo(File(File(b.carry, "log").apply { mkdirs() }, f.name), overwrite = true) }

    @Test fun twoDevicesWithFilesOfTheSameWorksEndWithEveryWorkOnceWhateverTheOrder() {
        for (seed in 31..36) for (order in 0..3) {
            val all = library(seed, 30); val text = all.export(Out.EVERYTHING); val from = listOf(Out.BIBLATEX, Out.RIS, Out.RDF, Out.CSL)
            val da = tmp.newFolder(); val db = tmp.newFolder(); val a = Dev(shelf(da), da, "Desk"); val b = Dev(shelf(db), db, "Laptop")
            // the desk has the library; the laptop has its own copy out of a file, with a note of its own on each of five works
            a.s.bringIn(Shelf.gathered("x.json", text), now); b.s.bringIn(Shelf.gathered("x." + from[order].ending, all.export(from[order])), now); val some = b.s.all().take(5).map { it.id }
            b.s.arrange { x -> var y = x; for ((i, id) in some.withIndex()) y = y.with(id, y.of(id).let { it.copy(notes = it.notes + Note("lap$i", "Laptop's own $i", now)) }); y }
            when (order) { 0 -> { a.sync.step(); carry(a, b); b.sync.step() }; 1 -> { b.sync.step(); carry(a, b); clock += 5000; a.sync.step() }; else -> { a.sync.step(); clock += 5000; b.sync.step() } }
            repeat(4) { carry(a, b); clock += 1000; a.sync.step(); b.sync.step() }
            assertEquals("seed $seed order $order", counted(a.s), counted(b.s))
            // each work of the library is there at least once with all its fields, none is mixed with another, and what is there twice Duplicates shows
            val titles = all.s().groupingBy { it }.eachCount(); val here = a.s.s().groupingBy { it }.eachCount(); for ((t, n) in titles) assertTrue("seed $seed order $order: $t $n ${here[t]}", (here[t] ?: 0) >= n)
            val shown = Doubles.groups(a.s.placed()).flatMap { g -> g.works.map { it.id } }.toSet(); val more = a.s.size - all.size; assertTrue("seed $seed order $order: $more more, ${shown.size} shown", more <= shown.size)
            assertEquals("seed $seed order $order", 5, a.s.all().sumOf { i -> a.s.arrangement.of(i.id).notes.count { it.text.startsWith("Laptop's own") } })
            val w = a.own().sumOf { it.length() } + b.own().sumOf { it.length() }; repeat(2) { carry(a, b); clock += 1000; a.sync.step(); b.sync.step() }; assertEquals("quiet", w, a.own().sumOf { it.length() } + b.own().sumOf { it.length() })
        }
    }
    private fun Shelf.s() = all().map { i -> Names.fold(i.work.title) + "|" + i.work.year + "|" + i.work.volume + "|" + i.work.authors.firstOrNull()?.given }

    @Test fun zoteroReadAgainAfterEveryFileOfOursChangesNothingAndLeavesNothingOut() {
        for (seed in 41..44) { val home = tmp.newFolder(); val z = MadeUpZotero(home).build(); val r = Random(seed.toLong())
            z.open().use { c -> for (i in 1..25) { val kind = r.nextInt(3); val k = "R$seed" + i.toString().padStart(5, '0'); val who = listOf(Triple("author", "Smith", if (r.nextBoolean()) "Ann" else "Carl"))
                when (kind) { 0 -> z.item(c, k, "journalArticle", mapOf("title" to listOf("Editorial", "Tidal memory, part ${r.nextInt(3)}", "Letters")[r.nextInt(3)], "publicationTitle" to "Journal of Mud", "volume" to "${r.nextInt(3)}", "issue" to "${r.nextInt(3)}", "date" to "2020-00-00 2020"), who)
                    1 -> z.item(c, k, "book", mapOf("title" to "A history of the coast", "volume" to "${r.nextInt(4)}", "date" to "2001-00-00 2001", "DOI" to "10.5555/history"), who); else -> z.item(c, k, "bookSection", mapOf("title" to "Introduction", "bookTitle" to listOf("Mud", "Grain")[r.nextInt(2)], "date" to "2001-00-00 2001", "DOI" to "10.5555/history"), who) }
                z.tag(c, k, "t${r.nextInt(5)}", 0); if (r.nextBoolean()) z.put(c, k, "ZEBR0001") } }
            fun read() = ZoteroData.read(ZoteroData.places(home).first(), File(home, "scratch").also { it.mkdirs() }).gathered
            val s = shelf(); val g = read(); s.bringIn(g, now); assertEquals("seed $seed", g.works.size, s.size); val f = s.newFolder("Mine").first; val mine = s.all().filterIndexed { i, _ -> i % 4 == 0 }.map { it.id }
            s.arrange { a -> a.each(mine) { it.copy(folders = it.folders + f.id, notes = it.notes + Note("mine", "My note", now)) } }; s.keep(mine[0], s.item(mine[0])!!.work.copy(title = "My title"), now); val was = counted(s)
            for (o in Out.values()) { val b = s.bringIn(Shelf.gathered("x." + o.ending, s.export(o)), now); assertNull("seed $seed $o ${b.words()} ${b.details.take(4)} ${b.yours.take(4)}", b.change); assertNull("seed $seed $o", s.bringIn(read(), now).change); assertEquals("seed $seed $o", was, counted(s)) }
            // and on an empty computer, each kind of file first and the same Zotero after it: every item, and all that is mine
            for (o in Out.values()) { val t = shelf(); t.bringIn(Shelf.gathered("x." + o.ending, s.export(o)), now); repeat(2) { t.bringIn(read(), now) }
                assertTrue("seed $seed $o: ${t.size} of ${g.works.size}", t.size >= g.works.size); assertEquals("seed $seed $o", g.works.size, t.zoteroHere().filter { it.first != "Not in Zotero" }.sumOf { it.second })
                assertTrue("seed $seed $o", t.all().any { it.work.title == "My title" }); if (o != Out.CSL) assertEquals("seed $seed $o: my notes", mine.size, t.all().sumOf { i -> t.arrangement.of(i.id).notes.count { it.text == "My note" } })
                if (o == Out.EVERYTHING) assertEquals("seed $seed", was, counted(t)) } }
    }
}
