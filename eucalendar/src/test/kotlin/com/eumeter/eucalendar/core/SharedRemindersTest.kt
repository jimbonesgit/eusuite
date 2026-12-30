package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture.ReminderSet
import com.eumeter.ui.reminder.remindedLater
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.configAfterReminderAnswered
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.time.configWithReminderRestored
import com.eumeter.ui.time.configWithReminderSchedulesDisarmed
import com.eumeter.ui.time.configKeepingStoredReminders
import com.eumeter.ui.time.configWithReminders
import com.eumeter.ui.time.missedReminderFirings
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.time.reminderTicked
import com.eumeter.ui.util.parseReminderEditItems
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Random
import java.util.TimeZone

/**
 * ONE RECORD, TWO DEVICES (the second hostile read of 2026-12-30): the reminders tile is one value both devices read
 * and write; each has its own clock's zone, its own eucalendar and its own memory of what that handed. The reader's
 * cases, and then years of random days checked against the calendar itself.
 */
class SharedRemindersTest {
    private lateinit var was: TimeZone
    @Before fun keep() { was = TimeZone.getDefault() }
    @After fun back() { TimeZone.setDefault(was) }

    private val paris = ZoneId.of("Europe/Paris"); private val tokyo = ZoneId.of("Asia/Tokyo"); private val york = ZoneId.of("America/New_York")
    private val mine = "{\"text\":\"mine\",\"anchor\":\"12:00\",\"once\":true,\"date\":\"2040-01-01\",\"armed\":true}"
    private fun ms(d: String, t: String, z: ZoneId = paris) = LocalDateTime.parse("${d}T$t").atZone(z).toInstant().toEpochMilli()
    private fun ev(uid: String, title: String, day: String, time: String?, rule: Rrule? = null, min: Int = 15, zone: String? = "Europe/Paris") =
        Event(uid, title, start = EvTime(LocalDate.parse(day), time?.let(LocalTime::parse), zone.takeIf { time != null }), rrule = rule, reminderMin = min)
    private fun link(uid: String) = ReminderSet.eventOf(FamilyCalendar.eventLink("own-1", uid, "x").format())

    private class Ring(val uid: String, val event: String?, val text: String, val at: Long, var answered: Boolean = false)

    /** The shared record: the tile and its history. */
    private inner class Record { var config = "{\"reminderMode\":\"manager\",\"reminders\":[$mine]}"; val rings = ArrayList<Ring>() }

    /** One device: its clock, its eucalendar, what that handed. */
    private inner class Device(var r: Record, var zone: ZoneId, var events: List<Event>) {
        var handed: String? = null
        fun <T> here(f: () -> T): T { TimeZone.setDefault(TimeZone.getTimeZone(zone)); return f() }
        /** eucalendar opened, or asked by eumeter: its set as it is now. */
        fun open(now: Long, byHand: String? = null) = here {
            val s = ReminderSet.parse("eucalendar", ReminderSet(Handover.items(listOf("own-1" to events), now, zone)).itemsText())!!
            val c = ReminderSet.change("eucalendar", s, mapOf("t" to r.config), handed, now, zone, byHand)
            c.configs["t"]?.let { r.config = it }
            if (c.add.isNotEmpty()) r.config = ReminderSet.added(r.config, c.add, now)
            handed = c.all
        }
        fun next(now: Long): Long? = here { parseReminders(r.config).filter { it.text != "mine" }.mapNotNull { it.nextAt(now) }.minOrNull() }
        /** As eumeter's engines do at [at]: each due reminder is a row of the history, and a single time stands down. */
        fun ring(at: Long): List<Ring> = here {
            val items = parseReminders(r.config); val rung = ArrayList<Ring>(); val down = HashSet<Pair<Int, Int>>()
            items.forEachIndexed { i, it -> it.schedules.forEachIndexed { k, s -> if (s.armed && s.spec.nextAt(at - 1) == at) {
                val uid = "$at ${it.text}"
                if (r.rings.none { x -> x.uid == uid }) Ring(uid, ReminderSet.eventOf(it.link), it.text, at).let { x -> r.rings += x; rung += x }
                if (s.spec is AlarmSpec.Once) down += i to k
            } } }
            configWithReminderSchedulesDisarmed(r.config, down)?.let { r.config = it }
            rung
        }
        /** Everything that rings after [from] and until [to]. */
        fun live(from: Long, to: Long): List<Ring> { val all = ArrayList<Ring>(); var t = from; while (true) { t = next(t)?.takeIf { it <= to } ?: return all; all += ring(t) } }
        fun index(event: String) = here { parseReminders(r.config).indexOfFirst { ReminderSet.eventOf(it.link) == event } }
        /** Has the reminder of [event] in the list a time to come (one that is only overdue waits for its next hand-over)? */
        fun coming(event: String, now: Long) = here { parseReminders(r.config)[index(event)].schedules.any { it.spec.nextAt(now) != null } }
        /** The check in eumeter's list. */
        fun tick(event: String, now: Long, uid: String = "tick$now") = here {
            val i = index(event); val text = parseReminders(r.config)[i].text
            val t = reminderTicked(r.config, i, uid, now, r.rings.filter { !it.answered && it.text == text && it.at <= now }.map { it.uid to it.at })!!
            r.config = t.config; t.ring?.let { x -> r.rings.first { it.uid == x }.answered = true }; t
        }
        fun undo(uid: String) = here { r.config = configWithReminderRestored(r.config, uid)!! }
        fun later(event: String, to: Long, now: Long) = here { r.config = configWithReminders(r.config, parseReminderEditItems(r.config).remindedLater(index(event), to, now), now = now) }
        fun remove(event: String, now: Long = System.currentTimeMillis()) = here { val i = index(event); r.config = configWithReminders(r.config, parseReminderEditItems(r.config).filterIndexed { k, _ -> k != i }, now = now) }
        fun switch(event: String, on: Boolean, now: Long = System.currentTimeMillis()) = here { r.config = configWithReminderArmed(r.config, index(event), on, now)!! }
        fun done(ring: Ring, now: Long) = here { ring.answered = true; configAfterReminderAnswered(r.config, ring.text, ring.at, ring.uid, now)?.let { r.config = it } }
    }

