package com.eumeter.desk

import com.eumeter.desk.TabWire.How
import com.eumeter.desk.TabWire.Say
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Shared tabs: one place at a time, nothing taken that was not handed over, and home again whatever dies (docs/SHARED_TABS.md). */
class SharedTabsTest {
    @get:Rule val tmp = TemporaryFolder()
    private var clock = 1_000_000L
    private var ownerUp = true
    private val homes = ArrayList<String>()
    private val events = ArrayList<String>()
    private var lendable = true

    private val note = TabLender.Tab("note:1", "eu://eumeter/note/1?label=Meeting", "Meeting")
    private fun lender(hosts: () -> Map<String, TabGuests> = { emptyMap() }) = TabLender(
        "eumeter", setOf(How.FOLLOWS, How.LINK), now = { clock },
        tell = { h, o -> hosts()[h]?.answer(o)?.optBoolean("ok") == true },
        lend = { _, _, _ -> if (lendable) 77L else null },
        home = { t, w -> homes.add("$t $w") },
    )
    private fun guests(name: String, owner: () -> TabLender, hows: Set<How> = setOf(How.GLUED, How.FOLLOWS, How.LINK)) = TabGuests(
        name, hows, ask = { _, o -> if (ownerUp) owner().answer(JSONObject(o.toString())) else null },
        changed = { events.add("${it.title}${if (it.asleep) " asleep" else ""}") }, removed = { g, w -> events.add("${g.tab} $w") },
    )
    private fun drag(l: TabLender) = TabWire.Drag("eumeter", "note:1", l.ticket("note:1")!!).text()

    @Test fun `every word survives the wire`() {
        val k = TabWire.key()
        listOf(
            Say.Take(k, "eubrowser", setOf(How.FOLLOWS, How.LINK)), Say.Wake(k, "eumail", setOf(How.LINK)), Say.Here("a:1", k), Say.Pinned("a:1", k, true),
            Say.Back("a:1", k, true), Say.Placed("a:1", k, TabWire.Place(7L, 1, 2, 3, 4, true)), Say.Recall("a:1", k), Say.Said("a:1", k, "Title"), Say.Closed("a:1", k, true),
        ).forEach { assertEquals(it, TabWire.parse(JSONObject(TabWire.json(it).toString()))) }
    }

    @Test fun `what is not whole is not read`() {
        val k = TabWire.key()
        fun bad(o: JSONObject) = assertNull(o.toString(), TabWire.parse(o))
        bad(JSONObject())
        bad(TabWire.json(Say.Here("a", k)).put("v", 2))
        bad(TabWire.json(Say.Here("a", k)).put("lease", "short"))
        bad(TabWire.json(Say.Here("a", k)).put("tab", "a/../b"))
        bad(TabWire.json(Say.Take(k, "eubrowser", emptySet())).put("host", "evil"))
        bad(TabWire.json(Say.Here("a", k)).put("act", "steal"))
        assertNull(TabWire.Drag.parse("eu://eumeter/note/1"))
        assertNull(TabWire.Drag.parse(null))
        assertNull(TabWire.Drag.parse("{"))
        assertNull(TabWire.Drag.parse(JSONObject().put("v", 1).put("owner", "nobody").put("tab", "a").put("ticket", k).toString()))
        assertEquals("a b", TabWire.title(" a\nb‮ "))
        assertEquals(TabWire.MAX_TITLE, TabWire.title("x".repeat(999)).length)
    }

    @Test fun `a link into another app is not this owner's tab`() {
        val l = lender()
        assertFalse(l.offer(TabLender.Tab("x", "eu://eumail/thread/1", "t")))
        assertFalse(l.offer(TabLender.Tab("x", "https://example.com", "t")))
        assertTrue(l.offer(note))
    }

    @Test fun `dragged in, shown, dragged back`() {
        lateinit var h: TabGuests
        val l = lender { mapOf("eufiles" to h) }
        h = guests("eufiles", { l })
        l.offer(note)
        val g = h.take(drag(l))!!
        assertEquals("Meeting", g.title)
        assertEquals(How.FOLLOWS, g.how)
        assertEquals(77L, g.window)
        assertEquals("eufiles", l.hostOf("note:1"))
        assertNull("lent: nothing to hand over", l.ticket("note:1"))
        h.giveBack("eumeter", "note:1")
        assertNull(l.hostOf("note:1"))
        assertEquals(listOf("note:1 GIVEN_BACK"), homes)
        assertTrue(h.all.isEmpty())
    }

