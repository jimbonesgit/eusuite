package com.eumeter.euweather.desktop

import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.parseForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the tray says, from a captured answer of the service (nothing touches the network). */
class TrayWordsTest {
    private val f = parseForecast(javaClass.getResource("/live/one.json")!!.readText(), 0L, Model.ICON)
    private val place = Place("Leipzig", "Saxony", 51.34, 12.37)
    /** A moment two hours into the kept forecast, in the place's own clock. */
    private val at = f.hourly.time[2].atZone(f.zone).toInstant().toEpochMilli() + 10 * 60_000L

    @Test fun nowTheSentenceTodayTheHoursAndTheSource() {
        val v = TrayWords.view(place, f, Units(), Model.ICON, h24 = true, nowMs = at)
        assertNotNull(v.sky)
        assertTrue(v.label, v.label.endsWith("°"))
        assertTrue(v.lines.first()!!.startsWith("Leipzig · " + v.label))
        // the next hours, three apart, between two separators; the source last
        val hours = v.lines.dropWhile { it != null }.drop(1).takeWhile { it != null }
        assertEquals(TrayWords.HOURS_SAID, hours.size)
        assertTrue(hours.first()!!, hours.first()!!.startsWith(String.format("%02d:00", f.hourly.time[2 + TrayWords.STEP_HOURS].hour)))
        assertTrue(v.lines.last()!!, v.lines.last()!!.startsWith("Updated ") && v.lines.last()!!.endsWith("Open-Meteo, ICON"))
        assertTrue(v.lines.any { it?.startsWith("Today: ") == true })
    }

    @Test fun aFailedAskIsSaidUnderWhatIsStillShown() {
        val v = TrayWords.view(place, f, Units(), null, h24 = true, nowMs = at, problem = "Couldn't update: no connection")
        assertEquals("Couldn't update: no connection", v.lines.last())
        assertTrue(v.lines[v.lines.size - 2]!!.endsWith("Open-Meteo, Best match"))
    }

    @Test fun nothingKeptOrNoPlace() {
        assertEquals(listOf("No place yet: add one in euweather"), TrayWords.view(null, null, Units(), null, true, at).lines)
        val v = TrayWords.view(place.copy(here = true), null, Units(), null, true, at)
        assertNull(v.sky); assertEquals("", v.label); assertEquals("Here", v.lines.first())
        // a kept forecast that has run out is not read as now
        assertEquals("The kept forecast has run out", TrayWords.view(place, f, Units(), null, true, at + 400L * 86_400_000L).lines[1])
    }

    @Test fun theTrayShowsTheMarkAsItIsOrTheSkyNow() {
        // the mark file is there, and the tray's source sets no other picture than the mark, bitone (Jim, 2026-11-26:
        // never change a logo unasked), or — Jim asked, 2026-12-03 — the sky now, the app's own sky parts, bitone
        assertTrue(DeskTray::class.java.getResource(DeskTray.MARK) != null)
        val src = java.io.File("src/main/kotlin/com/eumeter/euweather/desktop/DeskTray.kt").takeIf { it.exists() }?.readText() ?: return
        val sets = Regex("setIcon\\(([^)]*)\\)").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue("every icon set is a bitone of the mark or of the sky: $sets", sets.size == 2 && sets.all { it.startsWith("TrayMark.pixmaps(") })
        assertTrue(src.contains("TrayMark.resource(MARK") && src.contains("SkyIcon.image(sky, night)"))
        // the sky is there to show only with a forecast that says it; without one the icon is the mark
        assertNull(TrayWords.view(place, null, Units(), null, true, at).sky)
        assertNotNull(v().sky)
    }

    @Test fun theSettingsWordsAreTheTraysOneState() {
        assertEquals("Starting…", TrayShown.STARTING.words)
        assertEquals("In the top bar", TrayShown.UP.words)
        assertEquals("No tray on this desktop", TrayShown.NO_TRAY.words)
        assertEquals(TrayShown.UP, TrayShown.of(com.eumeter.desk.FamilyTray.State.UP))
    }

    @Test fun thePanelStandsUnderTheIconAndOnTheScreen() {
        assertEquals(1000 - 440 - 8, panelX(null, 0, 1000, 440))
        assertEquals(700 - 220, panelX(700, 0, 1000, 440))
        assertEquals(8, panelX(10, 0, 1000, 440))
        assertEquals(1000 - 440 - 8, panelX(990, 0, 1000, 440))
    }

    private fun v() = TrayWords.view(place, f, Units(), null, true, at)
}
