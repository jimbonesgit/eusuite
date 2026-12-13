package com.eumeter.ui.model

import com.eumeter.ui.data.MetricPeriodInfo
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The goal evaluator's rules of 2026-12-07 (docs/GOAL_LOGIC_SPEC.md §1.5, §1.6).
 *
 * A STATE metric is true for as long as its value stands; an entry is a
 * change point and a day with no entry is not an empty day. An EVENT metric
 * is the opposite: only entries are facts. Each test names the fault it
 * was written against.
 *
 * The week used throughout is Monday 8 to Sunday 14 June 2026, read at
 * Sunday 15:00, in whatever zone the machine is in (no zone changes its
 * clocks in that week).
 */
class GoalExprEvaluatorTest {

    private val zone = ZoneId.systemDefault()
    private val evaluator = GoalExprEvaluator()

    /** A clock time in June 2026, here. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2026, 6, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val now = at(14, 15)
    private val week = GoalPeriod.Rolling(168.0)

    private val event = GoalExprEvaluator.MetricFacts()
    private val state = GoalExprEvaluator.MetricFacts(holds = true)

    /** A yes/no that holds and resets at 04:00 every day, showing No until touched. */
    private val dailyYesNo = GoalExprEvaluator.MetricFacts(
        holds = true,
        period = MetricPeriodInfo("fixed", "04:00", null),
        emptyBool = false,
        dayAnchorMinute = 4 * 60,
    )

    private fun ctx(
        owner: GoalExprEvaluator.MetricFacts = event,
        dayStartMinute: Int = 0,
        weekStart: DayOfWeek = DayOfWeek.MONDAY,
        ownerResetStart: Long = 0L,
        ownerResetByWallClock: Boolean = false,
    ) = GoalExprEvaluator.EvalContext(
        now = now,
        ownerResetStart = ownerResetStart,
        defaultWindowMs = 24L * 3_600_000L,
        ownerResetByWallClock = ownerResetByWallClock,
        owner = owner,
        dayStartMinute = dayStartMinute,
        weekStart = weekStart,
    )

    private fun yes(ts: Long, tz: Int? = null) = PanelEntry(metricId = 1, timestamp = ts, valueBool = true, tzOffsetMin = tz)
    private fun no(ts: Long) = PanelEntry(metricId = 1, timestamp = ts, valueBool = false)
    private fun num(ts: Long, v: Double) = PanelEntry(metricId = 1, timestamp = ts, valueNumeric = v)
    private fun text(ts: Long, v: String) = PanelEntry(metricId = 1, timestamp = ts, valueText = v)

    private fun days(count: Int, target: Boolean = true, period: GoalPeriod? = week, anchor: String? = null) =
        GoalExpr.BoolSubPeriodFrequency(target, count, SubPeriodUnit.Day, subPeriodAnchor = anchor, period = period)

    // ── 1. A state stands ───────────────────────────────────────────────────

    @Test
    fun `a state Yes set on Monday and left alone counts every day since`() {
        val history = listOf(yes(at(8, 10)))
        val r = evaluator.evaluate(days(7), history, ctx(state))
        assertTrue("Monday to Sunday, the Yes stood on each", r.met)
        assertEquals(1f, r.saturation, 0f)
        assertFalse("it stands today too", r.dimState)
    }

    @Test
    fun `the same entry on an event metric is one day`() {
        val r = evaluator.evaluate(days(7), listOf(yes(at(8, 10))), ctx(event))
        assertFalse(r.met)
        assertEquals(1f / 7f, r.saturation, 0.0001f)
    }

    @Test
    fun `a state changed back stops counting from the change`() {
        // Yes on Monday, No on Thursday: Monday, Tuesday, Wednesday were Yes days.
        val history = listOf(yes(at(8, 10)), no(at(11, 9)))
        assertTrue(evaluator.evaluate(days(3), history, ctx(state)).met)
        assertFalse(evaluator.evaluate(days(4), history, ctx(state)).met)
        // and Thursday to Sunday were No days
        assertTrue(evaluator.evaluate(days(4, target = false), history, ctx(state)).met)
    }

    @Test
    fun `a daily reset clears a held Yes, so it does not stand into the next day`() {
        val history = listOf(yes(at(8, 10)))
        assertFalse(evaluator.evaluate(days(2), history, ctx(dailyYesNo)).met)
        assertTrue(evaluator.evaluate(days(1), history, ctx(dailyYesNo)).met)
    }