    @Test fun `a ticket works once, for a while, and only if the person made it`() {
        val l = lender(); l.offer(note)
        val a = guests("eubrowser", { l }); val b = guests("eumail", { l })
        val d = drag(l)
        assertNotNull(a.take(d))
        assertNull("used", b.take(d))
        l.recall("note:1")
        val late = drag(l)
        clock += TabWire.TICKET_MS + 1
        assertNull("lapsed", a.take(late))
        assertNull("made up", a.take(TabWire.Drag("eumeter", "note:1", TabWire.key()).text()))
        val cancelled = l.ticket("note:1")!!
        l.cancel(cancelled)
        assertNull(a.take(TabWire.Drag("eumeter", "note:1", cancelled).text()))
        assertNull(l.hostOf("note:1"))
    }

    @Test fun `a second drag ends the first's ticket`() {
        val l = lender(); l.offer(note)
        val first = drag(l); val second = drag(l)
        val h = guests("eubrowser", { l })
        assertNull(h.take(first))
        assertNotNull(h.take(second))
    }

    @Test fun `an owner that cannot lend now keeps its tab`() {
        val l = lender(); l.offer(note); lendable = false
        assertNull(guests("eubrowser", { l }).take(drag(l)))
        assertNull(l.hostOf("note:1"))
        assertNotNull(l.ticket("note:1"))
    }

    @Test fun `the host dies and the tab comes home`() {
        val l = lender(); l.offer(note)
        val h = guests("eubrowser", { l }); val g = h.take(drag(l))!!
        repeat(5) { clock += TabWire.HERE_MS; h.tick(); l.tick() }
        assertEquals("eubrowser", l.hostOf("note:1"))
        clock += TabWire.LEASE_MS + 1
        l.tick()
        assertEquals(listOf("note:1 HOST_GONE"), homes)
        // the host was only frozen: its old lease moves nothing, and its tab goes
        assertFalse(l.answer(TabWire.json(Say.Back(g.tab, g.lease)))!!.optBoolean("ok"))
        h.tick()
        assertTrue(h.all.isEmpty())
        assertEquals(1, homes.size)
    }

    @Test fun `the owner dies and an unpinned tab goes, a pinned one sleeps and wakes`() {
        val l = lender(); l.offer(note)
        val h = guests("eubrowser", { l }); h.take(drag(l))
        ownerUp = false
        h.tick(); assertEquals("one slow answer is not a death", 1, h.all.size)
        h.tick(); assertTrue(h.all.isEmpty())

        ownerUp = true; l.recall("note:1")
        h.take(drag(l)); assertTrue(h.pin("eumeter", "note:1", true))
        ownerUp = false; h.tick(); h.tick()
        assertTrue(h.all.single().asleep)
        assertNull(h.wake("eumeter", "note:1"))
        // eumeter starts again: a new run, with the pins it kept
        ownerUp = true
        val kept = l.pinned
        val again = lender().also { it.offer(note); it.pinned = kept }
        val h2 = TabGuests("eubrowser", ask = { _, o -> again.answer(o) }).also { it.restore(h.all) }
        assertTrue(h2.all.single().asleep)
        assertFalse(h2.wake("eumeter", "note:1")!!.asleep)
        assertEquals("eubrowser", again.hostOf("note:1"))
    }

    @Test fun `a pin's key works only for the host it was made for`() {
        val l = lender(); l.offer(note)
        val h = guests("eubrowser", { l }); h.take(drag(l)); h.pin("eumeter", "note:1", true)
        val pin = h.all.single().pin!!
        l.recall("note:1")
        assertFalse(l.answer(TabWire.json(Say.Wake(pin, "eumail", setOf(How.LINK))))!!.optBoolean("ok"))
        assertTrue(l.answer(TabWire.json(Say.Wake(pin, "eubrowser", setOf(How.LINK))))!!.optBoolean("ok"))
    }

    @Test fun `unpinned, the key is nothing`() {
        val l = lender(); l.offer(note)
        val h = guests("eubrowser", { l }); h.take(drag(l)); h.pin("eumeter", "note:1", true)
        val pin = h.all.single().pin!!
        assertTrue(h.pin("eumeter", "note:1", false))
        l.recall("note:1")
        assertFalse(l.answer(TabWire.json(Say.Wake(pin, "eubrowser", setOf(How.LINK))))!!.optBoolean("ok"))
    }

    @Test fun `brought home from the owner, renamed, closed, and the owner closing`() {
        lateinit var h: TabGuests
        val l = lender { mapOf("eubrowser" to h) }
        h = guests("eubrowser", { l }); l.offer(note)
        h.take(drag(l))
        l.offer(note.copy(title = "Meeting, Friday"))
        assertEquals("Meeting, Friday", h.all.single().title)
        assertTrue(l.recall("note:1"))
        assertTrue(h.all.isEmpty()); assertTrue("note:1 RECALLED" in events)
        assertFalse(l.recall("note:1"))
        h.take(drag(l)); l.close("note:1")
        assertTrue("note:1 CLOSED" in events)
        l.offer(note); h.take(drag(l)); h.pin("eumeter", "note:1", true); l.ending()
        assertTrue(h.all.single().asleep)
        assertEquals("the owner's own ending is not a homecoming", listOf("note:1 RECALLED"), homes)
    }

