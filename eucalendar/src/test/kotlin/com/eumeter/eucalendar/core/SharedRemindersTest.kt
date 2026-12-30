package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture.ReminderSet
import com.eumeter.ui.reminder.remindedLater
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.configAfterReminderAnswered
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.time.configWithReminderRestored
import com.eumeter.ui.time.configWithReminderSchedulesDisarmed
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
    private inner class Device(val r: Record, var zone: ZoneId, var events: List<Event>) {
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
        fun remove(event: String) = here { val i = index(event); r.config = configWithReminders(r.config, parseReminderEditItems(r.config).filterIndexed { k, _ -> k != i }) }
        fun switch(event: String, on: Boolean) = here { r.config = configWithReminderArmed(r.config, index(event), on)!! }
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

    /** What the person said of one event, kept by the test itself. */
    private class Truth(var e: Event?) { val answered = HashSet<Long>(); var off = false; var gone = false }

    @Test fun `random days on two devices, everything rings on time but what the person answered, switched off or removed`() {
        var rang = 0; val acts = java.util.TreeMap<String, Int>()
        for (seed in System.getProperty("seed")?.split("-")?.let { it[0].toInt()..it.last().toInt() } ?: (1..24)) {
            val rnd = Random(seed.toLong()); val travels = seed % 2 == 0
            fun pick(vararg s: String) = s[rnd.nextInt(s.size)]
            fun zoneOf() = if (travels) pick("Europe/Paris", "Asia/Tokyo", "America/New_York") else pick("Europe/Paris", "")
            // nothing across the hour a clock change skips or repeats: there a repeat of eumeter's keeps its clock time, and always did
            fun time() = "%02d:%02d".format(5 + rnd.nextInt(19), rnd.nextInt(60))
            fun rule(): Rrule? = when (rnd.nextInt(7)) { 0 -> null; 1 -> Rrule(Freq.DAILY); 2 -> Rrule(Freq.DAILY, interval = 3); 3 -> Rrule(Freq.WEEKLY); 4 -> Rrule(Freq.WEEKLY, interval = 2, byDay = listOf(WeekdayNum(0, java.time.DayOfWeek.MONDAY), WeekdayNum(0, java.time.DayOfWeek.THURSDAY))); 5 -> Rrule(Freq.MONTHLY); else -> Rrule(Freq.YEARLY) }
            fun fresh(uid: String, day: LocalDate): Event = (if (!travels && rnd.nextInt(5) == 0) ev(uid, uid, "$day", null, rule(), 0) else ev(uid, uid, "$day", time(), rule(), listOf(0, 15, 45)[rnd.nextInt(3)], zoneOf().ifBlank { null }))
            val rec = Record(); val truth = LinkedHashMap<String, Truth>(); val laters = HashSet<Pair<String, Long>>(); val log = ArrayDeque<String>()
            val devices = listOf(Device(rec, paris, emptyList()), Device(rec, paris, emptyList()))
            var now = ms("2027-01-04", "12:00"); var count = 0
            fun say(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.of("UTC")).toLocalDateTime().toString()
            fun note(s: String) { log.addLast(say(now) + " " + s); acts.merge(s.substringBefore(' '), 1, Int::plus) }
            fun latest() = truth.values.mapNotNull { it.e }
            fun moments(e: Event, from: Long, to: Long): List<Long> = if (e.reminderMin == null) emptyList() else { val m = e.reminderMin!! * 60_000L; val d = Instant.ofEpochMilli(from).atZone(paris).toLocalDate()
                Occurrences.between(listOf(e), d.minusDays(2), Instant.ofEpochMilli(to).atZone(paris).toLocalDate().plusDays(3), paris, 0).map { it.startMs - m }.filter { it > from && it <= to } }
            fun openLatest(d: Device) { d.events = latest(); d.open(now) }
            fun owned(event: String) = rec.config.let { c -> org.json.JSONObject(c).getJSONArray("reminders").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.filter { ReminderSet.eventOf(it.optString("link")) == event }
            repeat(160) {
                val d = devices[rnd.nextInt(2)]; val live = truth.filter { (k, t) -> t.e != null && !t.gone && (laters.none { it.first == k && it.second > now }) && owned(k).size == 1 && d.coming(k, now) && t.e!!.let { e -> moments(e, now, now + 800 * DAY).any { it !in t.answered } } }
                val k = live.keys.toList().let { if (it.isEmpty()) null else it[rnd.nextInt(it.size)] }; val t = truth[k]
                when (val act = rnd.nextInt(20)) {
                    0, 1 -> if (latest().size < 6) { val uid = "e${count++}"; openLatest(d); truth[link(uid)!!] = Truth(fresh(uid, Instant.ofEpochMilli(now).atZone(paris).toLocalDate().plusDays(rnd.nextInt(20) - 3L))); note("made $uid"); openLatest(d) }
                    2, 3, 4 -> if (k != null) {
                        // an event edited in eucalendar: moved, renamed, a day taken out, its rule
                        openLatest(d); val e = t!!.e!!; val n = "${e.summary}'"
                        t.e = when (rnd.nextInt(4)) { 0 -> e.copy(summary = n); 1 -> if (e.allDay) e.copy(summary = n) else e.copy(start = e.start.copy(time = LocalTime.parse(time())), summary = n)
                            2 -> e.copy(summary = n, exdates = e.exdates + e.start.copy(date = Occurrences.nextStart(listOf(e), e, now, paris, 400)?.let { Instant.ofEpochMilli(it.startMs).atZone(e.start.zoneId(paris)).toLocalDate() } ?: e.start.date)); else -> e.copy(summary = n, rrule = rule(), exdates = emptyList()) }
                        note("edited $k ${t.e}"); openLatest(d)
                        // a switched off event that is changed: on again when none of its times is what it was
                        if (t.off) t.off = owned(k).lastOrNull()?.optBoolean("armed", true) == false
                    }
                    5 -> { val g = truth.entries.filter { it.value.gone && it.value.e != null }.let { if (it.isEmpty()) null else it[rnd.nextInt(it.size)] }; if (g != null) { openLatest(d); g.value.e = g.value.e!!.copy(summary = g.value.e!!.summary + "\""); g.value.gone = false; note("edited-removed ${g.key}"); openLatest(d); if (g.value.off) g.value.off = owned(g.key).lastOrNull()?.optBoolean("armed", true) == false } }
                    6 -> if (rnd.nextInt(2) == 0) (k ?: laters.lastOrNull { it.second > now && truth[it.first]?.e != null }?.first)?.let { x -> openLatest(d); truth.getValue(x).e = null; note("event-deleted $x"); openLatest(d); laters.removeAll { it.first == x && it.second > now } }
                    7, 8, 9, 10 -> if (k != null) {
                        val e = t!!.e!!; val next = moments(e, now, now + 800 * DAY).first { it !in t.answered }
                        // the next one not in the list yet (all the list has is answered): nothing there to tick
                        if (d.here { parseReminders(rec.config)[d.index(k)].schedules.none { it.spec.nextAt(next - 1) == next } }) return@repeat
                        val x = d.tick(k, now, "u$it"); note("tick $k ring=${x.ring}")
                        if (x.ring == null) t.answered += next
                        if (rnd.nextInt(4) == 0) { devices[rnd.nextInt(2)].undo("u$it"); note("undo $k"); if (x.ring == null) t.answered -= next }
                    }
                    11, 12 -> if (k != null && !travels) {   // the later time is the person's own reminder: a day and a clock time, as those always are
                        val to = (now / 60_000 + 1 + rnd.nextInt(4000)) * 60_000; d.later(k, to, now); laters += k to to; note("later $k ${say(to)}") }
                    13 -> if (k != null) { d.remove(k); t!!.gone = true; note("removed $k") }
                    14 -> if (k != null) { t!!.off = !t.off; d.switch(k, !t.off); note("switched $k off=${t.off}") }
                    15 -> if (travels) { d.zone = listOf(paris, tokyo, york)[rnd.nextInt(3)]; note("flew ${d.zone}") }
                    16 -> rec.rings.filter { !it.answered && it.event != null }.lastOrNull()?.let { r -> d.done(r, now); note("done ${r.uid}") }
                    17 -> { openLatest(d); note("opened") }
                    18 -> { d.open(now); note("opened-behind ${devices.indexOf(d)}") }   // its calendar not synced yet
                    else -> { }
                }
                val to = now + (1 + rnd.nextInt(if (rnd.nextInt(6) == 0) 40 * 24 else 60)) * HOUR + rnd.nextInt(60) * 60_000L
                // nobody stands where the clock goes back in the days looked at: in the hour that comes twice a clock time means the second one
                if (travels) for (x in devices) x.zone.rules.nextTransition(Instant.ofEpochMilli(now - 2 * HOUR))?.let { n -> generateSequence(n) { x.zone.rules.nextTransition(it.instant) }.takeWhile { it.instant.toEpochMilli() <= to + 2 * HOUR }.any { it.isOverlap } }?.let { if (it) x.zone = tokyo }
                val want = (truth.filter { (_, x) -> x.e != null && !x.gone && !x.off }.flatMap { (id, x) -> moments(x.e!!, now, to).filter { it !in x.answered }.map { id to it } } + laters.filter { it.second in (now + 1)..to }).toSet()
                val got = HashSet<Pair<String, Long>>(); var at = now
                while (true) {
                    val a = devices[0].next(at); val b = devices[1].next(at)
                    if (minOf(a ?: Long.MAX_VALUE, b ?: Long.MAX_VALUE) <= to) assertEquals("seed $seed: both devices know the same next moment\n" + log.takeLast(12).joinToString("\n") + "\n" + rec.config, a?.let(::say), b?.let(::say))
                    at = a?.takeIf { it <= to } ?: break
                    for (r in devices[rnd.nextInt(2)].ring(at)) assertTrue("seed $seed twice ${r.uid}", got.add(r.event!! to r.at))
                    // the phone's eumeter asks eucalendar after a ring; nobody does on a computer
                    if (rnd.nextInt(3) > 0) { now = at + 1000; devices[0].open(now) }
                }
                fun list(s: Set<Pair<String, Long>>) = s.sortedBy { it.second }.take(4).map { it.first.substringAfterLast('/') + " " + say(it.second) }
                val wrong = (want - got) + (got - want); val said = log.filter { l -> wrong.any { it.first.substringAfterLast('/') in l } || ("opened" in l || System.getProperty("seed") != null) && l > say(now - 100 * DAY) }.joinToString("\n")
                assertTrue("seed $seed step $it: missing ${list(want - got)}, too many ${list(got - want)}\n" + said + "\n" + rec.config, wrong.isEmpty())
                rang += got.size; now = to
                assertTrue("the person's own stands byte for byte", org.json.JSONObject(rec.config).getJSONArray("reminders").getJSONObject(0).toString() == org.json.JSONObject(mine).toString())
            }
        }
        assertTrue("a test that rings: $rang $acts", System.getProperty("seed") != null || rang > 3_000 && acts.size > 12)
        println("rang $rang $acts")
    }
}