    @Test
    fun `untouched days of a daily-reset yes-no are No days, but not before the metric was used`() {
        // Yes on Monday: Tuesday to Sunday the reset's No stood (6 days).
        val used = listOf(yes(at(8, 10)))
        assertTrue(evaluator.evaluate(days(6, target = false), used, ctx(dailyYesNo)).met)
        // First used on Friday: only Saturday and Sunday are No days.
        val late = listOf(yes(at(12, 10)))
        val r = evaluator.evaluate(days(3, target = false), late, ctx(dailyYesNo))
        assertFalse(r.met)
        assertEquals(2f / 3f, r.saturation, 0.0001f)
    }

    @Test
    fun `a latest-value sub-goal reads the value standing in each day`() {
        // "Under 80 on at least 5 days": 79 entered on Monday and left alone.
        val expr = GoalExpr.NumSubPeriodFrequency(
            count = 5, subPeriod = SubPeriodUnit.Day, period = week,
            subGoal = GoalExpr.NumLatest(80.0, "under", GoalPeriod.SubPeriod),
        )
        val history = listOf(num(at(8, 10), 79.0))
        assertTrue(evaluator.evaluate(expr, history, ctx(state)).met)
        assertFalse(evaluator.evaluate(expr, history, ctx(event)).met)
        // and a choice that holds
        val mood = GoalExpr.StrSubPeriodFrequency(
            count = 5, subPeriod = SubPeriodUnit.Day, period = week,
            subGoal = GoalExpr.StrLatestIs(listOf("good"), GoalPeriod.SubPeriod),
        )
        assertTrue(evaluator.evaluate(mood, listOf(text(at(8, 10), "good")), ctx(state)).met)
    }

    @Test
    fun `a held value older than the window is still the value in it`() {
        val history = listOf(yes(at(8, 10)))
        val lastDay = GoalExpr.BoolInPeriod(true, GoalPeriod.Rolling(24.0))
        val held = evaluator.evaluate(lastDay, history, ctx(state))
        assertTrue(held.met)
        assertFalse(held.dimState)
        assertFalse(evaluator.evaluate(lastDay, history, ctx(event)).met)
        // a rolling reset lets it run out
        val expires = GoalExprEvaluator.MetricFacts(holds = true, period = MetricPeriodInfo("rolling", null, 24L * 3_600_000L))
        assertFalse(evaluator.evaluate(lastDay, history, ctx(expires)).met)
    }

    @Test
    fun `a check on another metric is judged by that metric's own facts`() {
        val check = GoalExpr.RawCheck(2, days(7))
        val histories = mapOf(2L to listOf(yes(at(8, 10))))
        val told = ctx().copy(metricHistories = histories, metricFacts = mapOf(2L to state))
        val untold = ctx().copy(metricHistories = histories)
        assertTrue(evaluator.evaluate(check, emptyList(), told).met)
        assertFalse("told nothing, it reads events", evaluator.evaluate(check, emptyList(), untold).met)
    }

    // ── 2. The running slice is a slice ─────────────────────────────────────

    @Test
    fun `today's Yes counts today`() {
        val history = listOf(yes(at(14, 9)))
        val r = evaluator.evaluate(days(1, period = GoalPeriod.Rolling(24.0)), history, ctx(event))
        assertTrue("one day in the last day", r.met)
        assertFalse(r.dimState)
    }

    @Test
    fun `seven days in the last week can be met`() {
        val history = (8..14).map { yes(at(it, 9)) }
        val r = evaluator.evaluate(days(7), history, ctx(event))
        assertTrue(r.met)
        assertEquals(1f, r.saturation, 0f)
    }

    @Test
    fun `the leading partial slice is still left out`() {
        // The window began on Sunday 7 at 15:00; an entry that evening is in no slice.
        val history = listOf(yes(at(7, 20)))
        assertEquals(0f, evaluator.evaluate(days(1), history, ctx(event)).saturation, 0f)
    }

    @Test
    fun `met but not yet today is dim, and today's entry lifts it`() {
        val earlier = listOf(yes(at(9, 9)), yes(at(10, 9)), yes(at(11, 9)))
        val before = evaluator.evaluate(days(3), earlier, ctx(event))
        assertTrue(before.met)
        assertTrue("three days done, today not yet", before.dimState)
        val after = evaluator.evaluate(days(3), earlier + yes(at(14, 9)), ctx(event))
        assertTrue(after.met)
        assertFalse(after.dimState)
    }

    // ── 3. The record's day and week ────────────────────────────────────────

