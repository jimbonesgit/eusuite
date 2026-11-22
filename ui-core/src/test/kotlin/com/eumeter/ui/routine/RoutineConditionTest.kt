package com.eumeter.ui.routine

import com.eumeter.common.FamilyTriggers
import com.eumeter.ui.model.NumericValueFilter
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * CONDITIONS, SEVERAL TRIGGERS, RUN ANOTHER ROUTINE (docs/ROUTINES.md §11):
 * the three-valued judging (unknown never becomes "yes"), each leaf, the
 * stored form with what it does not know kept, which triggers start a
 * routine, and the cycle guard.
 */
class RoutineConditionTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(d: Int, h: Int, mi: Int): Long = LocalDateTime.of(2026, 11, d, h, mi).atZone(berlin).toInstant().toEpochMilli()

    /** Fri 20 Nov 2026, 17:00. */
    private val now = at(20, 17, 0)

    private val T = RoutineCondition.Days(DayOfWeek.values().toSet())            // always true
    private val F = RoutineCondition.Days(emptySet())                              // always false
    private val U = RoutineCondition.Unknown("""{"kind":"weather","is":"rain"}""") // a later build's

    private fun facts(
        at: Long = now,
        running: Set<String>? = emptySet(),
        metrics: Map<String, MetricFact> = emptyMap(),
        runs: Map<String, Long> = emptyMap(),
        clockHidden: Boolean? = false,
    ) = ConditionFacts(at, berlin, "self", running, metrics, { runs[it] }, clockHidden)

    private fun eval(c: RoutineCondition, f: ConditionFacts = facts()) = Conditions.eval(c, f)

    // ── and / or / not, with unknown ──────────────────────────────────────

    @Test fun `all of - the truth table with unknown`() {
        fun all(vararg c: RoutineCondition) = eval(RoutineCondition.All(c.toList()))
        assertEquals(Tri.TRUE, all(T, T))
        assertEquals(Tri.FALSE, all(T, F))
        assertEquals(Tri.FALSE, all(F, T))
        assertEquals(Tri.FALSE, all(F, F))
        assertEquals(Tri.UNKNOWN, all(T, U))
        assertEquals(Tri.UNKNOWN, all(U, T))
        assertEquals(Tri.UNKNOWN, all(U, U))
        // a false anywhere settles it, before or after an unknown
        assertEquals(Tri.FALSE, all(U, F))
        assertEquals(Tri.FALSE, all(F, U))
        assertEquals(Tri.TRUE, all())
    }

    @Test fun `any of - the truth table with unknown`() {
        fun any(vararg c: RoutineCondition) = eval(RoutineCondition.AnyOf(c.toList()))
        assertEquals(Tri.TRUE, any(T, T))
        assertEquals(Tri.TRUE, any(T, F))
        assertEquals(Tri.TRUE, any(F, T))
        assertEquals(Tri.FALSE, any(F, F))
        // a true anywhere settles it, before or after an unknown
        assertEquals(Tri.TRUE, any(U, T))
        assertEquals(Tri.TRUE, any(T, U))
        assertEquals(Tri.UNKNOWN, any(F, U))
        assertEquals(Tri.UNKNOWN, any(U, F))
        assertEquals(Tri.UNKNOWN, any(U, U))
        assertEquals(Tri.FALSE, any())
    }

    @Test fun `not - unknown stays unknown, so a routine never runs on a guess`() {
        assertEquals(Tri.FALSE, eval(RoutineCondition.Not(T)))
        assertEquals(Tri.TRUE, eval(RoutineCondition.Not(F)))
        assertEquals(Tri.UNKNOWN, eval(RoutineCondition.Not(U)))
        // only TRUE runs: false and unknown both hold the routine back, and no condition at all never does
        assertTrue(Conditions.holds(null, facts()))
        assertTrue(Conditions.holds(T, facts()))
        assertFalse(Conditions.holds(F, facts()))
        assertFalse(Conditions.holds(U, facts()))
        assertFalse(Conditions.holds(RoutineCondition.Not(U), facts()))
        assertFalse(Conditions.holds(RoutineCondition.All(listOf(T, RoutineCondition.Not(U))), facts()))
    }

    @Test fun `nested groups`() {
        // all of: T; any of (F, not F)
        val c = RoutineCondition.All(listOf(T, RoutineCondition.AnyOf(listOf(F, RoutineCondition.Not(F)))))
        assertEquals(Tri.TRUE, eval(c))
        assertEquals(Tri.FALSE, eval(RoutineCondition.All(listOf(T, RoutineCondition.AnyOf(listOf(F, F))))))
    }

    // ── Leaves ────────────────────────────────────────────────────────────

    @Test fun `days and time of day are read off the firing's own instant and zone`() {
        val weekdays = RoutineCondition.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY))
        assertEquals(Tri.TRUE, eval(weekdays, facts(at(20, 17, 0))))    // Friday
        assertEquals(Tri.FALSE, eval(weekdays, facts(at(21, 17, 0))))   // Saturday
        val office = RoutineCondition.Between("09:00", "17:00")
        assertEquals(Tri.TRUE, eval(office, facts(at(20, 9, 0))))
        assertEquals(Tri.TRUE, eval(office, facts(at(20, 16, 59))))
        assertEquals(Tri.FALSE, eval(office, facts(at(20, 17, 0))))     // up to, not including
        assertEquals(Tri.FALSE, eval(office, facts(at(20, 8, 59))))
        val night = RoutineCondition.Between("22:00", "06:00")           // crosses midnight
        assertEquals(Tri.TRUE, eval(night, facts(at(20, 23, 30))))
        assertEquals(Tri.TRUE, eval(night, facts(at(20, 5, 59))))
        assertEquals(Tri.FALSE, eval(night, facts(at(20, 6, 0))))
        assertEquals(Tri.FALSE, eval(night, facts(at(20, 12, 0))))
    }

    @Test fun `a room's session - running, not running, and not known`() {
        val any = RoutineCondition.Session(null)
        val work = RoutineCondition.Session("room-work")
        assertEquals(Tri.FALSE, eval(any, facts(running = emptySet())))
        assertEquals(Tri.TRUE, eval(any, facts(running = setOf("room-x"))))
        assertEquals(Tri.FALSE, eval(work, facts(running = setOf("room-x"))))
        assertEquals(Tri.TRUE, eval(work, facts(running = setOf("room-x", "room-work"))))
        assertEquals(Tri.UNKNOWN, eval(any, facts(running = null)))
        assertEquals(Tri.UNKNOWN, eval(RoutineCondition.Not(work), facts(running = null)))
    }

    private val day = Conditions.dayOf(now, berlin)
    private fun entry(at: Long, n: Double? = null, i: Long? = null, b: Boolean? = null, reset: Boolean = false, summary: Boolean = false) =
        MetricFact.Entry(at, n, i, b, reset, summary)
    private fun fact(vararg e: MetricFact.Entry) = MetricFact.of(e.toList(), day.first, day.second)

    @Test fun `a metric with no entry is unknown, one cleared by its reset is known to hold nothing`() {
        val isYes = RoutineCondition.Metric("m", MetricOf.LATEST, MetricTest.IsTrue)
        val isNo = RoutineCondition.Metric("m", MetricOf.LATEST, MetricTest.IsFalse)
        val over4 = RoutineCondition.Metric("m", MetricOf.LATEST, MetricTest.Number(NumericValueFilter.Over(4.0)))
        // never an entry: nothing can be said, and "not" does not make it so
        val never = facts(metrics = mapOf("m" to fact()))
        assertEquals(MetricFact.State.NONE, fact().state)
        assertEquals(Tri.UNKNOWN, eval(isYes, never))
        assertEquals(Tri.UNKNOWN, eval(isNo, never))
        assertEquals(Tri.UNKNOWN, eval(over4, never))
        assertEquals(Tri.UNKNOWN, eval(RoutineCondition.Not(isYes), never))
        // not in the general record here at all (deleted, a room's): unknown, even "recorded today"
        assertEquals(Tri.UNKNOWN, eval(isYes, facts()))
        assertEquals(Tri.UNKNOWN, eval(RoutineCondition.Metric("m", test = MetricTest.Recorded), facts()))
        // yesterday's yes, then this morning's reset: it holds nothing now ("awake isn't yes yet" is so)
        val cleared = facts(metrics = mapOf("m" to fact(entry(at(19, 8, 0), b = true), entry(at(20, 0, 0), reset = true))))
        assertEquals(Tri.FALSE, eval(isYes, cleared))
        assertEquals(Tri.FALSE, eval(isNo, cleared))
        assertEquals(Tri.TRUE, eval(RoutineCondition.Not(isYes), cleared))
        assertEquals(Tri.FALSE, eval(over4, cleared))
        // the newest entry is the value, whatever order they come in; a summary is never it
        val yes = facts(metrics = mapOf("m" to fact(entry(at(20, 9, 0), b = true), entry(at(20, 0, 0), reset = true), entry(at(20, 12, 0), b = false, summary = true))))
        assertEquals(Tri.TRUE, eval(isYes, yes))
        assertEquals(Tri.FALSE, eval(isNo, yes))
        // a kind that does not fit (a number asked "is yes"): unknown
        assertEquals(Tri.UNKNOWN, eval(isYes, facts(metrics = mapOf("m" to fact(entry(at(20, 9, 0), n = 3.0))))))
    }

    @Test fun `numbers compare as goals do - latest value and today's total`() {
        val m = fact(entry(at(19, 22, 0), i = 9), entry(at(20, 8, 0), n = 2.5), entry(at(20, 12, 0), i = 3))
        assertEquals(3.0, m.number!!, 0.0)
        assertEquals(5.5, m.todayTotal, 0.0)        // yesterday's 9 is not today's
        assertEquals(2, m.todayCount)
        val f = facts(metrics = mapOf("m" to m))
        fun latest(x: NumericValueFilter) = eval(RoutineCondition.Metric("m", MetricOf.LATEST, MetricTest.Number(x)), f)
        fun today(x: NumericValueFilter) = eval(RoutineCondition.Metric("m", MetricOf.TODAY, MetricTest.Number(x)), f)
        assertEquals(Tri.TRUE, latest(NumericValueFilter.Under(4.0)))
        assertEquals(Tri.FALSE, latest(NumericValueFilter.Over(3.0)))   // over is strictly over, as a goal's
        assertEquals(Tri.TRUE, latest(NumericValueFilter.Equals(3.0)))
        assertEquals(Tri.TRUE, latest(NumericValueFilter.Between(3.0, 5.0)))
        assertEquals(Tri.TRUE, today(NumericValueFilter.Over(5.0)))
        assertEquals(Tri.FALSE, today(NumericValueFilter.Under(5.5)))
        // nothing yet today is a total of 0 (known), and "recorded today" a plain no
        val quiet = facts(metrics = mapOf("m" to fact(entry(at(19, 22, 0), i = 9))))
        assertEquals(Tri.TRUE, eval(RoutineCondition.Metric("m", MetricOf.TODAY, MetricTest.Number(NumericValueFilter.Under(1.0))), quiet))
        assertEquals(Tri.FALSE, eval(RoutineCondition.Metric("m", test = MetricTest.Recorded), quiet))
        assertEquals(Tri.TRUE, eval(RoutineCondition.Not(RoutineCondition.Metric("m", test = MetricTest.Recorded)), quiet))
        assertEquals(Tri.TRUE, eval(RoutineCondition.Metric("m", test = MetricTest.Recorded), f))
        // "not yet today" works from the first day: a metric that has never had an entry was not recorded today
        assertEquals(Tri.TRUE, eval(RoutineCondition.Not(RoutineCondition.Metric("m", test = MetricTest.Recorded)), facts(metrics = mapOf("m" to fact()))))
    }

    @Test fun `ran today - this routine or another, by the firing's own day`() {
        val self = RoutineCondition.Ran(null)
        val other = RoutineCondition.Ran("r-morning")
        assertEquals(Tri.FALSE, eval(self))                                             // never ran: a plain no
        assertEquals(Tri.TRUE, eval(RoutineCondition.Not(self)))                        // "once a day" lets the first one through
        assertEquals(Tri.TRUE, eval(self, facts(runs = mapOf("self" to at(20, 7, 0)))))
        assertEquals(Tri.FALSE, eval(self, facts(runs = mapOf("self" to at(19, 23, 59)))))   // yesterday
        // "today" is the person's own day: it turns at 04:00 (eu-common FamilyDay), not at midnight
        assertEquals(Tri.TRUE, eval(other, facts(runs = mapOf("r-morning" to at(20, 4, 0)))))
        assertEquals(Tri.FALSE, eval(other, facts(runs = mapOf("r-morning" to at(20, 3, 59)))))
        assertEquals(Tri.FALSE, eval(other, facts(runs = mapOf("self" to at(20, 7, 0)))))
        // at 02:00 the next night it is still the same day, so a run at 23:00 was "today"
        assertEquals(Tri.TRUE, eval(self, facts(at = at(21, 2, 0), runs = mapOf("self" to at(20, 23, 0)))))
        // someone whose day turns at midnight
        assertEquals(Tri.FALSE, eval(self, ConditionFacts(at(21, 2, 0), berlin, "self", lastRun = { at(20, 23, 0) }, dayChangeMinute = 0)))
    }

    @Test fun `today's total and recorded today follow the person's day`() {
        // 23:00 and 01:30 are one evening; judged at 02:00 with the day turning at 04:00 both are today's
        val entries = listOf(entry(at(20, 23, 0), i = 2), entry(at(21, 1, 30), i = 1))
        val own = Conditions.dayOf(at(21, 2, 0), berlin)
        assertEquals(at(20, 4, 0) to at(21, 4, 0), own)
        assertEquals(3.0, MetricFact.of(entries, own.first, own.second).todayTotal, 0.0)
        val midnight = Conditions.dayOf(at(21, 2, 0), berlin, dayChangeMinute = 0)
        assertEquals(1.0, MetricFact.of(entries, midnight.first, midnight.second).todayTotal, 0.0)
        // and after 04:00 the new day has nothing yet
        val next = Conditions.dayOf(at(21, 4, 0), berlin)
        assertEquals(0, MetricFact.of(entries, next.first, next.second).todayCount)
    }

    @Test fun `has run today is also known from what the routine recorded, on any device`() {
        val r = Routine(
            uid = "r1", name = "Evening", trigger = RoutineTrigger.Time(17, 0),
            steps = listOf(RoutineStep.Record("s1", "m1", RecordMode.TRUE), RoutineStep.Ask("s2", "m2")), createdAt = at(2, 9, 0),
        )
        val (start, end) = Conditions.dayOf(now, berlin)
        fun fired(vararg rows: Routines.FiredRow) = Routines.firedInRecord(r, mapOf("m1" to rows.toList()), start, end, berlin)
        val slotUid = com.eumeter.app.domain.sync.SyncStamp.routineFireUid("r1", "s1", Routines.timeSlotLabel(java.time.LocalDate.of(2026, 11, 20), RoutineTrigger.Time(17, 0)))
        val handUid = com.eumeter.app.domain.sync.SyncStamp.routineFireUid("r1", "s1", Routines.handSlotLabel(at(20, 9, 0)))
        assertEquals(listOf("m1"), Routines.recordMetrics(r))
        assertFalse(fired())
        // the 17:00 slot's own row, written by any device (even after the routine was renamed)
        assertTrue(fired(Routines.FiredRow(slotUid, "↻ Old name", at(20, 17, 0))))
        // a run by hand (its slot cannot be listed): a routine-fire row with this routine's mark
        assertTrue(fired(Routines.FiredRow(handUid, "↻ Evening", at(20, 9, 0))))
        // not today; not a routine's row; another routine's row in the same metric
        assertFalse(fired(Routines.FiredRow(handUid, "↻ Evening", at(19, 9, 0))))
        assertFalse(fired(Routines.FiredRow("0123456789abcdef0123456789abcdef", "↻ Evening", at(20, 9, 0))))
        assertFalse(fired(Routines.FiredRow(com.eumeter.app.domain.sync.SyncStamp.routineFireUid("r2", "s1", "h@1"), "↻ Morning", at(20, 9, 0))))
        // a routine that records nothing leaves nothing to find: per device only
        val asks = r.copy(steps = listOf(RoutineStep.Ask("s2", "m2")))
        assertTrue(Routines.recordMetrics(asks).isEmpty())
        assertFalse(Routines.firedInRecord(asks, mapOf("m2" to listOf(Routines.FiredRow(handUid, "↻ Evening", at(20, 9, 0)))), start, end, berlin))

        // judged: this device never ran it, the record says it ran
        val ran = RoutineCondition.Ran("r1")
        val here = ConditionFacts(now, berlin, "self")
        val elsewhere = ConditionFacts(now, berlin, "self", ranInRecord = setOf("r1"))
        assertEquals(Tri.FALSE, Conditions.eval(ran, here))
        assertEquals(Tri.TRUE, Conditions.eval(ran, elsewhere))
        assertEquals(Tri.FALSE, Conditions.eval(RoutineCondition.Not(ran), elsewhere))
        assertEquals(Tri.TRUE, Conditions.eval(RoutineCondition.Ran(null), ConditionFacts(now, berlin, "self", ranInRecord = setOf("self"))))
    }

    @Test fun `a room's session start calls every routine it names, each once`() {
        val rules = com.eumeter.common.HouseRules().withStart(listOf("rA", "rB")).withEnd(listOf("rC", "rA"))
        val rulesOf = { _: String -> rules }
        val late = 30 * 60_000L
        val t0 = 10_000_000L
        val s = RoomCalls.Live("sess1", "room1", t0)
        val started = RoomCalls.calls(emptyMap(), firstLook = false, now = listOf(s), rulesOf = rulesOf, at = t0 + 1_000, lateMs = late)
        assertEquals(listOf("rA", "rB"), started.map { it.routineUid })
        assertTrue(started.all { it.start && it.slot == "r@room1@sess1@start" })
        // each routine's rows are its own under the one slot, so two devices following the session write the same rows
        assertTrue(com.eumeter.app.domain.sync.SyncStamp.routineFireUid("rA", "s1", started[0].slot) != com.eumeter.app.domain.sync.SyncStamp.routineFireUid("rB", "s1", started[1].slot))
        val look = RoomCalls.remember(listOf(s))
        assertTrue(RoomCalls.calls(look, false, listOf(s), rulesOf, t0 + 60_000, late).isEmpty())
        assertTrue(RoomCalls.calls(RoomCalls.decode(RoomCalls.encode(look)), true, listOf(s), rulesOf, t0 + 120_000, late).isEmpty())
        val ended = RoomCalls.calls(look, false, emptyList(), rulesOf, t0 + 3_600_000, late)
        assertEquals(listOf("rC", "rA"), ended.map { it.routineUid })
        assertTrue(ended.none { it.start })
    }

    @Test fun `the clock hidden, and a leaf this build does not know`() {
        val c = RoutineCondition.ClockHidden()
        assertEquals(Tri.TRUE, eval(c, facts(clockHidden = true)))
        assertEquals(Tri.FALSE, eval(c, facts(clockHidden = false)))
        assertEquals(Tri.UNKNOWN, eval(c, facts(clockHidden = null)))
        assertEquals(Tri.UNKNOWN, eval(U))
    }

    // ── The stored form ───────────────────────────────────────────────────

    private fun evening() = Routine(
        uid = "r1", name = "Evening", trigger = RoutineTrigger.Time(17, 0),
        steps = listOf(RoutineStep.Record("s1", "m1", RecordMode.TRUE)), createdAt = at(2, 9, 0),
    )

    @Test fun `a condition round-trips, every kind of leaf`() {
        val c = RoutineCondition.All(listOf(
            RoutineCondition.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            RoutineCondition.Between("22:00", "06:00"),
            RoutineCondition.AnyOf(listOf(
                RoutineCondition.Metric("m1", MetricOf.LATEST, MetricTest.IsTrue),
                RoutineCondition.Metric("m2", MetricOf.TODAY, MetricTest.Number(NumericValueFilter.Under(3.0))),
                RoutineCondition.Metric("m3", MetricOf.LATEST, MetricTest.Number(NumericValueFilter.Between(1.0, 2.0))),
                RoutineCondition.Metric("m4", test = MetricTest.Recorded),
                RoutineCondition.Not(RoutineCondition.Session("room-work")),
            )),
            RoutineCondition.Session(null),
            RoutineCondition.Not(RoutineCondition.Ran(null)),
            RoutineCondition.Ran("r-morning"),
            RoutineCondition.ClockHidden(),
        ))
        val r = evening().copy(onlyIf = c)
        val back = Routines.fromJson(Routines.toJson(r))!!
        // the same tree, by what it writes (each node now also remembers what it was read from)
        assertTrue(Conditions.toJson(c).similar(Conditions.toJson(back.onlyIf!!)))
        assertTrue(Conditions.toJson(c).similar(JSONObject(Routines.toJson(back.copy(name = "x"))).getJSONObject("onlyIf")))
        assertEquals(setOf("m1", "m2", "m3", "m4"), Conditions.metricUids(back.onlyIf))
        assertTrue(Conditions.asksSessions(back.onlyIf))
        // taken away: the key goes from the row
        assertFalse(JSONObject(Routines.toJson(back.copy(onlyIf = null))).has("onlyIf"))
        assertNull(Routines.fromJson(Routines.toJson(evening()))!!.onlyIf)
    }

    @Test fun `what a build does not know is kept at every level, and judged unknown`() {
        val json = JSONObject(Routines.toJson(evening()))
        json.put("onlyIf", JSONObject("""
            {"all":[
               {"kind":"days","days":[1,2,3,4,5],"holidays":"skip"},
               {"any":[ {"kind":"family","app":"euweather","say":"raining","fresh":30},
                        {"not":{"kind":"session","room":"any","paused":false},"why":"kept"} ],
                "label":"outdoors"},
               {"kind":"moon","phase":"full"} ],
             "version":2}
        """))
        json.getJSONArray("triggers").put(JSONObject().put("kind", "unlock").put("first", true))
        json.getJSONArray("steps").put(JSONObject().put("id", "s8").put("kind", "run").put("routine", "r2").put("wait", 5))
        val read = Routines.fromJson(json.toString())!!
        val top = read.onlyIf as RoutineCondition.All
        assertTrue(top.of[2] is RoutineCondition.Unknown)
        assertTrue((top.of[1] as RoutineCondition.AnyOf).of[0] is RoutineCondition.Unknown)   // a family leaf: not built, kept
        assertEquals(Tri.UNKNOWN, Conditions.eval(top, facts()))
        assertFalse(Conditions.holds(top, facts()))
        assertTrue(read.more.single() is RoutineTrigger.Unknown)

        // saved by this build after an edit somewhere else in the routine
        val saved = JSONObject(Routines.toJson(read.copy(name = "Evening 2")))
        val all = saved.getJSONObject("onlyIf")
        assertEquals(2, all.getInt("version"))
        assertEquals("skip", all.getJSONArray("all").getJSONObject(0).getString("holidays"))
        val any = all.getJSONArray("all").getJSONObject(1)
        assertEquals("outdoors", any.getString("label"))
        assertEquals("euweather", any.getJSONArray("any").getJSONObject(0).getString("app"))
        assertEquals(30, any.getJSONArray("any").getJSONObject(0).getInt("fresh"))
        assertEquals("kept", any.getJSONArray("any").getJSONObject(1).getString("why"))
        assertEquals(false, any.getJSONArray("any").getJSONObject(1).getJSONObject("not").getBoolean("paused"))
        assertEquals("full", all.getJSONArray("all").getJSONObject(2).getString("phase"))
        assertEquals("unlock", saved.getJSONArray("triggers").getJSONObject(1).getString("kind"))
        assertTrue(saved.getJSONArray("triggers").getJSONObject(1).getBoolean("first"))
        assertEquals(5, saved.getJSONArray("steps").getJSONObject(1).getInt("wait"))

        // and after the person changed one line of it here: the others, and the group's own fields, still stand
        val edited = top.copy(of = top.of.toMutableList().also { it[0] = (it[0] as RoutineCondition.Days).copy(days = setOf(DayOfWeek.SUNDAY)) })
        val again = JSONObject(Routines.toJson(read.copy(onlyIf = edited))).getJSONObject("onlyIf")
        assertEquals("[7]", again.getJSONArray("all").getJSONObject(0).getJSONArray("days").toString())
        assertEquals("skip", again.getJSONArray("all").getJSONObject(0).getString("holidays"))
        assertEquals("full", again.getJSONArray("all").getJSONObject(2).getString("phase"))
        assertEquals(2, again.getInt("version"))
    }

    @Test fun `a broken or half-made node is kept and unknown, never read as always`() {
        assertTrue(Conditions.fromJson(JSONObject("""{"all":"everything"}""")) is RoutineCondition.Unknown)
        assertTrue(Conditions.fromJson(JSONObject("""{"all":[],"any":[]}""")) is RoutineCondition.Unknown)
        assertTrue(Conditions.fromJson(JSONObject("""{"kind":"metric","metric":"m","is":"shiny"}""")) is RoutineCondition.Unknown)
        assertTrue(Conditions.fromJson(JSONObject("""{"kind":"between","from":"9","to":"25:00"}""")) is RoutineCondition.Unknown)
        assertTrue(Conditions.fromJson(JSONObject("""{"not":7}""")) is RoutineCondition.Unknown)
        assertNull(Conditions.fromJson(null))
        // a routine whose "onlyIf" is not an object at all has none
        val odd = JSONObject(Routines.toJson(evening())).put("onlyIf", "later")
        assertNull(Routines.fromJson(odd.toString())!!.onlyIf)
    }

    @Test fun `the editor's tidying - an emptied condition is no condition`() {
        assertNull(Conditions.tidy(RoutineCondition.All(emptyList())))
        assertNull(Conditions.tidy(RoutineCondition.All(listOf(RoutineCondition.AnyOf(emptyList())))))
        val one = RoutineCondition.All(listOf(RoutineCondition.ClockHidden(), RoutineCondition.AnyOf(emptyList())))
        assertEquals(1, Conditions.childrenOf(Conditions.tidy(one)!!).size)
        // a lone line opens as "all of" that line; a deeper tree than the editor builds is not a flat group
        assertTrue(Conditions.asGroup(RoutineCondition.ClockHidden()) is RoutineCondition.All)
        val deep = RoutineCondition.AnyOf(listOf(RoutineCondition.All(listOf(T))))
        assertFalse(Conditions.isFlatGroup(deep))
        assertTrue(Conditions.isFlatGroup(RoutineCondition.AnyOf(listOf(T, RoutineCondition.Not(F)))))
        assertFalse(Conditions.isLine(RoutineCondition.Not(deep)))
    }

    @Test fun `it reads as a sentence`() {
        val names = Conditions.Names(metric = { mapOf("m1" to "Mood", "m2" to "Awake")[it] }, room = { "Work".takeIf { _ -> it == "rw" } }, routine = { "Morning".takeIf { _ -> it == "rm" } })
        val c = RoutineCondition.All(listOf(
            RoutineCondition.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)),
            RoutineCondition.Metric("m1", MetricOf.LATEST, MetricTest.Number(NumericValueFilter.Over(4.0))),
            RoutineCondition.AnyOf(listOf(RoutineCondition.Not(RoutineCondition.Metric("m2", test = MetricTest.IsTrue)), RoutineCondition.Not(RoutineCondition.Session("rw")))),
        ))
        assertEquals("all of: on weekdays; Mood is over 4; any of (Awake isn't yes, no session is running in Work)", Conditions.sentence(c, names))
        assertEquals("Morning hasn't run today", Conditions.sentence(RoutineCondition.All(listOf(RoutineCondition.Not(RoutineCondition.Ran("rm")))), names))
        assertEquals("Mood today is under 3", Conditions.line(RoutineCondition.Metric("m1", MetricOf.TODAY, MetricTest.Number(NumericValueFilter.Under(3.0))), names))
        assertEquals("between 22:00 and 06:00", Conditions.line(RoutineCondition.Between("22:00", "06:00"), names))
        assertEquals("the clock is showing", Conditions.line(RoutineCondition.Not(RoutineCondition.ClockHidden()), names))
        assertEquals("a metric that isn't here was recorded today", Conditions.line(RoutineCondition.Metric("gone"), names))
        assertEquals("not: something this version can't judge", Conditions.line(RoutineCondition.Not(U), names))
    }

    // ── Several triggers ──────────────────────────────────────────────────

    @Test fun `several triggers are stored as a list whose first is still the trigger`() {
        val r = evening().withTriggers(listOf(
            RoutineTrigger.Time(17, 0), RoutineTrigger.Alarm("a1"), RoutineTrigger.Time(7, 30, setOf(DayOfWeek.SATURDAY)),
            RoutineTrigger.Family("eutime", "stop"),
        ))
        val json = JSONObject(Routines.toJson(r))
        assertEquals(4, json.getJSONArray("triggers").length())
        assertEquals(json.getJSONArray("triggers").getJSONObject(0).toString(), json.getJSONObject("trigger").toString())
        val back = Routines.fromJson(json.toString())!!
        assertEquals(listOf("time", "alarm", "time", "family"), back.triggers.map { JSONObject(it.raw!!).getString("kind") })
        assertEquals("17:00 every day · When an alarm is turned off · 07:30 Sat · eutime · stop", Routines.describeTriggers(back) { null })

        // a routine from before the list (only "trigger") reads as that one trigger
        val old = Routines.fromJson("""{"uid":"o","name":"Old","createdAt":1,"trigger":{"kind":"time","at":"06:15"}}""")!!
        assertEquals("06:15", (old.triggers.single() as RoutineTrigger.Time).hhmm)
        assertEquals(1, JSONObject(Routines.toJson(old)).getJSONArray("triggers").length())
    }

    @Test fun `no trigger at all is by hand, and stays so`() {
        val r = evening().withTriggers(emptyList())
        assertTrue(r.trigger is RoutineTrigger.Hand)
        assertTrue(r.triggers.isEmpty())
        val json = JSONObject(Routines.toJson(r))
        assertEquals("hand", json.getJSONObject("trigger").getString("kind"))
        assertEquals(0, json.getJSONArray("triggers").length())
        val back = Routines.fromJson(json.toString())!!
        assertTrue(back.triggers.isEmpty())
        assertEquals("By hand", Routines.describeTriggers(back) { null })
        assertNull(Routines.nextFireAt(back, now, berlin))
        assertTrue(Routines.timeSlots(back, now - 86_400_000L, now, berlin).isEmpty())
        // giving it a trigger again puts that one first
        assertTrue(back.withTriggers(listOf(RoutineTrigger.Hand(), RoutineTrigger.Alarm(null))).trigger is RoutineTrigger.Alarm)
    }

    @Test fun `every time trigger has its slots, and the same minute twice is one slot`() {
        val r = evening().withTriggers(listOf(
            RoutineTrigger.Time(17, 0),
            RoutineTrigger.Alarm(null),
            RoutineTrigger.Time(7, 30),
            RoutineTrigger.Time(17, 0, setOf(DayOfWeek.FRIDAY)),      // the same minute as the first, on Fridays
        ))
        val slots = Routines.timeSlots(r, at(20, 0, 0), at(20, 23, 59), berlin)
        assertEquals(listOf("t@2026-11-20@07:30", "t@2026-11-20@17:00"), slots.map { it.label })
        assertEquals(at(20, 7, 30), Routines.nextFireAt(r, at(20, 0, 0), berlin))
        assertEquals(at(20, 17, 0), Routines.nextFireAt(r, at(20, 7, 30), berlin))
        assertEquals(at(21, 7, 30), Routines.nextFireAt(r, at(20, 17, 0), berlin))
    }

    @Test fun `an alarm or a family firing starts a routine through any of its triggers`() {
        val r = evening().withTriggers(listOf(RoutineTrigger.Time(17, 0), RoutineTrigger.Alarm("a1"), RoutineTrigger.Family("eutime", "stop")))
        assertTrue(Routines.startedByAlarm(r, "a1"))
        assertFalse(Routines.startedByAlarm(r, "a2"))
        assertTrue(Routines.startedByAlarm(r.withTriggers(listOf(RoutineTrigger.Time(17, 0), RoutineTrigger.Alarm(null))), "a2"))
        assertFalse(Routines.startedByAlarm(r.copy(enabled = false), "a1"))
        assertFalse(Routines.startedByAlarm(evening(), "a1"))
        val fire = FamilyTriggers.Fire("eutime", "stop", emptyMap(), now, "stop:1", "Stopwatch stopped")
        assertTrue(Routines.matchesFire(r, fire))
        assertFalse(Routines.matchesFire(r, fire.copy(trigger = "start")))
        assertFalse(Routines.matchesFire(r.copy(enabled = false), fire))
        assertEquals(listOf(FamilyTriggers.Want("stop")), Routines.wantsOf(listOf(r, evening()), "eutime"))
    }

    @Test fun `a cycling text counts its one time trigger's days, calendar days otherwise`() {
        val mwf = RoutineTrigger.Time(17, 0, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY))
        val one = evening().withTriggers(listOf(mwf))                                  // made Mon 2 Nov
        assertEquals(3L, Routines.cycleIndex(one, java.time.LocalDate.of(2026, 11, 9), berlin))
        val two = evening().withTriggers(listOf(mwf, RoutineTrigger.Alarm(null)))
        assertEquals(7L, Routines.cycleIndex(two, java.time.LocalDate.of(2026, 11, 9), berlin))
        assertEquals(7L, Routines.cycleIndex(evening().withTriggers(emptyList()), java.time.LocalDate.of(2026, 11, 9), berlin))
    }

    // ── Run another routine ───────────────────────────────────────────────

    private fun routine(uid: String, vararg runs: String) = Routine(
        uid = uid, name = uid, trigger = RoutineTrigger.Hand(),
        steps = runs.mapIndexed { i, target -> RoutineStep.Run("s$i", target) }, createdAt = 1L,
    )

    @Test fun `the run step round-trips`() {
        val r = routine("a", "b")
        val json = JSONObject(Routines.toJson(r))
        assertEquals("run", json.getJSONArray("steps").getJSONObject(0).getString("kind"))
        assertEquals("b", json.getJSONArray("steps").getJSONObject(0).getString("routine"))
        assertEquals(listOf("b"), Routines.runTargets(Routines.fromJson(json.toString())!!))
        // a run step that names nothing is not one this build can carry out: kept, skipped
        val none = JSONObject(json.toString()).put("steps", JSONArray().put(JSONObject().put("id", "s").put("kind", "run")))
        assertTrue(Routines.fromJson(none.toString())!!.steps.single() is RoutineStep.Unknown)
    }

    @Test fun `the cycle guard - a routine cannot run itself, directly or through others`() {
        val a = routine("a"); val b = routine("b", "c"); val c = routine("c", "d"); val d = routine("d")
        val all = listOf(a, b, c, d)
        assertTrue(Routines.wouldCycle(all, a, "a"))                    // itself
        assertFalse(Routines.wouldCycle(all, a, "b"))                   // a → b → c → d: fine
        assertTrue(Routines.wouldCycle(all, d, "b"))                    // d → b → c → d
        assertTrue(Routines.wouldCycle(all, c, "b"))                    // c → b → c
        assertFalse(Routines.wouldCycle(all, d, "a"))
        // the routine as it stands in the editor counts, not as it was saved
        val dDraft = d.copy(steps = listOf(RoutineStep.Run("s", "a")))
        assertTrue(Routines.wouldCycle(all, dDraft, "b"))
        assertTrue(Routines.wouldCycle(all + routine("e", "d"), dDraft.copy(steps = emptyList()), "b"))
        // a loop that is already there among others (it came by sync) does not hang the question
        val loop = listOf(routine("x", "y"), routine("y", "x"), a)
        assertFalse(Routines.wouldCycle(loop, a, "x"))
        assertEquals(listOf("b"), Routines.callersOf(all, "c").map { it.uid })
        assertTrue(Routines.callersOf(all, "a").isEmpty())
    }

    @Test fun `the engines' own guard - never a routine already running, never deeper than four below the first`() {
        assertTrue(Routines.mayRun(listOf("a"), "b"))
        assertFalse(Routines.mayRun(listOf("a"), "a"))
        assertFalse(Routines.mayRun(listOf("a", "b", "c"), "a"))
        assertTrue(Routines.mayRun(listOf("a", "b", "c", "d"), "e"))    // the fourth below "a"
        assertFalse(Routines.mayRun(listOf("a", "b", "c", "d", "e"), "f"))
        assertEquals(4, Routines.MAX_RUN_DEPTH)
    }

    // ── "Not run today" is said live ──────────────────────────────────────

    @Test fun `not run today is said only for a guarded routine that has not run and whose condition is not met now`() {
        val guarded = evening().copy(onlyIf = F)
        assertEquals("Not run today: condition not met", Routines.notRunNote(guarded, null, holds = false, now = now, zone = berlin))
        assertEquals(Routines.NOT_RUN_NOTE, Routines.notRunNote(guarded, at(19, 17, 0), holds = false, now = now, zone = berlin))
        assertNull(Routines.notRunNote(guarded, at(20, 8, 0), holds = false, now = now, zone = berlin))   // it ran today
        assertNull(Routines.notRunNote(guarded, null, holds = true, now = now, zone = berlin))            // it would run
        assertNull(Routines.notRunNote(guarded, null, holds = null, now = now, zone = berlin))            // not known yet
        assertNull(Routines.notRunNote(evening(), null, holds = false, now = now, zone = berlin))         // no condition
        // "today" is the person's day: at 02:00, a run at 23:00 was today; and another device's run, seen in the record, counts
        assertNull(Routines.notRunNote(guarded, at(20, 23, 0), holds = false, now = at(21, 2, 0), zone = berlin))
        assertEquals(Routines.NOT_RUN_NOTE, Routines.notRunNote(guarded, at(20, 23, 0), holds = false, now = at(21, 2, 0), zone = berlin, dayChangeMinute = 0))
        assertNull(Routines.notRunNote(guarded, null, holds = false, now = now, zone = berlin, ranInRecord = true))
        // the tile's own line: "Ran 23:00" at 02:00 the same night, "Ran yesterday" once the day has turned at 04:00
        assertEquals("Ran 23:00", RoutineRuns.label(at(20, 23, 0), at(21, 2, 0), berlin, dayChangeMinute = 240))
        assertEquals("Ran today", RoutineRuns.label(at(20, 23, 0), at(21, 2, 0), berlin, clock = false, dayChangeMinute = 240))
        assertEquals("Ran yesterday 23:00", RoutineRuns.label(at(20, 23, 0), at(21, 4, 0), berlin, dayChangeMinute = 240))
        assertEquals("Ran yesterday 23:00", RoutineRuns.label(at(20, 23, 0), at(21, 2, 0), berlin, dayChangeMinute = 0))
    }
}
