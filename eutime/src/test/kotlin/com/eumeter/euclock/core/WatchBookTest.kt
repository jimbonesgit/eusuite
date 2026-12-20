package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stopwatches you keep (docs/EUTIME.md §8): pause, resume, reset (never records), record, the link — set, changed, removed — and its queue. */
class WatchBookTest {
    private fun at(wall: Long, boot: Int = 2) = Mark(wall, wall - 1_000_000, boot)
    private val reading = Tie("m-reading", "Reading")

    @Test fun theGeneralStopwatchIsAlwaysThereAndFirst() {
        val b = WatchBook.of(listOf(Watch("x", "Piano")))
        assertEquals(listOf(Watch.GENERAL, "x"), b.watches.map { it.id })
        assertEquals(b, b.remove(Watch.GENERAL))
        assertEquals("Stopwatch", b.watch(Watch.GENERAL)!!.title)
    }

    @Test fun pauseAndResumeAlwaysWork() {
        var b = WatchBook().add("r", "Reading", 0L).start("r", "run1", at(2_000_000))
        assertTrue(b.watch("r")!!.running)
        b = b.pause("r", at(2_010_000))
        assertTrue(b.watch("r")!!.paused)
        assertEquals(10_000, b.watch("r")!!.elapsed(at(2_090_000)))
        // Start on a paused one carries on (the tile's one button), as Resume does
        b = b.start("r", "ignored", at(2_100_000))
        assertTrue(b.watch("r")!!.running)
        assertEquals("run1", b.watch("r")!!.run!!.id)
        assertEquals(15_000, b.watch("r")!!.elapsed(at(2_105_000)))
    }

    @Test fun resetBringsItBackToZeroAndKeepsTheStopwatchAndTheRun() {
        var b = WatchBook().add("r", "Reading", 0L, listOf("evening"))
            .start("r", "run1", at(2_000_000)).lap("r", at(2_010_000)).lap("r", at(2_030_000))
        val (after, ended) = b.reset("r", at(2_045_000), zoneMin = 60)
        b = after
        val w = b.watch("r")!!
        assertNull(w.run)
        assertEquals(0L, w.elapsed(at(3_000_000)))
        assertEquals(RunRow("run1", 2_000_000, 2_045_000, 45_000, 0, 60, "Reading", listOf("evening")), w.last)
        assertEquals(2, w.lastLaps.size)
        assertEquals(w.last, ended!!.first)
        // untied: nothing goes anywhere, the run waits on the stopwatch
        assertTrue(b.outbox.isEmpty())
        // and it can be started again: the same stopwatch, a new run
        b = b.start("r", "run2", at(4_000_000))
        assertEquals("run2", b.watch("r")!!.run!!.id)
        assertEquals("run1", b.watch("r")!!.last!!.id)
    }

    @Test fun aRunUnderASecondIsNoRun() {
        val (b, ended) = WatchBook().start(Watch.GENERAL, "r", at(2_000_000)).reset(Watch.GENERAL, at(2_000_400), 0)
        assertNull(ended)
        assertNull(b.watch(Watch.GENERAL)!!.run)
        assertNull(b.watch(Watch.GENERAL)!!.last)
    }

    @Test fun linkedWhileRunningTheRunGoesThereAtRecord() {
        var b = WatchBook().add("r", "Reading", 0L).start("r", "run1", at(2_000_000))
        b = b.tie("r", reading)                       // chosen while it runs
        b = b.record("r", at(2_600_000), 0).first
        assertEquals(1, b.outbox.size)
        assertEquals(reading, b.outbox.single().tie)
        assertEquals("run1", b.outbox.single().run.id)
        assertEquals(1, b.waiting("r").size)
        // eumeter took it: off the queue, and the stopwatch says where it went
        b = b.sent("run1", "Reading")
        assertTrue(b.outbox.isEmpty())
        assertEquals("Reading", b.watch("r")!!.lastInto)
        assertEquals(EntryUid.of("run1", "m-reading"), b.watch("r")!!.lastEntry)
        // the link stays for the next run
        b = b.start("r", "run2", at(3_000_000)).record("r", at(3_100_000), 0).first
        assertEquals(listOf("run2"), b.outbox.map { it.run.id })
        assertEquals("", b.watch("r")!!.lastInto)
    }