    @Test
    fun `an 01-30 entry belongs to the previous day under a 04-00 day change`() {
        // Friday 10:00 and Saturday 01:30: two calendar days, one day of the record.
        val history = listOf(yes(at(12, 10)), yes(at(13, 1, 30)))
        assertTrue("midnight days, as a caller that says nothing gets", evaluator.evaluate(days(2), history, ctx()).met)
        val byRecord = evaluator.evaluate(days(2), history, ctx(dayStartMinute = 4 * 60))
        assertFalse(byRecord.met)
        assertEquals(0.5f, byRecord.saturation, 0f)
        // the owning metric's own reset time comes before the record's
        val byMetric = GoalExprEvaluator.MetricFacts(dayAnchorMinute = 4 * 60)
        assertFalse(evaluator.evaluate(days(2), history, ctx(byMetric)).met)
        // and the atom's own anchor before both
        assertFalse(evaluator.evaluate(days(2, anchor = "04:00"), history, ctx()).met)
        assertTrue(evaluator.evaluate(days(2, anchor = "00:00"), history, ctx(dayStartMinute = 4 * 60)).met)
    }

    @Test
    fun `weeks begin on the record's week-start day`() {
        // Saturday 6 and Sunday 7 June: one Monday week, two Sunday weeks.
        val history = listOf(yes(at(6, 10)), yes(at(7, 10)))
        val weeks = GoalExpr.BoolSubPeriodFrequency(true, 2, SubPeriodUnit.Week, period = GoalPeriod.Rolling(21 * 24.0))
        assertFalse(evaluator.evaluate(weeks, history, ctx()).met)
        assertTrue(evaluator.evaluate(weeks, history, ctx(weekStart = DayOfWeek.SUNDAY)).met)
        // the atom's own anchor names the weekday
        assertTrue(evaluator.evaluate(weeks.copy(subPeriodAnchor = "SUN 00:00"), history, ctx()).met)
    }

    // ── 4. What the tile shows in an untouched period ───────────────────────

