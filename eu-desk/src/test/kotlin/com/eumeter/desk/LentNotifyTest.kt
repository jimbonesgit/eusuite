package com.eumeter.desk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A LENT APP'S NOTIFICATIONS (docs/SHARED_TABS.md §19): the words, the owner's and the host's side, and FamilyNotify's route. */
class LentNotifyTest {
    private val lease = "L".repeat(24)

    @Test fun `notify, unnotify and clicked read back as they were said`() {
        val n = TabWire.Say.Notify("t1", lease, "c42", "Ann", "hello\nthere", urgent = true, sub = "m3")
        assertEquals(n, TabWire.parse(TabWire.json(n)))
        assertEquals(TabWire.Say.Unnotify("t1", lease, "c42"), TabWire.parse(TabWire.json(TabWire.Say.Unnotify("t1", lease, "c42"))))
        assertEquals(TabWire.Say.Clicked("t1", lease, "c42"), TabWire.parse(TabWire.json(TabWire.Say.Clicked("t1", lease, "c42"))))
    }

    @Test fun `a notification without a title, or with a bad id, is not a word`() {
        val o = TabWire.json(TabWire.Say.Notify("t1", lease, "c42", "Ann", "x", false))
        assertNull(TabWire.parse(JSONObject(o.toString()).put("title", " ")))
        assertNull(TabWire.parse(JSONObject(o.toString()).put("id", "bad id!")))
    }

    @Test fun `a body keeps its lines and loses what could hide or turn text`() {
        assertEquals("a\nb c", TabWire.body("a\nb‮c"))
        assertEquals(TabWire.MAX_BODY, TabWire.body("x".repeat(5000)).length)
    }

    @Test fun `the owner's notification reaches the host it is lent to, and the host's click comes back`() {
        val clicked = mutableListOf<Pair<String, String>>()
        lateinit var lender: TabLender
        lateinit var guests: TabGuests
        val shown = mutableListOf<TabWire.Say.Notify>()
        lender = TabLender("eutime", tell = { _, o -> guests.answer(o)?.optBoolean("ok") == true }, clicked = { t, id -> clicked += t to id })
        guests = TabGuests("eubrowser", ask = { _, o -> lender.answer(o) }, notified = { _, n -> shown += n; true })
        assertTrue(lender.offer(TabLender.Tab("page", "eu://eutime/page", "eutime")))
        assertFalse("not lent: nowhere to send it", lender.notify("page", "a1", "Tea", "Timer done", urgent = true))
        val drag = TabWire.Drag("eutime", "page", lender.ticket("page")!!)
        val g = guests.take(drag.text())!!
        assertTrue(lender.notify("page", "a1", "Tea", "Timer done", urgent = true))
        assertEquals("Tea", shown.single().title)
        assertTrue(shown.single().urgent)
        guests.clicked(g.owner, g.tab, "a1")
        assertEquals(listOf("page" to "a1"), clicked)
    }

    @Test fun `a host that does not show it makes the owner silent`() {
        lateinit var lender: TabLender
        lateinit var guests: TabGuests
        lender = TabLender("eutime", tell = { _, o -> guests.answer(o)?.optBoolean("ok") == true })
        guests = TabGuests("euhome", ask = { _, o -> lender.answer(o) })   // an older host: shows nothing
        lender.offer(TabLender.Tab("page", "eu://eutime/page", "eutime"))
        guests.take(TabWire.Drag("eutime", "page", lender.ticket("page")!!).text())
        assertFalse(lender.notify("page", "a1", "Tea", "", urgent = false))
    }

    @Test fun `FamilyNotify routes while lent, says null when not, and declines when the app has a window after all`() {
        try {
            assertNull(FamilyNotify.routed("x", "y"))
            var said = 0
            FamilyNotify.lentTo = FamilyNotify.Route { _, _, _, _, _ -> said++; true }
            assertEquals(true, FamilyNotify.routed("x", "y"))
            FamilyNotify.lentTo = FamilyNotify.Route { _, _, _, _, _ -> false }
            assertEquals(false, FamilyNotify.routed("x", "y"))
            FamilyNotify.lentTo = FamilyNotify.Route { _, _, _, _, _ -> null }
            assertNull(FamilyNotify.routed("x", "y"))
            assertEquals(1, said)
        } finally { FamilyNotify.lentTo = null }
    }

    @Test fun `Notify is written as the bus reads it`() {
        val m = NotifyLine.notify(7, "eubrowser", 0, "/o.png", "eumail: New", "Ann", listOf("default", "Open"), urgent = true)
        // little end, method call, no auto start, version 1; the body's signature named in the header
        assertEquals('l'.code.toByte(), m[0]); assertEquals(1.toByte(), m[1]); assertEquals(1.toByte(), m[3])
        val text = String(m, Charsets.ISO_8859_1)
        assertTrue(text.contains("susssasa{sv}i"))
        assertTrue(text.contains("desktop-entry"))
        assertTrue(text.contains("urgency"))
        val bodyLen = java.nio.ByteBuffer.wrap(m, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
        assertEquals(0, bodyLen % 4)
    }
}
