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

/** Folders, tags, notes, the bin, doubles, and what comes over from Zotero: on made-up works, never asking a real Zotero. */
class ArrangementTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun shelf() = Shelf(tmp.root) { f, t -> f.writeText(t) }
    private val now = "2026-12-20T10:00:00Z"
    private fun work(id: String, title: String, year: Int = 2019, family: String = "Berg", more: Map<String, Any?> = emptyMap()) = mapOf<String, Any?>("id" to "http://zotero.org/users/5/items/$id", "type" to "article-journal", "title" to title,
        "author" to listOf(mapOf("family" to family, "given" to "Ada")), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble())))) + more
    private fun id(k: String) = "http://zotero.org/users/5/items/$k"

    @Test fun `folders stand inside folders, hold works several times over, and go without them`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "Salt"), work("BBBB2222", "Tides")), now)
        val (thesis, _) = s.newFolder("Thesis"); val (one, _) = s.newFolder("Chapter 1", thesis.id); val (two, _) = s.newFolder("Aside")
        s.arrange { it.each(listOf(id("AAAA1111"), id("BBBB2222"))) { a -> a.copy(folders = a.folders + one.id) }.with(id("AAAA1111"), About(folders = listOf(one.id, two.id))) }
        val again = shelf(); assertEquals(listOf("Thesis" to 0, "Chapter 1" to 1, "Aside" to 0), again.arrangement.tree().map { it.first.name to it.second })
        assertEquals(listOf(one.id, two.id), again.arrangement.of(id("AAAA1111")).folders); assertEquals(listOf("Thesis", "Chapter 1"), again.arrangement.path(one.id))
        // the person's own order, and never into itself
        s.arrange { it.move(two.id, "", thesis.id) }; assertEquals(listOf("Aside", "Thesis", "Chapter 1"), s.arrangement.tree().map { it.first.name })
        assertTrue(s.arrange { it.move(thesis.id, one.id) }.nothing)
        val c = s.arrange { it.without(thesis.id) }
        assertEquals(listOf("Aside"), s.arrangement.folders.map { it.name }); assertEquals(2, s.size); assertTrue(s.arrangement.of(id("BBBB2222")).isEmpty)
        s.newFolder("Since"); s.undo(c)
        assertEquals(setOf("Aside", "Thesis", "Chapter 1", "Since"), s.arrangement.folders.map { it.name }.toSet()); assertEquals(listOf(one.id), s.arrangement.of(id("BBBB2222")).folders)
        // the works' own file is still plain CSL-JSON with nothing of this in it
        assertFalse("Chapter 1" in File(tmp.root, "library.json").readText())
    }

    @Test fun `a saved search fills itself, with words, tags, years and kinds`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "Salt marsh"), work("BBBB2222", "Tides", 2022, more = mapOf("abstract" to "On salt.")), work("CCCC3333", "Rivers", 2023)), now)
        s.arrange { it.with(id("CCCC3333"), About(tags = listOf(Tag("to read")), notes = listOf(Note("n", "ask about the salt")))) }
        fun found(q: Find) = s.all().map { Placed(it.csl, it.work, s.arrangement.of(it.id)) }.filter(Placed.test(q, s.arrangement)).map { it.work.title }
        assertEquals(setOf("Salt marsh", "Tides", "Rivers"), found(Find("salt")).toSet()); assertEquals(listOf("Rivers"), found(Find("salt", tags = listOf("to read"))))
        assertEquals(listOf("Rivers", "Tides"), found(Find(from = 2020))); assertEquals(listOf("Rivers"), found(Find(withNote = true))); assertEquals(emptyList<String>(), found(Find(types = listOf("book"))))
        s.newFolder("Salt", find = Find("salt", from = 2020)); assertEquals(Find("salt", from = 2020), shelf().arrangement.folders.single().find)
        s.arrange { it.retagged("to read", "read next") }; assertTrue(s.arrangement.of(id("CCCC3333")).tagged("read next"))
    }

    @Test fun `what was marked in Zotero's reader comes over to be shown, follows Zotero, and leaves the person's own marks alone`() {
        val z = Fake("[]", "[${item("AAAA1111", "Salt", emptyList(), emptyList())}]", files = """[{"key":"FILE1111","links":{"enclosure":{"href":"file:///z/storage/FILE1111/salt.pdf"}},"data":{"key":"FILE1111","itemType":"attachment","parentItem":"AAAA1111","title":"Full text"}}]""",
            marks = """[{"key":"ANNO1111","data":{"key":"ANNO1111","itemType":"annotation","parentItem":"FILE1111","annotationType":"highlight","annotationText":"salt keeps","annotationComment":"<p>use this</p>","annotationColor":"#ffd400","annotationPageLabel":"12","annotationPosition":"{\"pageIndex\":2,\"rects\":[[100,700,300,712]]}"}},
                {"key":"ANNO2222","data":{"key":"ANNO2222","itemType":"annotation","parentItem":"FILE1111","annotationType":"ink","annotationPosition":"{\"pageIndex\":0,\"paths\":[[1,2,3,4]]}"}}]""")
        val s = shelf(); s.bringIn(ZoteroLibrary.gather(z), now)
        val key = MarkFile.key(s.arrangement.of(id("AAAA1111")).files.single()); assertEquals("zotero/FILE1111", key)
        val m = s.marks.of(id("AAAA1111"), key).single()
        assertEquals("highlight", m.kind); assertEquals(2, m.page); assertEquals("salt keeps", m.text); assertEquals("use this", m.comment); assertEquals("12", m.label); assertTrue(m.theirs)
        // Zotero counts from the page's foot; a page 792 points high has it 80 from the top
        assertEquals(listOf(listOf(100f, 80f, 200f, 12f)), m.boxes(792f))
        // the person's own mark beside it stays when Zotero's goes
        s.marks.keep(id("AAAA1111"), key, Mark("m-1", "highlight", 0, listOf(listOf(10f, 10f, 50f, 12f)), "mine", made = now))
        z.marks = "[]"; s.bringIn(ZoteroLibrary.gather(z), now)
        assertEquals(listOf("m-1"), shelf().marks.of(id("AAAA1111"), key).map { it.id })
        assertTrue("\"mine\"" in File(tmp.root, "annotations.json").readText())
    }

    @Test fun `tags are merged everywhere, and go out and come back in every kind of file`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "Salt"), work("BBBB2222", "Tides"), work("CCCC3333", "Mud")), now)
        s.arrange { it.with(id("AAAA1111"), About(tags = listOf(Tag("estuary"), Tag("to read")))).with(id("BBBB2222"), About(tags = listOf(Tag("estuaries", zotero = true)))).with(id("CCCC3333"), About(tags = listOf(Tag("Estuary; river")))).copy(colours = mapOf("estuaries" to "#3E9A94")) }
        s.newFolder("Wet", find = Find(tags = listOf("estuaries")))
        val c = s.arrange { it.merged(listOf("estuaries", "Estuary; river"), "estuary") }
        assertEquals(listOf("estuary", "to read"), s.arrangement.of(id("AAAA1111")).tags.map { it.name }); assertEquals(listOf(Tag("estuary")), s.arrangement.of(id("BBBB2222")).tags); assertEquals(listOf(Tag("estuary")), s.arrangement.of(id("CCCC3333")).tags)
        assertEquals("the colour goes with it", mapOf("estuary" to "#3E9A94"), s.arrangement.colours); assertEquals("and the saved search asks for the new name", listOf("estuary"), s.arrangement.folders[0].find!!.tags)
        // every kind of file carries them, and reads them again
        for (how in Out.entries) {
            val text = s.export(how); val g = Shelf.gathered("x." + how.ending, text)
            assertEquals("$how", listOf(listOf("estuary", "to read"), listOf("estuary"), listOf("estuary")), listOf("Salt", "Tides", "Mud").map { t -> g.works.first { Json.text(it.csl["title"]) == t }.tags.map { it.name } })
        }
        // a plain CSL-JSON file of another program's, with its tags where CSL keeps them
        assertEquals(listOf("a", "b c"), Shelf.gathered("x.json", "[{\"id\": \"k\", \"type\": \"book\", \"title\": \"T\", \"keyword\": \"a; b c\"}]").works[0].tags.map { it.name })
        s.undo(c); assertEquals(listOf("estuaries"), s.arrangement.of(id("BBBB2222")).tags.map { it.name }); assertTrue(s.arrangement.of(id("BBBB2222")).tags[0].zotero)
    }

    @Test fun `the bin keeps everything, and gives it back where it stood`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "Salt"), work("BBBB2222", "Tides")), now); val (f, _) = s.newFolder("Thesis")
        s.arrange { it.with(id("AAAA1111"), About(listOf(f.id), listOf(Tag("wet")), listOf(Note("n1", "good")))) }
        s.remove(listOf(id("AAAA1111")), now); assertEquals(1, s.size); assertTrue(s.arrangement.of(id("AAAA1111")).isEmpty)
        val t = shelf(); assertEquals("Salt", t.bin().single().item.work.title); assertEquals(1, t.bringIn(listOf(work("AAAA1111", "Salt")), now).removedBefore)
        t.restore(listOf(id("AAAA1111"))); assertEquals("good", t.arrangement.of(id("AAAA1111")).notes.single().text); assertEquals(listOf(f.id), t.arrangement.of(id("AAAA1111")).folders); assertEquals(0, t.bin().size)
        t.remove(listOf(id("AAAA1111")), now); val c = t.empty(); assertEquals(0, shelf().bin().size); t.undo(c); assertEquals(1, shelf().bin().size)
    }

    @Test fun `one work that is here twice is found and merged, and can be taken apart again`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "The salt marsh", more = mapOf("DOI" to "10.5555/a")), work("BBBB2222", "Tides")), now)
        val twin = s.keepCsl(null, work("x", "The Salt Marsh", 2020, more = mapOf("volume" to "12", "id" to null)), now); val (f, _) = s.newFolder("F")
        s.arrange { it.with(twin.id, About(listOf(f.id), listOf(Tag("wet")))).with(id("BBBB2222"), About(related = listOf(twin.id))) }
        fun placed() = s.all().map { Placed(it.csl, it.work, s.arrangement.of(it.id)) }
        assertEquals(setOf(id("AAAA1111"), twin.id), Doubles.of(placed()).single().map { it.id }.toSet())
        val c = s.merge(id("AAAA1111"), listOf(twin.id), now)
        assertEquals(2, s.size); val k = s.item(id("AAAA1111"))!!; assertEquals("12", k.csl["volume"]); assertEquals(2019, k.work.year); assertTrue(s.arrangement.of(k.id).tagged("wet")); assertEquals(listOf(k.id), s.arrangement.of(id("BBBB2222")).related)
        // the merged one coming in again is that work, not a new one
        assertEquals(0, s.bringIn(listOf(twin.csl), now).added); assertEquals(0, Doubles.of(placed()).size)
        s.undo(c); assertEquals(3, s.size); assertNull(s.item(id("AAAA1111"))!!.csl["volume"]); assertEquals(listOf(f.id), s.arrangement.of(twin.id).folders)
        // two chapters of one book are two works
        assertEquals(0, Doubles.of(listOf("One", "Two").mapIndexed { i, t -> work("C$i", t) + ("type" to "chapter") + ("ISBN" to "9780000000002") }.map { Placed(it, CslJson.sourced(listOf(it))[0].first, About()) }).size)
    }

    // ── Zotero's local API, in the shape it answers (server_localAPI.js, Zotero 10) ──

    private class Fake(var folders: String, var items: String, var notes: String = "[]", var files: String = "[]", var marks: String = "[]") : ZoteroFetch {
        val asked = ArrayList<String>()
        override fun get(address: String): ZoteroAnswer { asked += address; require(address.startsWith(ZoteroLibrary.BASE)); val all = when { "/collections" in address -> folders; "itemType=annotation" in address -> marks; "itemType=note" in address -> notes; "itemType=attachment" in address -> files; else -> items }
            val l = Json.list(Json.parse(all)); val start = Regex("start=(\\d+)").find(address)!!.groupValues[1].toInt(); return ZoteroAnswer(200, Json.line(l.drop(start).take(100)), l.size) }
    }
    private fun folder(k: String, name: String, parent: String? = null) = """{"key":"$k","data":{"key":"$k","name":"$name","parentCollection":${parent?.let { "\"$it\"" } ?: "false"}}}"""
    private fun item(k: String, title: String, folders: List<String>, tags: List<String>, related: String? = null) = """{"key":"$k","library":{"type":"user","id":5},"csljson":"[{\"id\":\"key$k\",\"type\":\"book\",\"title\":\"$title\",\"author\":[{\"family\":\"Berg\"}]}]","data":{"key":"$k","itemType":"book","collections":[${folders.joinToString { "\"$it\"" }}],"tags":[${tags.joinToString { "{\"tag\":\"$it\"}" }}],"relations":{${related?.let { "\"dc:relation\":\"http://zotero.org/users/5/items/$it\"" } ?: ""}}}}"""

    @Test fun `Zotero's folders, tags, notes, files and related works come over, and later only what changed there`() {
        val z = Fake("[${folder("FOLD0001", "Thesis")},${folder("FOLD0002", "Chapter 1", "FOLD0001")},${folder("FOLD0003", "Old")}]",
            "[${item("AAAA1111", "Salt", listOf("FOLD0002"), listOf("wet", "marsh"), "BBBB2222")},${item("BBBB2222", "Tides", listOf("FOLD0001", "FOLD0003"), listOf("wet"))},${"""{"key":"NNNN1111","library":{"type":"user","id":5},"csljson":"[{\"id\":\"n\"}]","data":{"key":"NNNN1111","itemType":"note"}}"""}]",
            """[{"key":"NOTE1111","data":{"key":"NOTE1111","itemType":"note","parentItem":"AAAA1111","note":"<p>Ask <b>them</b> &amp; me</p><ul><li>one</li><li>two</li></ul>"}}]""",
            """[{"key":"FILE1111","links":{"enclosure":{"href":"file:///home/me/Zotero/storage/FILE1111/salt%20paper.pdf"}},"data":{"key":"FILE1111","itemType":"attachment","parentItem":"AAAA1111","title":"Full text"}}]""")
        val s = shelf(); val b = s.bringIn(ZoteroLibrary.gather(z), now)
        assertEquals(2, b.added); assertEquals(3, b.folders); assertEquals(1, b.left.size)
        assertEquals(listOf("Thesis" to 0, "Chapter 1" to 1, "Old" to 0), s.arrangement.tree().map { it.first.name to it.second })
        val a = s.arrangement.of(id("AAAA1111")); assertEquals(listOf("Chapter 1"), a.folders.map { s.arrangement.folder(it)!!.name }); assertEquals(listOf(Tag("wet", true), Tag("marsh", true)), a.tags)
        assertEquals("Ask them & me\n\n• one\n• two", a.notes.single().text); assertEquals("/home/me/Zotero/storage/FILE1111/salt paper.pdf", a.files.single().path); assertEquals(listOf(id("BBBB2222")), a.related)
        assertTrue(z.asked.all { it.startsWith("http://localhost:23119/api/users/0/") })

        // again, with nothing new: nothing is touched
        val same = s.bringIn(ZoteroLibrary.gather(z), now); assertNull(same.change); assertEquals(2, same.same)

        // the person arranges it their own way…
        val f = s.arrangement.folders.associate { it.name to it.id }
        s.arrange { it.copy(folders = it.folders.map { x -> if (x.name == "Chapter 1") x.copy(name = "Introduction") else x }).move(f.getValue("Old"), "", f.getValue("Thesis")).without(f.getValue("Old")) }
        s.arrange { it.with(id("AAAA1111"), it.of(id("AAAA1111")).let { x -> x.copy(folders = listOf(f.getValue("Thesis")), tags = x.tags.filter { t -> t.name != "wet" } + Tag("mine"), notes = x.notes.map { n -> n.copy(text = "Mine now", html = "") }) }) }
        // …and Zotero changes too
        z.folders = "[${folder("FOLD0001", "PhD")},${folder("FOLD0002", "Chapter 1", "FOLD0001")},${folder("FOLD0003", "Old")},${folder("FOLD0004", "New one")}]"
        z.items = "[${item("AAAA1111", "Salt", listOf("FOLD0002", "FOLD0004"), listOf("wet", "new"))},${item("BBBB2222", "Tides", listOf("FOLD0003"), emptyList())}]"
        z.notes = z.notes.replace("them", "everyone")
        s.bringIn(ZoteroLibrary.gather(z), now); val n = s.arrangement
        assertEquals(setOf("PhD", "Introduction", "New one"), n.folders.map { it.name }.toSet())
        val x = n.of(id("AAAA1111"))
        assertEquals(listOf("PhD", "New one"), x.folders.map { n.folder(it)!!.name }); assertEquals(setOf("mine", "new"), x.tags.map { it.name }.toSet()); assertEquals("Mine now", x.notes.single().text); assertEquals(emptyList<String>(), x.related)
        assertEquals(About(), n.of(id("BBBB2222")))

        // taken back whole, and then not "already heard"
        val t = Shelf(File(tmp.root, "b")) { p, w -> p.writeText(w) }; val c = t.bringIn(ZoteroLibrary.gather(z), now); t.undo(c.change!!); assertEquals(0, t.size); assertEquals(0, t.arrangement.folders.size)
        assertEquals(3 + 1, t.bringIn(ZoteroLibrary.gather(z), now).folders)
    }

    @Test fun `everything goes out and comes back, through our own file and through Zotero's`() {
        val s = shelf(); val full = work("AAAA1111", "Salt & water", more = mapOf("container-title" to "Tidal Studies", "volume" to "3", "issue" to "2", "page" to "1-9", "DOI" to "10.5555/a", "language" to "en", "abstract" to "Long.", "ISSN" to "1234-5678", "URL" to "https://example.org/a"))
        val book = mapOf<String, Any?>("id" to id("BBBB2222"), "type" to "book", "title" to "Mud", "author" to listOf(mapOf("family" to "Lind", "given" to "Bo")), "editor" to listOf(mapOf("literal" to "Water Board")), "issued" to mapOf("date-parts" to listOf(listOf(2014.0, 5.0))), "publisher" to "Estuary", "publisher-place" to "Lund", "ISBN" to "9780000000002", "collection-title" to "Wet things", "edition" to "2", "number-of-pages" to "200")
        s.bringIn(listOf(full, book), now); val (f, _) = s.newFolder("Thesis"); val (g, _) = s.newFolder("Chapter 1", f.id); s.newFolder("Wet", find = Find("salt")); s.newFolder("Empty")
        s.arrange { it.with(id("AAAA1111"), About(listOf(g.id), listOf(Tag("wet"), Tag("z", true)), listOf(Note("n1", "One\nTwo & three")), listOf(Linked("/home/me/a.pdf", "Full text")), listOf(id("BBBB2222")))).with(id("BBBB2222"), About(listOf(f.id, g.id))).copy(colours = mapOf("wet" to "#4F82B8")) }

        val own = s.export(Out.EVERYTHING); assertEquals(2, CslJson.parse(own).size)
        val t = Shelf(File(tmp.root, "t")) { p, w -> p.writeText(w) }; t.bringIn(Shelf.gathered("references.json", own), now)
        assertEquals(s.arrangement.folders.map { it.name to it.find }, t.arrangement.folders.map { it.name to it.find }); assertEquals(s.arrangement.colours, t.arrangement.colours)
        val a = t.arrangement.of(id("AAAA1111")); assertEquals(listOf("Chapter 1"), a.folders.map { t.arrangement.folder(it)!!.name }); assertEquals("One\nTwo & three", a.notes.single().text); assertEquals("/home/me/a.pdf", a.files.single().path); assertEquals(listOf(id("BBBB2222")), a.related)
        assertNull(t.bringIn(Shelf.gathered("references.json", own), now).change)

        val rdf = s.export(Out.RDF); val u = Shelf(File(tmp.root, "u")) { p, w -> p.writeText(w) }; u.bringIn(Shelf.gathered("x.rdf", rdf), now)
        assertEquals(listOf("Thesis" to 0, "Chapter 1" to 1, "Empty" to 0), u.arrangement.tree().map { it.first.name to it.second })
        val salt = u.all().first { it.work.title.startsWith("Salt") }; val mud = u.all().first { it.work.title == "Mud" }; val x = u.arrangement.of(salt.id)
        for (k in listOf("title", "container-title", "volume", "issue", "page", "DOI", "language", "abstract", "ISSN", "URL", "type")) assertEquals(k, full[k], salt.csl[k])
        for (k in listOf("publisher", "publisher-place", "ISBN", "collection-title", "edition", "number-of-pages", "issued", "editor", "author")) assertEquals(k, book[k], mud.csl[k])
        assertEquals(listOf("wet", "z"), x.tags.map { it.name }); assertEquals("One\nTwo & three", x.notes.single().text); assertEquals("/home/me/a.pdf", x.files.single().path); assertEquals(listOf(mud.id), x.related); assertEquals(2, u.arrangement.of(mud.id).folders.size)

        for (how in listOf(Out.BIBLATEX, Out.BIBTEX, Out.RIS)) {
            val v = Shelf(File(tmp.root, how.name)) { p, w -> p.writeText(w) }; v.bringIn(Shelf.gathered("x." + how.ending, s.export(how)), now); val i = v.all().first { it.work.title.startsWith("Salt") }; val y = v.arrangement.of(i.id)
            for (k in listOf("title", "container-title", "volume", "issue", "DOI", "abstract", "type")) assertEquals("$how $k", full[k], i.csl[k])
            assertEquals("$how", "1-9", Json.text(i.csl["page"]).replace("–", "-")); assertEquals("$how", setOf("wet", "z"), y.tags.map { it.name }.toSet()); assertTrue("$how", y.notes.single().text.startsWith("One")); assertEquals("$how", "/home/me/a.pdf", y.files.single().path)
            val b = v.all().first { it.work.title == "Mud" }; assertEquals("$how", "Lund", b.csl["publisher-place"]); assertEquals("$how", listOf(2014, 5), CslDate.parts(b.csl["issued"])[0])
        }
    }

    @Test fun `a Zotero RDF file as Zotero writes it`() {
        val g = ZoteroRdf.read("""<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:z="http://www.zotero.org/namespaces/export#" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:bib="http://purl.org/net/biblio#" xmlns:foaf="http://xmlns.com/foaf/0.1/" xmlns:link="http://purl.org/rss/1.0/modules/link/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:prism="http://prismstandard.org/namespaces/1.2/basic/">
            <bib:Article rdf:about="https://example.org/a"><z:itemType>journalArticle</z:itemType><dcterms:isPartOf rdf:resource="urn:issn:1111-2222"/>
              <bib:authors><rdf:Seq><rdf:li><foaf:Person><foaf:surname>Okafor</foaf:surname><foaf:givenName>Jane</foaf:givenName></foaf:Person></rdf:li></rdf:Seq></bib:authors>
              <dcterms:isReferencedBy rdf:resource="#item_9"/><link:link rdf:resource="#item_10"/><dc:subject>tides</dc:subject><dc:subject><z:AutomaticTag><rdf:value>auto</rdf:value></z:AutomaticTag></dc:subject>
              <dc:title>Tidal memory</dc:title><dc:date>2019-03-04</dc:date><bib:pages>45-67</bib:pages></bib:Article>
            <bib:Journal rdf:about="urn:issn:1111-2222"><dc:title>Coastal</dc:title><prism:volume>12</prism:volume><prism:number>3</prism:number><dc:identifier>DOI 10.5555/x</dc:identifier><dc:identifier>ISSN 1111-2222</dc:identifier></bib:Journal>
            <bib:Memo rdf:about="#item_9"><rdf:value>&lt;p&gt;Check it&lt;/p&gt;</rdf:value></bib:Memo>
            <z:Attachment rdf:about="#item_10"><z:itemType>attachment</z:itemType><rdf:resource rdf:resource="files/10/o.pdf"/><dc:title>PDF</dc:title></z:Attachment>
            <z:Collection rdf:about="#collection_1"><dc:title>Thesis</dc:title><dcterms:hasPart rdf:resource="#collection_2"/></z:Collection>
            <z:Collection rdf:about="#collection_2"><dc:title>One</dc:title><dcterms:hasPart rdf:resource="https://example.org/a"/></z:Collection></rdf:RDF>""", "/home/me/export")
        val w = g.works.single(); assertEquals("Coastal", w.csl["container-title"]); assertEquals("3", w.csl["issue"]); assertEquals("10.5555/x", w.csl["DOI"]); assertEquals(listOf(2019, 3, 4), CslDate.parts(w.csl["issued"])[0])
        assertEquals(listOf("tides", "auto"), w.tags.map { it.name }); assertEquals("Check it", w.notes.single().text); assertEquals("/home/me/export/files/10/o.pdf", w.files.single().path)
        assertEquals(listOf("Thesis" to "", "One" to "path/Thesis"), g.folders.map { it.name to it.parent }); assertEquals(listOf("path/Thesis/One"), w.folders)
    }

    @Test fun `dates as they are typed`() {
        fun go(s: String) = CslDate.show(CslDate.of(s))
        for ((a, b) in listOf("2019" to "2019", "2019-03-04" to "2019/03/04", "March 2019" to "2019/03", "4 March 2019" to "2019/03/04", "March 4th, 2019" to "2019/03/04", "spring 2019" to "spring 2019", "c. 1850" to "about 1850", "2019/03 to 2019/05" to "2019/03 to 2019/05", "2018-2019" to "2018 to 2019", "1999/2000" to "1999 to 2000", "in press" to "in press", "-44" to "-44")) assertEquals(a, b, go(a))
        assertNull(CslDate.of(" ")); assertEquals("2020/01/02", CslDate.show(mapOf("raw" to "2020-01-02")))
    }

    @Test fun `every field of every kind can be shown, typed and kept`() {
        val old = work("AAAA1111", "Salt", more = mapOf("author" to listOf(mapOf("family" to "Berg", "given" to "Ada", "non-dropping-particle" to "van den")), "PMID" to "77", "x-odd" to "kept"))
        val texts = Fields.of(old).associateWith { Fields.show(it, old[it]) }; assertTrue("x-odd" in texts); assertEquals("van den Berg, Ada", texts["author"])
        assertEquals(old, Fields.keep(old, "article-journal", texts))
        val n = Fields.keep(old, "book", texts + ("author" to "van den Berg, Ada\nTanaka, Hiro, Jr.\nWater Board") + ("issued" to "2020/05") + ("PMID" to ""))
        assertEquals("van den", (n["author"] as List<*>)[0].let { (it as Map<*, *>)["non-dropping-particle"] }); assertEquals("Jr.", ((n["author"] as List<*>)[1] as Map<*, *>)["suffix"]); assertEquals("Water Board", ((n["author"] as List<*>)[2] as Map<*, *>)["literal"]); assertFalse("PMID" in n)
        for (k in Fields.kinds) for (f in k.fields) assertTrue("${k.type} $f", Fields.label(k.type, f).isNotEmpty() && f in Fields.kinds.flatMap { it.fields })
        assertNotNull(Fields.wrong(mapOf("title" to " "))); assertNull(Fields.wrong(mapOf("title" to "x")))
    }

    @Test fun `citing can be narrowed to a folder or a tag`() {
        val s = shelf(); s.bringIn(listOf(work("AAAA1111", "Salt"), work("BBBB2222", "Salt and tides")), now); val (f, _) = s.newFolder("Thesis"); val (g, _) = s.newFolder("Chapter 1", f.id)
        s.arrange { it.with(id("AAAA1111"), About(listOf(g.id), listOf(Tag("wet")))) }
        fun check(ask: (Map<String, Any?>) -> Map<String, Any?>) {
            val p = ask(mapOf("op" to "places")); assertEquals(listOf("Thesis", "Chapter 1"), (p["folders"] as List<*>).map { (it as Map<*, *>)["name"] }); assertEquals(listOf("wet"), p["tags"])
            fun n(vararg m: Pair<String, Any?>) = (ask(mapOf("op" to "search", *m))["works"] as List<*>).size
            assertEquals(2, n("q" to "salt")); assertEquals(1, n("q" to "salt", "folder" to f.id)); assertEquals(1, n("q" to "", "tag" to "wet")); assertEquals(0, n("q" to "tides", "folder" to g.id))
        }
        check(EditorDesk(tmp.root, { null })::answer)
        // the add-ons have only the file they were given
        val items = CslJson.items(s.export(Out.EVERYTHING)).map { LiveField.strings(it as Map<*, *>) }; val a = Carried.arrangement(items); val lib = ListLibrary.ofCsl(items); check(EditorRules({ a }) { lib to emptyList() }::answer)
    }

    @Test fun `ten thousand works stay quick`() {
        val words = "tide river memory archive salt marsh heron ferry map bank winter survey delta mud reed current harbour sand storm gull".split(' '); val r = java.util.Random(7)
        fun t(n: Int) = (1..n).joinToString(" ") { words[r.nextInt(words.size)] }
        val all = (0 until 10_000).map { i -> work("W%07d".format(i), "${t(6)} $i", 1950 + i % 75, "Name${i % 900}", mapOf("container-title" to t(3), "abstract" to t(160), "DOI" to "10.5555/w.$i", "volume" to "${i % 60}", "page" to "$i-${i + 9}")) }
        val took = LinkedHashMap<String, Long>(); fun <T> time(what: String, f: () -> T): T { val a = System.nanoTime(); return f().also { took[what] = (System.nanoTime() - a) / 1_000_000 } }
        val s = shelf(); time("bring in") { s.bringIn(all, now) }
        val fs = (0 until 60).map { s.newFolder("Folder $it", "").first.id }
        time("file 10,000 into folders") { s.arrange { a -> a.copy(about = all.withIndex().associate { (i, c) -> c["id"] as String to About(listOf(fs[i % 60], fs[i % 7]).distinct(), listOf(Tag("t${i % 40}"))) }) } }
        val t = time("open again") { shelf() }
        val placed = time("rows") { t.all().map { Placed(it.csl, it.work, t.arrangement.of(it.id)) } }
        time("fold for search, once") { placed.forEach { it.words } }
        time("a search") { assertTrue(placed.count { it.says(listOf("heron", "mud")) } > 0) }
        time("doubles") { Doubles.of(placed) }
        time("one tag changed") { t.arrange { it.each(listOf(placed[5].id)) { a -> a.copy(tags = a.tags + Tag("x")) } } }
        time("one work deleted") { t.remove(listOf(placed[5].id), now) }
        val c = time("a thousand moved") { t.arrange { it.each(placed.take(1000).map { p -> p.id }) { a -> a.copy(folders = listOf(fs[1])) } } }; time("undone") { t.undo(c) }
        println("10,000 works, ms: $took")
        assertTrue(took.toString(), took.getValue("a search") < 400 && took.getValue("one tag changed") < 3000 && took.getValue("doubles") < 5000)
    }
}