    @Test
    fun `a No goal on a daily-reset yes-no is met in an untouched period`() {
        val history = listOf(yes(at(13, 10)))   // yesterday's Yes; nothing since the 04:00 reset
        val c = ctx(dailyYesNo, ownerResetStart = at(14, 4), ownerResetByWallClock = true)
        val r = evaluator.evaluate(GoalExpr.BoolInPeriod(false, GoalPeriod.Reset), history, c)
        assertTrue("the tile shows No", r.met)
        assertFalse(r.dimState)
        assertFalse(evaluator.evaluate(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), history, c).met)
    }

    @Test
    fun `nothing is made up where the tile shows nothing`() {
        val history = listOf(yes(at(13, 10)))
        val noValue = dailyYesNo.copy(emptyBool = null)
        val c = ctx(noValue, ownerResetStart = at(14, 4), ownerResetByWallClock = true)
        assertFalse(evaluator.evaluate(GoalExpr.BoolInPeriod(false, GoalPeriod.Reset), history, c).met)
        assertFalse(evaluator.evaluate(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), history, c).met)
    }

    @Test
    fun `the engine tells the goal what the tile shows`() {
        fun cfg(goal: JSONObject.() -> Unit) = JSONObject()
            .put("resetMode", "fixed").put("periodResetAnchor", "04:00").put("entryBehavior", "until-changed")
            .apply(goal).toString()
        fun judged(config: String, type: PanelInputType, entries: List<PanelEntry>): PanelWithContent {
            val m = PanelMetric(id = 1, name = "m", inputType = type, config = config)
            val p = PanelWithContent(panel = PanelBox(id = 1, gridCol = 0, gridRow = 0, displayConfig = "{}"), metrics = listOf(m))
            return enrichPanels(listOf(p), entries, now, publishChoices = false).first()
        }
        val yesterday = listOf(yes(at(13, 10)))

        // a built goal
        val built = judged(cfg { put("goalExpr", GoalExpr.BoolInPeriod(false, GoalPeriod.Reset).toJson()) }, PanelInputType.BOOLEAN, yesterday)
        assertEquals("the tile shows No", false, built.latestEntries[1L]?.valueBool)
        assertEquals(true, built.metricSatisfied[1L])
        assertEquals(1f, built.metricSaturation[1L] ?: -1f, 0f)

        // the simple goal
        val simple = judged(cfg { put("goalValue", false) }, PanelInputType.BOOLEAN, yesterday)
        assertEquals(true, simple.metricSatisfied[1L])
        assertEquals(false, judged(cfg { put("goalValue", true) }, PanelInputType.BOOLEAN, yesterday).metricSatisfied[1L])

        // a number that resets shows nothing, and its goal has no value to meet
        val number = judged(
            cfg { put("accumulate", false); put("goalExpr", GoalExpr.NumLatest(100.0, "under", GoalPeriod.Reset).toJson()) },
            PanelInputType.NUMERIC, listOf(num(at(13, 10), 5.0)),
        )
        assertEquals(false, number.metricSatisfied[1L])
    }

    // ── 5. A window that ends now ───────────────────────────────────────────

    @Test
    fun `an entry whose wall clock is ahead of now is inside a window ending now`() {
        // Logged an hour ago, eight zones to the east: its own clock says 22:00, here it is 15:00.
        val here = zone.rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds / 60
        val history = listOf(yes(now - 3_600_000L, tz = here + 8 * 60))
        val c = ctx(ownerResetStart = at(14, 4), ownerResetByWallClock = true)
        assertTrue(evaluator.evaluate(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), history, c).met)
        assertTrue(evaluator.evaluate(GoalExpr.BoolInPeriod(true, GoalPeriod.Fixed("04:00")), history, c).met)
        assertTrue("and in today's slice", evaluator.evaluate(days(1, period = GoalPeriod.Rolling(24.0)), history, c).met)
        // an entry that has not happened yet is still outside
        assertFalse(evaluator.evaluate(GoalExpr.BoolInPeriod(true, GoalPeriod.Reset), listOf(yes(now + 60_000L)), c).met)
    }

    // ── 6. Values that do not add ───────────────────────────────────────────

    @Test
    fun `a total on a value that holds is the value standing, not the sum`() {
        val history = listOf(num(at(14, 8), 80.0), num(at(14, 9), 80.0))
        val total = GoalExpr.NumSum(100.0, GoalPeriod.Rolling(24.0))
        val held = evaluator.evaluate(total, history, ctx(state))
        assertFalse("80, not 160", held.met)
        assertEquals(0.8f, held.saturation, 0.0001f)
        assertTrue("an event metric still adds", evaluator.evaluate(total, history, ctx(event)).met)
    }

    @Test
    fun `the simple total goal on a value that holds reads the latest value`() {
        fun judged(accumulate: Boolean): Boolean? {
            val config = JSONObject().put("resetMode", "none").put("accumulate", accumulate)
                .put("goalValue", 100.0).put("goalDirection", "over").put("goalCheckMode", "total").toString()
            val m = PanelMetric(id = 1, name = "m", inputType = PanelInputType.NUMERIC, config = config)
            val p = PanelWithContent(panel = PanelBox(id = 1, gridCol = 0, gridRow = 0, displayConfig = "{}"), metrics = listOf(m))
            val entries = listOf(num(at(14, 8), 80.0), num(at(14, 9), 80.0))
            return enrichPanels(listOf(p), entries, now, publishChoices = false).first().metricSatisfied[1L]
        }
        assertEquals(false, judged(accumulate = false))
        assertEquals(true, judged(accumulate = true))
    }

    @Test
    fun `an average of a value that holds weighs each value by how long it stood`() {
        // 10 since Saturday morning, 20 from Sunday 09:00: in the last 24 h, 10 stood 18 h and 20 stood 6 h.
        val history = listOf(num(at(13, 9), 10.0), num(at(14, 9), 20.0))
        val under13 = GoalExpr.NumAverage(13.0, "under", GoalPeriod.Rolling(24.0))
        assertTrue("12.5 by time", evaluator.evaluate(under13, history, ctx(state)).met)
        assertFalse("20 as the one entry in the window", evaluator.evaluate(under13, history, ctx(event)).met)
    }

    // ── The simple "in at least N periods" goal ─────────────────────────────

    @Test
    fun `the simple frequency goal counts an untouched period by what its reset left`() {
        fun judged(target: Boolean, required: Int): Boolean? {
            val config = JSONObject()
                .put("resetMode", "fixed").put("periodResetAnchor", "04:00").put("entryBehavior", "until-changed")
                .put("goalPeriodMode", "rolling").put("goalPeriodHours", 72.0)
                .put("goalFrequencyCount", required).put("goalFrequencyTarget", target).toString()
            val m = PanelMetric(id = 1, name = "m", inputType = PanelInputType.BOOLEAN, config = config)
            val p = PanelWithContent(panel = PanelBox(id = 1, gridCol = 0, gridRow = 0, displayConfig = "{}"), metrics = listOf(m))
            // Yes on Friday; the resets of Saturday and Sunday each left No, and nobody touched it since.
            val entries = listOf(
                yes(at(12, 10)),
                PanelEntry(metricId = 1, timestamp = at(13, 4), valueBool = false, isReset = true),
                PanelEntry(metricId = 1, timestamp = at(14, 4), valueBool = false, isReset = true),
            )
            return enrichPanels(listOf(p), entries, now, publishChoices = false).first().metricSatisfied[1L]
        }
        assertEquals("Saturday and Sunday stood at No", true, judged(target = false, required = 2))
        assertEquals(true, judged(target = true, required = 1))
        assertEquals(false, judged(target = true, required = 2))
    }
}
