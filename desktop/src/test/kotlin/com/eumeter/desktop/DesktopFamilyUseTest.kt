package com.eumeter.desktop

import com.eumeter.common.UseRows
import com.eumeter.desktop.store.DesktopFamilyUse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** euclock's clock-use rows sealed by eumeter desktop: the phone's files, day by day, once. */
class DesktopFamilyUseTest {
    private val day = 86_400_000L
    private val hour = 3_600_000L

    private fun row(kind: String, start: Long, secs: Long) = UseRows.Row(kind, "", start, start + secs * 1000, 60, "Europe/Paris", secs)

    @Test fun sealsFinishedDaysOnceAndNeverToday() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val now = java.time.LocalDate.parse("2026-11-20").toEpochDay() * day + 6 * hour   // 2026-11-18 is the last day over everywhere
        val d1 = java.time.LocalDate.parse("2026-11-17").toEpochDay() * day + 9 * hour
        val d2 = java.time.LocalDate.parse("2026-11-18").toEpochDay() * day + 9 * hour
        val today = java.time.LocalDate.parse("2026-11-19").toEpochDay() * day + 9 * hour
        val all = listOf(row("run", d1, 600), row("lap", d1, 60), row("run", d2, 300), row("run", today, 30))
        var asks = 0
        val ask = { from: Long, to: Long -> asks++; UseRows.file(all.filter { it.start in from until to }) }

        val kinds = DesktopFamilyUse.sealClock(folder, "desk1", now, ask)
        assertEquals(setOf("run", "lap"), kinds)
        val dir = File(folder, "clock-use/desk1")
        assertTrue(File(dir, "2026-11-17.csv").isFile)
        assertTrue(File(dir, "2026-11-18.csv").isFile)
        assertFalse("a day not over everywhere is never sealed", File(dir, "2026-11-19.csv").exists())
        assertFalse(File(dir, "2026-11-20.csv").exists())
        assertEquals(2, UseRows.parse(File(dir, "2026-11-17.csv").readText()).size)

        // the next look starts after the newest sealed day and writes nothing twice
        asks = 0
        assertEquals(emptySet<String>(), DesktopFamilyUse.sealClock(folder, "desk1", now, ask))
        assertEquals(0, asks)
    }

    @Test fun euclockAbsentOrOffSealsNothing() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val now = java.time.LocalDate.parse("2026-11-20").toEpochDay() * day
        assertEquals(emptySet<String>(), DesktopFamilyUse.sealClock(folder, "desk1", now) { _, _ -> null })
        assertFalse(File(folder, "clock-use").exists())
    }
}
