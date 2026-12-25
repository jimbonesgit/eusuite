package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Notes that stand alone, of no work: kept, taken back, carried to another device, and brought over from a made-up Zotero. No real Zotero is asked. */
class LooseNotesTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun shelf(name: String = "a") = Shelf(File(tmp.root, name)) { f, t -> f.writeText(t) }
    private val now = "2026-12-21T10:00:00Z"

    private class Fake(var folders: String, var items: String) : ZoteroFetch {
        override fun get(address: String): ZoteroAnswer { require(address.startsWith(ZoteroLibrary.BASE)); val all = when { "/collections" in address -> folders; "itemType=" in address -> "[]"; else -> items }
            val l = Json.list(Json.parse(all)); val start = Regex("start=(\\d+)").find(address)!!.groupValues[1].toInt(); return ZoteroAnswer(200, Json.line(l.drop(start).take(100)), l.size) }
    }
    private fun folder(k: String, name: String) = """{"key":"$k","data":{"key":"$k","name":"$name","parentCollection":false}}"""
    private fun book(k: String, title: String) = """{"key":"$k","library":{"type":"user","id":5},"csljson":"[{\"id\":\"key$k\",\"type\":\"book\",\"title\":\"$title\",\"author\":[{\"family\":\"Berg\"}]}]","data":{"key":"$k","itemType":"book","collections":[],"tags":[]}}"""
    private fun note(k: String, html: String, folders: List<String> = emptyList(), tags: List<String> = emptyList()) =
        """{"key":"$k","library":{"type":"user","id":5},"csljson":"[{\"id\":\"n\"}]","data":{"key":"$k","itemType":"note","note":"$html","dateModified":"2026-11-02T08:00:00Z","collections":[${folders.joinToString { "\"$it\"" }}],"tags":[${tags.joinToString { "{\"tag\":\"$it\"}" }}]}}"""

    @Test fun `a note of no work is kept, changed, taken back, and follows its folder and its tag`() {
        val s = shelf(); val (f, _) = s.newFolder("Thesis")
        val c = s.arrange { it.withLoose("", Loose(Note("n-1", "Ask about the cores", now), listOf(f.id), listOf("wet"))) }
        s.arrange { it.withLoose("", Loose(Note("n-2", "Read Okafor again", now))) }
        // written beside the library, and read back as it was
        val again = shelf().arrangement; assertEquals(listOf("Ask about the cores", "Read Okafor again"), again.loose.map { it.note.text }); assertEquals(listOf(f.id), again.loose[0].folders); assertEquals(listOf("wet"), again.loose[0].tags)
        assertTrue(again.loose[0].says(Placed.split("core")) && again.loose[0].says(Placed.split("wet")) && !again.loose[1].says(Placed.split("cores")))
        // the first one taken back: the second, made since, stays
        s.undo(c); assertEquals(listOf("n-2"), s.arrangement.loose.map { it.note.id })
        // a tag renamed and a folder deleted reach the notes too; the note itself stays
        s.arrange { it.withLoose("", Loose(Note("n-3", "Third", now), listOf(f.id), listOf("wet"))) }
        s.arrange { it.retagged("wet", "damp").without(f.id) }
        val l = s.arrangement.looseNote("n-3")!!; assertEquals(listOf("damp"), l.tags); assertEquals(emptyList<String>(), l.folders)
        s.arrange { it.withLoose("n-3", null) }; assertNull(s.arrangement.looseNote("n-3"))
    }

    @Test fun `Zotero's notes that belong to no work come over once, and later only what changed there`() {
        val z = Fake("[${folder("FOLD0001", "Thesis")}]", "[${book("AAAA1111", "Salt")},${note("NOTE0001", "<p>Plan: <b>three</b> chapters</p>", listOf("FOLD0001"), listOf("plan"))},${note("NOTE0002", "<p>Buy tea</p>")},${note("NOTE0003", "")}]")
        val s = shelf(); val b = s.bringIn(ZoteroLibrary.gather(z), now)
        assertEquals(1, b.added); assertEquals(2, b.notes); assertTrue(b.words(), "2 notes of their own brought in" in b.words())
        assertEquals("the empty one is said, not kept", listOf("1 file or empty note that belongs to no work"), b.left)
        val a = s.arrangement; assertEquals(listOf("Plan: three chapters", "Buy tea"), a.loose.map { it.note.text })
        assertEquals("Thesis", a.folder(a.loose[0].folders.single())!!.name); assertEquals(listOf("plan"), a.loose[0].tags); assertEquals("zotero/NOTE0001", a.loose[0].note.from)
        // again, nothing new: nothing is touched
        assertNull(s.bringIn(ZoteroLibrary.gather(z), now).change)
        // one changed here, one deleted here; Zotero changes both and adds a third
        val tea = a.loose[1].note.id; val plan = a.loose[0].note.id
        s.arrange { it.withLoose(plan, it.looseNote(plan)!!.let { l -> l.copy(note = l.note.copy(text = "My own plan", html = "")) }).withLoose(tea, null) }
        z.items = "[${book("AAAA1111", "Salt")},${note("NOTE0001", "<p>Plan: four chapters</p>", listOf("FOLD0001"))},${note("NOTE0002", "<p>Buy more tea</p>")},${note("NOTE0004", "<p>New thought</p>")}]"
        s.bringIn(ZoteroLibrary.gather(z), now)
        assertEquals("what was changed here stays, what was deleted here stays away", listOf("My own plan", "New thought"), s.arrangement.loose.map { it.note.text })
        // gone in Zotero and never touched here: gone here; the one changed here is the person's and stays
        z.items = "[${book("AAAA1111", "Salt")}]"
        s.bringIn(ZoteroLibrary.gather(z), now); assertEquals(listOf("My own plan"), s.arrangement.loose.map { it.note.text })
    }

    @Test fun `the notes go to another device with the whole library, never with a part of it, and never twice`() {
        val s = shelf(); s.bringIn(listOf(mapOf("id" to "salt", "type" to "book", "title" to "Salt", "author" to listOf(mapOf("family" to "Berg")))), now); val (f, _) = s.newFolder("Thesis")
        s.arrange { it.withLoose("", Loose(Note("n-1", "Ask about the cores", now), listOf(f.id), listOf("wet"))) }
        val file = s.export(Out.EVERYTHING)
        val t = shelf("b"); val b = t.bringIn(Shelf.gathered("library.json", file), now); assertEquals(1, b.notes)
        val l = t.arrangement.loose.single(); assertEquals("Ask about the cores", l.note.text); assertEquals("Thesis", t.arrangement.folder(l.folders.single())!!.name); assertEquals(listOf("wet"), l.tags)
        assertEquals(0, t.bringIn(Shelf.gathered("library.json", file), now).notes); assertEquals(1, t.arrangement.loose.size)
        // changed on the first device since: brought up to date on the second, which had left it alone
        s.arrange { it.withLoose("n-1", it.looseNote("n-1")!!.let { x -> x.copy(note = x.note.copy(text = "Asked. They said yes.")) }) }
        t.bringIn(Shelf.gathered("library.json", s.export(Out.EVERYTHING)), now); assertEquals("Asked. They said yes.", t.arrangement.loose.single().note.text)
        // a few works exported are those works, and no note of no work
        assertTrue("Asked" !in s.export("x.json", listOf(s.all().single().id), arranged = true))
        // a plain CSL file for other programs never carries them
        assertTrue("Asked" !in s.export(Out.CSL))
    }

    @Test fun `a note standing alone in a Zotero RDF file comes in with its folder`() {
        val g = ZoteroRdf.read("""<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:z="http://www.zotero.org/namespaces/export#" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:bib="http://purl.org/net/biblio#" xmlns:dc="http://purl.org/dc/elements/1.1/">
            <bib:Book rdf:about="https://example.org/a"><z:itemType>book</z:itemType><dcterms:isReferencedBy rdf:resource="#item_9"/><dc:title>Salt</dc:title></bib:Book>
            <bib:Memo rdf:about="#item_9"><rdf:value>&lt;p&gt;Of the book&lt;/p&gt;</rdf:value></bib:Memo>
            <bib:Memo rdf:about="#item_11"><rdf:value>&lt;p&gt;Of no work&lt;/p&gt;</rdf:value></bib:Memo>
            <z:Collection rdf:about="#collection_1"><dc:title>Thesis</dc:title><dcterms:hasPart rdf:resource="#item_11"/></z:Collection></rdf:RDF>""")
        assertEquals("Of the book", g.works.single().notes.single().text); assertEquals(emptyList<String>(), g.left)
        val l = g.loose.single(); assertEquals("Of no work", l.note.text); assertEquals(listOf("path/Thesis"), l.folders)
        val s = shelf(); assertEquals(1, s.bringIn(g, now).notes); assertEquals("Thesis", s.arrangement.folder(s.arrangement.loose.single().folders.single())!!.name)
    }
}