    @Test fun `quit with a tab lent - to another window of the app, else its own, minimised`() {
        lateinit var h: TabGuests
        val l = lender { mapOf("eubrowser" to h) }
        h = guests("eubrowser", { l }); l.offer(note)
        h.take(drag(l))
        assertEquals(1, l.quitting(otherWindowOpen = true))
        assertEquals(listOf("note:1 QUIT_TO_OTHER_WINDOW"), homes)
        assertTrue(h.all.isEmpty()); assertNull(l.hostOf("note:1"))
        h.take(drag(l)); h.pin("eumeter", "note:1", true)
        l.quitting(otherWindowOpen = false)
        assertEquals("note:1 QUIT_TO_OWN_WINDOW", homes.last())
        assertTrue("pinned: asleep in the host", h.all.single().asleep)
        // the app is still open: pressing the pin shows it there again
        assertFalse(h.wake("eumeter", "note:1")!!.asleep)
        assertEquals(0, lender().quitting(false))
    }

    @Test fun `closed in the host, it closes`() {
        val l = lender(); l.offer(note)
        val h = guests("eufiles", { l }); h.take(drag(l))
        h.giveBack("eumeter", "note:1", close = true)
        assertEquals(listOf("note:1 CLOSED_THERE"), homes)
    }

    // ── A GUEST CLOSED IN THE HOST IS WANTED BACK (Ctrl+Shift+T there; docs/SHARED_TABS.md §30) ──

    /** A host whose owner is reached through the owner's door, as over its socket. */
    private fun doorGuests(name: String, l: TabLender, again: ((String, String) -> String?)? = null) = TabGuests(
        name, setOf(How.FOLLOWS, How.LINK), ask = { _, o -> if (ownerUp) TabDoor.answer(JSONObject(o.toString()), "eumeter", l, take = null, again = again) else null },
        changed = { events.add(it.title) }, removed = { g, w -> events.add("${g.tab} $w") },
    )

    @Test fun `closed in the host and asked for again - a tab the owner still has comes back as it is`() {
        lateinit var h: TabGuests
        val l = lender { mapOf("eufiles" to h) }
        h = doorGuests("eufiles", l)
        l.offer(note)
        h.take(drag(l))!!
        h.giveBack("eumeter", "note:1", close = true)        // the owner keeps offering it (an app of one page does)
        assertTrue(h.all.isEmpty())
        val g = h.again("eumeter", "note:1", note.link, "Meeting")!!
        assertEquals("note:1", g.tab)
        assertEquals("eufiles", l.hostOf("note:1"))
        assertNull("it is shown here already: asked for twice, it comes once", h.again("eumeter", "note:1", note.link, "Meeting"))
        assertEquals(1, h.all.size)
    }

    @Test fun `asked for again - a closed tab is opened from its link where the owner can, and only its own links`() {
        lateinit var h: TabGuests
        val reopened = ArrayList<String>()
        val l = lender { mapOf("eufiles" to h) }
        h = doorGuests("eufiles", l, again = { link, title -> reopened += "$title $link"; l.offer(TabLender.Tab("note:2", link, title)); "note:2" })
        l.offer(note)
        h.take(drag(l))!!
        h.giveBack("eumeter", "note:1", close = true)
        l.close("note:1")                                      // the owner closed it, as the person asked there
        val g = h.again("eumeter", "note:1", note.link, "Meeting")!!
        assertEquals("the owner's new tab for the same thing", "note:2", g.tab)
        assertEquals(listOf("Meeting ${note.link}"), reopened)
        assertNull("another app's link is nobody's closed tab", h.again("eumeter", "x", "eu://eumail/thread/1", "t"))
        assertNull("nor a web address", h.again("eumeter", "x", "https://example.com", "t"))
        assertEquals(1, reopened.size)
    }