    /** Jim, 2026-11-22: "seems like can't cancel at all until delinking from a metric? Why". */
    @Test fun resetOnALinkedStopwatchRecordsNothingAndKeepsTheLink() {
        var b = WatchBook().add("r", "Reading", 0L).tie("r", reading).start("r", "run1", at(2_000_000))
        b = b.reset("r", at(2_600_000), 0).first
        assertTrue(b.outbox.isEmpty())                 // let go: nothing on its way to eumeter
        assertNull(b.watch("r")!!.run)
        assertEquals(reading, b.watch("r")!!.tie)      // still linked: no unlinking was needed
        assertEquals("run1", b.watch("r")!!.last!!.id) // and the run is not lost: a Reset meant as a Record…
        b = b.recordLast("r", reading)                 // …is one tap from put right
        assertEquals(listOf("run1"), b.outbox.map { it.run.id })
    }

    /** The acts every surface shows (tile, page, notification): Reset is there whenever a run is, linked or not. */
    @Test fun aRunInProgressAlwaysHasResetAndALinkedOneHasRecordToo() {
        val idle = Watch("r", "Reading")
        val running = idle.copy(run = Stopwatch.start("x", at(2_000_000)))
        val paused = running.copy(run = running.run!!.pause(at(2_010_000)))
        fun kinds(w: Watch, records: Boolean = true) = com.eumeter.euclock.WatchActs.of(w, records).map { it.kind }
        for (w in listOf(running, paused, running.copy(tie = reading), paused.copy(tie = reading))) {
            assertTrue(com.eumeter.euclock.WatchActs.RESET in kinds(w))
            assertEquals(w.tie != null, com.eumeter.euclock.WatchActs.RECORD in kinds(w))
            assertEquals(w.tie == null, com.eumeter.euclock.WatchActs.LINK in kinds(w))
        }
        assertEquals(listOf("toggle", "lap", "record", "reset"), kinds(running.copy(tie = reading)))
        assertEquals(listOf("toggle", "record", "reset"), kinds(paused.copy(tie = reading)))
        // without eumeter: no word about recording anywhere, and Reset all the same
        assertEquals(listOf("toggle", "lap", "reset"), kinds(running.copy(tie = reading), records = false))
        // at rest: Start; a named one with no link offers one; a last run recorded nowhere offers itself too
        assertEquals(listOf("toggle", "link"), kinds(idle))
        assertEquals(listOf("toggle"), kinds(idle.copy(tie = reading)))
        val last = RunRow("x", 0, 60_000, 60_000, 0, 0)
        assertEquals(listOf("toggle", "record-last", "link"), kinds(idle.copy(last = last)))
        assertEquals(listOf("toggle"), kinds(idle.copy(tie = reading, last = last, lastTie = reading)))
        // the three a notification holds are the ones kept first: start/pause, Reset, Record
        assertEquals(setOf("toggle", "reset", "record"), com.eumeter.euclock.WatchActs.of(running.copy(tie = reading), true).sortedBy { it.keep }.take(3).map { it.kind }.toSet())
    }

