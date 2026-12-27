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

/**
 * The same library on two and three made-up devices (docs/EUREFERENCES.md "The same library on every device"). The
 * carrier is stood in for by copying each device's own files into the others' folders, whole or in part and in any
 * order, which is all a carrier does to them. Nothing is fetched, no real library is read.
 */
class LibrarySyncTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 1_800_000_000_000L

    private inner class Dev(val name: String, var late: Long = 0, val place: String = "") {
        val home = File(tmp.root, name); val carry = File(home, "carry")
        /** No room on the device: the library cannot be saved. */
        var full = false
        private fun shelf() = Shelf(home) { f, t -> if (full && f.name == "library.json") throw java.io.IOException("no room"); f.writeText(t) }
        var s = shelf()
        var sync = open()
        fun open() = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { "2026-12-22T10:00:00Z" }, { time + late }, place)
        /** The app closed and opened again. */
        fun again() { s = shelf(); sync = open() }
        fun did(act: (Shelf) -> Unit) { time += 1000; act(s); sync.note() }
        fun step(): LibrarySync.News? { time += 1000; return sync.step() }
        fun own(): List<File> = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty().sortedBy { it.name }
        fun id(title: String) = s.all().first { it.work.title == title }.id
        fun about(title: String) = s.arrangement.of(id(title))
        fun field(title: String, k: String) = s.item(id(title))!!.csl[k]
    }
    /** What eusync does: every device's own files reach the others. [only]: this pair alone. */
    private fun carry(devs: List<Dev>, only: Pair<Dev, Dev>? = null) {
        for (a in devs) for (b in devs) if (a !== b && (only == null || (a === only.first && b === only.second))) {
            val to = File(b.carry, "log").apply { mkdirs() }
            for (f in a.own()) File(to, f.name).let { t -> if (!t.exists() || t.length() != f.length()) f.copyTo(t, overwrite = true) }
        }
    }
    private fun settle(devs: List<Dev>) { repeat(4) { carry(devs); for (d in devs) d.step() } }
    private fun work(id: String, title: String, more: Map<String, Any?> = emptyMap()) = mapOf<String, Any?>("id" to id, "type" to "article-journal", "title" to title, "author" to listOf(mapOf("family" to "Berg", "given" to "Ada")), "issued" to mapOf("date-parts" to listOf(listOf(2019)))) + more
    private fun edit(s: Shelf, id: String, change: (Map<String, Any?>) -> Map<String, Any?>) { s.keepCsl(id, change(s.item(id)!!.csl), "2026-12-22T10:00:00Z") }

    /**
     * Everything a person sees of the library, in a form two devices can be held against each other by. Not the bin: a
     * work deleted before a device ever had it is not put into that device's bin, and each device empties its own.
     */
    private fun shown(d: Dev): String {
        val a = d.s.arrangement
        return Json.write(linkedMapOf(
            "works" to d.s.all().sortedBy { it.id }.map { i -> val x = a.of(i.id)
                linkedMapOf("csl" to SyncJson.norm(i.csl), "folders" to x.folders.sorted(), "tags" to x.tags.map { it.name }.sorted(), "notes" to x.notes.map { it.id + ":" + it.text }.sorted(), "files" to x.files.map { it.path }.sorted(), "related" to x.related.sorted()) },
            "folders" to a.folders.map { "${it.id} ${it.name} in ${it.parent}" }, "colours" to a.colours.toList().map { "${it.first}=${it.second}" }, "merged" to a.same.toSortedMap(),
            "loose" to a.loose.map { it.note.id + ":" + it.note.text + " " + it.folders + it.tags }.sorted()))
    }
    private fun two(): Pair<Dev, Dev> {
        val c = Dev("Computer"); val p = Dev("Phone")
        c.s.bringIn(listOf(work("t://salt", "Salt"), work("t://tides", "Tides"), work("t://mud", "Mud")), "2026-12-01T10:00:00Z")
        assertNull(c.step()); assertTrue("a first device writes its whole library", c.sync.written >= 3)
        carry(listOf(c, p)); val n = p.step()!!
        assertTrue(n.lines.joinToString(), "3 works came" in n.lines[0]); assertEquals(shown(c), shown(p))
        settle(listOf(c, p)); return c to p
    }

    @Test fun `two devices change different fields of one work and both changes stand`() {
        val (c, p) = two()
        c.did { edit(it, "t://salt") { w -> w + ("volume" to "12") } }
        p.did { edit(it, "t://salt") { w -> w + ("page" to "45-67") }; it.arrange { a -> a.with("t://salt", a.of("t://salt").copy(tags = listOf(Tag("wet")))) } }
        carry(listOf(c, p)); val news = c.step()!!; p.step()
        assertEquals("12", p.field("Salt", "volume")); assertEquals("45-67", c.field("Salt", "page")); assertEquals(listOf("wet"), c.about("Salt").tags.map { it.name })
        assertEquals(listOf("1 work changed on Phone."), news.lines)
        settle(listOf(c, p)); assertEquals(shown(c), shown(p)); assertTrue(c.sync.conflicts().isEmpty())
        // nothing more is written once both agree
        val n = c.sync.written; settle(listOf(c, p)); assertEquals(n, c.sync.written)
        assertEquals(0, c.sync.devices().single().waiting); assertEquals("Phone", c.sync.devices().single().name)
    }

    @Test fun `one field changed on two devices at once keeps the later, shows the other, and either can be taken`() {
        val (c, p) = two()
        c.did { edit(it, "t://salt") { w -> w + ("title" to "Salt and water") } }
        p.did { edit(it, "t://salt") { w -> w + ("title" to "Salt, again") } }
        settle(listOf(c, p))
        assertEquals("the later stands on both", "Salt, again", c.s.item("t://salt")!!.work.title); assertEquals(shown(c), shown(p))
        val d = c.sync.conflicts().single(); assertEquals("title", d.field); assertEquals("Salt and water", d.other); assertEquals("Computer", c.sync.name(d.otherBy)); assertFalse(d.joined)
        assertEquals("the phone is shown it too", "Salt and water", p.sync.conflicts().single().other)
        p.sync.settle(p.sync.conflicts().single(), takeOther = true); settle(listOf(c, p))
        assertEquals("Salt and water", c.s.item("t://salt")!!.work.title); assertEquals("Salt and water", p.s.item("t://salt")!!.work.title)
        assertTrue("settled once, settled everywhere", c.sync.conflicts().isEmpty() && p.sync.conflicts().isEmpty())
        // a change made knowing the other's is no conflict
        c.did { edit(it, "t://salt") { w -> w + ("title" to "Salt") } }; settle(listOf(c, p)); p.did { edit(it, "t://salt") { w -> w + ("title" to "Salt!") } }; settle(listOf(c, p))
        assertEquals("Salt!", c.s.item("t://salt")!!.work.title); assertTrue(c.sync.conflicts().isEmpty())
    }

    @Test fun `a work deleted on one device and changed on the other is decided by which came later, and said`() {
        val (c, p) = two()
        // deleted first, changed later elsewhere: the change is not lost, the work is back
        c.did { it.remove(listOf("t://salt"), "2026-12-22T09:00:00Z") }
        p.did { edit(it, "t://salt") { w -> w + ("volume" to "9") } }
        carry(listOf(c, p)); val n = c.step()!!; p.step(); settle(listOf(c, p))
        assertTrue(n.lines.joinToString(), "1 work you deleted is back: it was changed there after you deleted it on Phone." in n.lines)
        assertEquals("9", c.field("Salt", "volume")); assertEquals(shown(c), shown(p)); assertTrue(c.s.bin().isEmpty())
        // changed first, deleted later elsewhere: it goes to the bin of both, whole, and can be put back
        p.did { edit(it, "t://tides") { w -> w + ("volume" to "3") } }
        c.did { it.remove(listOf("t://tides"), "2026-12-22T09:30:00Z") }
        carry(listOf(c, p)); c.step(); val m = p.step()!!; settle(listOf(c, p))
        assertTrue(m.lines.joinToString(), m.lines.any { "1 work deleted (it is in the bin here) on Computer" in it })
        assertNull(p.s.item("t://tides")); assertEquals("the phone's change is in its bin with the work", "3", p.s.bin().single().item.csl["volume"]); assertEquals(shown(c), shown(p))
        p.did { it.restore(listOf("t://tides")) }; settle(listOf(c, p)); assertEquals("3", c.field("Tides", "volume")); assertEquals(shown(c), shown(p))
        // the bin emptied on one device stays that device's doing
        c.did { it.remove(listOf("t://mud")) }; settle(listOf(c, p)); c.did { it.empty() }; settle(listOf(c, p))
        assertTrue(c.s.bin().isEmpty()); assertEquals(listOf("t://mud"), p.s.bin().map { it.item.id })
    }

    @Test fun `a tag renamed or merged on one device while the other still adds the old name`() {
        val (c, p) = two()
        c.did { it.arrange { a -> a.with("t://salt", About(tags = listOf(Tag("wet")))).copy(colours = mapOf("wet" to "#D4860A")) } }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.retagged("wet", "water") } }
        p.did { it.arrange { a -> a.with("t://tides", About(tags = listOf(Tag("wet")))) } }
        settle(listOf(c, p))
        for (d in listOf(c, p)) { assertEquals(d.name, listOf("water"), d.about("Salt").tags.map { it.name }); assertEquals(d.name, listOf("water"), d.about("Tides").tags.map { it.name }); assertEquals(mapOf("water" to "#D4860A"), d.s.arrangement.colours) }
        // merged into another while the other device uses it once more
        c.did { it.arrange { a -> a.with("t://mud", About(tags = listOf(Tag("sea")))) } }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.merged(listOf("water"), "sea") } }
        p.did { it.arrange { a -> a.with("t://mud", a.of("t://mud").copy(tags = a.of("t://mud").tags + Tag("water"))) } }
        settle(listOf(c, p))
        for (d in listOf(c, p)) for (t in listOf("Salt", "Tides", "Mud")) assertEquals("${d.name} $t", listOf("sea"), d.about(t).tags.map { it.name })
        // the old name is free again for a new tag of that name
        p.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").copy(tags = a.of("t://salt").tags + Tag("wet"))) } }; settle(listOf(c, p))
        assertEquals(listOf("sea", "wet"), c.about("Salt").tags.map { it.name }.sorted()); assertEquals(listOf("sea"), c.about("Tides").tags.map { it.name }); assertEquals(shown(c), shown(p))
        c.again(); p.again(); settle(listOf(c, p)); assertEquals(shown(c), shown(p))
    }

    @Test fun `folders renamed, moved, put in order and deleted on one device while the other files into them`() {
        val (c, p) = two()
        lateinit var thesis: Folder; lateinit var old: Folder; lateinit var one: Folder
        c.did { thesis = it.newFolder("Thesis").first; one = it.newFolder("Chapter 1", thesis.id).first; old = it.newFolder("Old").first }; settle(listOf(c, p))
        assertEquals(listOf("Thesis", "Chapter 1", "Old"), p.s.arrangement.folders.map { it.name })
        c.did { it.arrange { a -> a.copy(folders = a.folders.map { f -> if (f.id == one.id) f.copy(name = "Introduction") else f }) } }
        p.did { it.arrange { a -> a.with("t://salt", About(folders = listOf(one.id))) } }
        settle(listOf(c, p))
        for (d in listOf(c, p)) assertEquals(d.name, listOf("Thesis", "Introduction"), d.s.arrangement.path(d.about("Salt").folders.single()))
        // the person's own order: one folder moved to the front here, one added there
        c.did { it.arrange { a -> a.move(old.id, "", thesis.id) } }
        p.did { it.newFolder("New") }
        settle(listOf(c, p))
        assertEquals(listOf("Old", "Thesis", "Introduction", "New"), c.s.arrangement.folders.map { it.name }); assertEquals(shown(c), shown(p))
        // deleted here; there, before it knew, a work was put into it: the folder stands again, with the work in it
        c.did { it.arrange { a -> a.without(old.id) } }
        p.did { it.arrange { a -> a.with("t://mud", About(folders = listOf(old.id))) } }
        settle(listOf(c, p))
        for (d in listOf(c, p)) { assertNotNull(d.name, d.s.arrangement.folder(old.id)); assertEquals(d.name, listOf(old.id), d.about("Mud").folders) }
        // deleted with nothing put into it since: gone on both, the works stay
        c.did { it.arrange { a -> a.without(thesis.id) } }; settle(listOf(c, p))
        assertEquals(listOf("Old", "New"), p.s.arrangement.folders.map { it.name }); assertEquals(emptyList<String>(), p.about("Salt").folders); assertEquals(3, p.s.size)
        // each moved into the other at once: neither is lost
        lateinit var x: Folder; lateinit var y: Folder
        c.did { x = it.newFolder("X").first; y = it.newFolder("Y").first }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.move(x.id, y.id) } }; p.did { it.arrange { a -> a.move(y.id, x.id) } }; settle(listOf(c, p))
        assertEquals(shown(c), shown(p)); assertEquals(4, c.s.arrangement.tree().size)
    }

    @Test fun `notes are merged note by note, and one note changed on both is kept twice`() {
        val (c, p) = two()
        c.did { it.arrange { a -> a.with("t://salt", About(notes = listOf(Note("n-1", "Ask about the cores", "2026-12-20")))).withLoose("", Loose(Note("n-9", "Buy tea", "2026-12-20"))) } }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes + Note("n-2", "From the computer", "2026-12-21")) }) } }
        p.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes + Note("n-3", "From the phone", "2026-12-21")) }) } }
        settle(listOf(c, p))
        assertEquals(setOf("Ask about the cores", "From the computer", "From the phone"), p.about("Salt").notes.map { it.text }.toSet())
        // the same note, and the same note of no work, changed on both
        c.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes.map { n -> if (n.id == "n-1") n.copy(text = "Asked. They said yes.") else n }) }).withLoose("n-9", Loose(Note("n-9", "Buy green tea", "2026-12-22"))) } }
        p.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes.map { n -> if (n.id == "n-1") n.copy(text = "Ask about the cores on Monday") else n }) }).withLoose("n-9", Loose(Note("n-9", "Buy black tea", "2026-12-22"))) } }
        carry(listOf(c, p)); val n = c.step()!!; p.step(); settle(listOf(c, p))
        assertTrue(n.lines.joinToString(), "2 notes were changed on two devices at once: both are kept." in n.lines)
        for (d in listOf(c, p)) {
            assertEquals(d.name, setOf("Asked. They said yes.", "Ask about the cores on Monday", "From the computer", "From the phone"), d.about("Salt").notes.map { it.text }.toSet())
            assertEquals(d.name, setOf("Buy green tea", "Buy black tea"), d.s.arrangement.loose.map { it.note.text }.toSet())
        }
        assertEquals(shown(c), shown(p))
        // deleted here, changed there at once: the changed one is kept
        c.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes.filter { n -> n.id != "n-2" }) }) } }
        p.did { it.arrange { a -> a.with("t://salt", a.of("t://salt").let { x -> x.copy(notes = x.notes.map { n -> if (n.id == "n-2") n.copy(text = "From the computer, with more") else n }) }) } }
        settle(listOf(c, p))
        assertTrue(c.about("Salt").notes.any { it.text == "From the computer, with more" }); assertEquals(shown(c), shown(p))
    }

    @Test fun `a work both devices brought in under two names becomes one, and marks and files travel`() {
        val (c, p) = two()
        c.did { it.bringIn(listOf(work("t://from-computer", "Herons", mapOf("DOI" to "10.5555/herons", "volume" to "4"))), "2026-12-22T08:00:00Z") }
        p.did { it.bringIn(listOf(work("t://from-phone", "Herons", mapOf("DOI" to "https://doi.org/10.5555/HERONS", "page" to "1-9"))), "2026-12-22T08:00:00Z") }
        p.did { it.arrange { a -> a.with("t://from-phone", About(tags = listOf(Tag("birds")))) } }
        carry(listOf(c, p)); val n = c.step()!!; p.step(); settle(listOf(c, p))
        assertTrue(n.lines.joinToString(), "A work that two devices each had is one now." in n.lines)
        for (d in listOf(c, p)) { val h = d.s.all().single { it.work.title == "Herons" }; assertEquals(d.name, "t://from-computer", h.id); assertEquals("4", h.csl["volume"]); assertEquals("1-9", h.csl["page"]); assertEquals(listOf("birds"), d.s.arrangement.of(h.id).tags.map { it.name }); assertEquals("t://from-computer", d.s.arrangement.same["t://from-phone"]) }
        assertEquals(shown(c), shown(p))
        // a linked file, what names its content, and what was marked in it
        c.did { it.arrange { a -> a.with("t://salt", About(files = listOf(Linked("/home/me/salt.pdf", "salt.pdf")))) }; it.hashed("t://salt", "/home/me/salt.pdf", "a".repeat(32), 4000) }; settle(listOf(c, p))
        assertEquals("a".repeat(32), p.about("Salt").files.single().hash)
        val m = Mark("m-1", "highlight", 0, listOf(listOf(10f, 20f, 100f, 12f)), "Salt keeps", "the claim", made = "2026-12-22T10:00:00Z")
        p.did { it.marks.keep("t://salt", "a".repeat(32), m) }; c.did { it.marks.keep("t://salt", "a".repeat(32), m.copy(id = "m-2", page = 1)) }; settle(listOf(c, p))
        assertEquals(listOf("m-1", "m-2"), c.s.marks.of("t://salt", "a".repeat(32)).map { it.id }); assertEquals(c.s.marks.of("t://salt", "a".repeat(32)), p.s.marks.of("t://salt", "a".repeat(32)))
        p.did { it.marks.remove("t://salt", "a".repeat(32), "m-2") }; settle(listOf(c, p)); assertEquals(listOf("m-1"), c.s.marks.of("t://salt", "a".repeat(32)).map { it.id })
    }

    @Test fun `a device that already has a library joins the carried one - it stands, what only the device has is added, what differs is shown`() {
        val c = Dev("Computer"); val p = Dev("Phone")
        c.s.bringIn(listOf(work("t://salt", "Salt", mapOf("volume" to "12")), work("t://tides", "Tides")), "2026-12-01T10:00:00Z"); val f = c.s.newFolder("Thesis").first
        c.s.arrange { a -> a.with("t://salt", About(listOf(f.id), listOf(Tag("wet")), listOf(Note("n-1", "Ask about the cores")))) }
        // the phone holds an older copy, brought over as a file some time ago, with things of its own
        p.s.bringIn(listOf(work("t://salt", "Salt (draft)"), work("t://tides", "Tides"), work("t://herons", "Herons")), "2026-11-01T10:00:00Z"); val g = p.s.newFolder("Thesis").first; val own = p.s.newFolder("Phone only").first
        p.s.arrange { a -> a.with("t://salt", About(listOf(g.id, own.id), listOf(Tag("mine")), listOf(Note("n-7", "Ask about the cores"), Note("n-8", "Thought on the train")))) }
        p.s.remove(listOf("t://tides"))
        c.step(); carry(listOf(c, p)); val n = p.step()!!; settle(listOf(c, p))
        assertEquals(listOf("This device now holds the library your other devices carry: 1 work came, 1 work of this device was added to it.", "1 work you had deleted on this device is deleted on your other devices too now. It is in the bin on each of them."), n.lines)
        assertEquals(shown(c), shown(p))
        assertEquals("Salt", p.s.item("t://salt")!!.work.title); assertEquals("12", p.field("Salt", "volume")); // (what a person deleted before the devices met was said, and holds: it is in the bin on both, to be put back. The eighth walk, 1)
        assertNull("deleted here before they met", p.s.item("t://tides")); assertNull(c.s.item("t://tides")); assertTrue(c.s.bin().any { it.item.id == "t://tides" }); assertTrue(p.s.bin().any { it.item.id == "t://tides" }); assertNotNull(c.s.item("t://herons"))
        val a = c.about("Salt"); assertEquals(setOf("wet", "mine"), a.tags.map { it.name }.toSet()); assertEquals(listOf("Ask about the cores", "Thought on the train"), a.notes.map { it.text })
        assertEquals("one Thesis, not two", listOf("Thesis", "Phone only"), c.s.arrangement.folders.map { it.name }); assertEquals(setOf("Thesis", "Phone only"), a.folders.map { c.s.arrangement.folder(it)!!.name }.toSet())
        // (the first meeting, 2026-12-27: "Salt (draft)" is what an older file said, nobody typed it: the carried library's word stands and nothing is asked.
        // What a person typed before the meeting is another matter, and FirstMeetingTest holds it)
        assertTrue(p.sync.conflicts().isEmpty()); assertTrue(c.sync.conflicts().isEmpty())
        p.again(); assertTrue(p.sync.conflicts().isEmpty()); assertNull(p.step())
    }

    @Test fun `two devices that each began with a library of their own come out as the one that began first, whichever files arrive first`() {
        for (order in 0..2) {
            val c = Dev("Computer$order"); val p = Dev("Phone$order")
            c.s.bringIn(listOf(work("t://salt", "Salt", mapOf("volume" to "12")), work("t://tides", "Tides"), work("t://mud", "Mud")), "2026-12-01T10:00:00Z"); c.s.remove(listOf("t://mud"))
            val f = c.s.newFolder("Thesis").first; c.s.arrange { a -> a.with("t://salt", About(listOf(f.id))) }
            assertNull(c.step())
            // an hour later the phone is switched on, with an older copy and things of its own; nothing of the computer's has reached it
            time += 3_600_000
            p.s.bringIn(listOf(work("t://salt", "Salt (draft)"), work("t://tides", "Tides"), work("t://mud", "Mud"), work("t://herons", "Herons")), "2026-11-01T10:00:00Z")
            p.s.arrange { a -> a.with("t://tides", About(tags = listOf(Tag("mine")))) }
            assertNull(p.step()); assertTrue(p.sync.written >= 4)
            c.did { edit(it, "t://tides") { w -> w + ("volume" to "4") } }
            when (order) {
                0 -> settle(listOf(c, p))
                1 -> { carry(listOf(c, p), p to c); c.step(); settle(listOf(c, p)) }
                else -> { carry(listOf(c, p), c to p); p.step(); p.again(); settle(listOf(c, p)) }
            }
            for (d in listOf(c, p)) {
                assertEquals(d.name, "Salt", d.s.item("t://salt")!!.work.title); assertEquals(d.name, "12", d.field("Salt", "volume")); assertEquals(d.name, "4", d.field("Tides", "volume"))
                assertNotNull(d.name, d.s.item("t://herons")); assertNull("${d.name}: what the first had deleted stays deleted", d.s.item("t://mud")); assertEquals(d.name, listOf("mine"), d.about("Tides").tags.map { it.name })
                val x = d.sync.conflicts().single(); assertEquals(d.name, "Salt", x.kept); assertEquals(d.name, "Salt (draft)", x.other)
            }
            assertEquals(shown(c), shown(p)); assertEquals(listOf("t://mud"), p.s.bin().map { it.item.id })
            val n = listOf(c, p).map { it.sync.written }; settle(listOf(c, p)); assertEquals("quiet once they agree", n, listOf(c, p).map { it.sync.written })
            // the phone's own is taken after all: on both
            p.sync.settle(p.sync.conflicts().single(), takeOther = true); settle(listOf(c, p))
            for (d in listOf(c, p)) { assertEquals(d.name, "Salt (draft)", d.s.item("t://salt")!!.work.title); assertTrue(d.name, d.sync.conflicts().isEmpty()) }
        }
    }

    @Test fun `a device that begins while only some of the files have arrived ends as if all had`() {
        val c = Dev("Computer"); val p = Dev("Phone")
        val long = "A sentence of an abstract that is as long as abstracts are. ".repeat(30)
        c.s.bringIn((1..400).map { work("t://w$it", "Work $it", mapOf("abstract" to "$it $long")) }, "2026-12-01T10:00:00Z"); c.s.remove(listOf("t://w3"))
        c.step(); assertTrue("several files", c.own().size >= 2)
        c.did { edit(it, "t://w1") { w -> w + ("volume" to "8") } }
        p.s.bringIn(listOf(work("t://w1", "Work 1 (draft)"), work("t://w2", "Work 2", mapOf("abstract" to "an older abstract")), work("t://w3", "Work 3"), work("t://herons", "Herons")), "2026-11-01T10:00:00Z")
        // only the computer's last file is there when the phone begins
        c.own().last().let { it.copyTo(File(p.carry, "log/${it.name}")) }
        p.step(); p.again(); settle(listOf(c, p))
        assertEquals(shown(c), shown(p)); assertEquals(400, c.s.size)
        assertEquals("Work 1", p.s.item("t://w1")!!.work.title); assertEquals("8", p.field("Work 1", "volume")); assertEquals("2 $long", p.s.item("t://w2")!!.csl["abstract"]); assertNull(p.s.item("t://w3")); assertNotNull(c.s.item("t://herons"))
        assertEquals("what was different here is shown, not dropped", setOf("Work 1 (draft)", "an older abstract"), (c.sync.conflicts() + p.sync.conflicts()).map { it.other }.toSet())
        for (f in c.own() + p.own()) assertTrue("${f.name} ${f.length()}", f.length() < 400 * 1024)
    }

    @Test fun `a value set and set back does not hide what another device changed meanwhile, and three devices are each shown`() {
        val (c, p) = two()
        c.did { edit(it, "t://salt") { w -> w + ("volume" to "21") } }
        p.did { edit(it, "t://salt") { w -> w + ("volume" to "19") } }
        c.did { edit(it, "t://salt") { w -> w - "volume" } }
        c.did { edit(it, "t://salt") { w -> w + ("volume" to "21") } }
        settle(listOf(c, p))
        for (d in listOf(c, p)) { assertEquals(d.name, "21", d.field("Salt", "volume")); assertEquals(d.name, "19", d.sync.conflicts().single().other) }
        c.sync.settle(c.sync.conflicts().single(), takeOther = false); settle(listOf(c, p)); assertTrue(p.sync.conflicts().isEmpty())
        // a third device; all three change one field, and one note, before any hears of another
        val t = Dev("Tablet"); carry(listOf(c, p, t)); t.step(); settle(listOf(c, p, t)); assertEquals(shown(c), shown(t))
        c.did { it.arrange { a -> a.with("t://tides", About(notes = listOf(Note("n-1", "First", "2026-12-20")))) } }; settle(listOf(c, p, t))
        for ((d, word) in listOf(c to "computer", p to "phone", t to "tablet")) d.did { edit(it, "t://tides") { w -> w + ("title" to "Tides, by the $word") }; it.arrange { a -> a.with("t://tides", About(notes = listOf(Note("n-1", "Said on the $word", "2026-12-22")))) } }
        settle(listOf(c, p, t)); settle(listOf(c, p, t))
        assertEquals(shown(c), shown(p)); assertEquals(shown(c), shown(t))
        for (d in listOf(c, p, t)) {
            assertEquals(d.name, "Tides, by the tablet", d.s.item("t://tides")!!.work.title)
            assertEquals(d.name, setOf("Tides, by the computer", "Tides, by the phone"), d.sync.conflicts().map { it.other }.toSet())
            assertEquals(d.name, setOf("Said on the computer", "Said on the phone", "Said on the tablet"), d.s.arrangement.of("t://tides").notes.map { it.text }.toSet())
        }
        // one is let go: the other is still shown, on every device; then that one is taken
        p.sync.settle(p.sync.conflicts().first { it.other == "Tides, by the computer" }, takeOther = false); settle(listOf(c, p, t))
        for (d in listOf(c, p, t)) assertEquals(d.name, listOf("Tides, by the phone"), d.sync.conflicts().map { it.other })
        t.sync.settle(t.sync.conflicts().single(), takeOther = true); settle(listOf(c, p, t))
        for (d in listOf(c, p, t)) { assertEquals(d.name, "Tides, by the phone", d.s.item("t://tides")!!.work.title); assertTrue(d.name, d.sync.conflicts().isEmpty()) }
    }

    @Test fun `a work deleted after its note was changed on both stays deleted`() {
        val (c, p) = two()
        c.did { it.arrange { a -> a.with("t://salt", About(notes = listOf(Note("n-1", "First", "2026-12-20")))) } }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.with("t://salt", About(notes = listOf(Note("n-1", "On the computer", "2026-12-22")))) } }
        p.did { it.arrange { a -> a.with("t://salt", About(notes = listOf(Note("n-1", "On the phone", "2026-12-22")))) } }
        p.did { it.remove(listOf("t://salt")) }
        settle(listOf(c, p))
        for (d in listOf(c, p)) { assertNull(d.name, d.s.item("t://salt")); assertEquals(d.name, listOf("t://salt"), d.s.bin().map { it.item.id }) }
        assertEquals("On the computer", c.s.bin().single().about.notes.single().text)
    }

    @Test fun `no room or a stop while changes are put in never turns them into deletions or old values`() {
        val (c, p) = two()
        c.did { it.bringIn(listOf(work("t://herons", "Herons"), work("t://eels", "Eels")), "2026-12-22T08:00:00Z"); edit(it, "t://salt") { w -> w + ("title" to "Salt, corrected") } }
        carry(listOf(c, p)); p.full = true
        val e = runCatching { p.step() }.exceptionOrNull(); assertTrue("$e", e is java.io.IOException)
        // the same app goes on: it notes, and steps again, with room once more
        runCatching { p.sync.note() }; p.full = false; settle(listOf(c, p))
        for (d in listOf(c, p)) { assertEquals(d.name, 5, d.s.size); assertEquals(d.name, "Salt, corrected", d.s.item("t://salt")!!.work.title); assertTrue(d.name, d.s.bin().isEmpty()) }
        assertEquals(shown(c), shown(p))
        // the app is ended between the library being saved and the state: opened again, what got in is not said as this device's news
        c.did { edit(it, "t://tides") { w -> w + ("volume" to "5") }; it.bringIn(listOf(work("t://crabs", "Crabs")), "2026-12-22T09:00:00Z") }
        carry(listOf(c, p))
        val state = File(p.home, "sync.json"); val saved = state.readText(); val lines = p.own().sumOf { it.readText().lines().size }
        p.step(); assertTrue(saved, Regex("\"pending\"\\s*:\\s*null").containsMatchIn(saved))
        state.writeText(saved.replace(Regex("\"pending\"\\s*:\\s*null"), "\"pending\":{\"${c.own().last().name}\":${c.own().last().readText().lines().size - 1}}")); p.own().last().let { f -> f.writeText(f.readText().lines().take(lines - p.own().dropLast(1).sumOf { it.readText().lines().size } - 1).joinToString("\n") + "\n") }
        p.again(); c.did { edit(it, "t://tides") { w -> w + ("volume" to "6") } }; settle(listOf(c, p))
        for (d in listOf(c, p)) { assertEquals(d.name, "6", d.field("Tides", "volume")); assertNotNull(d.name, d.s.item("t://crabs")); assertTrue(d.name, d.sync.conflicts().isEmpty()) }
        assertEquals(shown(c), shown(p))
    }

    @Test fun `marks that cannot be read on one device are not taken from the others`() {
        val (c, p) = two()
        val m = Mark("m-1", "highlight", 0, listOf(listOf(10f, 20f, 100f, 12f)), "Salt keeps", "the claim", made = "2026-12-22T10:00:00Z")
        c.did { it.marks.keep("t://salt", "a".repeat(32), m) }; settle(listOf(c, p)); assertEquals(1, p.s.marks.of("t://salt", "a".repeat(32)).size)
        File(p.home, "annotations.json").writeText("{ not a file any more"); p.again(); assertNotNull(p.s.marks.damaged)
        p.did { edit(it, "t://salt") { w -> w + ("volume" to "2") } }; settle(listOf(c, p))
        assertEquals("2", c.field("Salt", "volume")); assertEquals(listOf("m-1"), c.s.marks.of("t://salt", "a".repeat(32)).map { it.id })
    }

    @Test fun `a folder that stood again because a work was put into it stays when the work is taken out`() {
        val (c, p) = two()
        lateinit var old: Folder; lateinit var inner: Folder
        c.did { old = it.newFolder("Old").first; inner = it.newFolder("Inner", old.id).first }; settle(listOf(c, p))
        c.did { it.arrange { a -> a.without(old.id) } }
        p.did { it.arrange { a -> a.with("t://mud", About(folders = listOf(old.id))) } }
        settle(listOf(c, p)); for (d in listOf(c, p)) assertNotNull(d.name, d.s.arrangement.folder(old.id))
        val folders = p.s.arrangement.folders
        p.did { it.arrange { a -> a.with("t://mud", About()) } }; settle(listOf(c, p))
        for (d in listOf(c, p)) assertEquals(d.name, folders, d.s.arrangement.folders)
        val n = listOf(c, p).map { it.sync.written }; settle(listOf(c, p)); assertEquals(n, listOf(c, p).map { it.sync.written })
    }

    @Test fun `a long work goes as several lines, and a note too large for any line stays where it is and is counted`() {
        val (c, p) = two()
        val part = "a paragraph of a long note, as long as such paragraphs are. ".repeat(900)   // about 54,000 letters
        c.did { it.arrange { a -> a.with("t://salt", About(notes = (1..12).map { n -> Note("n-$n", "$n $part", "2026-12-22") } + Note("n-big", "picture " + "x".repeat(400_000), "2026-12-22"))) } }
        settle(listOf(c, p))
        assertEquals(1, c.sync.tooLarge); assertEquals((1..12).map { "$it $part" }.toSet(), p.about("Salt").notes.map { it.text }.toSet())
        for (f in c.own() + p.own()) assertTrue("${f.name} ${f.length()}", f.length() < 500 * 1024)
        // the work is changed on the phone and taken in on the computer: the large note is still there
        p.did { edit(it, "t://salt") { w -> w + ("volume" to "3") } }; settle(listOf(c, p))
        assertEquals("3", c.field("Salt", "volume")); assertEquals(13, c.about("Salt").notes.size); assertEquals(400_008, c.about("Salt").notes.first { it.id == "n-big" }.text.length)
        val n = listOf(c, p).map { it.sync.written }; settle(listOf(c, p)); assertEquals(n, listOf(c, p).map { it.sync.written })
    }

    @Test fun `a copy of the library folder that turns up on another computer is another device`() {
        val c = Dev("Computer", place = "desk"); val p = Dev("Phone")
        c.s.bringIn(listOf(work("t://salt", "Salt"), work("t://tides", "Tides")), "2026-12-01T10:00:00Z"); c.step(); carry(listOf(c, p)); p.step(); settle(listOf(c, p))
        c.home.copyRecursively(File(tmp.root, "Laptop"))
        val l = Dev("Laptop", place = "lap"); assertTrue(l.sync.me != c.sync.me)
        l.did { edit(it, "t://salt") { w -> w + ("volume" to "1") } }; c.did { edit(it, "t://tides") { w -> w + ("volume" to "2") } }
        settle(listOf(c, p, l))
        for (d in listOf(c, p, l)) { assertEquals(d.name, "1", d.field("Salt", "volume")); assertEquals(d.name, "2", d.field("Tides", "volume")) }
        assertEquals(shown(c), shown(l)); assertEquals(shown(c), shown(p)); assertEquals(2, c.sync.devices().size)
    }

    @Test fun `bringing Zotero in again on the computer never undoes what the phone did`() {
        val c = Dev("Computer"); val p = Dev("Phone")
        fun zotero(title: String, tags: List<String>, notes: List<Note>) = Gathered(listOf(Gathered.One(work("http://zotero.org/users/5/items/AAAA1111", title), "AAAA1111", listOf("zotero/F1"), tags.map { Tag(it, true) }, notes)), listOf(Gathered.Holder("zotero/F1", "Thesis")), whole = true)
        val z = zotero("Salt", listOf("wet", "marsh"), listOf(Note("", "Ask them", from = "zotero/N1")))
        c.did { it.bringIn(z, "2026-12-01T10:00:00Z") }; c.step(); carry(listOf(c, p)); p.step(); settle(listOf(c, p))
        val id = "http://zotero.org/users/5/items/AAAA1111"
        p.did { edit(it, id) { w -> w + ("title" to "Salt, corrected") }; it.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(folders = emptyList(), tags = x.tags.filter { t -> t.name != "wet" }, notes = x.notes.map { n -> n.copy(text = "Asked them") }) }) } }
        settle(listOf(c, p))
        // Zotero says what it said before, and one thing more
        val b = c.s.bringIn(zotero("Salt", listOf("wet", "marsh", "new"), listOf(Note("", "Ask them", from = "zotero/N1"))), "2026-12-22T10:00:00Z"); c.sync.note(); settle(listOf(c, p))
        assertEquals("Zotero says nothing new of what the phone changed", 0, b.keptYours)
        for (d in listOf(c, p)) { val a = d.s.arrangement.of(id); assertEquals(d.name, "Salt, corrected", d.s.item(id)!!.work.title); assertEquals(d.name, setOf("marsh", "new"), a.tags.map { it.name }.toSet()); assertEquals(d.name, emptyList<String>(), a.folders); assertEquals(d.name, listOf("Asked them"), a.notes.map { it.text }) }
    }

    @Test fun `clocks that are wrong, a device that comes back after weeks, a file that arrives in part, an app closed halfway`() {
        val c = Dev("Computer"); val p = Dev("Phone", late = -3 * 86_400_000L); val t = Dev("Tablet", late = 40 * 86_400_000L)
        c.s.bringIn(listOf(work("t://salt", "Salt"), work("t://tides", "Tides")), "2026-12-01T10:00:00Z"); c.step(); carry(listOf(c, p, t)); p.step(); t.step(); settle(listOf(c, p, t))
        // the tablet, whose clock is forty days ahead, changes a title; the phone, three days behind, changes it after having seen that
        t.did { edit(it, "t://salt") { w -> w + ("title" to "Salt (tablet)") } }; settle(listOf(c, p, t))
        p.did { edit(it, "t://salt") { w -> w + ("title" to "Salt (phone, later)") } }; settle(listOf(c, p, t))
        for (d in listOf(c, p, t)) { assertEquals(d.name, "Salt (phone, later)", d.s.item("t://salt")!!.work.title); assertTrue(d.sync.conflicts().isEmpty()) }
        // the phone is away for weeks and changes things; the others go on
        p.did { edit(it, "t://tides") { w -> w + ("volume" to "7") }; it.bringIn(listOf(work("t://herons", "Herons")), "2026-12-22T10:00:00Z") }
        repeat(30) { i -> c.did { edit(it, "t://salt") { w -> w + ("page" to "$i") } }; time += 86_400_000L; settle(listOf(c, t)) }
        c.did { edit(it, "t://tides") { w -> w + ("page" to "1-9") } }; settle(listOf(c, t))
        // it comes back: first only half of the computer's lines reach it, and the app is closed in between
        val half = c.own().last().readText().lines().let { it.take(it.size / 2).joinToString("\n") + "\n{\"uid\":\"w/salt\",\"at\":" }
        File(p.carry, "log/${c.own().last().name}").writeText(half); p.step(); p.again()
        settle(listOf(c, p, t))
        for (d in listOf(c, p, t)) { assertEquals(d.name, "7", d.field("Tides", "volume")); assertEquals(d.name, "1-9", d.field("Tides", "page")); assertEquals(d.name, "29", d.s.item("t://salt")!!.csl["page"]); assertNotNull(d.name, d.s.item("t://herons")) }
        assertEquals(shown(c), shown(p)); assertEquals(shown(c), shown(t)); assertEquals(setOf("Phone", "Tablet"), c.sync.devices().map { it.name }.toSet()); assertTrue(c.sync.devices().all { it.waiting == 0 })
        // a library put back from an earlier day does not take the others back
        val backup = File(tmp.root, "backup"); File(p.home, "library.json").copyTo(File(backup, "library.json")); File(p.home, "arrangement.json").let { if (it.exists()) it.copyTo(File(backup, "arrangement.json")) }; File(p.home, "sync.json").copyTo(File(backup, "sync.json"))
        p.did { edit(it, "t://tides") { w -> w + ("volume" to "8") } }; settle(listOf(c, p, t)); assertEquals("8", c.field("Tides", "volume"))
        for (f in backup.listFiles()!!) f.copyTo(File(p.home, f.name), overwrite = true); p.again(); assertEquals("7", p.field("Tides", "volume"))
        settle(listOf(c, p, t)); for (d in listOf(c, p, t)) assertEquals(d.name, "8", d.field("Tides", "volume"))
    }

    // ── "Forget this device" ─────────────────────────────────────────────

    private fun three(): Triple<Dev, Dev, Dev> {
        val c = Dev("Computer"); val p = Dev("Phone"); val t = Dev("Tablet")
        c.s.bringIn(listOf(work("t://salt", "Salt"), work("t://tides", "Tides"), work("t://mud", "Mud")), "2026-12-01T10:00:00Z"); c.step(); carry(listOf(c, p, t)); p.step(); t.step(); settle(listOf(c, p, t))
        // the tablet has made something of its own, which is part of the library from then on
        t.did { it.bringIn(listOf(work("t://herons", "Herons")), "2026-12-02T10:00:00Z"); edit(it, "t://mud") { w -> w + ("volume" to "4") } }; settle(listOf(c, p, t))
        return Triple(c, p, t)
    }
    private fun names(d: Dev) = d.sync.devices().map { it.name }.toSet()

    @Test fun `a forgotten device leaves the list on every device and nothing of the library changes`() {
        val (c, p, t) = three()
        assertEquals(setOf("Phone", "Tablet"), names(c))
        val tablet = c.sync.devices().first { it.name == "Tablet" }.id
        val before = shown(c); val lines = c.sync.written
        time += 1000; assertTrue(c.sync.forget(tablet))
        assertEquals("gone here at once", setOf("Phone"), names(c)); assertTrue(c.sync.forgotten(tablet))
        assertEquals("the library is as it was", before, shown(c)); assertEquals("it is no change of the library", lines, c.sync.written)
        assertNotNull("what the tablet made stays", c.s.item("t://herons")); assertEquals("4", c.field("Mud", "volume"))
        assertEquals("what came from it is still called by its name", "Tablet", c.sync.name(tablet))
        // the phone learns it from the computer's line, and its library does not move either
        assertEquals(setOf("Computer", "Tablet"), names(p)); settle(listOf(c, p))
        assertEquals(setOf("Computer"), names(p)); assertEquals(before, shown(p)); assertEquals(setOf("Phone"), names(c))
        // said once: again, an unknown device and this device itself are nothing to do and write nothing
        val files = c.own().sumOf { it.length() }
        assertFalse(c.sync.forget(tablet)); assertFalse(c.sync.forget("nobody")); assertFalse(c.sync.forget(c.sync.me)); assertEquals(files, c.own().sumOf { it.length() })
        // the app closed and opened: still forgotten, on both
        c.again(); p.again(); assertEquals(setOf("Phone"), names(c)); assertEquals(setOf("Computer"), names(p))
        // work goes on between the two that are left, and nothing waits for the forgotten one
        c.did { edit(it, "t://salt") { w -> w + ("volume" to "12") } }; settle(listOf(c, p)); assertEquals("12", p.field("Salt", "volume")); assertTrue(c.sync.devices().all { it.waiting == 0 })
        // a device that joins a year later still gets what the forgotten device made: its lines are the library's
        val n = Dev("New phone"); carry(listOf(c, p, n)); for (f in File(c.carry, "log").listFiles()!!) File(n.carry, "log/${f.name}").let { if (!it.exists()) f.copyTo(it) }
        n.step(); settle(listOf(c, p, n))
        assertNotNull(n.s.item("t://herons")); assertEquals("4", n.field("Mud", "volume")); assertEquals(shown(c), shown(n)); assertEquals("and it is not shown the forgotten one", setOf("Computer", "Phone"), names(n))
        assertEquals(setOf("Phone", "New phone"), names(c))
    }

    @Test fun `a forgotten device that comes back with an old library pushes nothing old over the others`() {
        val (c, p, t) = three()
        val was = shown(t)
        c.sync.forget(c.sync.devices().first { it.name == "Tablet" }.id); settle(listOf(c, p))
        // weeks go by: the others change what the tablet also holds, delete one work and make another
        repeat(20) { i -> c.did { edit(it, "t://salt") { w -> w + ("page" to "$i") } }; time += 86_400_000L; settle(listOf(c, p)) }
        p.did { edit(it, "t://mud") { w -> w + ("volume" to "5") + ("title" to "Mud, revised") }; it.remove(listOf("t://tides"), "2026-12-22T09:00:00Z") }
        c.did { it.bringIn(listOf(work("t://eels", "Eels")), "2026-12-22T10:00:00Z") }; settle(listOf(c, p))
        val now = shown(c); assertEquals(now, shown(p))
        // the tablet is switched on again, holding the library of weeks ago, and has changed nothing meanwhile
        assertEquals(was, shown(t))
        carry(listOf(c, p, t)); val n = t.step()!!; settle(listOf(c, p, t))
        assertEquals("the others' library stands, on all three", now, shown(c)); assertEquals(now, shown(p)); assertEquals(now, shown(t))
        assertEquals("19", t.field("Salt", "page")); assertEquals("Mud, revised", t.s.item("t://mud")!!.work.title); assertNull("what was deleted meanwhile is not brought back", c.s.item("t://tides")); assertNotNull(t.s.item("t://eels"))
        assertTrue("nothing differs, so nothing is asked", c.sync.conflicts().isEmpty() && t.sync.conflicts().isEmpty())
        // it is back on the lists, and it is told why it was off them
        assertTrue(n.lines.joinToString(), n.lines.first().startsWith("This device had been taken off the list of devices on Computer. It carries the library again"))
        assertEquals(setOf("Phone", "Tablet"), names(c)); assertEquals(setOf("Computer", "Tablet"), names(p)); assertEquals(setOf("Computer", "Phone"), names(t))
        assertFalse(c.sync.forgotten(t.sync.me))
        // told once, not at every look
        settle(listOf(c, p, t)); t.again(); assertNull(t.step()); assertEquals(setOf("Phone", "Tablet"), names(c))
        // the same with the tablet's clock far behind: what it says after it has read the forgetting is later than it
        c.sync.forget(t.sync.me); settle(listOf(c, p)); t.late = -90 * 86_400_000L
        carry(listOf(c, p, t)); assertNotNull(t.step()); settle(listOf(c, p, t)); assertEquals(setOf("Phone", "Tablet"), names(c)); assertEquals(now, shown(c)); assertEquals(now, shown(t))
    }

    @Test fun `what a forgotten device had changed and not sent is not lost, and is never taken in silently`() {
        val (c, p, t) = three()
        // on the tablet, before it was put away and with nothing carried since: a field nobody else touches, a field the
        // computer changes later, a note, and a work of its own
        t.did { edit(it, "t://salt") { w -> w + ("volume" to "31") }; edit(it, "t://mud") { w -> w + ("title" to "Mud (tablet)") }
            it.arrange { a -> a.with("t://salt", a.of("t://salt").copy(notes = listOf(Note("n-t", "Written on the train")))) }; it.bringIn(listOf(work("t://otters", "Otters")), "2026-12-05T10:00:00Z") }
        time += 5 * 86_400_000L
        c.sync.forget(c.sync.devices().first { it.name == "Tablet" }.id)
        c.did { edit(it, "t://mud") { w -> w + ("title" to "Mud, revised") } }; settle(listOf(c, p))
        assertEquals(setOf("Phone"), names(c)); assertNull(c.s.item("t://otters"))
        // 1. THE CARRIER BRINGS THE TABLET'S OLD LINES WITHOUT THE TABLET BEING USED (they were on their way): they are taken
        //    in like any device's, said by name, and the tablet stays forgotten, because it has said nothing since
        for (f in t.own()) { File(c.carry, "log/${f.name}").let { f.copyTo(it, overwrite = true) }; File(p.carry, "log/${f.name}").let { f.copyTo(it, overwrite = true) } }
        val n = c.step()!!; p.step(); settle(listOf(c, p))
        assertTrue(n.lines.joinToString(), n.lines.any { "on Tablet" in it && "1 work added" in it })
        assertEquals("31", c.field("Salt", "volume")); assertEquals(listOf("Written on the train"), c.about("Salt").notes.map { it.text }); assertNotNull(c.s.item("t://otters")); assertEquals(shown(c), shown(p))
        assertEquals("the later change stands", "Mud, revised", c.s.item("t://mud")!!.work.title)
        val d = c.sync.conflicts().single(); assertEquals("and the tablet's is shown, not dropped", "Mud (tablet)", d.other); assertEquals("Tablet", c.sync.name(d.otherBy)); assertEquals("Mud (tablet)", p.sync.conflicts().single().other)
        assertEquals("old lines do not bring it back to the list", setOf("Phone"), names(c)); assertEquals(setOf("Computer"), names(p))
        // 2. THE TABLET ITSELF IS USED AGAIN: it keeps what it changed, takes what the others did, is shown the field
        //    that differs, and is back on the list
        carry(listOf(c, p, t)); val back = t.step()!!; settle(listOf(c, p, t))
        assertTrue(back.lines.joinToString(), back.lines.first().startsWith("This device had been taken off the list of devices on Computer."))
        assertEquals(shown(c), shown(t)); assertEquals("31", t.field("Salt", "volume")); assertNotNull(t.s.item("t://otters")); assertEquals("Mud, revised", t.s.item("t://mud")!!.work.title)
        assertEquals("Mud (tablet)", t.sync.conflicts().single().other)
        assertEquals(setOf("Phone", "Tablet"), names(c)); assertTrue(c.sync.devices().all { it.waiting == 0 })
        // and the person can still take the tablet's title, for every device
        t.sync.settle(t.sync.conflicts().single(), takeOther = true); settle(listOf(c, p, t))
        for (x in listOf(c, p, t)) assertEquals(x.name, "Mud (tablet)", x.s.item("t://mud")!!.work.title)
    }

    @Test fun `a forgotten device put back from a backup, or forgotten while it is in use, harms nothing`() {
        val (c, p, t) = three()
        val backup = File(tmp.root, "backup"); for (f in listOf("library.json", "arrangement.json", "sync.json")) File(t.home, f).let { if (it.exists()) it.copyTo(File(backup, f)) }
        t.did { edit(it, "t://tides") { w -> w + ("volume" to "8") } }; settle(listOf(c, p, t))
        c.sync.forget(t.sync.me); p.did { edit(it, "t://tides") { w -> w + ("volume" to "9") } }; settle(listOf(c, p))
        // the tablet's library is put back from the earlier day, then it is used: it begins again below every change
        for (f in backup.listFiles()!!) f.copyTo(File(t.home, f.name), overwrite = true); t.again()
        settle(listOf(c, p, t))
        for (x in listOf(c, p, t)) assertEquals(x.name, "9", x.field("Tides", "volume"))
        assertEquals(shown(c), shown(t)); assertEquals(setOf("Phone", "Tablet"), names(c))
        // forgotten by mistake while it is in use on both sides: the next thing it says puts it back, and nothing is lost between
        p.sync.forget(t.sync.me); t.did { edit(it, "t://salt") { w -> w + ("volume" to "2") } }; c.did { edit(it, "t://salt") { w -> w + ("page" to "3") } }
        settle(listOf(c, p, t))
        for (x in listOf(c, p, t)) { assertEquals(x.name, "2", x.field("Salt", "volume")); assertEquals(x.name, "3", x.field("Salt", "page")) }
        assertEquals(setOf("Phone", "Tablet"), names(c)); assertEquals(setOf("Computer", "Tablet"), names(p)); assertEquals(shown(c), shown(t)); assertEquals(shown(c), shown(p))
        // two devices forget the same one: one forgetting, and it still comes back whole
        c.sync.forget(t.sync.me); p.sync.forget(t.sync.me); settle(listOf(c, p)); assertEquals(setOf("Phone"), names(c)); assertEquals(setOf("Computer"), names(p))
        t.did { edit(it, "t://mud") { w -> w + ("page" to "77") } }; settle(listOf(c, p, t))
        assertEquals("77", c.field("Mud", "page")); assertEquals(setOf("Phone", "Tablet"), names(c)); assertEquals(setOf("Computer", "Tablet"), names(p))
        // and another quiet round writes nothing
        val w = listOf(c, p, t).map { it.own().sumOf { f -> f.length() } }; settle(listOf(c, p, t)); assertEquals(w, listOf(c, p, t).map { it.own().sumOf { f -> f.length() } })
    }

    @Test fun `many mixed rounds on three devices end in one library, and nothing that was made and not deleted is gone`() {
        for (seed in 1..12) {
            val r = java.util.Random(seed.toLong()); val root = "s$seed-"
            val devs = listOf(Dev(root + "a"), Dev(root + "b", late = -7_200_000L), Dev(root + "c", late = 3_600_000L))
            // every third time each device begins with a library of its own, before anything of another's has reached it
            if (seed % 3 == 0) { for ((i, d) in devs.withIndex()) { d.s.bringIn((1..12).filter { (it + i) % 5 != 0 }.map { work("t://w$it", "Work $it" + if (it % 4 == i) " (as on $i)" else "") }, "2026-12-01T10:00:00Z"); time += 60_000; d.step() }; settle(devs) }
            else { devs[0].s.bringIn((1..12).map { work("t://w$it", "Work $it") }, "2026-12-01T10:00:00Z"); devs[0].step(); carry(devs); devs.forEach { it.step() }; settle(devs) }
            val made = HashSet<String>(); val deleted = HashSet<String>(); val notes = HashMap<String, String>(); var k = 0
            fun pick(d: Dev) = d.s.all().let { if (it.isEmpty()) null else it[r.nextInt(it.size)].id }
            repeat(140) {
                val d = devs[r.nextInt(3)]; k++
                when (r.nextInt(14)) {
                    0 -> d.did { s -> s.bringIn(listOf(work("t://n$k", "New $k")), "2026-12-22T10:00:00Z"); made += "t://n$k" }
                    1, 2 -> pick(d)?.let { id -> d.did { s -> edit(s, id) { w -> w + (listOf("volume", "page", "title", "abstract")[r.nextInt(4)] to "v$k") } } }
                    3 -> pick(d)?.let { id -> d.did { s -> s.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(tags = (x.tags + Tag("t${r.nextInt(5)}")).distinctBy { it.name }) }) } } }
                    4 -> pick(d)?.let { id -> d.did { s -> s.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(tags = x.tags.drop(1)) }) } } }
                    5 -> d.did { s -> s.newFolder("F$k", s.arrangement.folders.let { if (it.isEmpty() || r.nextBoolean()) "" else it[r.nextInt(it.size)].id }) }
                    6 -> d.s.arrangement.folders.let { if (it.isNotEmpty()) { val f = it[r.nextInt(it.size)]; pick(d)?.let { id -> d.did { s -> s.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(folders = (x.folders + f.id).distinct()) }) } } } } }
                    7 -> d.s.arrangement.folders.let { if (it.size > 1) { val f = it[r.nextInt(it.size)]; val g = it[r.nextInt(it.size)]; d.did { s -> s.arrange { a -> if (r.nextBoolean()) a.move(f.id, g.id) else a.move(f.id, "", g.id) } } } }
                    8 -> d.s.arrangement.folders.let { if (it.isNotEmpty() && r.nextInt(3) == 0) { val f = it[r.nextInt(it.size)]; d.did { s -> s.arrange { a -> a.without(f.id) } } } }
                    9 -> pick(d)?.let { id -> d.did { s -> s.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(notes = x.notes + Note("n-$k", "note $k")) }) } }; notes["n-$k"] = id }
                    10 -> pick(d)?.let { id -> d.s.arrangement.of(id).notes.firstOrNull()?.let { n -> d.did { s -> s.arrange { a -> a.with(id, a.of(id).let { x -> x.copy(notes = x.notes.map { if (it.id == n.id) it.copy(text = "note $k again") else it }) }) } } } }
                    11 -> if (r.nextInt(3) == 0) pick(d)?.let { id -> d.did { s -> s.remove(listOf(id)) }; deleted += id }
                    12 -> d.s.bin().firstOrNull()?.let { b -> d.did { s -> s.restore(listOf(b.item.id)) } }
                    13 -> d.did { s -> s.arrange { a -> if (r.nextBoolean()) a.retagged("t${r.nextInt(5)}", "t${r.nextInt(5)}") else a.withLoose("", Loose(Note("l-$k", "loose $k"))) } }
                }
                // the carrier comes by now and then, for one pair or for all, and a device looks now and then
                if (r.nextInt(4) == 0) { if (r.nextBoolean()) carry(devs) else carry(devs, devs[r.nextInt(3)] to devs[r.nextInt(3)]) }
                if (r.nextInt(3) == 0) devs[r.nextInt(3)].step()
                if (r.nextInt(40) == 0) devs[r.nextInt(3)].again()
            }
            repeat(3) { settle(devs) }
            assertEquals("seed $seed a b", shown(devs[0]), shown(devs[1])); assertEquals("seed $seed a c", shown(devs[0]), shown(devs[2]))
            val before = devs.map { it.sync.written }; settle(devs)
            assertEquals("seed $seed: quiet once they agree", before, devs.map { it.sync.written })
            for (id in made + (1..12).map { "t://w$it" }) if (id !in deleted) assertNotNull("seed $seed: $id was never deleted", devs[0].s.item(id))
            for (id in made) assertTrue("seed $seed: $id is in the library, or in the bin of a device that had it", devs[0].s.item(id) != null || devs.any { d -> d.s.bin().any { it.item.id == id } })
            // a note made on a work that was never deleted is on it, as it was or as it was changed, or kept as a second one
            for ((n, id) in notes) if (id !in deleted) assertTrue("seed $seed: note $n of $id", devs[0].s.arrangement.of(id).notes.any { it.id.startsWith(n) } || devs.any { d -> d.own().any { f -> "\"n/$n\":null" in f.readText() } })
        }
    }

    @Test fun `what a library of 5,000 works costs`() {
        val c = Dev("Computer"); val p = Dev("Phone")
        c.s.bringIn((1..5000).map { work("t://w$it", "A fairly long title of a made-up paper, number $it", mapOf("abstract" to "x".repeat(600), "container-title" to "Journal of Coastal Studies", "volume" to "$it", "DOI" to "10.5555/made.$it")) }, "2026-12-01T10:00:00Z")
        fun ms(act: () -> Unit): Long { val t = System.nanoTime(); act(); return (System.nanoTime() - t) / 1_000_000 }
        val first = ms { c.step() }; val files = c.own(); val size = files.sumOf { it.length() }; val was = files.associate { it.name to it.length() }
        assertTrue("no file over the limit of the phone's door: ${files.maxOf { it.length() }}", files.all { it.length() <= 512 * 1024 })
        val quiet = ms { c.sync.note() }
        val one = ms { c.did { edit(it, "t://w77") { w -> w + ("volume" to "x") } } }; val changed = c.own().count { f -> was[f.name] != f.length() }
        carry(listOf(c, p)); val join = ms { p.step() }; assertEquals(5000, p.s.size)
        c.did { edit(it, "t://w78") { w -> w + ("volume" to "y") } }; carry(listOf(c, p)); val take = ms { p.step() }; assertEquals("y", p.s.item("t://w78")!!.csl["volume"])
        val open = ms { c.again(); c.sync.note() }
        println("5,000 works: first writing $first ms into ${files.size} files, ${size / 1024} KB; nothing changed $quiet ms; one change $one ms, $changed file touched; a second device takes it all $join ms; takes one change $take ms; opened again $open ms")
        assertEquals("one change touches one file", 1, changed); assertTrue("a round with nothing new is quick: $quiet ms", quiet < 2000)
    }
}