    @Test fun `asked for again - an owner that cannot give it gives nothing, and nothing else comes`() {
        lateinit var h: TabGuests
        val l = lender { mapOf("eufiles" to h) }
        h = doorGuests("eufiles", l)                           // no way to open a closed tab again
        l.offer(note)
        val other = TabLender.Tab("note:9", "eu://eumeter/note/9?label=Other", "Other").also { l.offer(it) }
        h.take(drag(l))!!
        h.giveBack("eumeter", "note:1", close = true)
        l.close("note:1")
        assertNull(h.again("eumeter", "note:1", note.link, "Meeting"))
        assertTrue("its other tab did not come instead", h.all.isEmpty())
        assertNull(l.hostOf(other.id))
        ownerUp = false
        assertNull("the owner is not there", h.again("eumeter", "note:9", other.link, "Other"))
        ownerUp = true
        // shown in another app meanwhile: it stays there
        val elsewhere = doorGuests("eubrowser", l)
        elsewhere.take(TabWire.Drag("eumeter", "note:9", l.ticket("note:9")!!).text())!!
        assertNull(h.again("eumeter", "note:9", other.link, "Other"))
        assertEquals("eubrowser", l.hostOf("note:9"))
        assertNull("an app is never its own guest", doorGuests("eumeter", l).again("eumeter", "note:9", other.link, "Other"))
    }

    @Test fun `dragged on to another host, and back onto its own app`() {
        lateinit var a: TabGuests; lateinit var b: TabGuests
        val l = lender { mapOf("eufiles" to a, "eubrowser" to b) }
        a = guests("eufiles", { l }); b = guests("eubrowser", { l }); l.offer(note)
        a.take(drag(l))
        val on = a.drag("eumeter", "note:1")!!
        assertNotNull(b.take(on.text()))
        assertTrue(a.all.isEmpty()); assertEquals("eubrowser", l.hostOf("note:1"))
        assertNull("the old lease is spent", a.take(on.text()))
        assertTrue(l.droppedHome(b.drag("eumeter", "note:1")!!))
        assertNull(l.hostOf("note:1")); assertTrue(b.all.isEmpty())
        assertFalse("never lent", l.droppedHome(TabWire.Drag.parse(drag(l))!!))
    }

    @Test fun `where the page stands is told under its lease only`() {
        val at = ArrayList<TabWire.Place>()
        val l = TabLender("eumeter", setOf(How.FOLLOWS), now = { clock }, tell = { _, _ -> true }, place = { _, p -> at.add(p) }).also { it.offer(note) }
        val h = guests("eufiles", { l }); val g = h.take(drag(l))!!
        val p = TabWire.Place(9L, 200, 40, 0, 0, true)
        h.place("eumeter", "note:1", p)
        assertEquals(listOf(p), at)
        assertFalse(l.answer(TabWire.json(Say.Placed(g.tab, TabWire.key(), p)))!!.optBoolean("ok"))
        assertNull(TabWire.parse(TabWire.json(Say.Placed(g.tab, g.lease, p)).put("left", -5)))
        assertEquals(1, at.size)
    }

    @Test fun `the host closing closes everything in it`() {
        val l = lender(); l.offer(note); l.offer(note.copy(id = "note:2"))
        val h = guests("eubrowser", { l }); h.take(drag(l)); h.take(TabWire.Drag("eumeter", "note:2", l.ticket("note:2")!!).text())
        h.closing()
        assertEquals(listOf("note:1 CLOSED_THERE", "note:2 CLOSED_THERE"), homes.sorted()); assertTrue(h.all.isEmpty())
    }

    @Test fun `a window only made again sends everything home`() {
        val l = lender(); l.offer(note)
        val h = guests("eufiles", { l }); h.take(drag(l))
        h.closing(close = false)
        assertEquals(listOf("note:1 GIVEN_BACK"), homes); assertTrue(h.all.isEmpty())
    }

    @Test fun `the best way both can, and always the link`() {
        assertEquals(How.GLUED, How.best(setOf(How.GLUED, How.LINK), setOf(How.LINK, How.GLUED)))
        assertEquals(How.LINK, How.best(setOf(How.GLUED), setOf(How.FOLLOWS)))
        val l = lender(); l.offer(note)
        assertEquals(How.LINK, guests("eubrowser", { l }, setOf(How.LINK)).take(drag(l))!!.how)
    }

    @Test fun `an app cannot host its own tab`() {
        val l = lender(); l.offer(note)
        assertNull(guests("eumeter", { l }).take(drag(l)))
        assertFalse(l.answer(TabWire.json(Say.Take(l.ticket("note:1")!!, "eumeter", emptySet())))!!.optBoolean("ok"))
    }

    @Test fun `over the real socket`() {
        val f = tmp.root.resolve("eumeter.sock")
        val l = lender(); l.offer(note)
        val s = FamilySocket("eumeter", listOf(TabWire.OP), f) { op, req -> if (op == TabWire.OP) l.answer(req) else null }
        assertTrue(s.start())
        try {
            val h = TabGuests("eubrowser", ask = { _, o -> FamilySocket.ask(f, o) })
            assertEquals("Meeting", h.take(drag(l))!!.title)
            h.tick(); assertEquals(1, h.all.size)
            h.giveBack("eumeter", "note:1")
            assertEquals(listOf("note:1 GIVEN_BACK"), homes)
        } finally { s.stop() }
    }
}
