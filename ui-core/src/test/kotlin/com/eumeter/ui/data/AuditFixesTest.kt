package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.progressOf
import com.eumeter.ui.routine.MetricFact
import com.eumeter.ui.time.periodAnchorMs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * The faults the 2026-12-07 audit of "how figures are worked out" found
 * outside the data pages' own tests, each held by one case.
 */
class AuditFixesTest {
    private val hour = 3_600_000L

    private fun <T> inZone(id: String, block: () -> T): T {
        val was = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try { return block() } finally { TimeZone.setDefault(was) }
    }

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m, d, h, min, 0) }.timeInMillis

    @Test fun `yesterday's anchor is yesterday at that hour on the clock, also when the clocks changed`() = inZone("Europe/Paris") {
        // Clocks went forward on 29 March 2026: the 29th has 23 hours. At 01:00 on the 29th... the period began 04:00 on the 28th.
        assertEquals(at(2026, Calendar.MARCH, 28, 4), periodAnchorMs("04:00", at(2026, Calendar.MARCH, 29, 1)))
        // At 03:30 on the 30th (a day after the change) it began 04:00 on the 29th, not 03:00 or 05:00.
        assertEquals(at(2026, Calendar.MARCH, 29, 4), periodAnchorMs("04:00", at(2026, Calendar.MARCH, 30, 3, 30)))
        // Clocks back on 25 October 2026.
        assertEquals(at(2026, Calendar.OCTOBER, 25, 4), periodAnchorMs("04:00", at(2026, Calendar.OCTOBER, 26, 3, 30)))
        assertEquals(at(2026, Calendar.OCTOBER, 24, 4), periodAnchorMs("04:00", at(2026, Calendar.OCTOBER, 25, 3, 30)))
    }

    @Test fun `a routine does not act on a value its reset has cleared`() {
        val t = at(2026, Calendar.JANUARY, 5, 8)
        val yes = listOf(MetricFact.Entry(t, null, null, true, isReset = false, isSummary = false))
        val day = 24 * hour
        // no reset: a yes from Monday still stands on Wednesday
        val none = """{"resetMode":"none"}"""
        assertEquals(MetricFact.State.VALUE, MetricFact.of(yes, t + 2 * day, t + 3 * day, none, "BOOLEAN", t + 2 * day).state)
        // rolling 24 h: it lapsed on Tuesday morning, and no reset row is ever written for it
        val rolling = """{"resetMode":"rolling","periodHours":24}"""
        assertEquals(MetricFact.State.VALUE, MetricFact.of(yes, t, t + day, rolling, "BOOLEAN", t + 23 * hour).state)
        assertEquals(MetricFact.State.CLEARED, MetricFact.of(yes, t + 2 * day, t + 3 * day, rolling, "BOOLEAN", t + 2 * day).state)
        // fixed at 04:00: cleared from the next 04:00, whether or not the reset row is there yet
        val fixed = """{"resetMode":"fixed","periodResetAnchor":"04:00"}"""
        assertEquals(MetricFact.State.VALUE, MetricFact.of(yes, t, t + day, fixed, "BOOLEAN", t + 19 * hour).state)
        assertEquals(MetricFact.State.CLEARED, MetricFact.of(yes, t, t + day, fixed, "BOOLEAN", t + 21 * hour).state)
        // callers that do not say what the metric is are read as before
        assertEquals(MetricFact.State.VALUE, MetricFact.of(yes, t + 2 * day, t + 3 * day).state)
    }

    @Test fun `an alarm that never sounded is not a ring and not a miss`() {
        fun ring(i: Int, text: String?, secs: Long? = null) = PanelEntry(id = i.toLong(), metricId = 1, timestamp = at(2026, 0, 5 + i, 7), valueInt = secs, valueText = text)
        val s = alarmStatsOf(listOf(ring(0, "off", 30), ring(1, "missed"), ring(2, com.eumeter.ui.time.ClockConfig.DID_NOT_RING)))
        assertEquals(listOf(2, 1, 1, 1), listOf(s.rings, s.answered, s.missed, s.didNotRing))
    }

    @Test fun `a stretch of time is read as something that happened whatever its switch says`() {
        assertEquals(true, readsAsEvents("state", duration = true))
        assertEquals(false, readsAsEvents("state", duration = false))
        assertEquals(true, readsAsEvents("event", duration = false))
    }

    @Test fun `the log grid shows what each day held, not that an entry exists`() {
        val now = at(2026, Calendar.JANUARY, 10, 12)
        fun e(id: Long, metric: Long, day: Int, bool: Boolean? = null, num: Double? = null) =
            PanelEntry(id = id, metricId = metric, timestamp = at(2026, Calendar.JANUARY, day, 9), valueBool = bool, valueNumeric = num)
        // 1: a yes/no that holds, yes on the 6th and no on the 8th. 2: a yes/no where each answer is an event. 3: amounts.
        val door = com.eumeter.ui.model.PanelMetric(id = 1, name = "door", inputType = com.eumeter.ui.model.PanelInputType.BOOLEAN,
            config = """{"entrySemantics":"state","resetMode":"none"}""")
        val ran = com.eumeter.ui.model.PanelMetric(id = 2, name = "ran", inputType = com.eumeter.ui.model.PanelInputType.BOOLEAN,
            config = """{"entrySemantics":"event","resetMode":"none"}""")
        val water = com.eumeter.ui.model.PanelMetric(id = 3, name = "water", inputType = com.eumeter.ui.model.PanelInputType.NUMERIC,
            config = """{"entrySemantics":"event","accumulate":true,"resetMode":"none"}""")
        val grid = com.eumeter.ui.log.buildGrid(
            listOf(e(1, 1, 6, bool = true), e(2, 1, 8, bool = false), e(3, 2, 9, bool = false), e(4, 3, 10, num = 2.0), e(5, 3, 10, num = 3.0)),
            listOf(door, ran, water), com.eumeter.ui.log.GridPeriodUnit.DAY, now = now, columns = 6,
        )
        fun cells(id: Long) = grid.rows.first { it.metric.id == id }.cells.reversed()   // the 5th to the 10th
        // the door: nothing before its first answer; yes from 09:00 on the 6th, all of the 7th, until 09:00 on the 8th; no since
        assertEquals(listOf("", "yes", "yes", "37%", "no", "no"), cells(1).map { it.display })
        assertEquals(listOf(false, true, true, true, false, false), cells(1).map { it.lit })
        assertEquals("the 7th, 9th and 10th had no entry: the answer stood", listOf(false, false, true, false, true, true), cells(1).map { it.carried })
        // an event "no" is shown as no and does not light the cell; a day with no answer is empty, not no
        assertEquals(listOf("", "", "", "", "no", ""), cells(2).map { it.display })
        assertEquals(false, cells(2)[4].lit)
        // amounts are added up for the day
        assertEquals("5", cells(3).last().display)
    }

    @Test fun `a note's final states are told by each save's own period, not by where a reset row sits`() {
        data class Row(val at: Long, val text: String?, val reset: Boolean = false)
        fun finals(rows: List<Row>, now: Long) = com.eumeter.ui.time.finalStates(
            rows, { it.at }, { null }, { it.reset }, { !it.text.isNullOrBlank() }, "04:00", null, now).map { it.first.text to it.second }
        val mon = at(2026, Calendar.JANUARY, 5, 9)
        val day = 24 * hour
        // Monday's note, then nothing until Thursday: one reset row, written late, at Thursday's 04:00
        val rows = listOf(Row(mon, "a"), Row(mon + hour, "monday"), Row(at(2026, Calendar.JANUARY, 8, 4), null, reset = true), Row(mon + 3 * day, "thursday"))
        assertEquals(listOf("thursday" to "current", "monday" to "2026-01-05"), finals(rows, mon + 3 * day + hour))
        // two days with no row between them are two periods
        val two = listOf(Row(mon, "monday"), Row(mon + day, "tuesday"))
        assertEquals(listOf("tuesday" to "current", "monday" to "2026-01-05"), finals(two, mon + day + hour))
        // a note whose period has ended is not "current" because its row is not written yet
        assertEquals(listOf("tuesday" to "2026-01-06", "monday" to "2026-01-05"), finals(two, mon + 3 * day))
    }

    // ── 2026-12-08: nine more, one case each ────────────────────────────────

    private fun tileOf(m: com.eumeter.ui.model.PanelMetric, entries: List<PanelEntry>, now: Long) = com.eumeter.ui.model.enrichPanels(
        listOf(com.eumeter.ui.model.PanelWithContent(com.eumeter.ui.model.PanelBox(-1, 0, 0), listOf(m), metricPositions = mapOf(m.id to 0))),
        entries, now, publishChoices = false,
    ).first()

    @Test fun `a goal met but not yet done today is dim in colour and 100 percent in figures`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 10, 12)
        // one entry a day wanted over the last three days; logged yesterday, not yet today
        val m = com.eumeter.ui.model.PanelMetric(id = 1, name = "walk", inputType = com.eumeter.ui.model.PanelInputType.NUMERIC,
            config = """{"resetMode":"fixed","periodResetAnchor":"04:00","goalCount":1,"goalPeriodMode":"rolling","goalPeriodHours":72}""")
        val tile = tileOf(m, listOf(PanelEntry(id = 1, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 9, 12), valueNumeric = 1.0)), now)
        assertEquals("the colour is dimmed", com.eumeter.ui.model.GOAL_DIM, tile.metricSaturation[1L]!!, 0f)
        assertEquals("the figure is the progress", 1f, tile.progressOf(1L)!!, 0f)
        // a bar that follows goal progress stands at the progress; a colour that follows it keeps the dim
        val base = com.eumeter.ui.model.TileGoalBase(tile.metricSaturation[1L], met = true, activeThisPeriod = false, progress = tile.progressOf(1L))
        fun look(ch: com.eumeter.ui.model.TileChannels) = com.eumeter.ui.model.tileLook(
            m.copy(config = org.json.JSONObject(m.config!!).put(com.eumeter.ui.model.TileChannels.KEY, ch.toJson()).toString()), emptyList(), base, now)!!
        assertEquals(1f, look(com.eumeter.ui.model.TileChannels(fill = com.eumeter.ui.model.TileChannel(on = true))).fill!!.fraction, 0f)
        val both = com.eumeter.ui.model.TileSource.AllOf(listOf(com.eumeter.ui.model.TileSource.Goal, com.eumeter.ui.model.TileSource.Full))
        val coloured = look(com.eumeter.ui.model.TileChannels(saturation = com.eumeter.ui.model.TileChannel(on = true, follow = both)))
        assertEquals(com.eumeter.ui.model.GOAL_DIM, coloured.saturation!!, 0f)
        assertEquals("what an information tile prints", 1f, coloured.progress!!, 0f)
        // done today: no dim, and nothing kept beside the colour
        val done = tileOf(m, listOf(PanelEntry(id = 2, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 10, 9), valueNumeric = 1.0)), now)
        assertEquals(1f, done.metricSaturation[1L]!!, 0f)
        assertEquals(emptyMap<Long, Float>(), done.metricProgress)
        // and a goal that is not met never reads 100%
        assertEquals(99, com.eumeter.ui.goal.unmetPercent(0.996f))
        assertEquals(50, com.eumeter.ui.goal.unmetPercent(0.5f))
    }

    @Test fun `a use tile reads back to where its own period began`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 20, 12)
        val day = 24 * hour
        // daily and weekly tiles read what they always did
        assertEquals(now - 8 * day, useReadSince("""{"resetMode":"fixed","periodResetAnchor":"04:00"}""", now))
        assertEquals(now - 8 * day, useReadSince("""{"resetMode":"fixed","periodResetAnchor":"MON 04:00"}""", now))
        // a monthly tile reads from before the 1st, a rolling 720 h from before its window, one that never resets everything
        assertEquals(at(2026, Calendar.JANUARY, 1, 4) - 2 * day, useReadSince("""{"resetMode":"fixed","periodResetAnchor":"1 04:00"}""", now))
        assertEquals(now - 720 * hour - 2 * day, useReadSince("""{"resetMode":"rolling","periodHours":720}""", now))
        assertEquals(null, useReadSince("""{"resetMode":"none"}""", now))
        // a goal window wider than the reset, the old way and inside a built goal
        assertEquals(now - 720 * hour - 2 * day, useReadSince("""{"resetMode":"fixed","periodResetAnchor":"04:00","goalPeriodMode":"rolling","goalPeriodHours":720}""", now))
        assertEquals(now - 720 * hour - 2 * day,
            useReadSince("""{"resetMode":"fixed","periodResetAnchor":"04:00","goalExpr":{"type":"numSum","target":5,"period":"rolling:720.0h"}}""", now))
    }

    @Test fun `what the phone did during a session leaves a known pause out and says an unknown one is in`() {
        val min = 60_000L
        fun ev(kind: String, from: Long, to: Long = from, subject: String = "") = SessionUse.Event(kind, subject, from * min, to * min)
        val phone = listOf(ev("screen", 0, 60), ev("unlock", 10), ev("unlock", 30), ev("app", 15, 45, "a"))
        val msgs = listOf(ev("arrival", 25, subject = "m"), ev("arrival", 50, subject = "m"))
        // the whole hour, as it was
        val whole = SessionUse.summarise(phone, 0, 60 * min, msgs)
        assertEquals(listOf(60 * min, 2L, 30 * min, 2L), listOf(whole.screenMs, whole.unlocks.toLong(), whole.apps.single().second, whole.messageCount.toLong()))
        // paused from 20 to 40: that stretch is in no figure
        val run = SessionUse.summarise(phone, 0, 60 * min, msgs, paused = listOf(20 * min to 40 * min))
        assertEquals(listOf(40 * min, 1L, 10 * min, 1L), listOf(run.screenMs, run.unlocks.toLong(), run.apps.single().second, run.messageCount.toLong()))
        // and the rows behind each figure are chosen by the same rule
        val label: (String) -> String = { it }
        fun behind(k: SessionUse.FigureKind, subject: String = "") = SessionUse.behind(SessionUse.Figure(k, subject), run.window!!, label) { it.toString() }
        assertEquals(40.0 * min, behind(SessionUse.FigureKind.SCREEN).figure!!, 0.0)
        assertEquals(1.0, behind(SessionUse.FigureKind.UNLOCKS).figure!!, 0.0)
        assertEquals(10.0 * min, behind(SessionUse.FigureKind.APP, "a").figure!!, 0.0)
        assertEquals(1.0, behind(SessionUse.FigureKind.MESSAGES).figure!!, 0.0)
        assertEquals("During it:", sessionDuringLead(run))
        // finished pauses are kept only as a total: the figures cover them, and the line says so
        val told = SessionUse.summarise(phone, 0, 60 * min, msgs, pausedUnplaced = 40 * min)
        assertEquals(60 * min, told.screenMs)
        assertEquals("During it and its 40m of pauses:", sessionDuringLead(told))
    }

    @Test fun `a metric's count in Browse is one number whatever filter the timeline was left with`() {
        val now = at(2026, Calendar.JANUARY, 10, 12)
        val water = com.eumeter.ui.model.PanelMetric(id = 1, name = "Water", inputType = com.eumeter.ui.model.PanelInputType.NUMERIC)
        fun e(id: Long, hoursAgo: Int, session: Long? = null, reset: Boolean = false, summary: Boolean = false) =
            PanelEntry(id = id, metricId = 1, timestamp = now - hoursAgo * hour, valueNumeric = 1.0, sessionId = session, isReset = reset, isSummary = summary)
        val source = com.eumeter.ui.log.LogSource(
            metrics = listOf(water),
            entries = listOf(e(1, 1), e(2, 2), e(3, 3, session = 7), e(4, 4, reset = true), e(5, 5, summary = true)),
        )
        fun counts(filter: com.eumeter.ui.log.LogFilter): Pair<Int, Int> {
            val cat = com.eumeter.ui.log.buildLogState(source, filter, now = now).browse.first { it.kind == com.eumeter.ui.log.LogEntryKind.METRIC }
            return cat.count to cat.metrics.single().count
        }
        // two logged on the home, one inside a room's session; the reset and the summary are not entries
        val plain = counts(com.eumeter.ui.log.LogFilter())
        assertEquals(2 to 3, plain)
        assertEquals(plain, counts(com.eumeter.ui.log.LogFilter(metricIdNarrow = setOf(1L))))
        assertEquals(plain, counts(com.eumeter.ui.log.LogFilter(showSystemEntries = true)))
        assertEquals(plain, counts(com.eumeter.ui.log.LogFilter(metricIdNarrow = setOf(1L), showSystemEntries = true)))
        // and the metric's count is what opens when it is tapped (system entries off)
        val opened = com.eumeter.ui.log.buildLogState(source, com.eumeter.ui.log.LogFilter(metricIdNarrow = setOf(1L)), now = now).days.sumOf { it.entries.size }
        assertEquals(plain.second, opened)
    }

    @Test fun `a tile shows the value itself, and nought only for nought`() {
        assertEquals("0.04", shownNumber(0.04))
        assertEquals("72.45", shownNumber(72.45))
        assertEquals("72.5", shownNumber(72.5))
        assertEquals("3", shownNumber(3.0))
        assertEquals("-0.25", shownNumber(-0.25))
        // the arithmetic's dust is not the value: 0.1 + 0.2, and a typed 72.45 kept as a float
        assertEquals("0.3", shownNumber(0.1 + 0.2))
        assertEquals("72.45", shownNumber(72.45f.toDouble()))
        // capped at four decimals, but never down to nought
        assertEquals("1.2346", shownNumber(1.23456789))
        assertEquals("0.000012", shownNumber(0.0000123))
        assertEquals("2.33", shownNumber(7.0 / 3.0, 2))
        // the data pages' two decimals keep theirs, and do not print nought for 0.004 either
        assertEquals("2.50", trimNum(2.5))
        assertEquals("0.004", trimNum(0.004))
    }

    @Test fun `a frequency goal counts the metric's own periods, not the reset rows that happen to be written`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 12, 12)
        val cfg = """{"entrySemantics":"state","resetMode":"fixed","periodResetAnchor":"04:00","goalFrequencyCount":5,"goalFrequencyTarget":false,"goalPeriodMode":"rolling","goalPeriodHours":168}"""
        val m = com.eumeter.ui.model.PanelMetric(id = 1, name = "smoked", inputType = com.eumeter.ui.model.PanelInputType.BOOLEAN, config = cfg)
        // a Yes ten days ago, the app not opened since: ONE reset row, written when it was next opened, this morning
        val rows = listOf(
            PanelEntry(id = 1, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 2, 9), valueBool = true),
            PanelEntry(id = 2, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 12, 4), valueBool = false, isReset = true, uid = "r0" + "0".repeat(30)),
        )
        // seven untouched days of No in the window (and the part-day it opens with): the goal of five is met; by the rows it was one
        val tile = tileOf(m, rows, now)
        assertEquals(true, tile.metricSatisfied[1L])
        // the count itself: the leading part-period, six whole days, and today
        fun count(target: Boolean, list: List<PanelEntry>, used: Boolean = true) = com.eumeter.ui.model.qualifyingPeriods(
            rows = list.filter { it.timestamp >= now - 168 * hour }, at = { it.timestamp }, tzOffsetMin = { it.tzOffsetMin },
            isReset = { it.isReset }, isHandReset = { it.isReset && it.uid?.startsWith("r0") != true }, bool = { it.valueBool },
            target = target, holds = true, opening = if (used) false else null, leaves = false,
            period = periodInfoOf(cfg), windowStart = now - 168 * hour, now = now, usedBefore = used,
        )
        assertEquals(8, count(false, rows))
        assertEquals(0, count(true, rows))
        // a Yes on the 8th and the 10th: two periods of Yes, six of No, whatever rows lie between
        val yes = rows + listOf(
            PanelEntry(id = 3, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 8, 9), valueBool = true),
            PanelEntry(id = 4, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 10, 9), valueBool = true),
        ).sortedBy { it.timestamp }
        assertEquals(2, count(true, yes.sortedBy { it.timestamp }))
        assertEquals(6, count(false, yes.sortedBy { it.timestamp }))
        // a reset written by hand inside a day still ends a stretch there: Yes, reset, then No by what the reset left
        val hand = listOf(
            PanelEntry(id = 5, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 12, 9), valueBool = true),
            PanelEntry(id = 6, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 12, 10), valueBool = false, isReset = true, uid = "abc"),
        )
        assertEquals(1, count(true, hand, used = false))
        assertEquals(1, count(false, hand, used = false))
        // no reset: the metric has no periods; the window is the one stretch there is
        assertEquals(1, com.eumeter.ui.model.qualifyingPeriods(
            rows = listOf(rows[0]), at = { it.timestamp }, tzOffsetMin = { null }, isReset = { false }, isHandReset = { false }, bool = { it.valueBool },
            target = true, holds = true, opening = null, leaves = null, period = periodInfoOf("""{"resetMode":"none"}"""), windowStart = 0L, now = now))
    }

    @Test fun `a yes-no of events with a fixed reset - a goal of No agrees with the No its tile shows`() = inZone("Europe/Paris") {
        val now = at(2026, Calendar.JANUARY, 10, 12)
        val yesterday = listOf(PanelEntry(id = 1, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 9, 12), valueBool = true))
        fun metric(goal: String) = com.eumeter.ui.model.PanelMetric(id = 1, name = "snacked", inputType = com.eumeter.ui.model.PanelInputType.BOOLEAN,
            config = """{"entryBehavior":"timestamped","resetMode":"fixed","periodResetAnchor":"04:00",$goal}""")
        // the simple goal
        val simple = tileOf(metric(""""goalValue":false"""), yesterday, now)
        assertEquals("the tile shows No in a period nobody touched", false, simple.latestEntries[1L]?.valueBool)
        assertEquals("and the goal of No is met", true, simple.metricSatisfied[1L])
        // the built goal
        val built = tileOf(metric(""""goalExpr":${com.eumeter.ui.model.GoalExpr.BoolInPeriod(false, com.eumeter.ui.model.GoalPeriod.Reset).toJson()}"""), yesterday, now)
        assertEquals(true, built.metricSatisfied[1L])
        assertEquals(1f, built.metricSaturation[1L]!!, 0f)
        // a goal of Yes is not met by it, and an answer today is what counts
        assertEquals(false, tileOf(metric(""""goalValue":true"""), yesterday, now).metricSatisfied[1L])
        val today = yesterday + PanelEntry(id = 2, metricId = 1, timestamp = at(2026, Calendar.JANUARY, 10, 9), valueBool = true)
        assertEquals(false, tileOf(metric(""""goalValue":false"""), today, now).metricSatisfied[1L])
    }

    @Test fun `an entry is filed under the day its own clock says, and the day turns at its time on the clock`() {
        val day = 24 * hour
        inZone("Europe/London") {
            // 23:00 on 9 January in Tokyo (UTC+9), read in London, where that instant is 14:00
            val tokyo = at(2026, Calendar.JANUARY, 9, 14)
            val london = TimeZone.getDefault()
            val jan9 = java.time.LocalDate.of(2026, 1, 9).toEpochDay()
            assertEquals(jan9, com.eumeter.ui.log.localDayIndex(tokyo, 540, 0L, london))
            // one hour later it is 00:00 on the 10th there, the 9th still here: the 10th, as its row prints
            assertEquals(jan9 + 1, com.eumeter.ui.log.localDayIndex(tokyo + hour, 540, 0L, london))
            assertEquals(jan9, com.eumeter.ui.log.localDayIndex(tokyo + hour, null, 0L, london))
            // with the day turning at 04:00, 01:00 on the 10th in Tokyo is still the 9th
            assertEquals(jan9, com.eumeter.ui.log.localDayIndex(tokyo + 2 * hour, 540, 4 * hour, london))
            // the timeline's headers follow: two entries an hour apart either side of Tokyo's midnight are two days
            val m = com.eumeter.ui.model.PanelMetric(id = 1, name = "m", inputType = com.eumeter.ui.model.PanelInputType.NUMERIC)
            val state = com.eumeter.ui.log.buildLogState(com.eumeter.ui.log.LogSource(metrics = listOf(m), entries = listOf(
                PanelEntry(id = 1, metricId = 1, timestamp = tokyo, valueNumeric = 1.0, tzOffsetMin = 540),
                PanelEntry(id = 2, metricId = 1, timestamp = tokyo + hour, valueNumeric = 1.0, tzOffsetMin = 540),
            )), now = tokyo + day)
            assertEquals(2, state.days.size)
            // and the grid files it in the 10th's column, not the 9th's
            val grid = com.eumeter.ui.log.buildGrid(
                listOf(PanelEntry(id = 2, metricId = 1, timestamp = tokyo + hour, valueNumeric = 1.0, tzOffsetMin = 540)),
                listOf(m), com.eumeter.ui.log.GridPeriodUnit.DAY, now = at(2026, Calendar.JANUARY, 10, 12), columns = 3)
            assertEquals(listOf(true, false, false), grid.rows.single().cells.map { it.hasData })
        }
        inZone("Europe/Paris") {
            // 29 March 2026: the clocks go from 02:00 to 03:00. The day turns at 04:00 on the clock, as on any day.
            val turn = at(2026, Calendar.MARCH, 29, 4)
            assertEquals(turn, com.eumeter.ui.time.recordDayStart(turn + 30 * 60_000L, 4 * hour).timeInMillis)
            assertEquals(at(2026, Calendar.MARCH, 28, 4), com.eumeter.ui.time.recordDayStart(turn - 30 * 60_000L, 4 * hour).timeInMillis)
            // the data pages cut their days there too: 03:30 that morning belongs to the 28th, 04:30 to the 29th
            val buckets = buildBuckets(listOf(
                PanelEntry(id = 1, metricId = 1, timestamp = turn - 30 * 60_000L, valueNumeric = 1.0),
                PanelEntry(id = 2, metricId = 1, timestamp = turn + 30 * 60_000L, valueNumeric = 1.0),
            ), DataGrouping.DAY, dayOffsetMs = 4 * hour, now = turn + hour)
            assertEquals(listOf(at(2026, Calendar.MARCH, 28, 4), turn), buckets.map { it.startMs })
            assertEquals(listOf(1, 1), buckets.map { it.count })
        }
    }

    @Test fun `a stretch of use across the reset is cut there`() = inZone("Europe/Paris") {
        val min = 60_000L
        val midnight = at(2026, Calendar.JANUARY, 10, 0)
        val daily = """{"resetMode":"fixed","periodResetAnchor":"00:00"}"""
        // 23:50 to 00:20: ten minutes of the 9th, twenty of the 10th
        assertEquals(listOf(midnight - 10 * min to midnight, midnight to midnight + 20 * min),
            useStretchParts(midnight - 10 * min, midnight + 20 * min, null, daily))
        // one that crosses nothing is itself; a moment is itself
        assertEquals(listOf(midnight + min to midnight + 5 * min), useStretchParts(midnight + min, midnight + 5 * min, null, daily))
        assertEquals(listOf(midnight to midnight), useStretchParts(midnight, midnight, null, daily))
        // the turn is found on the clock the stretch was recorded under: in Tokyo (UTC+9) that same half hour crossed no midnight
        assertEquals(1, useStretchParts(midnight - 10 * min, midnight + 20 * min, 540, daily).size)
    }
}