    /** "You can't change what a metric was? Misclicks ever happen?" — the link, and where a run already is. */
    @Test fun aRecordedRunCanBeMovedToAnotherMetricOrTakenOut() {
        val study = Tie("m-study", "Study")
        var b = WatchBook().add("r", "Reading", 0L).tie("r", reading).start("r", "run1", at(2_000_000)).record("r", at(2_100_000), 0).first
        b = b.sent("run1", "Reading")
        val was = b.watch("r")!!.lastEntry
        // moved: out of Reading, into Study
        b = b.recordLast("r", study)
        assertEquals(listOf(was), b.removals)
        assertEquals(study, b.outbox.single().tie)
        b = b.removed(was).sent("run1", "Study")
        assertEquals(study, b.watch("r")!!.lastTie)
        assertEquals(EntryUid.of("run1", "m-study"), b.watch("r")!!.lastEntry)
        // taken out again: recorded nowhere, the run still here
        b = b.unrecordLast("r")
        assertEquals(listOf(EntryUid.of("run1", "m-study")), b.removals)
        assertNull(b.watch("r")!!.lastTie)
        assertEquals("run1", b.watch("r")!!.last!!.id)
        // on its way and not wanted after all: off the queue, nothing to take out
        var c = WatchBook().add("r", "Reading", 0L).tie("r", reading).start("r", "run1", at(2_000_000)).record("r", at(2_100_000), 0).first
        c = c.unrecordLast("r")
        assertTrue(c.outbox.isEmpty()); assertTrue(c.removals.isEmpty())
    }

    @Test fun aNumberMetricKeepsItsUnitOnTheLinkAndTheEntry() {
        val minutes = Tie("m-min", "Minutes read", "min")
        assertEquals("Minutes read (minutes)", minutes.words)
        var b = WatchBook().add("r", "Reading", 0L, listOf("evening")).tie("r", minutes).start("r", "run1", at(2_000_000)).record("r", at(2_754_000), 0).first
        val e = RunEntry.of(b.outbox.single())
        assertEquals(754L, e.secs); assertEquals("min", e.unit); assertEquals(listOf("evening"), e.tags)
        assertEquals("m-min", e.metricUid); assertEquals(EntryUid.of("run1", "m-min"), e.entry)
        assertEquals(minutes, WatchBook.parse(b.toJson())!!.watch("r")!!.tie)
        // the unit changed for the same metric: the same entry, sent again
        b = b.sent("run1", "Minutes read").recordLast("r", minutes.copy(unit = "s"))
        assertTrue(b.removals.isEmpty())
        assertEquals("s", RunEntry.of(b.outbox.single()).unit)
        assertEquals(EntryUid.of("run1", "m-min"), b.outbox.single().entryUid)
    }

    /** "Why are tags for a whole metric but can't for any given run? Or delete or change history?" */
    @Test fun aRunsOwnTagsLengthAndStartCanBeChangedAndItCanBeDeleted() {
        var b = WatchBook().add("r", "Reading", 0L, listOf("evening")).tie("r", reading).start("r", "run1", at(2_000_000)).record("r", at(2_100_000), 0).first
        b = b.sent("run1", "Reading")
        b = b.editLast("run1") { RunEdit.apply(it, started = 1_000_000, elapsedMs = 50_000, tags = listOf("novel", "novel ", "")) }
        val last = b.watch("r")!!.last!!
        assertEquals(listOf("novel"), last.tags)
        assertEquals(listOf("evening"), b.watch("r")!!.tags)        // the stopwatch's own tags are not the run's
        assertEquals(1_000_000L, last.started); assertEquals(50_000L, last.elapsedMs); assertEquals(1_050_000L, last.ended)
        // recorded: eumeter's entry is changed too (the same entry, sent again)
        assertEquals(EntryUid.of("run1", "m-reading"), b.outbox.single().entryUid)
        assertEquals(listOf("novel"), RunEntry.of(b.outbox.single()).tags)
        b = b.sent("run1", "Reading")
        // deleted: gone here, and its entry is to be taken out of eumeter
        b = b.deleteLast("run1")
        assertNull(b.watch("r")!!.last)
        assertEquals(listOf(EntryUid.of("run1", "m-reading")), b.removals)
        // a run never recorded: changed and deleted here, nothing sent anywhere
        var c = WatchBook().add("r", "Reading", 0L).start("r", "run1", at(2_000_000)).reset("r", at(2_100_000), 0).first
        c = c.editLast("run1") { RunEdit.apply(it, it.started, 30_000, listOf("x")) }.deleteLast("run1")
        assertTrue(c.outbox.isEmpty()); assertTrue(c.removals.isEmpty())
    }