    private val rent = ev("r", "Rent", "2027-01-31", "09:15", Rrule(Freq.MONTHLY, byMonthDay = listOf(-1)))
    private val standup = ev("s", "Standup", "2027-01-04", "09:00", Rrule(Freq.WEEKLY))
    private val call = ev("k", "Call", "2027-01-12", "15:15")
    private val R = link("r")!!; private val S = link("s")!!; private val K = link("k")!!
    private val HOUR = 3_600_000L; private val DAY = 24 * HOUR
    private fun one(vararg e: Event, z: ZoneId = paris) = Device(Record(), z, e.toList())

    @Test fun `1, after flying east a call reminds at its moment, not before, and is not told as missed`() {
        val d = one(call); d.open(ms("2027-01-10", "12:00")); d.zone = tokyo; val land = ms("2027-01-12", "16:00", tokyo)
        assertTrue(d.here { missedReminderFirings(parseReminders(d.r.config), land) }.isEmpty())
        assertEquals(ms("2027-01-12", "15:00"), d.next(land)); d.open(land); assertEquals(ms("2027-01-12", "15:00"), d.next(land))
        assertEquals("told on this clock", "Call · 23:15", d.here { parseReminders(d.r.config).first { it.text != "mine" }.wordsAt(ms("2027-01-12", "15:00")) })
    }

    @Test fun `2, a tick on one device answers one time, and the other device goes on by itself`() {
        for ((e, k, next) in listOf(Triple(rent, R, ms("2027-02-28", "09:00")), Triple(standup, S, ms("2027-02-08", "08:45")))) {
            val phone = one(e); val computer = Device(phone.r, paris, emptyList()); phone.open(ms("2027-01-10", "12:00"))
            phone.live(ms("2027-01-10", "12:00"), ms("2027-02-01", "12:00")); val now = ms("2027-02-01", "12:00")
            assertTrue("the ring that waits is what is answered", computer.tick(k, now).ring != null)
            assertEquals(next, phone.next(now)); assertEquals(next, computer.next(now)); phone.open(now); assertEquals(next, phone.next(now))
        }
    }

    @Test fun `3, Later adds one time and leaves the event's own, which still follows it`() {
        val d = one(rent); d.open(ms("2027-01-10", "12:00")); d.live(ms("2027-01-10", "12:00"), ms("2027-01-31", "09:00")); val now = ms("2027-01-31", "09:01")
        d.open(now); d.later(R, now + HOUR, now); d.open(now)
        assertEquals(listOf(now + HOUR, ms("2027-02-28", "09:00"), ms("2027-03-31", "09:00")), d.live(now, ms("2027-04-01", "00:00")).map { it.at })
        val w = one(standup); val t = ms("2027-01-11", "08:46"); w.open(t - DAY); w.later(S, t + HOUR, t)
        w.events = listOf(standup.copy(start = standup.start.copy(time = LocalTime.of(14, 0)))); w.open(t + 60_000)
        assertEquals(listOf(ms("2027-01-11", "09:46"), ms("2027-01-11", "13:45"), ms("2027-01-18", "13:45")), w.live(t, t + 8 * DAY).map { it.at })
        w.events = emptyList(); w.open(t + 8 * DAY); assertEquals(null, w.next(t + 8 * DAY))
        // the event deleted while the later time waits, moved in between or put off twice: that goes with it. Of an event with nothing else to come it is all there is, and stays
        for (twice in listOf(false, true)) for (e in listOf(standup to S, call to K)) {
            val x = one(e.first); val at = if (e.second == S) t else ms("2027-01-12", "15:01"); x.open(at - DAY); x.live(at - DAY, at); x.later(e.second, at + HOUR, at); x.open(at)
            var end = at + 60_000; assertEquals(at + HOUR, x.next(at))
            if (twice) { x.live(at, at + HOUR); end = at + HOUR + 60_000
                x.here { val i = parseReminders(x.r.config).indexOfLast { ReminderSet.eventOf(it.link) == e.second }; x.r.config = configWithReminders(x.r.config, parseReminderEditItems(x.r.config).remindedLater(i, end + HOUR, end), now = end) }
                assertEquals(end + HOUR, x.next(end)) }
            else if (e.second == S) { x.events = listOf(standup.copy(start = standup.start.copy(time = LocalTime.of(14, 0)))); x.open(end); assertEquals(at + HOUR, x.next(end)) }
            x.events = emptyList(); x.open(end); assertEquals("${e.second} $twice ${x.r.config}", if (e.second == S) null else if (twice) end + HOUR else at + HOUR, x.next(end))
        }
        // a copy the person changed by hand is still theirs
        val h = one(standup); h.open(t); h.here { h.r.config = configWithReminders(h.r.config, parseReminderEditItems(h.r.config).map { if (it.text == "mine") it else it.copy(schedule = it.schedule.copy(time = "07:00")) }, now = t) }
        h.events = emptyList(); h.open(t); assertEquals(ms("2027-01-18", "07:00"), h.next(t))
    }

