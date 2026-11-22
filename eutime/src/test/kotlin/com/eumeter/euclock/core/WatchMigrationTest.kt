package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The old book (live.csv, runs.csv, laps.csv, assigned.csv) becomes stopwatches; nothing is lost. */
class WatchMigrationTest {
    private fun at(wall: Long) = Mark(wall, wall - 1_000_000, 2)

    /** An old book as its files had it, read back by the old readers (the real path on the phone). */
    private fun oldBook(): Book {
        var b = Book()
            // history: two Reading runs (the newer given to a metric), one unnamed, one Piano with laps
            .start("r1", at(1_000_000)).label("r1", "Reading", listOf("books")).end("r1", at(1_600_000), 60)
            .start("r2", at(2_000_000)).label("r2", "Reading", listOf("books")).end("r2", at(2_900_000), 60)
            .start("u1", at(3_000_000)).end("u1", at(3_100_000), 60)
            .start("p1", at(4_000_000)).label("p1", "Piano", emptyList()).lap("p1", at(4_010_000)).end("p1", at(4_020_000), 60)
            // still going: one unnamed (paused), one unnamed running, one named "Piano" running
            .start("live1", at(5_000_000)).pause("live1", at(5_010_000))
            .start("live2", at(5_100_000))
            .start("live3", at(5_200_000)).label("live3", "piano", emptyList())
        b = b.assign(Assigned("r2", "m-reading", "Reading", 9_000L))
            .assign(Assigned("live3", "m-piano", "Piano practice", 0L))     // chosen while it ran
            .assign(Assigned("p1", "m-piano", "Piano practice", 0L))        // waiting since a notification stop
            .assign(Assigned("u1", "", "", 0L))                             // "choose in eumeter": no metric to send to
        // through the files, as on the phone
        return Book(
            live = BookFiles.readLive(BookFiles.writeLive(b.live)),
            runs = BookFiles.readRuns(BookFiles.writeRuns(b.runs)),
            laps = BookFiles.readLaps(BookFiles.writeLaps(b.laps)),
            assigned = BookFiles.readAssigned(BookFiles.writeAssigned(b.assigned)),
        )
    }

    private fun migrate(): WatchBook {
        var n = 0
        return WatchMigration.from(oldBook(), { "w${++n}" }, now = 10_000_000L)
    }

    @Test fun liveStopwatchesKeepTheirRuns() {
        val b = migrate()
        val g = b.watch(Watch.GENERAL)!!
        assertEquals("live1", g.run!!.id)
        assertTrue(g.paused)
        assertEquals(10_000, g.elapsed(at(9_000_000)))
        val second = b.watches.first { it.run?.id == "live2" }
        assertEquals("Stopwatch 2", second.name)
        assertTrue(second.running)
        val piano = b.watches.first { it.run?.id == "live3" }
        assertEquals("piano", piano.name)
        // the metric chosen while it ran is its tie now
        assertEquals(Tie("m-piano", "Piano practice"), piano.tie)
    }

    @Test fun everyNameInTheHistoryBecomesAStopwatchWithItsLastRun() {
        val b = migrate()
        val reading = b.watches.single { it.name == "Reading" }
        assertEquals("r2", reading.last!!.id)
        assertEquals(listOf("books"), reading.last!!.tags)
        assertEquals(Tie("m-reading", "Reading"), reading.tie)
        assertEquals("Reading", reading.lastInto)
        assertNull(reading.run)
        // the Piano history joins the live "piano" stopwatch (one name, one stopwatch), with its laps
        assertEquals(1, b.watches.count { it.name.equals("piano", ignoreCase = true) })
        val piano = b.watches.single { it.name.equals("piano", ignoreCase = true) }
        assertEquals("p1", piano.last!!.id)
        assertEquals(1, piano.lastLaps.size)
        // the unnamed history run is the general stopwatch's last run
        assertEquals("u1", b.watch(Watch.GENERAL)!!.last!!.id)
    }

    @Test fun aWaitingRunGoesToEumeterNextTime() {
        val b = migrate()
        val piano = b.watches.single { it.name.equals("piano", ignoreCase = true) }
        assertEquals(1, b.outbox.size)
        val o = b.outbox.single()
        assertEquals("p1", o.run.id)
        assertEquals(piano.id, o.watch)
        assertEquals("m-piano", o.tie.metricUid)
        // sent: the stopwatch's last run says where it went
        assertEquals("Piano practice", b.sent("p1", "Piano practice").watch(piano.id)!!.lastInto)
    }

    @Test fun theMigratedBookIsWrittenAndReadBackWhole() {
        val b = migrate()
        assertEquals(b, WatchBook.parse(b.toJson()))
        assertEquals(Watch.GENERAL, b.watches.first().id)
    }

    @Test fun anEmptyOldBookIsJustTheGeneralStopwatch() {
        val b = WatchMigration.from(Book(), { "x" }, 0L)
        assertEquals(listOf(Watch.GENERAL), b.watches.map { it.id })
        assertTrue(b.outbox.isEmpty())
    }
}