    /** A book written before 2026-11-22 names where the last run went, with no entry eutime can name. */
    @Test fun anOlderBookIsReadAndItsRecordedRunIsLeftToEumeter() {
        val old = """{"v":1,"watches":[{"id":"general","name":""},{"id":"r","name":"Reading","tie":{"uid":"m","name":"Reading"},
            "last":{"id":"run1","started":1,"ended":60001,"elapsed":60000,"paused":0,"zone":0,"name":"Reading","tags":[]},"lastLaps":[],"lastInto":"Reading","created":5}],"outbox":[]}"""
        val b = WatchBook.parse(old)!!
        val w = b.watch("r")!!
        assertEquals("Reading", w.lastInto); assertEquals("", w.lastEntry)
        assertEquals(Tie("m", "Reading"), w.tie)
        // deleting it here takes nothing out of eumeter (its entry cannot be named), and says so on the screen
        assertTrue(b.deleteLast("run1").removals.isEmpty())
        assertEquals("Reading", WatchBook.parse(b.toJson())!!.watch("r")!!.lastInto)
    }

    @Test fun theTieCanBeChangedOrRemoved() {
        var b = WatchBook().add("r", "Reading", 0L).tie("r", reading)
        b = b.tie("r", Tie("m2", "Study"))
        assertEquals("Study", b.watch("r")!!.tie!!.metricName)
        b = b.tie("r", null)
        assertNull(b.watch("r")!!.tie)
        // unlinked: Record is exactly a Reset, nothing goes anywhere
        assertTrue(b.start("r", "x", at(2_000_000)).record("r", at(2_100_000), 0).first.outbox.isEmpty())
    }

    @Test fun theGeneralStopwatchRecordsOneRunAfterTheFact() {
        var b = WatchBook().start(Watch.GENERAL, "g1", at(2_000_000)).reset(Watch.GENERAL, at(2_300_000), 0).first
        assertTrue(b.outbox.isEmpty())
        b = b.recordLast(Watch.GENERAL, reading)
        assertEquals(listOf("g1"), b.outbox.map { it.run.id })
        // not twice
        assertEquals(b, b.recordLast(Watch.GENERAL, reading))
        b = b.sent("g1", "Reading")
        assertEquals(b, b.recordLast(Watch.GENERAL, reading))
        // and it never became tied
        assertNull(b.watch(Watch.GENERAL)!!.tie)
    }

    @Test fun onTheGeneralStopwatchAMetricChosenWhileItRunsIsForThatRunOnly() {
        var b = WatchBook().start(Watch.GENERAL, "g1", at(2_000_000)).tie(Watch.GENERAL, reading)
        b = b.record(Watch.GENERAL, at(2_100_000), 0).first
        assertEquals(listOf("g1"), b.outbox.map { it.run.id })
        assertNull(b.watch(Watch.GENERAL)!!.tie)
        b = b.start(Watch.GENERAL, "g2", at(3_000_000)).record(Watch.GENERAL, at(3_100_000), 0).first
        assertEquals(listOf("g1"), b.outbox.map { it.run.id })
        // and a Reset ends the choice too: it was for that run
        val c = WatchBook().start(Watch.GENERAL, "g1", at(2_000_000)).tie(Watch.GENERAL, reading).reset(Watch.GENERAL, at(2_100_000), 0).first
        assertNull(c.watch(Watch.GENERAL)!!.tie); assertTrue(c.outbox.isEmpty())
    }