    @Test fun `4, removed stays removed, however often it was ticked before`() {
        for ((e, k) in listOf(rent to R, standup to S)) {
            val d = one(e); val other = Device(d.r, paris, listOf(e)); val from = ms("2027-01-10", "12:00"); d.open(from); other.open(from)
            d.live(from, ms("2027-02-01", "12:00")); val now = ms("2027-02-01", "12:00"); d.tick(k, now); d.tick(k, now + 1); d.open(now + 2)
            d.remove(k); for (n in 1..5) { d.open(now + n * DAY); other.open(now + n * DAY); assertEquals(null, d.next(now + n * DAY)) }
            // until the event is changed, or its button pressed
            d.open(now + 6 * DAY, byHand = d.let { FamilyCalendar.eventLink("own-1", e.uid, "x").format() }); assertTrue(d.next(now + 6 * DAY) != null)
        }
    }

    @Test fun `5, switched off stays off after a flight, in the next year too`() {
        val d = one(call); d.open(ms("2027-01-10", "12:00")); d.switch(K, false); d.zone = york; val land = ms("2027-01-11", "18:00"); d.open(land); assertEquals(null, d.next(land))
        val y = one(ev("k", "Anna", "2020-03-02", "09:00", Rrule(Freq.YEARLY))); var t = ms("2027-02-01", "12:00"); y.open(t); y.switch(K, false)
        repeat(30) { t += 90 * DAY; y.open(t); assertEquals(null, y.next(t)) }
    }

    @Test fun `6, ticked ahead of its time it does not ring, the one after does, and Undo brings it back`() {
        val d = one(rent); val from = ms("2027-01-10", "12:00"); d.open(from); d.live(from, ms("2027-02-27", "20:00")); val eve = ms("2027-02-27", "20:00"); d.open(eve)
        assertEquals(null, d.tick(R, eve, "x").ring); d.open(eve + 1); assertEquals(ms("2027-03-31", "09:00"), d.next(eve)); d.undo("x"); assertEquals(ms("2027-02-28", "09:00"), d.next(eve))
        val w = one(standup); val t = ms("2027-01-11", "08:00"); w.open(t - DAY); w.tick(S, t, "x"); w.open(t + 1); assertEquals(ms("2027-01-18", "08:45"), w.next(t))
        w.undo("x"); w.open(t + 2); assertEquals(ms("2027-01-11", "08:45"), w.next(t))
        // ticked ahead, then the event becomes a yearly one: only the answered time is quiet
        val y = one(ev("k", "Anna", "2027-04-06", "09:00", Rrule(Freq.DAILY))); val u = ms("2027-03-30", "12:00"); y.open(u); y.tick(K, u, "x")
        y.events = listOf(ev("k", "Anna", "2027-04-06", "09:00", Rrule(Freq.YEARLY))); y.open(u + 1); assertEquals(null, y.next(u + 1)); y.open(u + 10 * DAY)
        assertEquals(ms("2028-04-06", "08:45"), y.next(u + 10 * DAY))
    }

    @Test fun `7, a computer at home in another zone reminds at the same moment, not at the same clock time`() {
        for ((e, at) in listOf(call to ms("2027-01-12", "15:00"), standup to ms("2027-01-11", "08:45"))) {
            val phone = one(e, z = york); val home = Device(phone.r, tokyo, emptyList()); val now = ms("2027-01-10", "12:00"); phone.open(now)
            assertEquals(at, phone.next(now)); assertEquals(at, home.next(now))
        }
    }

