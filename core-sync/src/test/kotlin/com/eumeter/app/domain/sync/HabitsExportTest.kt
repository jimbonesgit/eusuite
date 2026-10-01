package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HabitsExportTest {

    private fun zip(vararg files: Pair<String, String>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return ByteArrayInputStream(out.toByteArray())
    }

    private fun parse(vararg files: Pair<String, String>) = HabitsExport.parse(zip(*files))

    // Habits.csv as Loop 2.3.1 writes it.
    private val newHabits = "Position,Name,Type,Question,Description,FrequencyNumerator,FrequencyDenominator,Color,Unit,Target Type,Target Value,Archived?\n" +
        "001,Meditate,YES_NO,Did you meditate?,,1,1,#FF8F00,,,,false\n" +
        "002,Run,NUMERICAL,How far?,,1,1,#00897B,km,AT_LEAST,5.0,false\n"

    @Test
    fun `yes-no habit from the root table - only a real check becomes a check-in`() {
        val p = parse(
            "Habits.csv" to newHabits,
            "Checkmarks.csv" to "Date,Meditate,Run,\n2024-03-03,2,0,\n2024-03-02,1,5000,\n2024-03-01,0,0,\n2024-02-29,3,3,\n2024-02-28,-1,-1,\n",
        )
        val h = p.habits.first { it.name == "Meditate" }
        assertFalse(h.numeric)
        assertNull(h.unit)
        assertEquals(listOf("2024-02-28", "2024-02-29", "2024-03-01", "2024-03-02", "2024-03-03"), h.days.map { it.date })
        assertEquals(listOf("2024-03-03"), HabitsExport.checkIns(h).map { it.date })
        assertNull(HabitsExport.checkIns(h).single().amount)
    }

    @Test
    fun `numerical habit - amount is the value over a thousand, and a skip is not 0_003`() {
        val p = parse(
            "Habits.csv" to newHabits,
            "Checkmarks.csv" to "Date,Meditate,Run,\n2024-03-03,2,0,\n2024-03-02,1,5000,\n2024-03-01,0,2500,\n2024-02-29,3,3,\n",
        )
        val h = p.habits.first { it.name == "Run" }
        assertTrue(h.numeric)
        assertEquals("km", h.unit)
        val ins = HabitsExport.checkIns(h)
        assertEquals(listOf("2024-03-01", "2024-03-02"), ins.map { it.date })
        assertEquals(listOf(2.5, 5.0), ins.map { it.amount })
    }

    @Test
    fun `2_3_1 writes the states as words, in per-habit files with notes`() {
        val p = parse(
            "Habits.csv" to newHabits,
            "001 Meditate/Checkmarks.csv" to "Date,Value,Notes\n2024-03-03,YES_MANUAL,\"calm, for once\"\n2024-03-02,YES_AUTO,\n2024-03-01,NO,\n2024-02-29,SKIP,\n2024-02-28,UNKNOWN,\n",
            "001 Meditate/Scores.csv" to "Date,Score\n2024-03-03,0.1000\n",
            "002 Run/Checkmarks.csv" to "Date,Value,Notes\n2024-03-03,7250,\n2024-03-02,SKIP,\n2024-03-01,NO,\n",
            "Scores.csv" to "Date,Meditate,Run,\n2024-03-03,0.1,0.2,\n",
            "Checkmarks.csv" to "Date,Meditate,Run,\n2024-03-03,YES_MANUAL,7250,\n",
        )
        assertEquals(listOf("Meditate", "Run"), p.habits.map { it.name })
        val med = HabitsExport.checkIns(p.habits[0])
        assertEquals(listOf("2024-03-03"), med.map { it.date })
        assertEquals("calm, for once", med.single().note)
        val run = HabitsExport.checkIns(p.habits[1])
        assertEquals(listOf(7.25), run.map { it.amount })
        assertTrue(p.warnings.toString(), p.warnings.isEmpty())
    }

    @Test
    fun `per-habit folders give the exact name a comma would break in the root table`() {
        val habits = "Position,Name,Question,Description,NumRepetitions,Interval,Color\n" +
            "001,\"Read, write\",,,1,1,#FF8F00\n" +
            "002,\"Say \"\"no\"\"\",,,1,1,#FF8F00\n"
        val p = parse(
            "Habits.csv" to habits,
            // Loop writes names raw here: three cells for two habits.
            "Checkmarks.csv" to "Date,Read, write,Say \"no\",\n2024-03-03,2,2,\n",
            "001 Read write/Checkmarks.csv" to "2024-03-03,2\n2024-03-02,0\n",
            "002 Say no/Checkmarks.csv" to "2024-03-03,2\n",
        )
        assertEquals(listOf("Read, write", "Say \"no\""), p.habits.map { it.name })
        assertEquals(1, HabitsExport.checkIns(p.habits[0]).size)
    }

    @Test
    fun `quoted names and trailing commas in the root table`() {
        val p = parse(
            "Checkmarks.csv" to "﻿Date,\"Read, write\",Plain,\r\n2024-03-03,2,0,\r\n2024-03-02,0,2,\r\n\r\n",
        )
        assertEquals(listOf("Read, write", "Plain"), p.habits.map { it.name })
        assertEquals(listOf("2024-03-03"), HabitsExport.checkIns(p.habits[0]).map { it.date })
        assertEquals(listOf("2024-03-02"), HabitsExport.checkIns(p.habits[1]).map { it.date })
    }

    @Test
    fun `old-style Habits_csv has no Type - an amount is told by its values`() {
        val habits = "Position,Name,Question,Description,NumRepetitions,Interval,Color\n" +
            "001,Meditate,Did you?,,1,1,#FF8F00\n" +
            "002,Water,How much?,,1,1,#00897B\n"
        val p = parse(
            "Habits.csv" to habits,
            "Checkmarks.csv" to "Date,Meditate,Water,\n2024-03-03,2,1500,\n2024-03-02,1,0,\n",
        )
        assertFalse(p.habits[0].numeric)
        assertTrue(p.habits[1].numeric)
        assertNull(p.habits[1].unit)
        assertEquals(listOf(1.5), HabitsExport.checkIns(p.habits[1]).map { it.amount })
        assertTrue(p.warnings.toString(), p.warnings.isEmpty())
    }

    @Test
    fun `missing Habits_csv - yes-no unless clearly amounts, and it says so`() {
        val p = parse("Checkmarks.csv" to "Date,A,B\n2024-03-03,2,250\n2024-03-02,0,0\n")
        assertEquals(listOf(false, true), p.habits.map { it.numeric })
        assertTrue(p.warnings.any { "Habits.csv" in it })
    }

    @Test
    fun `missing root table falls back to the folders, named by their folder`() {
        val p = parse("001 Morning run/Checkmarks.csv" to "2024-03-03,2\n2024-03-02,2\n")
        assertEquals("Morning run", p.habits.single().name)
        assertEquals(2, HabitsExport.checkIns(p.habits.single()).size)
    }

    @Test
    fun `duplicate names get a suffix, in file order`() {
        val p = parse("Checkmarks.csv" to "Date,Run,run,Run,\n2024-03-03,2,2,2,\n")
        assertEquals(listOf("Run", "run ·2", "Run ·3"), p.habits.map { it.name })
    }

    @Test
    fun `unknown columns, bad dates and a re-packed zip are tolerated`() {
        val p = parse(
            "Loop Habits CSV 2024-03-03/Habits.csv" to "Extra,Name,Position,Type,Unit\nx,Steps,001,NUMERICAL,steps\n",
            "Loop Habits CSV 2024-03-03/Checkmarks.csv" to "Date,Steps,\nnot-a-date,5,\n2024-02-30,5,\n2024-03-03,9000000,\n",
        )
        val h = p.habits.single()
        assertEquals("steps", h.unit)
        assertEquals(listOf(9000.0), HabitsExport.checkIns(h).map { it.amount })
        assertTrue(p.warnings.any { "left out" in it })
    }

    @Test
    fun `something that is not an export has no habits`() {
        assertTrue(HabitsExport.parse(ByteArrayInputStream("hello".toByteArray())).habits.isEmpty())
        assertTrue(parse("notes/readme.txt" to "hi").habits.isEmpty())
    }

    @Test
    fun `identities are derived - the same fact is the same uid, different facts differ`() {
        val p = parse("Checkmarks.csv" to "Date,Run,Read,\n2024-03-03,2,2,\n")
        val (run, read) = p.habits
        assertEquals("habits-import-Run", HabitsExport.metricName(run))
        assertEquals(HabitsExport.metricUid(run), HabitsExport.metricUid(run.copy(days = emptyList())))
        assertNotEquals(HabitsExport.metricUid(run), HabitsExport.metricUid(read))
        assertNotEquals(HabitsExport.entryUid(run, "2024-03-03"), HabitsExport.entryUid(run, "2024-03-04"))
        assertNotEquals(HabitsExport.entryUid(run, "2024-03-03"), HabitsExport.entryUid(read, "2024-03-03"))
        val uid = HabitsExport.entryUid(run, "2024-03-03")
        assertTrue(uid, uid.length == 32 && uid.startsWith("i0"))
        assertFalse(SyncStamp.isResetUid(uid))
        // The separator keeps ("a", "b") apart from ("a@b") and from ("ab").
        assertNotEquals(SyncStamp.importUid("s", "a", "b"), SyncStamp.importUid("s", "a@b"))
        assertNotEquals(SyncStamp.importUid("s", "a", "b"), SyncStamp.importUid("s", "ab"))
    }

    @Test
    fun `a second run has nothing new, and what was deleted stays deleted`() {
        val parsed = parse(
            "Checkmarks.csv" to "Date,Run,Read,Gone,\n2024-03-03,2,2,2,\n2024-03-02,2,0,2,\n2024-03-01,2,2,0,\n",
        )
        val first = HabitsExport.plan(parsed, { HabitsExport.Standing.NEW }, { _, _ -> false })
        assertEquals(3, first.habits.size)
        assertEquals(7, first.checkIns)
        assertEquals(7, first.fresh)
        assertEquals(0, first.alreadyHere)
        assertEquals("2024-03-01", first.firstDate)
        assertEquals("2024-03-03", first.lastDate)
        assertFalse(first.nothingNew)

        // The record after that import — minus a whole habit the person
        // deleted, and with one day of another tombstoned (still "there").
        val gone = HabitsExport.metricUid(parsed.habits[2])
        val stored = first.habits.flatMap { p -> p.fresh.map { HabitsExport.entryUid(p.habit, it.date) } }.toSet()
        val second = HabitsExport.plan(
            parsed,
            { if (it == gone) HabitsExport.Standing.DELETED else HabitsExport.Standing.HERE },
            { _, e -> e in stored },
        )
        assertTrue(second.nothingNew)
        assertEquals(0, second.fresh)
        assertEquals(5, second.alreadyHere)

        // A newer export of the same habits adds only the new day.
        val later = parse(
            "Checkmarks.csv" to "Date,Run,Read,Gone,\n2024-03-04,2,0,2,\n2024-03-03,2,2,2,\n2024-03-02,2,0,2,\n2024-03-01,2,2,0,\n",
        )
        val third = HabitsExport.plan(
            later,
            { if (it == gone) HabitsExport.Standing.DELETED else HabitsExport.Standing.HERE },
            { _, e -> e in stored },
        )
        assertEquals(listOf("2024-03-04"), third.habits[0].fresh.map { it.date })
        assertEquals(1, third.fresh)
        assertTrue(third.habits[2].fresh.isEmpty())
    }

    @Test
    fun `a year of days gives a year of distinct uids`() {
        val h = HabitsExport.Habit("Run", false, null, emptyList())
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { clear(); set(2020, 0, 1) }
        val uids = List(3660) {
            val d = "%04d-%02d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
            cal.add(Calendar.DAY_OF_MONTH, 1)
            HabitsExport.entryUid(h, d)
        }
        assertEquals(uids.size, uids.toSet().size)
    }

    @Test
    fun `noon is local noon on that date, either side of a clock change`() {
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        for (date in listOf("2024-03-30", "2024-03-31", "2024-10-27", "2024-07-01")) {
            val ms = HabitsExport.noonMillis(date, berlin)!!
            val cal = GregorianCalendar(berlin).apply { timeInMillis = ms }
            assertEquals(12, cal.get(Calendar.HOUR_OF_DAY))
            assertEquals(date, "%04d-%02d-%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)))
        }
        assertNull(HabitsExport.noonMillis("2024-02-30", berlin))
    }
}