    /** Jim, 2026-12-20: "possible to permanently link to metric not just run by run" — the general stopwatch too. */
    @Test fun aLinkForGoodStaysOnTheGeneralStopwatchUntilRemoved() {
        var b = WatchBook().tie(Watch.GENERAL, reading, stays = true)
        b = b.start(Watch.GENERAL, "g1", at(2_000_000)).record(Watch.GENERAL, at(2_100_000), 0).first
        b = b.start(Watch.GENERAL, "g2", at(3_000_000)).record(Watch.GENERAL, at(3_100_000), 0).first
        assertEquals(listOf("g1", "g2"), b.outbox.map { it.run.id })
        assertEquals(b, WatchBook.parse(b.toJson()))
        b = b.tie(Watch.GENERAL, null)
        assertNull(b.watch(Watch.GENERAL)!!.tie); assertFalse(b.watch(Watch.GENERAL)!!.tieStays)
        // chosen for one run afterwards, it is for that run only again
        b = b.start(Watch.GENERAL, "g3", at(4_000_000)).tie(Watch.GENERAL, reading).reset(Watch.GENERAL, at(4_100_000), 0).first
        assertNull(b.watch(Watch.GENERAL)!!.tie)
    }

    /** The cause of "run by run": a last run not recorded hid the way to link. */
    @Test fun atRestWithAnUnrecordedRunTheLinkIsStillOffered() {
        val w = WatchBook().add("r", "Reading", 0L).start("r", "run1", at(2_000_000)).reset("r", at(2_100_000), 0).first.watch("r")!!
        fun kinds(w: Watch) = com.eumeter.euclock.WatchActs.of(w, true).map { it.kind }
        assertEquals(listOf("toggle", "record-last", "link"), kinds(w))
        assertEquals(listOf("toggle", "record-last"), kinds(w.copy(tie = reading)))
        assertEquals(listOf("toggle", "link"), kinds(Watch(Watch.GENERAL)))
    }

    /** The person deletes or archives the metric in eumeter, the normal way: eutime copes, and makes nothing in its place. */
    @Test fun aGoneMetricUnlinksAndKeepsTheRun() {
        var b = WatchBook().add("r", "Reading", 0L).add("p", "Plato", 0L).tie("r", reading).tie("p", reading)
            .start("r", "run1", at(2_000_000)).record("r", at(2_100_000), 0).first
        b = b.metricGone(b.outbox.single())
        assertTrue(b.outbox.isEmpty())
        assertNull(b.watch("r")!!.tie); assertNull(b.watch("p")!!.tie)   // every stopwatch linked there
        assertEquals("run1", b.watch("r")!!.last!!.id)
        assertNull(b.watch("r")!!.lastTie)
        // the next Record is a plain Reset; the run can go into another metric
        b = b.start("r", "run2", at(3_000_000)).record("r", at(3_100_000), 0).first
        assertTrue(b.outbox.isEmpty())
    }

    @Test fun theBookRoundTripsWithARunInProgress() {
        var b = WatchBook().add("r", "Reading", 5L, listOf("a", "b")).tie("r", reading)
            .start("r", "run1", at(2_000_000)).lap("r", at(2_010_000)).pause("r", at(2_020_000))
            .start(Watch.GENERAL, "g", at(2_000_000)).reset(Watch.GENERAL, at(2_050_000), 0).first
        b = b.recordLast(Watch.GENERAL, reading)
        val back = WatchBook.parse(b.toJson())!!
        assertEquals(b, back)
        assertNull(WatchBook.parse("not json"))
        assertNull(WatchBook.parse(""))
    }

    @Test fun theEntryNoteSaysWhatItWas() {
        val r = RunRow("x", 0L, 45 * 60_000L, 40 * 60_000L, 5 * 60_000L, 0, "Reading", listOf("evening"))
        val laps = listOf(LapRow("x", 1, 20 * 60_000L, 20 * 60_000L, 20 * 60_000L), LapRow("x", 2, 40 * 60_000L, 38 * 60_000L, 18 * 60_000L))
        // the run's tags are the entry's own tags (RunEntry), not words in the note
        assertEquals("Reading · 00:00–00:45 · paused 5 min 00 s · 2 laps 20:00, 18:00", EntryNote.of(r, laps))
        assertEquals(listOf("evening"), RunEntry.of(Outgoing("w", r, laps, Tie("m", "Reading"))).tags)
        assertEquals(2400L, EntryNote.secs(r))
        assertTrue(EntryNote.of(r.copy(name = "x".repeat(400)), emptyList()).length <= EntryNote.MAX)
        assertTrue(EntryNote.of(r.copy(name = ""), emptyList()).startsWith("Stopwatch · "))
    }

