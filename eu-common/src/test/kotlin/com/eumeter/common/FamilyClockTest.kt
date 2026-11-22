package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyClockTest {

    private val t730 = FamilyClock.Time(7, 30, setOf(1, 2, 3, 4, 5))
    private val once = FamilyClock.Time(6, 15, once = true, date = "2026-11-21")

    @Test fun anItemRoundTrips() {
        val item = FamilyClock.Item(
            uid = "u1", kind = FamilyClock.Kind.ALARM, name = "Wake", armed = true, next = 1000L,
            rings = listOf(1000L, 2000L), times = listOf(t730, once), other = 1, summary = "Weekdays 07:30",
            message = "up", snooze = listOf(5, 10),
        )
        val back = FamilyClock.Listing.parse(FamilyClock.Listing(5L, listOf(item)).toJson())!!
        assertEquals(5L, back.at)
        assertEquals(item, back.items.single())
    }

    @Test fun aTimerWithARunRoundTrips() {
        val run = FamilyClock.Run(startedAt = 100L, targetMs = 60_000L, pausedAccum = 5L, pauseStartedAt = 200L)
        val item = FamilyClock.Item(uid = "t", kind = FamilyClock.Kind.TIMER, name = "Tea", armed = true, next = null,
            timerSecs = 180, presets = listOf(60, 300), run = run, quick = true)
        assertEquals(item, FamilyClock.Item.from(item.toJson()))
        assertTrue(run.paused)
        assertNull(run.dueAt)
        assertEquals(60_000L - (200L - 100L - 5L), run.remainingMs(10_000L))
    }

    @Test fun editsRoundTripAndLeaveUnsetFieldsNull() {
        val e = FamilyClock.Edit(uid = null, kind = FamilyClock.Kind.ALARM, times = listOf(t730), armed = true)
        val back = FamilyClock.Edit.parse(e.toJson())!!
        assertEquals(e, back)
        assertNull(back.name); assertNull(back.message); assertNull(back.snooze)
    }

    @Test fun theWholeAlarmModelAndTheSoundCrossTheSeam() {
        val alarms = """[{"anchor":"07:30"},{"random":{"from":"08:00","to":"20:00","seed":"bears"}}]"""
        val item = FamilyClock.Item(uid = "a", kind = FamilyClock.Kind.ALARM, name = "Wake", armed = true, next = null,
            alarms = alarms, sound = "content://media/x")
        assertEquals(item, FamilyClock.Item.from(item.toJson()))
        val e = FamilyClock.Edit(uid = "a", kind = FamilyClock.Kind.ALARM, alarms = alarms, sound = "")
        val back = FamilyClock.Edit.parse(e.toJson())!!
        assertEquals(e, back)
        assertEquals("", back.sound)          // "" = back to random: present, not unset
        assertNull(FamilyClock.Edit.parse(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM).toJson())!!.sound)
    }

    @Test fun badTimesAreDropped() {
        assertNull(FamilyClock.Time.parse("25:00"))
        assertNull(FamilyClock.Time.parse("7"))
        assertEquals(FamilyClock.Time(7, 5), FamilyClock.Time.parse("7:05"))
        assertNull(FamilyClock.Time.from(FamilyClock.Time(7, 0, setOf(8)).toJson()))
    }

    @Test fun nextRingFirstThenNothingToCome() {
        fun i(uid: String, next: Long?, name: String = uid) = FamilyClock.Item(uid, FamilyClock.Kind.ALARM, name, true, next)
        val l = FamilyClock.Listing(0, listOf(i("c", null, "b"), i("a", 50), i("b", 10), i("d", null, "a")))
        assertEquals(listOf("b", "a", "d", "c"), l.byNext.map { it.uid })
    }

    @Test fun theStripInterleavesEveryItemsRings() {
        val a = FamilyClock.Item("a", FamilyClock.Kind.ALARM, "A", true, 10, rings = listOf(10, 30))
        val r = FamilyClock.Item("r", FamilyClock.Kind.REMINDER, "R", true, 20, rings = listOf(20))
        assertEquals(listOf(10L to "a", 20L to "r", 30L to "a"), FamilyClock.Listing(0, listOf(a, r)).strip.map { it.first to it.second.uid })
    }

    @Test fun windowsAndOks() {
        assertEquals(1L to 2L, FamilyClock.parseWindow(FamilyClock.window(1, 2)))
        assertNull(FamilyClock.parseWindow("5..1"))
        assertNull(FamilyClock.parseWindow("x"))
        assertEquals(FamilyClock.Ok(true, "u", null), FamilyClock.parseOk(FamilyClock.okJson(true, "u")))
        val act = FamilyClock.TimerAct(FamilyClock.Act.QUICK, secs = 300)
        assertEquals(act, FamilyClock.TimerAct.parse(act.toJson()))
        val arm = FamilyClock.Arm("u", false, 2)
        assertEquals(arm, FamilyClock.Arm.parse(arm.toJson()))
    }

    @Test fun answersRoundTrip() {
        val rows = listOf(FamilyClock.Answer("u", "Wake", 1L, "off", 42L, 2), FamilyClock.Answer("u", "Wake", 2L, "missed", null, 0))
        assertEquals(rows, FamilyClock.Answer.parseList(FamilyClock.Answer.listJson(rows)))
    }

    @Test fun describeSaysItPlainly() {
        assertEquals("Weekdays 07:30", FamilyClock.describe(t730))
        assertEquals("Once on 2026-11-21 06:15", FamilyClock.describe(once))
        assertEquals("Every day 09:00", FamilyClock.describe(FamilyClock.Time(9, 0)))
        assertEquals("Mon, Thu 18:00", FamilyClock.describe(FamilyClock.Time(18, 0, setOf(4, 1))))
    }

    // ── clock-use ─────────────────────────────────────────────────────────

    private fun row(kind: String, start: Long, end: Long, value: Long, subject: String = "") =
        UseRows.Row(kind, subject, start, end, 0, "UTC", value)

    @Test fun theSummaryCountsEachRowOnce() {
        val day = 1_763_337_600_000L // 2025-11-17, a Monday, 00:00 UTC
        val rows = listOf(
            row(ClockUse.RUN, day, day + 600_000, 590, "work; reading"),
            row(ClockUse.LAP, day, day + 200_000, 200, "work; reading"),
            row(ClockUse.LAP, day + 200_000, day + 400_000, 200, "work; reading"),
            row(ClockUse.RUN, day + 3_600_000, day + 3_660_000, 60),
            row(ClockUse.ANSWER, day + 7 * 86_400_000L, day + 7 * 86_400_000L + 30_000, 30),
            row(ClockUse.MISSED, day + 8 * 86_400_000L, day + 8 * 86_400_000L, 0),
            row(ClockUse.SNOOZE, day + 7 * 86_400_000L, day + 7 * 86_400_000L, 1),
        )
        val s = ClockUse.summary(rows)
        assertEquals(2, s.runs)
        assertEquals(650L, s.runSecs)
        assertEquals(listOf("" to 60L, "reading" to 590L, "work" to 590L).sortedByDescending { it.second }.toSet(), s.perTag.toSet())
        assertEquals(listOf(day to 2, day + 3_600_000 to 0), s.lapsPerRun)
        assertEquals(1, s.answered); assertEquals(1, s.missed); assertEquals(1, s.snoozes)
        assertEquals(30L, s.meanAnswerSecs)
        assertEquals(listOf("2025-11-24" to Triple(1, 1, 1)), s.alarmWeeks)
    }

    @Test fun clockUseIsAStreamEumeterReads() {
        val r = row(ClockUse.RUN, 0, 1000, 1)
        assertTrue(UseRows.matches(UseRows.CLOCK, ClockUse.RUN, r))
        assertEquals(1.0, UseRows.numeric(UseRows.CLOCK, r)!!, 0.0)
        assertNull(UseRows.numeric(UseRows.CLOCK, row(ClockUse.SNOOZE, 0, 0, 1)))
        assertEquals(listOf("a", "b"), ClockUse.tagsOf(ClockUse.tagsSubject(listOf("a", "b"))))
    }
    // ── clock-sound: the sound library seam ───────────────────────────────

    private val h = "a".repeat(64)

    @Test fun soundAsksRoundTrip() {
        assertEquals("list" to null, FamilyClock.parseSoundAsk(FamilyClock.soundListArg()))
        val ref = SoundStore.Ref(h, "ogg")
        assertEquals("has" to ref, FamilyClock.parseSoundAsk(FamilyClock.soundHasArg(ref)))
        assertNull(FamilyClock.parseSoundAsk("""{"do":"has","ref":"content://x"}"""))
        assertNull(FamilyClock.parseSoundAsk("""{"do":"delete"}"""))
        assertNull(FamilyClock.parseSoundAsk(null))
        assertTrue(FamilyClock.parseHave(FamilyClock.haveJson(true)))
        assertTrue(!FamilyClock.parseHave(null))
    }

    @Test fun theSoundListRoundTripsAndDropsJunk() {
        val rows = listOf(FamilyClock.SoundInfo("eusound:$h.ogg", "Birds", 1234L), FamilyClock.SoundInfo("eusound:${"b".repeat(64)}.mp3", "Bell"))
        assertEquals(rows, FamilyClock.SoundInfo.parseList(FamilyClock.SoundInfo.listJson(rows)))
        val junk = """{"sounds":[{"ref":"content://evil","name":"x"},{"ref":"eusound:$h.ogg","name":""}]}"""
        assertEquals(listOf(FamilyClock.SoundInfo("eusound:$h.ogg", "Custom sound")), FamilyClock.SoundInfo.parseList(junk))
        assertTrue(FamilyClock.SoundInfo.parseList("not json").isEmpty())
    }

    @Test fun theSoundPipePathNamesOnlyASound() {
        val ref = SoundStore.Ref(h, "wav")
        assertEquals("sound/$h.wav", FamilyClock.soundPath(ref))
        assertEquals(ref, FamilyClock.soundOfPath(FamilyClock.soundPath(ref).split("/")))
        assertNull(FamilyClock.soundOfPath(listOf("backup")))
        assertNull(FamilyClock.soundOfPath(listOf("sound", "..", "$h.wav")))
        assertNull(FamilyClock.soundOfPath(listOf("sound", "../$h.wav")))
        assertNull(FamilyClock.soundOfPath(listOf("restore", "$h.wav")))
        assertNull(FamilyClock.soundOfPath(null))
    }

    // ── 2026-11-21 redesign: the picker's metrics, the tied entry, names on the rows ──

    @Test fun metricChoicesRoundTripInTheirOrder() {
        val rows = listOf(FamilyClock.MetricChoice("b", "Reading", "Home · page 1"), FamilyClock.MetricChoice("a", "Piano", "No tile"))
        assertEquals(rows, FamilyClock.MetricChoice.parseList(FamilyClock.MetricChoice.listJson(rows)))
        assertNull(FamilyClock.MetricChoice.parseList("not json"))
    }

    @Test fun metricsAsksOnlyList() {
        assertEquals(FamilyClock.MetricsAsk(), FamilyClock.MetricsAsk.parse(FamilyClock.MetricsAsk().toJson()))
        assertNull(FamilyClock.MetricsAsk.parse("{\"do\":\"drop\"}"))
        // the old "new" (a metric made at a tap, "Stopwatch" when the stopwatch had no name) is no ask at all
        assertNull(FamilyClock.MetricsAsk.parse("{\"do\":\"new\",\"name\":\"Stopwatch\"}"))
        assertNull(FamilyClock.MetricsAsk.parse("{\"do\":\"new\"}"))
    }

    @Test fun aNumberMetricSaysItsType() {
        val rows = listOf(FamilyClock.MetricChoice("n", "Minutes read", "Home · page 1", FamilyClock.TYPE_NUMERIC), FamilyClock.MetricChoice("d", "Reading"))
        val back = FamilyClock.MetricChoice.parseList(FamilyClock.MetricChoice.listJson(rows))!!
        assertEquals(rows, back)
        assertTrue(back[0].number); assertFalse(back[1].number)
    }

    @Test fun aRunsEntryCarriesItsTagsUnitAndOwnUid() {
        val uid = FamilyCapture.entryUid("eutime", "run-1", "m1")
        val e = FamilyCapture.Entry(secs = 754, at = 2_000_000L, metricUid = "m1", name = "Reading", tags = listOf("evening", "novel"),
            unit = FamilyCapture.UNIT_MINUTES, entry = uid)
        assertEquals(e, FamilyClock.parseEntry(FamilyClock.entryJson(e)))
        assertEquals("evening, novel", e.tagsText)
        assertEquals(12.57, FamilyCapture.asNumber(754, FamilyCapture.UNIT_MINUTES), 0.0001)
        assertEquals(754.0, FamilyCapture.asNumber(754, FamilyCapture.UNIT_SECONDS), 0.0001)
        assertEquals(13L, FamilyCapture.asWhole(754, FamilyCapture.UNIT_MINUTES))
        assertEquals(0.21, FamilyCapture.asNumber(754, FamilyCapture.UNIT_HOURS), 0.0001)
    }

    @Test fun onlyAnEntryEutimeWroteCanBeNamedForDeletion() {
        val uid = FamilyCapture.entryUid("eutime", "run-1", "m1")
        assertEquals(uid, FamilyClock.parseEntryDelete(FamilyClock.entryDeleteJson(uid)))
        assertNull(FamilyClock.parseEntryDelete(FamilyClock.entryDeleteJson("0123456789abcdef0123456789abcdef")))
        assertNull(FamilyClock.parseEntryDelete("{}"))
        assertTrue(FamilyCapture.wroteEntry("eutime", uid)); assertFalse(FamilyCapture.wroteEntry("eufiles", uid))
    }

    @Test fun aTiedEntryCarriesItsNameAndNeedsItsMetric() {
        val e = FamilyCapture.Entry(secs = 754, at = 2_000_000L, start = 1_000_000L, metricUid = "m1", name = "Reading", note = "Reading · 18:02–18:15")
        val back = FamilyClock.parseEntry(FamilyClock.entryJson(e))!!
        assertEquals(e, back)
        assertNull(FamilyClock.parseEntry(FamilyClock.entryJson(e.copy(metricUid = null))))
    }

    @Test fun editTileAndItemTileRoundTrip() {
        val e = FamilyClock.Edit(uid = "t", kind = FamilyClock.Kind.TIMER, tile = true)
        assertEquals(e, FamilyClock.Edit.parse(e.toJson()))
        val i = FamilyClock.Item("t", FamilyClock.Kind.TIMER, "Tea", true, null, tile = true)
        assertEquals(i, FamilyClock.Item.from(i.toJson()))
    }

    @Test fun whatEutimeMadeIsNeverGivenAHomeTileUnasked() {
        // a timer made in eutime, and one of its quick timers: eumeter's "no tile? give it one" repair skips both
        assertTrue(FamilyClock.homeUnasked("{\"timerMode\":\"countdown\",\"timerSecs\":600,\"${FamilyClock.OWN_GRID_KEY}\":true}"))
        assertTrue(FamilyClock.homeUnasked("{\"${FamilyClock.QUICK_KEY}\":true}"))
        // anything the person made in eumeter keeps its tile: no mark, a mark set false, no config, a broken one
        assertFalse(FamilyClock.homeUnasked("{\"timerMode\":\"countdown\",\"timerSecs\":600}"))
        assertFalse(FamilyClock.homeUnasked("{\"${FamilyClock.OWN_GRID_KEY}\":false}"))
        assertFalse(FamilyClock.homeUnasked("{\"note\":\"about ${FamilyClock.OWN_GRID_KEY}\"}"))
        assertFalse(FamilyClock.homeUnasked(null))
        assertFalse(FamilyClock.homeUnasked("{${FamilyClock.OWN_GRID_KEY}"))
    }

    @Test fun putOnHomeLinksNameTheirThing() {
        // a timer's link, as it travels in the pin (text, with its label): eumeter reads the uid back
        val timer = EuLink.parse(FamilyClock.itemLink("abc123", "Pasta").format())!!
        assertEquals("abc123", FamilyClock.pinnedItem(timer))
        assertEquals("Pasta", timer.label)
        // written before the rename: still eutime's
        assertEquals("abc123", FamilyClock.pinnedItem(EuLink.parse("eu://euclock/item/abc123")))
        // a stopwatch is eutime's own (no metric): a link tile; so is anything from another app, or with no id
        val watch = EuLink.parse(FamilyClock.watchLink("w1", "Reading").format())!!
        assertEquals(FamilyClock.LINK_WATCH, watch.kind); assertEquals("w1", watch.id)
        assertNull(FamilyClock.pinnedItem(watch))
        assertNull(FamilyClock.pinnedItem(EuLink("eumessages", "item", "abc123")))
        assertNull(FamilyClock.pinnedItem(EuLink("eutime", "item")))
        assertNull(FamilyClock.pinnedItem(null))
    }

    @Test fun useRowsCarryTheNameOnlyWhereThereIsOne() {
        val named = UseRows.Row(ClockUse.RUN, "", 1000L, 61_000L, 60, "Europe/Paris", 60, label = "Reading, aloud")
        val text = UseRows.file(listOf(named))
        assertTrue(text.startsWith(UseRows.HEADER_LABELLED + "\n"))
        assertEquals(listOf(named), UseRows.parse(text))
        // a stream with no names keeps its old shape, and old files read as before
        val plain = named.copy(label = "")
        assertTrue(UseRows.file(listOf(plain)).startsWith(UseRows.HEADER + "\n"))
        assertEquals(listOf(plain), UseRows.parse(UseRows.file(listOf(plain))))
    }

    // ── 2026-11-22 evening: timer links, the linked metric read, one row changed or deleted ──

    @Test fun aTimersLinkTravelsInItemAndEdit() {
        val item = FamilyClock.Item("t1", FamilyClock.Kind.TIMER, "Pasta", true, null, timerSecs = 600, link = "m1", linkName = "Minutes cooked", linkUnit = "min")
        assertEquals(item, FamilyClock.Item.from(item.toJson()))
        // unlinked: nothing about a link is written
        assertFalse(item.copy(link = "", linkName = "", linkUnit = "").toJson().has("link"))
        val set = FamilyClock.Edit.parse(FamilyClock.Edit(uid = "t1", kind = FamilyClock.Kind.TIMER, link = "m1", linkUnit = "min").toJson())!!
        assertEquals("m1", set.link); assertEquals("min", set.linkUnit)
        // "" removes; absent leaves; a unit that isn't one is dropped
        assertEquals("", FamilyClock.Edit.parse(FamilyClock.Edit(uid = "t1", kind = FamilyClock.Kind.TIMER, link = "").toJson())!!.link)
        assertNull(FamilyClock.Edit.parse(FamilyClock.Edit(uid = "t1", kind = FamilyClock.Kind.TIMER, timerSecs = 60).toJson())!!.link)
        assertNull(FamilyClock.Edit.parse("""{"uid":"t1","kind":"TIMER","link":"m1","linkUnit":"fortnights"}""")!!.linkUnit)
    }

    @Test fun aLinkedMetricsEntriesAreAskedForAndReadBack() {
        assertTrue(FamilyClock.OP_ENTRIES in FamilyClock.OPS); assertTrue(FamilyClock.OP_ROW in FamilyClock.OPS)
        val ask = FamilyClock.EntriesAsk.parse(FamilyClock.EntriesAsk("m1", before = 5_000L, limit = 20).toJson())!!
        assertEquals(FamilyClock.EntriesAsk("m1", 5_000L, 20), ask)
        // a page is never larger than the door allows, and an ask must name its metric
        assertEquals(FamilyClock.PAGE_MAX, FamilyClock.EntriesAsk.parse("""{"metric":"m1","limit":100000}""")!!.limit)
        assertNull(FamilyClock.EntriesAsk.parse("""{"limit":10}"""))
        val mine = FamilyClock.EntryRow(FamilyCapture.entryUid("eutime", "run1", "m1"), 4_000L, whole = 754, tags = listOf("aloud", "evening"), note = "Reading · 18:02–18:15")
        val theirs = FamilyClock.EntryRow("e-typed-in-eumeter", 3_000L, number = 12.5)
        assertTrue(mine.own); assertFalse(theirs.own)
        val page = FamilyClock.EntryPage("m1", "Reading", FamilyClock.TYPE_DURATION, listOf(mine, theirs), more = true)
        assertEquals(page, FamilyClock.EntryPage.parse(page.toJson()))
        assertNull(FamilyClock.EntryPage.parse(FamilyClock.okJson(false, why = "gone")))
        assertEquals(listOf("a", "b c"), FamilyClock.EntryRow.tagsOf(" a, b c ,,"))
    }

    @Test fun aRowActNamesItsMetricAndItsEntryAndNothingElse() {
        val row = FamilyClock.EntryRow("ignored", 9_000L, whole = 600, tags = listOf("a,b", " c "), note = " x ")
        val edit = FamilyClock.RowAct.parse(FamilyClock.RowAct("m1", "e1", row).toJson())!!
        assertFalse(edit.delete)
        // the row is the entry named, never another one smuggled inside it; tags and note are cleaned
        assertEquals("e1", edit.row!!.uid); assertEquals(listOf("a b", "c"), edit.row!!.tags); assertEquals("x", edit.row!!.note)
        val del = FamilyClock.RowAct.parse(FamilyClock.RowAct("m1", "e1").toJson())!!
        assertTrue(del.delete); assertEquals("m1", del.metric); assertEquals("e1", del.entry)
        // no metric, no entry, no value, no time, an unknown act: not an act
        assertNull(FamilyClock.RowAct.parse("""{"entry":"e1","do":"delete"}"""))
        assertNull(FamilyClock.RowAct.parse("""{"metric":"m1","do":"delete"}"""))
        assertNull(FamilyClock.RowAct.parse("""{"metric":"m1","entry":"e1","do":"edit","row":{"uid":"e1","at":5}}"""))
        assertNull(FamilyClock.RowAct.parse("""{"metric":"m1","entry":"e1","do":"edit","row":{"uid":"e1","int":5}}"""))
        assertNull(FamilyClock.RowAct.parse("""{"metric":"m1","entry":"e1","do":"purge"}"""))
        // the old guard stands where it stood: clock-entry-delete still names eutime's own entries only
        assertNull(FamilyClock.parseEntryDelete(FamilyClock.entryDeleteJson("e-typed-in-eumeter")))
    }
}
