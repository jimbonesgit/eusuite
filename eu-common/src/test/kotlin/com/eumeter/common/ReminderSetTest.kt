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
    private companion object { /** A day before the first of the times below (2027/01/15, 08:00 UTC). */ const val NOW = 1_800_000_000_000L - 86_400_000L; const val DAY = 86_400_000L; const val A = 1_800_000_000_000L }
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
        /** Would eumeter put its question on the screen for the last set? */
        var asks = false
        var now = NOW
        fun hand(s: FamilyCapture.ReminderSet, yes: Boolean = true, byHand: String? = null): Int {
            val c = FamilyCapture.ReminderSet.change("eucalendar", s, mapOf("t" to config), handed, now, utc.toZoneId(), byHand)
            c.configs["t"]?.let { config = it }
            if (yes) config = if (c.add.isEmpty()) config else FamilyCapture.ReminderSet.added(config, c.add, now, utc.toZoneId())
            handed = if (yes) c.all else c.refused; asks = c.ask
            return c.add.size
        }
        val reminded get() = FamilyCapture.ReminderSet.reminded("eucalendar", listOf(config), now, utc.toZoneId())
        /** Ticked off in eumeter's list at [now]: the next time answered, or the whole reminder with nothing else to come ([old]: by an eumeter that knows nothing of events, always whole). */
        fun tick(text: String, old: Boolean = false) {
            val cfg = JSONObject(config); val o = cfg.getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("text") == text }
            val part = if (old) null else FamilyCapture.ReminderSet.tick(cfg, o, now, utc.toZoneId())
            config = cfg.put("doneReminders", (cfg.optJSONArray("doneReminders") ?: JSONArray()).put((part ?: JSONObject(o.toString()).apply { if (!old) put("back", at(o).firstOrNull { it > now } ?: 0L) }).put("doneAt", now).put("entryUid", "e"))).toString()
            if (part == null) drop(text)
        }
        val items get() = JSONObject(config).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        fun named0(text: String) = items.first { it.getString("text") == text }
        fun named(text: String) = items.single { it.getString("text") == text }
        fun edit(text: String, how: JSONObject.() -> Unit) { val o = JSONObject(config); o.getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("text") == text }.how(); config = o.toString() }
        fun drop(text: String) { config = JSONObject(config).put("reminders", JSONArray().apply { items.filter { it.getString("text") != text }.forEach { put(it) } }).toString() }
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

    private fun rent(vararg at: Long, v: String = "v1") = FamilyCapture.setItem("Rent", link("r", "Rent"), at.map { FamilyCapture.onceAt(it, utc) }, v)!!

    @Test fun `one the person deleted stays deleted until its event changes`() {
        val t = Tile(); t.hand(set(rent(A, A + 30 * DAY), dentist))
        assertTrue("what it is for is not written in the tile", t.items.none { it.has("of") })
        t.drop("Rent")
        for (k in 0..14) { t.now = A + k * 30 * DAY; t.hand(set(rent(*LongArray(12) { A + (k + 1 + it) * 30 * DAY }))); assertTrue("month $k", "Rent" !in t.said) }
        t.hand(set(rent(t.now + 31 * DAY, v = "v2")))
        assertTrue("Rent" in t.said)
    }

    @Test fun `a time answered is answered for that time only`() {
        // the only time of the year, done after its ring: next year's is there
        val t = Tile(); t.hand(set(rent(A))); t.now = A + 60_000; t.tick("Rent")
        t.hand(set(rent(A + 365 * DAY)))
        assertEquals(listOf(A + 365 * DAY), t.named("Rent").let { at(it) })
        // ticked off right after its ring with months to come: those are back, that one is not
        val u = Tile(); u.hand(set(rent(A, A + 30 * DAY, A + 60 * DAY))); u.now = A + 60_000; u.tick("Rent", old = true)
        u.hand(set(rent(A + 30 * DAY, A + 60 * DAY)))
        assertEquals(listOf(A + 30 * DAY, A + 60 * DAY), at(u.named("Rent")))
        // ticked off ahead of its time: that next one is answered, the later ones are not
        val v = Tile(); v.hand(set(rent(A, A + 30 * DAY))); v.now = A - 3_600_000; v.tick("Rent")
        repeat(3) { v.hand(set(rent(A, A + 30 * DAY))) }
        assertEquals(listOf(A + 30 * DAY), live(v.named("Rent")))
        // also when eucalendar looked in between, which moves the times on: the ring just past is what the tick answers
        val w = Tile(); w.hand(set(rent(A, A + 30 * DAY, A + 60 * DAY))); w.now = A + 60_000
        w.hand(set(rent(A + 30 * DAY, A + 60 * DAY, A + 90 * DAY))); w.tick("Rent", old = true)
        w.hand(set(rent(A + 30 * DAY, A + 60 * DAY, A + 90 * DAY)))
        assertEquals(listOf(A + 30 * DAY, A + 60 * DAY, A + 90 * DAY), at(w.named("Rent")))
    }
    /** The times of [o] that are switched on. */
    private fun live(o: JSONObject): List<Long> { val a = o.optJSONArray("also"); return at(o).filterIndexed { i, _ -> if (i == 0) o.optBoolean("mainArmed", true) else a!!.getJSONObject(i - 1).optBoolean("armed", true) } }
    private fun at(o: JSONObject): List<Long> = (listOf(o) + (o.optJSONArray("also")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()))
        .map { java.time.LocalDate.parse(it.getString("date")).atTime(java.time.LocalTime.parse(it.getString("anchor"))).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }

    @Test fun `overdue and not done stays until it is done`() {
        val t = Tile(); t.hand(set(dentist)); t.now = A + 3_600_000
        t.edit("Dentist · 09:00") { put("armed", false) }   // it rang
        t.hand(set())                                       // eucalendar opened: nothing of it is still to come
        assertEquals(listOf("mine", "Dentist · 09:00"), t.said)
        val u = Tile(); u.hand(set(rent(A))); u.now = A + 60_000; u.edit("Rent") { put("armed", false) }
        repeat(2) { u.hand(set(rent(A + 365 * DAY))) }
        assertEquals("last year's, not done, and the next", listOf(A, A + 365 * DAY), u.items.filter { it.getString("text") == "Rent" }.flatMap(::at))
    }

    @Test fun `a copy the person changed stands for its event while it has a time to come, then the event is handed again`() {
        val t = Tile(); t.hand(set(rent(A, A + 30 * DAY)))
        t.edit("Rent") { put("anchor", "06:00") }
        val his = t.config
        t.now = A + DAY; t.hand(set(rent(A + 30 * DAY, A + 60 * DAY))); assertEquals(his, t.config)
        t.now = A + 31 * DAY; t.hand(set(rent(A + 60 * DAY, A + 90 * DAY)))
        assertEquals(2, t.items.count { it.getString("text") == "Rent" })
        assertEquals("06:00", t.named0("Rent").getString("anchor")); assertEquals(listOf(A + 60 * DAY, A + 90 * DAY), at(t.items.last()))
        // a single one moved earlier by hand: its old time does not come back
        val u = Tile(); u.hand(set(dentist)); u.edit("Dentist · 09:00") { put("anchor", "06:00") }; u.now = A - 3_600_000
        u.hand(set(dentist)); assertEquals(2, u.items.size)
    }

    @Test fun `eumeter put back with nothing kept takes the set again, and doubles nothing that is still there`() {
        val t = Tile(); t.hand(set(dentist, standup))
        t.config = mine; t.handed = null                       // its data cleared
        t.hand(set(dentist, standup)); assertEquals(listOf("mine", "Dentist · 09:00", "Standup · 09:00"), t.said)
        t.handed = null                                        // the record came back, what was handed did not
        val was = t.config; t.hand(set(dentist, standup)); assertEquals(was, t.config)
        t.hand(set(moved)); assertEquals(listOf("mine", "Dentist · 10:00"), t.said)
    }

    @Test fun `the button on an event's page brings back what was deleted, refused or switched off`() {
        val l = link("r", "Rent")
        val t = Tile(); t.hand(set(rent(A))); t.drop("Rent"); t.hand(set(rent(A))); assertTrue(t.reminded.isEmpty())
        t.hand(set(rent(A)), byHand = l); assertEquals(setOf("eucalendar/event/own-1/r"), t.reminded)
        t.edit("Rent") { put("armed", false) }; t.hand(set(rent(A))); assertTrue(t.reminded.isEmpty())
        t.hand(set(rent(A)), byHand = l); assertEquals(1, t.reminded.size); assertEquals(1, t.items.count { it.getString("text") == "Rent" })
        val u = Tile(); u.hand(set(rent(A)), yes = false); u.hand(set(rent(A)), yes = false, byHand = l); assertTrue(u.asks)
    }

    /** Whatever eucalendar hands, in whatever order, over a year: the person's own reminders stand byte for byte. */
    @Test fun `no reminder the person made is ever touched`() {
        val own = JSONArray().put(JSONObject("{\"text\":\"mine\",\"anchor\":\"07:00\"}")).put(JSONObject("{\"text\":\"Rent\",\"anchor\":\"08:00\",\"once\":true,\"date\":\"2027-01-15\",\"armed\":true}"))
            .put(JSONObject("{\"text\":\"answer Ada\",\"none\":true,\"link\":\"eu://eumessages/thread/7\",\"later\":{\"x\":1}}")).put(JSONObject("{\"text\":\"\",\"odd\":[1,2]}"))
            .put(JSONObject("{\"text\":\"Rent\",\"anchor\":\"5 08:45\",\"armed\":false,\"link\":\"${link("r", "Rent")}\"}"))
        val t = Tile(JSONObject().put("reminders", own).put("reminderMode", "manager").toString()); val was = (0 until own.length()).map { own.get(it).toString() }
        val rnd = java.util.Random(7)
        repeat(400) { k ->
            t.now = NOW + k * DAY
            val s = listOf(rent(*LongArray(1 + rnd.nextInt(5)) { t.now + (1 + it + rnd.nextInt(3)) * DAY }, v = "v${rnd.nextInt(3)}"), dentist, standup, moved).filter { rnd.nextBoolean() }.distinctBy { it.getString("link") }
            t.hand(set(*s.toTypedArray()), yes = rnd.nextInt(4) != 0, byHand = if (rnd.nextInt(9) == 0) link("r", "Rent") else null)
            val now = t.items.map { it.toString() }
            assertEquals("day $k", was, now.take(was.size))
            if (rnd.nextInt(5) == 0) t.items.drop(was.size).firstOrNull()?.let { o -> if (t.items.count { it.getString("text") == o.getString("text") } == 1) t.tick(o.getString("text")) }
        }
    }

    @Test fun `a long set travels packed`() {
        // forty events that repeat daily until some day, and four hundred on one day each, under the uids calendars give
        fun uid() = java.util.UUID.randomUUID().toString()
        val s = FamilyCapture.ReminderSet((1..40).map { n -> FamilyCapture.setItem("Event $n", link(uid(), "Event $n"), (0L until 366L).map { FamilyCapture.onceAt(A + it * DAY, utc) }, uid().take(16))!! } +
            (1..400).map { n -> FamilyCapture.setItem("Meeting $n", link(uid(), "Meeting $n"), listOf(FamilyCapture.onceAt(A + n * 7_000_000L, utc)), uid().take(16))!! })
        val text = s.itemsText()
        assertTrue("${text.length}", text.length < 62_000)
        assertEquals(s.items.map(FamilyCapture.ReminderSet::same), FamilyCapture.ReminderSet.parse("eucalendar", text)!!.items.map(FamilyCapture.ReminderSet::same))
        assertNull(FamilyCapture.ReminderSet.parse("eucalendar", "gz:nonsense"))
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

    @Test fun `not now adds nothing, still withdraws, and is asked again only when a reminder is set or changed`() {
        val t = Tile(); t.hand(set(standup))
        assertEquals(1, t.hand(set(dentist), yes = false)); assertTrue(t.asks)
        assertEquals(listOf("mine"), t.said)
        repeat(3) { t.hand(set(dentist), yes = false); assertTrue("started again: no question", !t.asks) }
        t.hand(set(moved), yes = false); assertTrue("the event moved", t.asks)
        t.hand(set(moved, standup), yes = false); assertTrue("another one set", t.asks)
        assertEquals(2, t.hand(set(moved, standup)))
        assertEquals(listOf("mine", "Dentist · 10:00", "Standup · 09:00"), t.said)
    }

    @Test fun `another app's set never touches eucalendar's`() {
        val t = Tile(); t.hand(set(dentist))
        val c = FamilyCapture.ReminderSet.change("eumessages", FamilyCapture.ReminderSet(emptyList()), mapOf("t" to t.config), t.handed, NOW, utc.toZoneId())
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