    @Test fun renameKeepsTheGeneralOneUnnamed() {
        val b = WatchBook().add("r", "Reading", 0L).rename("r", " Reading Plato ", listOf("x")).rename(Watch.GENERAL, "Named?", listOf("t"))
        assertEquals("Reading Plato", b.watch("r")!!.name)
        assertEquals("", b.watch(Watch.GENERAL)!!.name)
        assertEquals(listOf("t"), b.watch(Watch.GENERAL)!!.tags)
        assertFalse(b.watch("r")!!.general)
        assertNotNull(b.remove("r").watch(Watch.GENERAL))
    }
}

/** The keeper over files (the phone's and the desktop's store): migration on first start, history only when kept, the queue to eumeter. */
class WatchKeeperTest {
    private val files = HashMap<String, String>()
    private var t = 2_000_000L
    private var keep = false
    private fun keeper() = WatchKeeper(read = { files[it] }, write = { k, v -> files[k] = v },
        clock = { Mark(t, t - 1_000_000, 2) }, zoneMinAt = { 60 }, keepRuns = { keep })

    @Test fun oldFilesAreMigratedOnceAndKeptAsTheyWere() {
        val old = Book().start("a", Mark(1_000_000, 0, 2)).label("a", "Reading", emptyList()).end("a", Mark(1_100_000, 100_000, 2), 60)
            .start("b", Mark(1_500_000, 500_000, 2))
        files[WatchKeeper.LIVE] = BookFiles.writeLive(old.live)
        files[WatchKeeper.RUNS] = BookFiles.writeRuns(old.runs)
        val k = keeper()
        assertEquals("b", k.book.value.watch(Watch.GENERAL)!!.run!!.id)
        assertEquals("a", k.book.value.watches.single { it.name == "Reading" }.last!!.id)
        assertTrue(files.containsKey(WatchKeeper.WATCHES))
        // the old runs stay as Earlier runs, untouched
        assertEquals(listOf("a"), k.history.value.runs.map { it.id })
        assertEquals(BookFiles.writeRuns(old.runs), files[WatchKeeper.RUNS])
        // a second start reads the new file, never migrates again
        files[WatchKeeper.LIVE] = ""
        assertEquals(k.book.value, keeper().book.value)
    }

    @Test fun noHistoryOfEveryRunUnlessAsked() {
        val k = keeper()
        val id = k.add("Reading")
        k.start(id); t += 60_000; k.reset(id)
        assertTrue(k.history.value.runs.isEmpty())
        assertEquals(60_000L, k.book.value.watch(id)!!.last!!.elapsedMs)
        keep = true
        k.start(id); t += 30_000; k.reset(id)
        assertEquals(1, k.history.value.runs.size)
        assertEquals("Reading", k.history.value.runs.single().name)
    }

    @Test fun theQueueWaitsForEumeterAndIsSentOnce() {
        val k = keeper()
        val id = k.add("Reading")
        k.start(id); k.tie(id, Tie("m", "Reading")); t += 90_000; k.record(id)
        var asked = 0
        k.flush { asked++; WatchKeeper.Sent.Later }            // eumeter absent: it waits
        assertEquals(1, k.book.value.outbox.size)
        val sent = ArrayList<Outgoing>()
        k.flush { sent += it; WatchKeeper.Sent.Taken("Reading time") }
        assertEquals(1, sent.size)
        assertEquals(90L, EntryNote.secs(sent.single().run))
        assertTrue(k.book.value.outbox.isEmpty())
        assertEquals("Reading time", k.book.value.watch(id)!!.lastInto)
        k.flush { error("nothing left to send") }
        assertEquals(2, asked + sent.size)
    }

