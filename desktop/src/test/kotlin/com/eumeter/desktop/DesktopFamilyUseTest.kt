package com.eumeter.desktop

import com.eumeter.common.UseRows
import com.eumeter.desktop.store.DesktopFamilyUse
import com.eumeter.desktop.store.FamilyUseFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** eutime's clock-use and euweather's weather-use rows sealed by eumeter desktop: the phone's files, day by day, once. */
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

        val kinds = DesktopFamilyUse.seal(UseRows.CLOCK, folder, "desk1", now, ask)
        assertEquals(setOf("run", "lap"), kinds)
        val dir = File(folder, "clock-use/desk1")
        assertTrue(File(dir, "2026-11-17.csv").isFile)
        assertTrue(File(dir, "2026-11-18.csv").isFile)
        assertFalse("a day not over everywhere is never sealed", File(dir, "2026-11-19.csv").exists())
        assertFalse(File(dir, "2026-11-20.csv").exists())
        assertEquals(2, UseRows.parse(File(dir, "2026-11-17.csv").readText()).size)

        // the next look starts after the newest sealed day and writes nothing twice
        asks = 0
        assertEquals(emptySet<String>(), DesktopFamilyUse.seal(UseRows.CLOCK, folder, "desk1", now, ask))
        assertEquals(0, asks)
    }

    @Test fun eutimeAbsentOrOffSealsNothing() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val now = java.time.LocalDate.parse("2026-11-20").toEpochDay() * day
        assertEquals(emptySet<String>(), DesktopFamilyUse.seal(UseRows.CLOCK, folder, "desk1", now) { _, _ -> null })
        assertFalse(File(folder, "clock-use").exists())
    }

    @Test fun weatherHoursGoToTheirOwnFolderAndNothingWhenOff() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val now = java.time.LocalDate.parse("2026-11-20").toEpochDay() * day + 6 * hour
        val d = java.time.LocalDate.parse("2026-11-18").toEpochDay() * day + 9 * hour
        val all = listOf(row("temp", d, 0).copy(end = d + hour, value = 125), row("rain", d, 0).copy(end = d + hour, value = 3))
        // off (or euweather not running): nothing written
        assertEquals(emptySet<String>(), DesktopFamilyUse.seal(UseRows.WEATHER, folder, "desk1", now) { _, _ -> null })
        assertFalse(File(folder, "weather-use").exists())
        val kinds = DesktopFamilyUse.seal(UseRows.WEATHER, folder, "desk1", now) { from, to -> UseRows.file(all.filter { it.start in from until to }) }
        assertEquals(setOf("temp", "rain"), kinds)
        assertTrue(File(folder, "weather-use/desk1/2026-11-18.csv").isFile)
        assertFalse(File(folder, "clock-use").exists())
    }

    @Test fun theMetricsAreThePhones() {
        val sources = DesktopFamilyUse.SOURCES.map { it.stream.dir }
        assertEquals(listOf("clock-use", "weather-use", "messages-use"), sources)
        val w = com.eumeter.common.WeatherKind.entries.first()
        val form = DesktopFamilyUse.WEATHER.form(w.id)!!
        assertEquals("Weather: " + w.label.lowercase(), form.name)
        assertEquals(w.unit, form.unit)
        assertEquals(w.accumulate, form.accumulate)
        assertEquals(null, DesktopFamilyUse.WEATHER.form("no-such-kind"))
        assertEquals("s", DesktopFamilyUse.CLOCK.form("run")!!.unit)
    }

    /** eumessages' rows (made-up): one metric for all arrivals and one per program, by the phone's keys and names. */
    @Test fun messagesSealByThePhonesKeys() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val now = java.time.LocalDate.parse("2026-11-20").toEpochDay() * day + 6 * hour
        val d1 = java.time.LocalDate.parse("2026-11-18").toEpochDay() * day + 9 * hour
        val all = listOf("com.whatsapp", "com.whatsapp", "org.signal").mapIndexed { i, pkg -> UseRows.Row("arrival", pkg, d1 + i * 60_000, d1 + i * 60_000, 60, "Europe/Paris") }
        val src = DesktopFamilyUse.MESSAGES
        val keys = DesktopFamilyUse.seal(src.stream, folder, "desk1", now, src.keys) { from, to -> UseRows.file(all.filter { it.start in from until to }) }
        assertEquals(setOf("arrivals", "app:com.whatsapp", "app:org.signal"), keys)
        assertEquals(3, UseRows.parse(File(folder, "messages-use/desk1/2026-11-18.csv").readText()).size)
        assertEquals("Messages arrived", src.form("arrivals")!!.name)
        // a program is called what eumessages said it is called; without that, by its id
        assertEquals("Messages: org.signal", src.form("app:org.signal")!!.name)
        DesktopFamilyUse.names["org.signal"] = "Signal"
        assertEquals("Messages: Signal", src.form("app:org.signal")!!.name)
        DesktopFamilyUse.names.remove("org.signal")
        assertEquals(null, src.form("something-else"))
        // every key answers to the rows it stands for, as the record's reader matches them (UseRows.matches)
        assertTrue(all.all { UseRows.matches(src.stream, "arrivals", it) })
        assertEquals(2, all.count { UseRows.matches(src.stream, "app:com.whatsapp", it) })
    }

    /**
     * A message that reached the phone and this computer is in both writers' files and is counted ONCE by every
     * view (UseRows.folded); the files keep every row. Made-up rows in a folder thrown away.
     */
    @Test fun aMessageHeardOnThePhoneAndTheComputerIsOneInEveryFigure() {
        val folder = Files.createTempDirectory("fam-use").toFile()
        val day = java.time.Instant.parse("2026-11-18T10:00:00Z").toEpochMilli()
        fun arrival(app: String, at: Long) = UseRows.Row("arrival", app, at, at, 60, "Europe/Paris")
        fun seal(writer: String, date: String, rows: List<UseRows.Row>) =
            File(folder, "messages-use/$writer/$date.csv").apply { parentFile.mkdirs(); writeText(UseRows.file(rows)) }
        val midnight = java.time.Instant.parse("2026-11-18T23:00:00Z").toEpochMilli()      // 00:00 on the 19th, by the rows' own clock
        val phone = seal("phone1", "2026-11-18", listOf(arrival("com.whatsapp", day), arrival("com.whatsapp", day + 20_000), arrival("org.thoughtcrime.securesms", day + 3_600_000), arrival("com.whatsapp", midnight - 10_000)))
        seal("desk1", "2026-11-18", listOf(arrival("com.whatsapp", day + 3_000), arrival("com.whatsapp", day + 22_000), arrival("org.telegram.messenger", day + 7_200_000)))
        seal("desk1", "2026-11-19", listOf(arrival("com.whatsapp", midnight + 5_000)))
        val before = phone.readText()

        val all = FamilyUseFiles.rows(folder, UseRows.MESSAGES, null)
        assertEquals("two on both, one on the phone alone, one on the computer alone, one across midnight", 5, all.size)
        fun metric(key: String) = org.json.JSONObject().put("uid", "m-$key").put("id", 1).put("config", org.json.JSONObject().put("messagesUse", key).toString())
        assertEquals(5, FamilyUseFiles.entryRows(folder, metric("arrivals"))!!.size)
        assertEquals(3, FamilyUseFiles.entryRows(folder, metric("app:com.whatsapp"))!!.size)
        assertEquals(1, FamilyUseFiles.entryRows(folder, metric("app:org.telegram.messenger"))!!.size)
        // a view that reaches back only to the 19th: the message across midnight is the one row that stands for it
        // (the first writer's, just after midnight), as in the whole view; its twin on the 18th is not a second one
        assertEquals(listOf(midnight + 5_000), FamilyUseFiles.rows(folder, UseRows.MESSAGES, "2026-11-19").map { it.start })
        assertEquals(4, FamilyUseFiles.rows(folder, UseRows.MESSAGES, null).count { it.localDate == "2026-11-18" })
        assertEquals("the raw rows stay as they were written", before, phone.readText())
        assertEquals(4, UseRows.parse(phone.readText()).size)
        // another stream is not folded: two devices' stopwatches are two
        File(folder, "clock-use/phone1/2026-11-18.csv").apply { parentFile.mkdirs(); writeText(UseRows.file(listOf(row("stopwatch", day, 60)))) }
        File(folder, "clock-use/desk1/2026-11-18.csv").apply { parentFile.mkdirs(); writeText(UseRows.file(listOf(row("stopwatch", day + 1_000, 60)))) }
        assertEquals(2, FamilyUseFiles.rows(folder, UseRows.CLOCK, null).size)
        folder.deleteRecursively()
    }
}