    @Test fun `a save of the tile in another zone leaves the event's reminder the event's`() {
        for (e in listOf(rent, standup)) {
            val d = one(e); val now = ms("2027-01-10", "12:00"); d.open(now); val at = d.next(now); d.zone = tokyo
            d.here { d.r.config = configWithReminders(d.r.config, parseReminderEditItems(d.r.config) + com.eumeter.ui.util.ReminderEditItem("new")) }
            assertEquals(at, d.next(now)); d.zone = paris; assertEquals(at, d.next(now)); d.events = emptyList(); d.open(now); assertEquals(null, d.next(now))
        }
    }

    // ── the last read of 2026-12-30: a write lost to the other device's newer tile, and what was kept before the tile kept it ──

    private fun at(e: Event, t: String) = e.copy(start = e.start.copy(time = LocalTime.parse(t)))
    private val noon = ms("2027-01-10", "12:00")
    private fun Device.rings(days: Int = 9) = live(noon, noon + days * DAY).map { it.at }

    @Test fun `8, an event made, moved or deleted while the other device's tile won is put right at the next opening`() {
        fun lost(before: List<Event>, after: List<Event>): Device { val d = one(*before.toTypedArray()); d.open(noon); val old = d.r.config; d.events = after; d.open(noon + 1); d.r.config = old; return d }
        assertEquals("made", listOf(ms("2027-01-11", "08:45"), ms("2027-01-12", "15:00"), ms("2027-01-18", "08:45")), lost(listOf(standup), listOf(standup, call)).apply { open(noon + 2) }.rings())
        val moved = lost(listOf(standup), listOf(at(standup, "14:00"))); moved.open(noon + 2)
        assertEquals("moved", listOf(ms("2027-01-11", "13:45"), ms("2027-01-18", "13:45")), moved.rings())
        for (times in 1..3) { val gone = lost(listOf(standup), emptyList()); repeat(times) { gone.open(noon + 2 + it) }; assertEquals("deleted", null, gone.next(noon)) }
        // the older tile comes late, eucalendar was opened many times since
        val late = one(standup); late.open(noon); val tile = late.r.config; late.events = emptyList(); repeat(5) { late.open(noon + 1 + it * DAY) }; late.r.config = tile; late.open(noon + 6 * DAY); assertEquals("deleted, late", null, late.next(noon + 6 * DAY))
        val both = lost(listOf(standup), listOf(at(standup, "14:00"))); both.events = emptyList(); both.open(noon + 2); assertEquals("moved, then deleted before anything was put right", null, both.next(noon))
        val old = one(standup, call); old.open(noon); old.r.config = "{\"reminderMode\":\"manager\",\"reminders\":[$mine]}"; old.open(noon + 1)
        assertEquals("an older copy of the record", 3, old.rings().size)
    }

    @Test fun `8b, what the person said on the other device after a lost edit stands, and what they said before it does not`() {
        // the phone moves the event; the computer, which has not heard, then removes it or switches it off
        for (act in listOf("remove", "switch")) for (after in listOf(true, false)) {
            val phone = one(standup); phone.open(noon); val computer = Device(Record().also { it.config = phone.r.config }, paris, emptyList())
            fun said(now: Long) { if (act == "remove") computer.remove(S, now) else computer.switch(S, false, now) }
            if (!after) said(noon + 1000); phone.events = listOf(at(standup, "14:00")); phone.open(noon + 2000); if (after) said(noon + 3000)
            phone.r = computer.r; for (n in 1..3) phone.open(noon + n * HOUR)
            assertEquals("$act after=$after", if (after) null else ms("2027-01-11", "13:45"), phone.next(noon + 3 * HOUR))
            phone.events = listOf(at(standup, "16:00")); phone.open(noon + 4 * HOUR); assertEquals("changed again", ms("2027-01-11", "15:45"), phone.next(noon + 4 * HOUR))
        }
        // the other device's clock is ten minutes ahead: what it said before the change is still before it, once heard of
        for (act in listOf("remove", "switch")) { val d = one(standup); d.open(noon); val ahead = noon + 600_000; if (act == "remove") d.remove(S, ahead) else d.switch(S, false, ahead)
            d.events = listOf(at(standup, "14:00")); for (n in 1..3) { d.open(noon + n * 60_000); assertEquals("$act, a clock ahead", ms("2027-01-11", "13:45"), d.next(noon + n * 60_000)) } }
        // answered ahead there: that time does not come back
        val phone = one(standup); phone.open(noon); val computer = Device(Record().also { it.config = phone.r.config }, paris, emptyList())
        phone.events = listOf(standup.copy(summary = "Stand")); phone.open(noon + 1000); computer.tick(S, noon + 2000); phone.r = computer.r; phone.open(noon + 3000)
        assertEquals(ms("2027-01-18", "08:45"), phone.next(noon + 3000)); assertTrue("Stand" in phone.r.config)
        // switched off, its one time ticked, renamed: still off for the next year
        val y = one(ev("k", "Anna", "2027-01-12", "09:00", Rrule(Freq.YEARLY))); y.open(noon); y.switch(K, false, noon + 1); val c = org.json.JSONObject(y.r.config)
        y.r.config = c.put("doneReminders", org.json.JSONArray().put(ReminderSet.part(c.getJSONArray("reminders").getJSONObject(1), ms("2027-01-12", "08:45"), paris).put("back", ms("2027-01-12", "08:45")).put("doneAt", noon + 2))).toString()
        y.events = listOf(y.events[0].copy(summary = "Anna's")); y.open(noon + 3); y.open(noon + 20 * DAY); assertEquals(null, y.next(noon + 20 * DAY))
    }

