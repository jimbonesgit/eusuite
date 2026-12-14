package com.eumeter.desktop

import com.eumeter.desk.TabDoor
import com.eumeter.desk.TabLender
import com.eumeter.desk.TabWire
import com.eumeter.look.ClosedTabs
import com.eumeter.look.StripExtras
import com.eumeter.look.desk.HostTabs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A CLOSED GUEST TAB COMES BACK (docs/SHARED_TABS.md §30): another family app's tab shown in this window's strip,
 * closed here, is asked of its owner again by Ctrl+Shift+T and stands where it stood. The window's real host
 * (eu-look HostTabs, the one eumeter's strip uses) against a STAND-IN OWNER: a real lender behind the real door
 * words, answered in this process, so no program on this machine is asked or started. The owner closes a tab
 * closed here, as eufiles does, and opens it again from its link when asked; it can be made to have quit, to
 * start again, or to be unable to.
 */
class ClosedGuestTabTest {
    private val extras = StripExtras()
    private val said = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile private var up = true
    @Volatile private var canStart = true
    @Volatile private var started = 0
    @Volatile private var reopens = 0
    private lateinit var host: HostTabs

    private val lender: TabLender = TabLender("eufiles", setOf(TabWire.How.LINK),
        tell = { _, o -> host.answer(JSONObject(o.toString()))?.optBoolean("ok") == true },
        home = { tab, why -> if (why == TabLender.Why.CLOSED_THERE) closeInOwner(tab) })
    private fun closeInOwner(tab: String) { lender.close(tab) }
    private fun link(name: String) = "eu://eufiles/folder/$name?label=$name"

    private fun newHost() = HostTabs("eumeter", extras, null, keep = {}, say = { said += it },
        ask = { _, o -> if (!up) null else TabDoor.answer(JSONObject(o.toString()), "eufiles", lender, take = null,
            again = { link, title -> reopens++; "again-$reopens".takeIf { lender.offer(TabLender.Tab(it, link, title)) } }) },
        running = { up }, starts = { started++; up = canStart; up })

    private fun <T> ui(step: () -> T): T {
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(step) }
        return out!!.getOrThrow()
    }
    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) { if (ui(ok)) return; Thread.sleep(20) }
        throw AssertionError("never: $what; strip ${ui { extras.guests.map { it.title } }}, said $said")
    }
    private fun titles() = ui { extras.guests.map { it.title } }

    /** A folder of the stand-in eufiles handed to the window, as a drop. */
    private fun bring(name: String) {
        lender.offer(TabLender.Tab("t-$name", link(name), name))
        host.take(TabWire.Drag("eufiles", "t-$name", lender.ticket("t-$name")!!).text())
        until("$name came") { extras.guests.any { it.title == name } }
    }
    private fun close(name: String) {
        ui { extras.onClose(extras.guests.first { it.title == name }.id) }
        until("$name went") { extras.guests.none { it.title == name } }
    }

    @Test fun `a closed guest comes back at its place, the app's own between them in the order they closed`() {
        host = newHost()
        try {
            listOf("Alpha", "Beta", "Gamma").forEach(::bring)
            assertEquals(listOf("Alpha", "Beta", "Gamma"), titles())
            val own = ArrayList<String>()
            ui { extras.ownReopen = { e -> own += "${e.what}@${e.at}"; true } }

            close("Beta")
            assertNull("closing means what it meant: closed in its owner", lender.tabs().firstOrNull { it.title == "Beta" })
            ui { extras.closed.push(ClosedTabs.Own(1, "notes")) }       // then one of the app's own tabs closed
            close("Alpha")
            assertEquals(listOf("Gamma"), titles())
            assertEquals(3, ui { extras.closed.size })

            assertTrue(ui { extras.reopenClosed() })
            until("Alpha back") { extras.guests.map { it.title } == listOf("Alpha", "Gamma") }
            assertEquals("the guest brought back is the one in view", ui { extras.guests.first { it.title == "Alpha" }.id }, ui { extras.shown })

            assertTrue(ui { extras.reopenClosed() })
            assertEquals(listOf("notes@1"), own)
            assertNull(ui { extras.shown })

            assertTrue(ui { extras.reopenClosed() })
            until("Beta back in the middle") { extras.guests.map { it.title } == listOf("Alpha", "Beta", "Gamma") }
            assertEquals("each asked of its owner once", 2, reopens)
            assertEquals("the owner was there: never started", 0, started)
            assertTrue(said.isEmpty())
            assertEquals(false, ui { extras.reopenClosed() })
        } finally { host.closing(); host.stop() }
    }

    @Test fun `an owner that has quit is started again for its tab, and one that cannot be is said, nothing else opened`() {
        host = newHost()
        try {
            listOf("Alpha", "Beta").forEach(::bring)
            close("Beta")
            up = false                                                  // eufiles closed with its last tab
            assertTrue(ui { extras.reopenClosed() })
            until("Beta back") { extras.guests.map { it.title } == listOf("Alpha", "Beta") }
            assertEquals(1, started)

            close("Alpha")
            up = false; canStart = false                                // not to be started (uninstalled)
            assertTrue(ui { extras.reopenClosed() })
            until("it is said") { said.isNotEmpty() }
            assertEquals(listOf("eufiles couldn't bring “Alpha” back."), said.toList())
            assertEquals("and nothing came in its place", listOf("Beta"), titles())
            assertEquals(0, ui { extras.closed.size })
        } finally { host.closing(); host.stop() }
    }

    @Test fun `the window's closed tabs survive as text, a guest only with a link into its owner`() {
        val c = ClosedTabs()
        c.push(ClosedTabs.Own(2, "{\"tab\":\"LOG\"}"))
        c.push(ClosedTabs.Guest(1, "eufiles", "t-1", link("Docs"), "Docs"))
        c.push(ClosedTabs.Window(0, "Calculator"))
        val text = HostTabs.writeClosed(c) { it as? String }
        val back = HostTabs.readClosed(text) { it }
        assertEquals("a closed window is not kept: a run later there is nothing to say of it", 2, back.size)
        assertEquals("{\"tab\":\"LOG\"}", (back[0] as ClosedTabs.Own).what)
        assertEquals(2, back[0].at)
        assertEquals("Docs", (back[1] as ClosedTabs.Guest).title)
        val forged = text.replace("eu://eufiles/folder/Docs", "https://example.com/x")
        assertEquals("a link that is not its owner's is dropped", 1, HostTabs.readClosed(forged) { it }.size)
        assertTrue(HostTabs.readClosed("not json") { it }.isEmpty())
    }
}
