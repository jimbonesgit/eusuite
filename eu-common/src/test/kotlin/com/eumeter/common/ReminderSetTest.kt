package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * AN APP'S WHOLE SET OF REMINDERS IN EUMETER (FamilyCapture.KIND_SET): eucalendar's events that have a reminder.
 * A changed one is replaced, a deleted one withdrawn, one that is unchanged is left exactly as it stands.
 */
class ReminderSetTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun link(uid: String, title: String) = FamilyCalendar.eventLink("own-1", uid, title).format()
    private fun item(uid: String, title: String, vararg times: JSONObject) = FamilyCapture.setItem(title, link(uid, title), times.toList())!!
    private val dentist = item("d", "Dentist · 09:00", FamilyCapture.onceAt(1_800_000_000_000L, utc))
    private val standup = item("s", "Standup · 09:00", FamilyCapture.everyFrom(1, "weeks", "08:45", "2027-01-04"), FamilyCapture.everyFrom(1, "weeks", "08:45", "2027-01-07"))
    private fun set(vararg items: JSONObject) = FamilyCapture.ReminderSet.parse("eucalendar", JSONArray().apply { items.forEach { put(it) } }.toString())!!
    private fun texts(config: String?) = JSONObject(config!!).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("text") } }

    @Test fun `an item says its words, its link and its times in a reminders tile's own grammar`() {
        assertEquals("08:00", dentist.getString("anchor")); assertTrue(dentist.getBoolean("once")); assertEquals("2027-01-15", dentist.getString("date"))
        assertEquals(2, standup.getInt("every") + 1); assertEquals("weeks", standup.getString("unit")); assertEquals("2027-01-04", standup.getString("from"))
        assertEquals("2027-01-07", standup.getJSONArray("also").getJSONObject(0).getString("from"))
        assertNull(FamilyCapture.setItem("x", link("x", "x"), emptyList()))
    }

    @Test fun `only an app's own links are taken, and nothing but times`() {
        val foreign = JSONObject(dentist.toString()).put("link", "eu://eumessages/thread/7")
        val extra = JSONObject(dentist.toString()).put("random", "{\"x\":1}").put("doneAt", 5)
        val s = set(foreign, extra, JSONObject().put("text", "no time").put("link", link("n", "n")))
        assertEquals(1, s.items.size)
        assertEquals(setOf("anchor", "once", "date", "text", "link", "armed"), s.items.single().keys().asSequence().toSet())
    }

    private val mine = "{\"reminders\":[{\"text\":\"mine\",\"anchor\":\"07:00\"}]}"

    /** One device's eumeter with one tile: hands [s] as eumeter does, and keeps what was handed. */
    private inner class Tile(var config: String = mine) {
        var handed: String? = null
        fun hand(s: FamilyCapture.ReminderSet, yes: Boolean = true): Int {
            val c = FamilyCapture.ReminderSet.change("eucalendar", s, mapOf("t" to config), handed)
            c.configs["t"]?.let { config = it }
            if (yes) config = if (c.add.isEmpty()) config else FamilyCapture.ReminderSet.added(config, c.add)
            handed = if (yes) c.all else c.handed
            return c.add.size
        }
        val items get() = JSONObject(config).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        fun named(text: String) = items.single { it.getString("text") == text }
        fun edit(text: String, how: JSONObject.() -> Unit) { val o = JSONObject(config); o.getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("text") == text }.how(); config = o.toString() }
        fun drop(text: String) { config = JSONObject().put("reminders", JSONArray().apply { items.filter { it.getString("text") != text }.forEach { put(it) } }).toString() }
        val said get() = texts(config)
    }
    private val moved = item("d", "Dentist · 10:00", FamilyCapture.onceAt(1_800_003_600_000L, utc))

    @Test fun `a new set is added once, and handed again it changes nothing`() {
        val t = Tile(); t.hand(set(dentist, standup))
        assertEquals(listOf("mine", "Dentist · 09:00", "Standup · 09:00"), t.said)
        val as_ = t.config
        assertEquals(0, t.hand(set(dentist, standup))); assertEquals(as_, t.config)
    }

    @Test fun `a changed event's reminder is replaced, a deleted event's is withdrawn, the person's own stay`() {
        val t = Tile(); t.hand(set(dentist, standup))
        t.hand(set(moved))
        assertEquals(listOf("mine", "Dentist · 10:00"), t.said)
        t.hand(set())
        assertEquals(listOf("mine"), t.said)
    }

    @Test fun `a reminder the person changed in eumeter is theirs, whatever becomes of its event`() {
        for (after in listOf(set(), set(moved), set(dentist))) {
            val t = Tile(); t.hand(set(dentist))
            t.edit("Dentist · 09:00") { put("text", "Dentist, bring the letter") }
            t.hand(after)
            assertTrue("Dentist, bring the letter" in t.said)
            // a second one stands beside it only when the event itself moved
            assertEquals("Dentist · 10:00" in t.said, after.items.any { it.getString("text") == "Dentist · 10:00" })
            assertTrue("Dentist · 09:00" !in t.said)
        }
        val t = Tile(); t.hand(set(dentist)); t.edit("Dentist · 09:00") { put("anchor", "06:00") }; t.hand(set(dentist))
        assertEquals(listOf("mine", "Dentist · 09:00"), t.said); assertEquals("06:00", t.items[1].getString("anchor"))
        t.hand(set()); assertEquals(2, t.items.size)
    }

    @Test fun `one that was never handed here stays, even with a link to an event`() {
        // made with the button of before, or handed by eucalendar on the person's other device: the record is synced
        val t = Tile(FamilyCapture.ReminderSet.added(mine, listOf(standup)))
        t.hand(set(dentist)); t.hand(set())
        assertEquals(listOf("mine", "Standup · 09:00"), t.said)
    }

    @Test fun `one deleted or done in eumeter does not come back until its event changes`() {
        val of = { times: List<Long>, v: String -> FamilyCapture.setItem("Rent", link("r", "Rent"), times.map { FamilyCapture.onceAt(it, utc) }, v)!! }
        val day = 86_400_000L; val a = 1_800_000_000_000L
        val t = Tile(); t.hand(set(of(listOf(a, a + 30 * day), "v1"), dentist))
        assertTrue("what it is for is not written in the tile", t.items.none { it.has("of") })
        t.drop("Rent")
        t.hand(set(of(listOf(a + 30 * day, a + 60 * day), "v1"), moved))   // its times moved on by themselves
        assertEquals(listOf("mine", "Dentist · 10:00"), t.said)
        t.hand(set(of(listOf(a + 31 * day), "v2"), moved))                 // the person changed the event
        assertEquals(listOf("mine", "Dentist · 10:00", "Rent"), t.said)
        val done = JSONObject(t.config).put("reminders", JSONArray()).put("doneReminders", JSONArray().put(t.named("Rent").put("doneAt", 9).put("entryUid", "e"))).toString()
        t.config = done; t.hand(set(of(listOf(a + 31 * day), "v2")))
        assertTrue(t.items.isEmpty())
    }

    @Test fun `switched off in eumeter stays off when its times move on, and is on again at a new time`() {
        val day = 86_400_000L; val a = 1_800_000_000_000L
        val of = { times: List<Long> -> FamilyCapture.setItem("Rent", link("r", "Rent"), times.map { FamilyCapture.onceAt(it, utc) }, "v1")!! }
        val t = Tile(); t.hand(set(of(listOf(a, a + 30 * day, a + 60 * day))))
        t.edit("Rent") { put("armed", false) }
        t.hand(set(of(listOf(a + 30 * day, a + 60 * day, a + 90 * day))))
        assertEquals(false, t.named("Rent").getBoolean("armed"))
        // one time of several off: that one alone
        val u = Tile(); u.hand(set(of(listOf(a, a + 30 * day, a + 60 * day))))
        u.edit("Rent") { getJSONArray("also").getJSONObject(1).put("armed", false) }
        u.hand(set(of(listOf(a + 30 * day, a + 60 * day))))
        assertEquals(true, u.named("Rent").getBoolean("armed")); assertEquals(false, u.named("Rent").getJSONArray("also").getJSONObject(0).getBoolean("armed"))
        // told and stood down by eumeter itself, then the event is moved: it reminds at the new time
        val v = Tile(); v.hand(set(dentist)); v.edit("Dentist · 09:00") { put("armed", false) }; v.hand(set(moved))
        assertEquals(true, v.named("Dentist · 10:00").getBoolean("armed"))
    }

    @Test fun `not now adds nothing, still withdraws, and is asked again`() {
        val t = Tile(); t.hand(set(standup))
        assertEquals(1, t.hand(set(dentist), yes = false))
        assertEquals(listOf("mine"), t.said)
        assertEquals(1, t.hand(set(dentist)))
        assertEquals(listOf("mine", "Dentist · 09:00"), t.said)
    }

    @Test fun `another app's set never touches eucalendar's`() {
        val t = Tile(); t.hand(set(dentist))
        val c = FamilyCapture.ReminderSet.change("eumessages", FamilyCapture.ReminderSet(emptyList()), mapOf("t" to t.config), t.handed)
        assertTrue(c.configs.isEmpty())
    }

    @Test fun `a set travels as the request says it`() {
        val o = set(dentist).toJson("eucalendar")
        assertEquals(FamilyCapture.KIND_SET, o.getString(FamilyCapture.KEY_KIND))
        assertEquals(1, FamilyCapture.ReminderSet.parse("eucalendar", o.getString(FamilyCapture.KEY_ITEMS))!!.items.size)
        assertNull(FamilyCapture.ReminderSet.parse("eucalendar", "not a list"))
        // the single reminder's reader does not take a set for a reminder
        assertNull(FamilyCapture.Reminder.parse(o))
    }
}