    @Test fun `9, what main of that morning wrote is taken over`() {
        fun morning(e: Event, item: org.json.JSONObject): Device { val d = one(e); val set = Handover.items(listOf("own-1" to listOf(e)), noon, paris).single()
            item.put("text", set.getString("text")).put("link", set.getString("link")).put("armed", true)
            d.r.config = org.json.JSONObject(d.r.config).apply { getJSONArray("reminders").put(item) }.toString()
            d.handed = org.json.JSONObject().put(ReminderSet.eventOf(item.getString("link"))!!, org.json.JSONObject().put("of", set.getString("of")).put("items", org.json.JSONArray().put(ReminderSet.same(item)))).toString(); return d }
        fun weekly() = org.json.JSONObject().put("every", 1).put("unit", "weeks").put("time", "08:45").put("from", "2027-01-04")
        val five = ev("r", "Rent", "2026-11-05", "09:00", Rrule(Freq.MONTHLY)); fun monthly() = org.json.JSONObject().put("anchor", "5 08:45")
        for ((e, item) in listOf(standup to ::weekly, five to ::monthly)) {
            val day = if (e === five) "2027-02-05" else "2027-01-11"
            val d = morning(e, item()); d.open(noon); assertEquals(ms(day, "08:45"), d.next(noon)); d.events = listOf(at(e, "14:00")); d.open(noon + 1)
            assertEquals(listOf(ms(day, "13:45")), d.live(noon, ms(day, "23:00")).map { it.at }); d.events = emptyList(); d.open(noon + 40 * DAY); assertEquals(null, d.next(noon + 40 * DAY))
            val x = morning(e, item()); x.events = emptyList(); x.open(noon); assertEquals(null, x.next(noon))
        }
        val b = morning(ev("k", "Anna", "2020-03-02", "09:00", Rrule(Freq.YEARLY)), com.eumeter.common.FamilyCapture.onceAt(ms("2027-03-02", "08:45"))); b.open(ms("2027-03-03", "12:00"))
        assertEquals(ms("2028-03-02", "08:45"), b.next(ms("2027-03-03", "12:00")))
    }

    @Test fun `10, the tile's settings saved after its events changed lose nothing of what is known of them`() {
        for (what in listOf("made", "moved", "ticked")) {
            val d = one(standup); d.open(noon); val opened = d.r.config
            when (what) { "made" -> { d.events = listOf(standup, call); d.open(noon + 1) }; "moved" -> { d.events = listOf(at(standup, "14:00")); d.open(noon + 1) }; else -> d.tick(S, noon + 1, "x") }
            val was = d.r.config; d.r.config = configKeepingStoredReminders(opened, d.r.config); assertTrue(what, org.json.JSONObject(was).similar(org.json.JSONObject(d.r.config)))
            d.open(noon + 2); assertTrue(what, d.next(noon) != null); d.events = emptyList(); d.open(noon + 3); assertEquals("$what, then deleted", null, d.next(noon))
        }
    }

    @Test fun `11, nothing is kept for good of events that are over`() {
        val d = one(*(1..60).map { ev("n$it", "N$it", LocalDate.parse("2027-01-11").plusDays(it * 5L).toString(), "10:00") }.toTypedArray()); var t = noon; d.open(t)
        repeat(330) { t += DAY; val rung = d.live(t - DAY, t); d.open(t); rung.forEach { x -> d.done(x, t) }; d.open(t + 1) }
        assertEquals(0, org.json.JSONObject(d.r.config).getJSONObject("events").length()); assertTrue(d.handed!!.length > 100); d.open(t + 400 * DAY); d.open(t + 800 * DAY); assertEquals("{}", d.handed)
    }

    /** What one copy of the tile holds of an event: the event as it was put there, and what the person said since. */
    private data class Said(val e: Event, val off: Long = 0, val gone: Long = 0)
    /** A copy of the tile as the person knows it: it travels with the config, and is lost with it. */
    private data class Known(val said: Map<String, Said> = emptyMap(), val answered: Set<Pair<String, Long>> = emptySet(), val laters: Set<Pair<String, LocalDateTime>> = emptySet())
    private inner class Side(val d: Device) { var k = Known(); var stamp = 0L; var opened: String? = null }

