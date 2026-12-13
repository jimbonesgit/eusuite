package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTest {
    private fun at(wall: Long, boot: Int = 2) = Mark(wall, wall - 1_000_000, boot)

    @Test fun severalAtOnce() {
        val b = Book().start("a", at(2_000_000)).start("b", at(2_005_000)).lap("a", at(2_010_000)).pause("b", at(2_010_000))
        assertEquals(listOf("a", "b"), b.live.map { it.id })
        assertEquals(10_000, b.stopwatch("a")!!.elapsed(at(2_010_000)))
        assertEquals(5_000, b.stopwatch("b")!!.elapsed(at(2_090_000)))
        assertEquals(1, b.stopwatch("a")!!.laps().size)
    }

    @Test fun endingMakesOneRunRowAndOneRowPerLap() {
        val b = Book().start("a", at(2_000_000)).start("b", at(2_000_000))
            .lap("a", at(2_010_000)).pause("a", at(2_015_000)).resume("a", at(2_020_000)).lap("a", at(2_030_000))
            .end("a", at(2_032_000), zoneMin = 60)
        assertEquals(listOf("b"), b.live.map { it.id })
        assertEquals(listOf(RunRow("a", 2_000_000, 2_032_000, 27_000, 5_000, 60)), b.runs)
        assertEquals(listOf(LapRow("a", 1, 2_010_000, 10_000, 10_000), LapRow("a", 2, 2_030_000, 25_000, 15_000)), b.laps)
        // ending what isn't there changes nothing
        assertEquals(b, b.end("zzz", at(2_040_000), 0))
    }

    @Test fun startNowDecideLater() {
        var b = Book().start("a", at(2_000_000)).label("a", "  Reading ", listOf("books", " Books", "", "focus;deep"))
        assertEquals("Reading", b.stopwatch("a")!!.name)
        assertEquals(listOf("books", "focus deep"), b.stopwatch("a")!!.tags)
        b = b.end("a", at(2_060_000), 0)
        assertEquals("Reading", b.run("a")!!.name)
        b = b.label("a", "Reading Plato", listOf("books", "philosophy"))
        assertEquals("Reading Plato", b.run("a")!!.name)
        assertEquals(listOf("books", "philosophy"), b.run("a")!!.tags)
    }

    @Test fun deleteTakesItsLaps() {
        val b = Book().start("a", at(2_000_000)).lap("a", at(2_001_000)).end("a", at(2_002_000), 0)
            .start("b", at(2_003_000)).lap("b", at(2_004_000)).end("b", at(2_005_000), 0)
            .delete("a")
        assertNull(b.run("a"))
        assertEquals(listOf("b"), b.runs.map { it.id })
        assertTrue(b.laps.all { it.run == "b" })
    }

    @Test fun knownTagsMostUsedFirst() {
        val b = Book().start("a", at(1)).label("a", "", listOf("x", "y")).start("b", at(2)).label("b", "", listOf("y"))
        assertEquals(listOf("y", "x"), b.knownTags())
    }

    // ── the files ──

    @Test fun liveFileRoundTrips() {
        val b = Book().start("a", at(2_000_000)).label("a", "Run, \"long\"", listOf("legs", "outdoors"))
            .lap("a", at(2_010_000)).pause("a", at(2_011_000))
            .start("b", Mark(2_020_000, 55, -1))
        val text = BookFiles.writeLive(b.live)
        assertTrue(text.startsWith("run,kind,wall,mono,boot,name,tags"))
        assertEquals(b.live, BookFiles.readLive(text))
    }

    @Test fun historyFilesRoundTrip() {
        val b = Book().start("a", at(2_000_000)).lap("a", at(2_010_000)).end("a", at(2_020_000), -300)
            .label("a", "Line one\nline two", listOf("a;b", "c"))
        val runs = BookFiles.readRuns(BookFiles.writeRuns(b.runs))
        val laps = BookFiles.readLaps(BookFiles.writeLaps(b.laps))
        assertEquals(b.runs, runs)
        assertEquals(b.laps, laps)
        assertEquals("Line one line two", runs[0].name)
        assertEquals(listOf("a b", "c"), runs[0].tags)
    }

    @Test fun readingNeverThrows() {
        assertEquals(emptyList<Stopwatch>(), BookFiles.readLive(null))
        assertEquals(emptyList<RunRow>(), BookFiles.readRuns(""))
        val messy = "run,kind,wall,mono,boot,name,tags\n" +
            "a,START,100,5,1,,\n" +
            "a,LAP,notanumber,6,1,,\n" +     // skipped
            "a,WOBBLE,120,7,1,,\n" +         // skipped
            "b,LAP,130,8,1,,\n" +            // no START: dropped
            "c,START,100,5,1,,\n" +
            "c,END,140,45,1,,\n"             // ended but never moved to history: not live
        val live = BookFiles.readLive(messy)
        assertEquals(listOf("a"), live.map { it.id })
        assertEquals(1, live[0].events.size)
        assertEquals(1, BookFiles.readLaps("run,n,at,total_ms,split_ms\nx,1,2,3,4\nbroken\n").size)
    }

    @Test fun watchText() {
        assertEquals("0:00.0", TimeText.watch(0))
        assertEquals("0:07.3", TimeText.watch(7_349))
        assertEquals("12:04.8", TimeText.watch(724_890))
        assertEquals("1:02:03.4", TimeText.watch(3_723_400))
        assertEquals("1:02:03", TimeText.watch(3_723_400, tenths = false))
        assertEquals("0:00.0", TimeText.watch(-5))
        assertEquals("1 h 02 min 03 s", TimeText.length(3_723_400))
        assertEquals("1 h 00 min 00 s", TimeText.length(3_600_000))
        assertEquals("1 h", TimeText.set(3_600_000))
        assertEquals("1 h 30 min", TimeText.set(5_400_000))
        assertEquals("1 h 00 min 05 s", TimeText.set(3_605_000))
        assertEquals("5 min", TimeText.set(300_000))
        assertEquals("4 min 07 s", TimeText.length(247_000))
        assertEquals("12 s", TimeText.length(12_900))
    }

    @Test fun tagParsing() {
        assertEquals(listOf("work", "reading", "run"), Tags.parse("work, reading;  run,,"))
    }
}
