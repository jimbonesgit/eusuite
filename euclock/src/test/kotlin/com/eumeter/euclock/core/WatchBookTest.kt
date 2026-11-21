package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stopwatches you keep (docs/EUCLOCK.md §8): pause, resume, reset, record, the tie and its queue. */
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

    @Test fun tiedWhileRunningTheRunGoesThereAtReset() {
        var b = WatchBook().add("r", "Reading", 0L).start("r", "run1", at(2_000_000))
        b = b.tie("r", reading)                       // chosen while it runs
        b = b.reset("r", at(2_600_000), 0).first
        assertEquals(1, b.outbox.size)
        assertEquals(reading, b.outbox.single().tie)
        assertEquals("run1", b.outbox.single().run.id)
        assertEquals(1, b.waiting("r").size)
        // eumeter took it: off the queue, and the stopwatch says where it went
        b = b.sent("run1", "Reading")
        assertTrue(b.outbox.isEmpty())
        assertEquals("Reading", b.watch("r")!!.lastInto)
        // the tie stays for the next run
        b = b.start("r", "run2", at(3_000_000)).reset("r", at(3_100_000), 0).first
        assertEquals(listOf("run2"), b.outbox.map { it.run.id })
        assertEquals("", b.watch("r")!!.lastInto)
    }

    @Test fun theTieCanBeChangedOrRemoved() {
        var b = WatchBook().add("r", "Reading", 0L).tie("r", reading)
        b = b.tie("r", Tie("m2", "Study"))
        assertEquals("Study", b.watch("r")!!.tie!!.metricName)
        b = b.tie("r", null)
        assertNull(b.watch("r")!!.tie)
        assertTrue(b.start("r", "x", at(2_000_000)).reset("r", at(2_100_000), 0).first.outbox.isEmpty())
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
        b = b.reset(Watch.GENERAL, at(2_100_000), 0).first
        assertEquals(listOf("g1"), b.outbox.map { it.run.id })
        assertNull(b.watch(Watch.GENERAL)!!.tie)
        b = b.start(Watch.GENERAL, "g2", at(3_000_000)).reset(Watch.GENERAL, at(3_100_000), 0).first
        assertEquals(listOf("g1"), b.outbox.map { it.run.id })
    }

    @Test fun aGoneMetricUntiesAndKeepsTheRun() {
        var b = WatchBook().add("r", "Reading", 0L).tie("r", reading).start("r", "run1", at(2_000_000)).reset("r", at(2_100_000), 0).first
        b = b.metricGone(b.outbox.single())
        assertTrue(b.outbox.isEmpty())
        assertNull(b.watch("r")!!.tie)
        assertEquals("run1", b.watch("r")!!.last!!.id)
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
        assertEquals("Reading · 00:00–00:45 · paused 5 min 00 s · 2 laps 20:00, 18:00 · evening", EntryNote.of(r, laps))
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
        k.start(id); k.tie(id, Tie("m", "Reading")); t += 90_000; k.reset(id)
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
}