    /** Reset from anywhere (tile, page, notification) on a linked stopwatch: nothing is queued, nothing asked of eumeter. */
    @Test fun resetNeverReachesEumeter() {
        val k = keeper()
        val id = k.add("Reading")
        k.tie(id, Tie("m", "Reading")); k.start(id); t += 90_000
        assertEquals(90_000L, k.reset(id)!!.elapsedMs)
        assertFalse(k.waiting)
        k.flush(remove = { error("nothing to take out") }) { error("nothing to send") }
        assertEquals(Tie("m", "Reading"), k.book.value.watch(id)!!.tie)
    }

    /** The kept history: a run changed, moved, deleted — each reaching the entry eumeter has for it. */
    @Test fun aKeptRunIsChangedMovedAndDeletedThroughToEumeter() {
        keep = true
        val k = keeper()
        val id = k.add("Reading")
        k.tie(id, Tie("m", "Reading")); k.start(id); t += 60_000
        val run = k.record(id)!!.id
        k.flush { WatchKeeper.Sent.Taken("Reading") }
        val entry = EntryUid.of(run, "m")
        assertEquals(entry, k.history.value.assignedTo(run).single().entry)
        assertTrue(k.reaches(run))
        // a second run, so the first is only a kept one (no stopwatch's last)
        k.start(id); t += 30_000; k.reset(id)
        // changed: its own tags and length; the same entry goes again
        k.editRun(run, started = 1_000_000, elapsedMs = 45_000, tags = listOf("novel"))
        assertEquals(listOf("novel"), k.history.value.run(run)!!.tags)
        val resent = ArrayList<Outgoing>()
        k.flush { resent += it; WatchKeeper.Sent.Taken("Reading") }
        assertEquals(entry, resent.single().entryUid)
        assertEquals(45L, EntryNote.secs(resent.single().run))
        // moved to another metric: out of the first, into the second
        k.recordRun(run, Tie("m2", "Minutes", "min"))
        val out = ArrayList<String>(); val into = ArrayList<Outgoing>()
        k.flush(remove = { out += it; WatchKeeper.Sent.Taken("") }) { into += it; WatchKeeper.Sent.Taken("Minutes") }
        assertEquals(listOf(entry), out)
        assertEquals("m2", into.single().tie.metricUid)
        assertEquals("min", k.history.value.assignedTo(run).single().unit)
        // deleted: gone from the kept runs and taken out of eumeter
        k.deleteRun(run)
        assertNull(k.history.value.run(run))
        val gone = ArrayList<String>()
        k.flush(remove = { gone += it; WatchKeeper.Sent.Gone }) { error("nothing to send") }
        assertEquals(listOf(EntryUid.of(run, "m2")), gone)
        assertFalse(k.waiting)
        // the files read back the same (unit and entry columns)
        assertEquals(k.history.value.assigned, BookFiles.readAssigned(files[WatchKeeper.ASSIGNED]))
    }

    /** Taking an entry out waits for eumeter like a run does; a run already gone there is simply off the list. */
    @Test fun aRemovalWaitsForEumeter() {
        val k = keeper()
        val id = k.add("Reading")
        k.tie(id, Tie("m", "Reading")); k.start(id); t += 60_000
        val run = k.record(id)!!.id
        k.flush { WatchKeeper.Sent.Taken("Reading") }
        k.deleteRun(run)
        assertTrue(k.waiting)
        k.flush { error("nothing to send") }                    // no eumeter (the default remove: later): it waits
        assertTrue(k.waiting)
        assertEquals(listOf(EntryUid.of(run, "m")), WatchBook.parse(files[WatchKeeper.WATCHES])!!.removals)   // and survives a restart
        k.flush(remove = { WatchKeeper.Sent.Taken("") }) { error("nothing to send") }
        assertFalse(k.waiting)
    }
}
