package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The entries behind each figure of a metric's data page add up to, or are,
 * the figure: for every view kind, the figure is worked out here as the view
 * works it out (the same public functions), and again from nothing but the
 * rows [dataBehind] hands back. Invented entries only.
 */
class DataBehindTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    /** Noon, local, on a Monday. */
    private val t0 = Calendar.getInstance().apply { clear(); set(2026, Calendar.NOVEMBER, 2, 12, 0) }.timeInMillis
    private var nextId = 1L

    private fun entry(ts: Long, num: Double? = null, bool: Boolean? = null, text: String? = null, int: Long? = null, note: String? = null) =
        PanelEntry(id = nextId++, metricId = 1, timestamp = ts, valueNumeric = num, valueInt = int, valueBool = bool, valueText = text, note = note)

    private fun ask(kind: FigureKind, input: DataBehindInput, bucketStart: Long = 0, value: String = "", d: Int = 0, h: Int = 0, index: Int = 0) =
        dataBehind(DataFigure(kind, bucketStart, value, d, h, index), input)

    private fun nums(b: DataBehind) = b.rows.map { numberOf(it.entry)!! }
    private fun newestFirst(b: DataBehind) = b.groups.all { g -> g.rows.zipWithNext().all { (x, y) -> x.entry.timestamp >= y.entry.timestamp } }

    // ── Event numbers, each entry ───────────────────────────────────────────

    /** Fourteen amounts over five days, handed over newest first as both hosts do, with a reset among them. */
    private val amounts = (0 until 14).map { i -> entry(t0 + (i / 3) * day + (i % 3) * hour, num = (i % 5 + 1).toDouble()) }
    private val event = DataBehindInput(DataView.EVENT_RAW,
        (amounts + PanelEntry(id = 999, metricId = 1, timestamp = t0 + hour / 2, valueNumeric = 100.0, isReset = true)).reversed())

    @Test fun `an event's total, entries and average are every numbered entry, and a reset is none of them`() {
        val values = numericSeries(event.entries).map { it.second }
        val total = ask(FigureKind.EVENT_TOTAL, event)
        assertEquals(values.sum(), total.figure!!, 1e-9)
        assertEquals(values.sum(), nums(total).sum(), 1e-9)
        assertEquals(14, ask(FigureKind.EVENT_ENTRIES, event).rows.size)
        val avg = ask(FigureKind.EVENT_AVG, event)
        assertEquals(values.average(), avg.figure!!, 1e-9)
        assertEquals(values.average(), nums(avg).average(), 1e-9)
        assertTrue(newestFirst(total))
        assertTrue(total.tally.startsWith("14 entries · total "))
    }

    @Test fun `largest opens every entry that is the largest and nothing else`() {
        val largest = ask(FigureKind.EVENT_LARGEST, event)
        assertEquals(5.0, largest.figure!!, 0.0)
        assertTrue(nums(largest).all { it == 5.0 })
        assertEquals(amounts.count { it.valueNumeric == 5.0 }, largest.rows.size)
    }

    @Test fun `the running total's rows are the points the chart draws, and the clipped start is carried in`() {
        val run = ask(FigureKind.EVENT_RUNNING, event)
        val drawn = cumulative(numericSeries(event.entries).map { it.second }).takeLast(RUNNING_TOTAL_POINTS)
        assertEquals(drawn.reversed(), run.rows.map { it.running!! })
        // A long history: the chart keeps the last 120 points, and so do the rows.
        val many = DataBehindInput(DataView.EVENT_RAW, (0 until 150).map { entry(t0 + it * hour, num = 1.0) })
        val clipped = ask(FigureKind.EVENT_RUNNING, many)
        assertEquals(RUNNING_TOTAL_POINTS, clipped.rows.size)
        assertEquals(150.0, clipped.rows.first().running!!, 0.0)
        assertEquals(31.0, clipped.rows.last().running!!, 0.0)
        assertTrue(clipped.how.contains("newest 120"))
    }

    @Test fun `a week square opens the entries the week drawing put in it, and the squares together are every entry`() {
        val logged = numericEntries(event.entries)
        val grid = com.eumeter.look.EuWeekHoursData.of(logged.map { it.timestamp to numberOf(it)!! }) { i -> logged[i].tzOffsetMin }
        var seen = 0
        for (d in 0 until 7) for (h in 0 until 24) {
            val b = ask(FigureKind.EVENT_WEEK_HOUR, event, d = d, h = h)
            assertEquals("square $d/$h", grid[d][h], nums(b).sum(), 1e-9)
            seen += b.rows.size
        }
        assertEquals(logged.size, seen)
        // Noon on the Monday: the first day's first entry.
        assertEquals("Mondays, 12:00 to 13:00", ask(FigureKind.EVENT_WEEK_HOUR, event, d = 0, h = 12).title)
    }

    // ── A number that holds until changed ───────────────────────────────────

    private val now = t0 + 10 * day
    /** 80 for a week, 79 for a day, 80 again since. */
    private val weights = DataBehindInput(DataView.NUMERIC_RAW,
        listOf(entry(t0 + 8 * day, num = 80.0), entry(t0 + 7 * day, num = 79.0), entry(t0, num = 80.0)),
        goal = GoalInfo("≥ 80", threshold = 80.0, over = true), now = now)

    @Test fun `the average over time is each entry's value weighted by how long it held`() {
        val pairs = numericSeries(weights.entries)
        val w = timeWeights(pairs, now)
        val view = w.entries.sumOf { (v, ms) -> v * ms.toDouble() } / w.values.sum()
        val b = ask(FigureKind.NUM_AVG_OVER_TIME, weights)
        assertEquals(view, b.figure!!, 1e-9)
        assertEquals(view, b.rows.sumOf { numberOf(it.entry)!! * it.heldMs!! } / b.rows.sumOf { it.heldMs!! }, 1e-9)
        assertEquals(listOf(2 * day, day, 7 * day), b.rows.map { it.heldMs })
        assertEquals(listOf(true, false, false), b.rows.map { it.stillHolds })
        assertEquals(10 * day, b.rows.sumOf { it.heldMs!! })
    }

    @Test fun `latest, min and max open the entries that are that value`() {
        assertEquals(t0 + 8 * day, ask(FigureKind.NUM_LATEST, weights).rows.single().entry.timestamp)
        assertEquals(listOf(79.0), nums(ask(FigureKind.NUM_MIN, weights)))
        assertEquals(listOf(80.0, 80.0), nums(ask(FigureKind.NUM_MAX, weights)))
    }

    @Test fun `time at goal is the time the value stood there, not a count of entries`() {
        val b = ask(FigureKind.NUM_MET, weights)
        // 80 for a week and for the last two days, 79 for one day: nine days of ten at the goal
        assertEquals(90.0, b.figure!!, 1e-9)
        assertEquals(listOf(true, false, true), b.rows.map { it.met })
        assertEquals(9 * day, b.rows.filter { it.met == true }.sumOf { it.heldMs!! })
        assertEquals("Time at goal", b.title)
    }

    @Test fun `a held yes-no by day - a day with no entry lists the answer that stood in it`() {
        val input = DataBehindInput(DataView.BOOLEAN_STATE_BUCKETS,
            listOf(entry(t0 + 2 * day, bool = false), entry(t0, bool = true)), grouping = DataGrouping.DAY, now = t0 + 6 * day)
        val buckets = buildBuckets(input.entries, DataGrouping.DAY, now = input.now)
        assertEquals(7, buckets.size)
        val periods = ask(FigureKind.BUCKET_PERIODS, input)
        assertEquals(7, periods.groups.size)
        assertTrue("no period is without the answer that stood in it", periods.groups.all { it.rows.isNotEmpty() })
        // the fourth day: nothing logged, the no of the day before stood all day
        val quiet = ask(FigureKind.BUCKET_BAR, input, bucketStart = buckets[3].startMs)
        assertEquals(0.0, quiet.figure!!, 0.0)
        assertEquals(false, quiet.rows.single().entry.valueBool)
        assertEquals(day, quiet.rows.single().heldMs)
        assertTrue(quiet.rows.single().extra!!.contains("logged before"))
        assertEquals(4.0, ask(FigureKind.BUCKET_HIGHEST, input).figure!!, 0.0)   // all no: days 4 to 7
        assertEquals(2.0, ask(FigureKind.BUCKET_MET, input).figure!!, 0.0)       // all yes: the first (from its first entry) and second days
        // yes from noon on the first day to noon on the third: two days of six
        assertEquals(100.0 / 3, ask(FigureKind.BUCKET_TOTAL, input).figure!!, 1e-9)
    }

    @Test fun `the line's rows are the last 90 entries it draws`() {
        val many = DataBehindInput(DataView.NUMERIC_RAW, (0 until 100).map { entry(t0 + it * hour, num = it.toDouble()) }, now = now)
        val b = ask(FigureKind.NUM_SERIES, many)
        assertEquals(numericSeries(many.entries).map { it.second }.takeLast(SERIES_POINTS).reversed(), nums(b))
    }

    // ── By period ───────────────────────────────────────────────────────────

    private fun byDay(view: DataView, entries: List<PanelEntry>, agg: DataAgg = DataAgg.SUM, goal: GoalInfo? = null) =
        DataBehindInput(view, entries.reversed(), grouping = DataGrouping.DAY, agg = agg, goal = goal, now = entries.maxOf { it.timestamp })

    @Test fun `a bar's rows give the bar under every aggregation, and last means the newest`() {
        for (agg in DataAgg.entries) {
            val input = byDay(DataView.NUMERIC_BUCKETS, amounts, agg)
            val buckets = buildBuckets(input.entries, DataGrouping.DAY, now = input.now)
            assertEquals(5, buckets.size)
            for (bucket in buckets) {
                val b = ask(FigureKind.BUCKET_BAR, input, bucketStart = bucket.startMs)
                val oldestFirst = nums(b).reversed()
                val fromRows = when (agg) {
                    DataAgg.SUM -> oldestFirst.sum(); DataAgg.AVG -> oldestFirst.average(); DataAgg.LAST -> oldestFirst.last()
                    DataAgg.MIN -> oldestFirst.min(); DataAgg.MAX -> oldestFirst.max()
                }
                assertEquals("$agg ${bucket.label}", aggregate(bucket, agg)!!, fromRows, 1e-9)
                assertEquals(aggregate(bucket, agg)!!, b.figure!!, 1e-9)
                assertEquals(bucket.count, b.rows.size)
            }
        }
        // The hosts hand entries over newest first; "last" is still the period's newest entry.
        val first = buildBuckets(amounts.reversed(), DataGrouping.DAY).first()
        assertEquals(3.0, aggregate(first, DataAgg.LAST)!!, 0.0)
    }

    @Test fun `periods, per period, highest and met goal are the periods' own figures`() {
        val goal = GoalInfo("≥ 6", threshold = 6.0, over = true)
        val input = byDay(DataView.NUMERIC_BUCKETS, amounts, DataAgg.SUM, goal)
        val sums = buildBuckets(input.entries, DataGrouping.DAY, now = input.now).map { aggregate(it, DataAgg.SUM)!! }
        val periods = ask(FigureKind.BUCKET_PERIODS, input)
        assertEquals(sums.size, periods.groups.size)
        assertEquals(amounts.size, periods.rows.size)
        // Newest period first, and each group's rows add up to its own figure.
        assertEquals(sums.reversed(), periods.groups.map { it.value })
        for (g in periods.groups) assertEquals(g.value!!, g.rows.sumOf { numberOf(it.entry)!! }, 1e-9)
        // the average is over the finished periods: the fifth day is still running (2026-12-08, second pass)
        val per = ask(FigureKind.BUCKET_PER_PERIOD, input)
        assertEquals(sums.dropLast(1).average(), per.figure!!, 1e-9)
        assertEquals(sums.dropLast(1).average(), per.groups.map { it.value!! }.average(), 1e-9)
        val highest = ask(FigureKind.BUCKET_HIGHEST, input)
        assertEquals(sums.max(), highest.figure!!, 0.0)
        assertTrue(highest.groups.isNotEmpty() && highest.groups.all { it.value == sums.max() })
        val met = ask(FigureKind.BUCKET_MET, input)
        assertEquals(sums.count { it >= 6.0 }, met.groups.count { it.met == true })
        assertEquals(sums.count { it >= 6.0 }.toDouble(), met.figure!!, 0.0)
        assertEquals(sums.size, met.groups.size)
    }

    @Test fun `yes per period - the bar is the yes entries, the total lists only them`() {
        val answers = (0 until 9).map { i -> entry(t0 + (i / 3) * day + (i % 3) * hour, bool = i % 3 != 0 && i < 6) }
        val input = byDay(DataView.BOOLEAN_BUCKETS, answers)
        val buckets = buildBuckets(input.entries, DataGrouping.DAY, now = input.now)
        assertEquals(listOf(2, 2, 0), buckets.map { it.yesCount })
        val total = ask(FigureKind.BUCKET_TOTAL, input)
        assertEquals(4.0, total.figure!!, 0.0)
        assertEquals(4, total.rows.size)
        assertTrue(total.rows.all { it.entry.valueBool == true })
        val bar = ask(FigureKind.BUCKET_BAR, input, bucketStart = buckets.first().startMs)
        assertEquals(2.0, bar.figure!!, 0.0)
        assertEquals(2, bar.rows.count { it.entry.valueBool == true })
        assertEquals(3, bar.rows.size)
        // No goal: the third figure is "periods with a yes".
        val withYes = ask(FigureKind.BUCKET_MET, input)
        assertEquals("Periods with a yes", withYes.title)
        assertEquals(2.0, withYes.figure!!, 0.0)
        // the third day is still running and has no yes yet: it is not counted as a day without one (2026-12-08, second pass)
        assertEquals(listOf("has a yes", "has a yes"), withYes.groups.map { it.mark })
        // With a goal of 3 a period, none meets it.
        val goal = ask(FigureKind.BUCKET_MET, input.copy(goal = GoalInfo("3 per period", countTarget = 3)))
        assertEquals(0, goal.groups.count { it.met == true })
        assertEquals(3.0, ask(FigureKind.BUCKET_PERIODS, input).figure!!, 0.0)
    }

    @Test fun `entries per period - the bar is the period's entries`() {
        val words = (0 until 7).map { i -> entry(t0 + (i / 4) * day + (i % 4) * hour, text = "w$i") }
        val input = byDay(DataView.COUNT_BUCKETS, words, goal = GoalInfo("4 per period", countTarget = 4))
        val buckets = buildBuckets(input.entries, DataGrouping.DAY, now = input.now)
        assertEquals(listOf(4, 3), buckets.map { it.count })
        assertEquals(7, ask(FigureKind.BUCKET_TOTAL, input).rows.size)
        assertEquals(7.0, ask(FigureKind.BUCKET_TOTAL, input).figure!!, 0.0)
        val bar = ask(FigureKind.BUCKET_BAR, input, bucketStart = buckets.last().startMs)
        assertEquals(3, bar.rows.size)
        assertEquals(3.0, bar.figure!!, 0.0)
        // the second day is still running, one short of its four: not a miss yet, and not counted (2026-12-08, second pass)
        assertEquals(listOf(true), ask(FigureKind.BUCKET_MET, input).groups.map { it.met })
    }

    // ── Yes/no that holds ───────────────────────────────────────────────────

    /** Yes for 3 days, no for 1, yes (said twice) for the remaining 6. */
    private val state = DataBehindInput(DataView.BOOLEAN_STATE_RAW, listOf(
        entry(t0, bool = true), entry(t0 + 3 * day, bool = false), entry(t0 + 4 * day, bool = true), entry(t0 + 9 * day, bool = true),
    ).reversed(), now = now)

    @Test fun `time yes and time no are the held times of their entries, and together the whole time`() {
        val w = timeWeights(booleanSeries(state.entries), now)
        val yes = ask(FigureKind.STATE_TIME_YES, state)
        val no = ask(FigureKind.STATE_TIME_NO, state)
        assertEquals(w[true], yes.rows.sumOf { it.heldMs!! })
        assertEquals(w[false], no.rows.sumOf { it.heldMs!! })
        assertEquals(90.0, yes.figure!!, 1e-9)
        assertEquals(10.0, no.figure!!, 1e-9)
        assertEquals(10 * day, (yes.rows + no.rows).sumOf { it.heldMs!! })
        assertEquals(4, ask(FigureKind.STATE_ALL, state).rows.size)
    }

    @Test fun `switches are the entries that changed the answer, and the current state runs from the last change`() {
        val switches = ask(FigureKind.STATE_SWITCHES, state)
        val view = booleanSeries(state.entries).zipWithNext().count { (a, b) -> a.second != b.second }
        assertEquals(view, switches.rows.size)
        assertEquals(listOf(t0 + 4 * day, t0 + 3 * day), switches.rows.map { it.entry.timestamp })
        // "yes for" counts from when the answer last CHANGED (day 4), not from the entry that repeated it (day 9):
        // both entries of the run are behind it, newest first, and the figure is the run's whole length.
        val current = ask(FigureKind.STATE_CURRENT, state)
        assertEquals(listOf(t0 + 9 * day, t0 + 4 * day), current.rows.map { it.entry.timestamp })
        assertEquals((now - (t0 + 4 * day)).toDouble(), current.figure!!, 0.0)
        assertEquals(current.figure!!.toLong(), current.rows.sumOf { it.heldMs!! })
        assertEquals("Yes for", current.title)
        assertTrue(current.how.contains("repeated the same answer"))
        // the view's chip reads the same start
        val series = booleanSeries(state.entries)
        assertEquals(t0 + 4 * day, series[standingSince(series) { it.second }!!].first)
        // The second stretch of the band is the no.
        val stretch = ask(FigureKind.STATE_STRETCH, state, index = 1)
        assertEquals(false, stretch.rows.single().entry.valueBool)
        assertEquals(day, stretch.rows.single().heldMs)
    }

    @Test fun `the standing answer began at its last change, whatever repeats follow`() {
        assertEquals(null, standingSince(emptyList<Boolean>()) { it })
        assertEquals(0, standingSince(listOf(true)) { it })
        assertEquals(0, standingSince(listOf(true, true, true)) { it })
        assertEquals(2, standingSince(listOf(true, false, true)) { it })
        assertEquals(1, standingSince(listOf(true, false, false, false)) { it })
        // one entry, never repeated: the count is from that entry, as it always was
        val once = DataBehindInput(DataView.BOOLEAN_STATE_RAW, listOf(entry(t0, bool = true), entry(t0 + day, bool = false)), now = now)
        val current = ask(FigureKind.STATE_CURRENT, once)
        assertEquals(t0 + day, current.rows.single().entry.timestamp)
        assertEquals((now - (t0 + day)).toDouble(), current.figure!!, 0.0)
        assertEquals("No for", current.title)
    }

    // ── Yes/no where each answer is an event ────────────────────────────────

    @Test fun `yes, no, rate and run are counts of the answers`() {
        val answers = listOf(true, false, true, true, false, true, true, true).mapIndexed { i, b -> entry(t0 + i * hour, bool = b) }
        val input = DataBehindInput(DataView.BOOLEAN_RAW, answers.reversed())
        assertEquals(6, ask(FigureKind.BOOL_YES, input).rows.size)
        assertEquals(2, ask(FigureKind.BOOL_NO, input).rows.size)
        val rate = ask(FigureKind.BOOL_RATE, input)
        assertEquals(75.0, rate.figure!!, 1e-9)
        assertEquals(75.0, rate.rows.count { it.entry.valueBool == true } * 100.0 / rate.rows.size, 1e-9)
        val run = ask(FigureKind.BOOL_RUN, input)
        assertEquals(3, run.rows.size)
        assertTrue(run.rows.all { it.entry.valueBool == true })
        assertEquals(answers.last().timestamp, run.rows.first().entry.timestamp)
        assertEquals(8, ask(FigureKind.BOOL_RECENT, input).rows.size)
    }

    // ── Text that holds, text as events ─────────────────────────────────────

    @Test fun `a value's share of time is the held time of its entries`() {
        val moods = listOf(entry(t0, text = "good"), entry(t0 + 6 * day, text = "low"), entry(t0 + 8 * day, text = "good"))
        val input = DataBehindInput(DataView.VALUE_TIME_SHARES, moods.reversed(), now = now)
        val w = timeWeights(textSeries(input.entries), now)
        for ((value, ms) in w) {
            val b = ask(FigureKind.SHARE_VALUE, input, value = value)
            assertEquals(ms, b.rows.sumOf { it.heldMs!! })
            assertEquals(ms.toDouble(), b.figure!!, 0.0)
            assertTrue(b.rows.all { it.entry.valueText == value })
        }
        assertEquals(8 * day, w["good"])
        assertEquals(10 * day, ask(FigureKind.SHARE_ALL, input).rows.sumOf { it.heldMs!! })
    }

    @Test fun `a value's frequency is its entries, and more values are the ones the list leaves out`() {
        val names = (0 until 10).flatMap { v -> (0..v).map { v } }.mapIndexed { i, v -> entry(t0 + i * hour, text = "v$v") }
        val input = DataBehindInput(DataView.VALUE_FREQUENCIES, names.reversed())
        val counts = valueFrequencies(input.entries)
        for ((value, n) in counts) assertEquals(n, ask(FigureKind.FREQ_VALUE, input, value = value).rows.size)
        val more = ask(FigureKind.FREQ_MORE, input)
        assertEquals((counts.size - TOP_VALUES).toDouble(), more.figure!!, 0.0)
        assertEquals(counts.drop(TOP_VALUES).map { it.first }, more.groups.map { it.label })
        assertEquals(counts.drop(TOP_VALUES).sumOf { it.second }, more.rows.size)
    }

    // ── Alarm ───────────────────────────────────────────────────────────────

    @Test fun `an alarm's figures are its rings - answered, missed, response, and ring plus response`() {
        val rings = listOf(
            entry(t0, int = 30), entry(t0 + day, text = "missed"), entry(t0 + 2 * day, int = 90),
            entry(t0 + 3 * day, text = "off"), entry(t0 + 4 * day, text = "missed"),
        )
        val input = DataBehindInput(DataView.ALARM, rings.reversed())
        val s = alarmStatsOf(input.entries)
        assertEquals(s.rings, ask(FigureKind.ALARM_RINGS, input).rows.size)
        assertEquals(s.answered, ask(FigureKind.ALARM_ANSWERED, input).rows.size)
        assertEquals(s.missed, ask(FigureKind.ALARM_MISSED, input).rows.size)
        assertEquals(s.rings, ask(FigureKind.ALARM_ANSWERED, input).rows.size + ask(FigureKind.ALARM_MISSED, input).rows.size)
        val response = ask(FigureKind.ALARM_RESPONSE, input)
        assertEquals(s.latencies.average().toLong().toDouble(), response.figure!!, 0.0)
        assertEquals(s.latencies.sorted(), response.rows.map { ringLatencySecs(it.entry)!! }.sorted())
        val off = ask(FigureKind.ALARM_TYPICAL_OFF, input)
        assertEquals(s.typicalOffMinuteOfDay!!.toDouble(), off.figure!!, 0.0)
        assertEquals(listOf(t0 + 2 * day + 90_000, t0 + 30_000), off.rows.map { it.offAtMs })
        // 12:00:30 and 12:01:30: the average minute of the day.
        val minutes = off.rows.map { r -> Calendar.getInstance().apply { timeInMillis = r.offAtMs!! }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) } }
        assertEquals(s.typicalOffMinuteOfDay, minutes.average().toInt())
    }

    // ── As text, and when there is nothing ──────────────────────────────────

    @Test fun `the copied text carries the title, the sentence, the tally and a line for each entry`() {
        val input = DataBehindInput(DataView.NUMERIC_RAW, listOf(entry(t0, num = 3.0, note = "after a walk")), now = t0 + hour)
        val text = ask(FigureKind.NUM_AVG_OVER_TIME, input).asText(duration = false, alarm = false) { "then" }
        assertEquals(4, text.lines().size)
        assertEquals("Average over time", text.lines().first())
        assertEquals("then\t3\theld 1h 0m so far\tafter a walk", text.lines().last())
    }

    @Test fun `every figure answers for a history with nothing in it`() {
        for (view in DataView.entries) for (kind in FigureKind.entries) {
            val b = dataBehind(DataFigure(kind), DataBehindInput(view, emptyList(), grouping = DataGrouping.DAY))
            assertTrue("$view $kind", b.rows.isEmpty())
        }
    }

    @Test fun `an entry's value is written as the page writes it`() {
        assertEquals("1m 30s", entryValueText(entry(t0, num = 90.0), duration = true, alarm = false))
        assertEquals("off after 45s", entryValueText(entry(t0, int = 45), duration = true, alarm = true))
        assertEquals("missed", entryValueText(entry(t0, text = "missed"), duration = true, alarm = true))
        assertEquals("yes", entryValueText(entry(t0, bool = true), duration = false, alarm = false))
        assertEquals("2.50", entryValueText(entry(t0, num = 2.5), duration = false, alarm = false))
    }
}