    /**
     * TWO COPIES OF THE TILE. Each device writes its own while they are apart; when they are in touch the newer one wins
     * whole and the other's writes are lost, as the sync does (the history has a row each and is joined). Each event is in
     * the eucalendar of one device only. Once they have been in touch and eucalendar has been opened on both, every coming
     * time of every event rings, but what the person answered, switched off or removed in the tile that won.
     */
    @Test fun `random days on two devices apart, everything rings on time but what the person answered, switched off or removed`() {
        var rang = 0; val acts = java.util.TreeMap<String, Int>()
        for (seed in System.getProperty("seed")?.split("-")?.let { it[0].toInt()..it.last().toInt() } ?: (1..24)) {
            val rnd = Random(seed.toLong()); val travels = seed % 2 == 0
            fun pick(vararg s: String) = s[rnd.nextInt(s.size)]
            fun <T> List<T>.any1(): T? = if (isEmpty()) null else this[rnd.nextInt(size)]
            // nothing across the hour a clock change skips or repeats: there a repeat of eumeter's keeps its clock time, and always did
            fun time() = "%02d:%02d".format(5 + rnd.nextInt(19), rnd.nextInt(60))
            fun rule(): Rrule? = when (rnd.nextInt(7)) { 0 -> null; 1 -> Rrule(Freq.DAILY); 2 -> Rrule(Freq.DAILY, interval = 3); 3 -> Rrule(Freq.WEEKLY); 4 -> Rrule(Freq.WEEKLY, interval = 2, byDay = listOf(WeekdayNum(0, java.time.DayOfWeek.MONDAY), WeekdayNum(0, java.time.DayOfWeek.THURSDAY))); 5 -> Rrule(Freq.MONTHLY); else -> Rrule(Freq.YEARLY) }
            fun fresh(uid: String, day: LocalDate): Event = if (!travels && rnd.nextInt(5) == 0) ev(uid, uid, "$day", null, rule(), 0)
                else ev(uid, uid, "$day", time(), rule(), listOf(0, 15, 45)[rnd.nextInt(3)], (if (travels) pick("Europe/Paris", "Asia/Tokyo", "America/New_York") else pick("Europe/Paris", "")).ifBlank { null })
            val sides = List(2) { Side(Device(Record(), paris, emptyList())) }; val changed = HashMap<String, Long>(); val log = ArrayDeque<String>()
            var now = ms("2027-01-04", "12:00"); var count = 0; var writes = 0L
            fun say(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.of("UTC")).toLocalDateTime().toString()
            fun note(s: String) { log.addLast(say(now) + " " + s); acts.merge(s.substringBefore(' '), 1, Int::plus) }
            fun moments(e: Event, from: Long, to: Long): List<Long> { val m = e.reminderMin!! * 60_000L; val d = Instant.ofEpochMilli(from).atZone(paris).toLocalDate()
                return Occurrences.between(listOf(e), d.minusDays(2), Instant.ofEpochMilli(to).atZone(paris).toLocalDate().plusDays(3), paris, 0).map { it.startMs - m }.filter { it > from && it <= to } }
            fun ahead(e: Event) = sequence { yieldAll(moments(e, now, now + 40 * DAY)); yieldAll(moments(e, now + 40 * DAY, now + 1600 * DAY)) }
            fun owned(s: Side, event: String) = org.json.JSONObject(s.d.r.config).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { ReminderSet.eventOf(it.optString("link")) == event }
            fun offIn(s: Side, event: String) = org.json.JSONObject(s.d.r.config).optJSONObject("events")?.optJSONObject(event)?.optBoolean("off") == true
            fun moment(l: LocalDateTime, s: Side) = l.atZone(s.d.zone).toInstant().toEpochMilli()
            fun <T> write(s: Side, f: () -> T): T { val was = s.d.r.config; val out = f(); if (s.d.r.config != was) s.stamp = ++writes; return out }

            /** eucalendar opened on [s]: its own events are in its tile as they are now. */
            fun open(s: Side) {
                val before = s.k; val hadComing = before.said.keys.associateWith { e -> owned(s, e).size - before.laters.count { it.first == e } > 0 && s.d.here { parseReminders(s.d.r.config).filter { ReminderSet.eventOf(it.link) == e }.count { r -> r.schedules.any { it.spec.nextAt(now) != null } } } > before.laters.count { it.first == e && moment(it.second, s) > now } }
                write(s) { s.d.open(now) }
                val said = HashMap(before.said); var laters = before.laters; val live = s.d.events.associateBy { link(it.uid)!! }.filterValues { ahead(it).any() }
                for (e in changed.keys.filter { x -> (x.substringAfterLast("e").toInt() % 2 == 0) == (s === sides[0]) }) {
                    val new = live[e]; val old = said[e]
                    if (new == null) { said.remove(e); if (hadComing[e] == true) laters = laters.filterNot { it.first == e }.toSet(); continue }
                    if (old == null) { said[e] = Said(new); continue }
                    if (old.e == new) continue
                    val since = changed.getValue(e); if (old.gone > since) continue   // removed since: nothing is put there
                    if (old.gone > 0) { said[e] = Said(new); continue }   // put there anew
                    // off: said since the change, or only its words changed; else as the program has it (on again when none of its times is what it was)
                    val off = if (old.off == 0L) 0 else if (old.off > since || old.e.copy(summary = "") == new.copy(summary = "") || offIn(s, e)) old.off else 0
                    said[e] = Said(new, off)
                }
                // the very same tile on both: what is known of it is one thing
                s.k = Known(said, before.answered, laters); for (x in sides) if (x.stamp == s.stamp) x.k = s.k
            }
            /** In touch: the newer tile wins whole, the histories are joined. */
            fun touch() {
                val (new, old) = sides.sortedByDescending { it.stamp }; if (new.stamp != old.stamp) { old.d.r.config = new.d.r.config; old.k = new.k; old.stamp = new.stamp }
                for (s in sides) s.d.r.rings.removeAll { it.at < now - 400 * DAY }
                for ((a, b) in listOf(new to old, old to new)) { val there = b.d.r.rings.associateBy { it.uid }; for (x in a.d.r.rings) { val y = there[x.uid]; if (y == null) b.d.r.rings += Ring(x.uid, x.event, x.text, x.at, x.answered) else if (x.answered) y.answered = true } }
            }
            /** Rings on [s] at [t]; what was put off until then has come. */
            fun ring(s: Side, t: Long): List<Ring> = write(s) { s.d.ring(t) }.also { s.k = s.k.copy(laters = s.k.laters.filterNot { moment(it.second, s) == t }.toSet()) }
            /** Until [to], apart: each rings by itself, and the phone's eumeter asks its eucalendar after a ring. */
            fun pass(to: Long) { for ((i, s) in sides.withIndex()) { val start = now; var t = now; while (true) { t = s.d.next(t)?.takeIf { it <= to } ?: break; now = t; ring(s, t); if (i == 0 && rnd.nextInt(3) > 0) { now = t + 1; open(s) } }; now = start }; now = to }

            fun act(n: Int) {
                val i = rnd.nextInt(2); val s = sides[i]; val d = s.d
                // the reminder in this device's list that the person can lay hands on
                val k = s.k.said.filter { (e, x) -> x.gone == 0L && s.k.laters.none { it.first == e } && owned(s, e).size == 1 && d.coming(e, now) && ahead(x.e).any { e to it !in s.k.answered } }.keys.sorted().any1()
                when (rnd.nextInt(20)) {
                    0, 1, 2 -> if (d.events.size < 4) { val uid = "e${count * 2 + i}"; count++; val e = fresh(uid, Instant.ofEpochMilli(now).atZone(paris).toLocalDate().plusDays(rnd.nextInt(20) - 3L)); d.events += e; changed[link(uid)!!] = now; note("made $uid $e"); open(s) }
                    3, 4, 5, 6 -> d.events.any1()?.let { e ->
                        val name = "${e.summary}'"
                        val new = when (rnd.nextInt(4)) { 0 -> e.copy(summary = name); 1 -> if (e.allDay) e.copy(summary = name) else e.copy(start = e.start.copy(time = LocalTime.parse(time())), summary = name)
                            2 -> e.copy(summary = name, exdates = e.exdates + e.start.copy(date = Occurrences.nextStart(listOf(e), e, now, paris, 400)?.let { Instant.ofEpochMilli(it.startMs).atZone(e.start.zoneId(paris)).toLocalDate() } ?: e.start.date)); else -> e.copy(summary = name, rrule = rule(), exdates = emptyList()) }
                        d.events = d.events - e + new; changed[link(e.uid)!!] = now; note("edited $new"); open(s) }
                    7 -> if (rnd.nextInt(2) == 0) d.events.any1()?.let { e -> d.events -= e; changed[link(e.uid)!!] = now; note("event-deleted ${e.uid}"); open(s) }
                    8, 9, 10 -> if (k != null) {
                        val next = ahead(s.k.said.getValue(k).e).first { k to it !in s.k.answered }
                        // the next one not in the list yet (all the list has is answered): nothing there to tick
                        if (d.here { parseReminders(d.r.config)[d.index(k)].schedules.none { it.spec.nextAt(next - 1) == next } }) return
                        val x = write(s) { d.tick(k, now, "u$n") }; note("tick $k on $i ring=${x.ring} ${say(next)}"); if (x.ring == null) s.k = s.k.copy(answered = s.k.answered + (k to next))
                        if (rnd.nextInt(4) == 0) { write(s) { d.undo("u$n") }; note("undo $k"); if (x.ring == null) s.k = s.k.copy(answered = s.k.answered - (k to next)) } }
                    11, 12 -> if (k != null) { val to = (now / 60_000 + 1 + rnd.nextInt(4000)) * 60_000; val l = Instant.ofEpochMilli(to).atZone(d.zone).toLocalDateTime()
                        write(s) { d.later(k, to, now) }; s.k = s.k.copy(laters = s.k.laters + (k to l)); note("later $k on $i $l") }
                    13 -> if (k != null) { write(s) { d.remove(k, now) }; s.k = s.k.copy(said = s.k.said + (k to s.k.said.getValue(k).copy(gone = now))); note("removed $k on $i") }
                    14 -> if (k != null) { val x = s.k.said.getValue(k); write(s) { d.switch(k, x.off > 0, now) }; s.k = s.k.copy(said = s.k.said + (k to x.copy(off = if (x.off > 0) 0 else now))); note("switched $k on $i off=${x.off == 0L}") }
                    15 -> if (travels) { d.zone = listOf(paris, tokyo, york)[rnd.nextInt(3)]; note("flew $i ${d.zone}") }
                    16 -> d.r.rings.lastOrNull { !it.answered && it.event != null }?.let { r -> write(s) { d.done(r, now) }; note("done ${r.uid} on $i") }
                    17 -> { note("opened $i"); open(s) }
                    18 -> { s.opened = d.r.config; note("settings-opened $i") }
                    else -> s.opened?.let { o -> write(s) { d.r.config = configKeepingStoredReminders(org.json.JSONObject(o).put("displayName", "R$n").toString(), d.r.config) }; s.opened = null; note("settings-saved $i") }
                }
            }
            /** Nobody stands where the clock goes back in the days looked at: in the hour that comes twice a clock time means the second one. */
            fun noFold(to: Long) { if (travels) for (s in sides) if (generateSequence(s.d.zone.rules.nextTransition(Instant.ofEpochMilli(now - 2 * HOUR))) { s.d.zone.rules.nextTransition(it.instant) }.takeWhile { it.instant.toEpochMilli() <= to + 2 * HOUR }.any { it.isOverlap }) s.d.zone = tokyo }

            repeat(60) { step ->
                // apart
                repeat(rnd.nextInt(5)) { val to = now + 1000 + rnd.nextInt(3) * HOUR * rnd.nextInt(20); noFold(to); act(step * 10 + it); pass(to) }
                // in touch, eucalendar opened on both
                touch(); for (s in sides.shuffled(rnd)) { now += 1000; open(s); touch() }; note("together")
                val to = now + (1 + rnd.nextInt(if (rnd.nextInt(6) == 0) 40 * 24 else 60)) * HOUR + rnd.nextInt(60) * 60_000L; noFold(to)
                val k = sides[0].k; val events = sides.flatMap { it.d.events }.filter { ahead(it).any() }.associateBy { link(it.uid)!! }
                k.said.filterValues { it.gone == 0L }.mapValues { it.value.e }.let { has -> val events = events - k.said.filterValues { it.gone > 0 }.keys; assertEquals("seed $seed step $step ${say(now)}: the tile has the events as they are", (events.entries - has.entries).toString(), (has.entries - events.entries).toString()) }
                val want = (k.said.filterValues { it.gone == 0L && it.off == 0L }.flatMap { (id, x) -> moments(x.e, now, to).filter { id to it !in k.answered }.map { id to it } } +
                    k.laters.mapNotNull { l -> sides.map { moment(l.second, it) }.filter { it > now }.minOrNull()?.takeIf { it <= to }?.let { l.first to it } }).toSet()
                val got = HashSet<Pair<String, Long>>(); var at = now; val begun = now
                while (true) {
                    val next = sides.map { it.d.next(at) }; at = next.filterNotNull().minOrNull()?.takeIf { it <= to } ?: break
                    val s = sides[next.indices.filter { next[it] == at }.any1()!!]; now = at
                    if (next[0] != next[1]) assertTrue("seed $seed: only a time the person put it off to is another moment elsewhere", k.laters.any { moment(it.second, s) == at })
                    for (r in ring(s, at)) assertTrue("seed $seed twice ${r.uid}", got.add(r.event!! to r.at)); touch()
                    if (rnd.nextInt(3) > 0) { now = at + 1; open(sides[0]); touch() }
                }
                fun list(s: Set<Pair<String, Long>>) = s.sortedBy { it.second }.take(4).map { it.first.substringAfterLast('/') + " " + say(it.second) }
                val wrong = (want - got) + (got - want)
                assertTrue("seed $seed step $step from ${say(begun)}: missing ${list(want - got)}, too many ${list(got - want)}\n" + log.takeLast(60).filter { l -> "together" in l || "opened" in l || "flew" in l || "settings" in l || wrong.any { it.first.substringAfterLast('/') in l } }.joinToString("\n") + "\n" + sides[0].d.r.config, wrong.isEmpty())
                rang += got.size; now = to; for (s in sides) s.k = s.k.copy(laters = s.k.laters.filter { l -> sides.any { moment(l.second, it) > now } }.toSet())
                for (s in sides) assertEquals("the person's own stands byte for byte", org.json.JSONObject(mine).toString(), org.json.JSONObject(s.d.r.config).getJSONArray("reminders").getJSONObject(0).toString())
            }
        }
        assertTrue("a test that rings: $rang $acts", System.getProperty("seed") != null || rang > 3_000 && acts.size > 13)
        println("rang $rang $acts")
    }
}
