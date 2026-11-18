package com.eumeter.euweather

import com.eumeter.common.CarryJournal
import com.eumeter.euweather.core.CarryPlaces
import com.eumeter.euweather.core.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarryPlacesTest {
    private val home = Place("Home", "", 51.5, -0.12)
    private val work = Place("Work", "", 51.52, -0.08)
    private val here = Place("Here", "", 48.85, 2.35, here = true)

    private fun file(vararg l: String) = l.joinToString("") { it + "\n" }

    @Test fun firstWriteCarriesSavedPlacesNotHere() {
        val lines = CarryPlaces.lines(listOf(here, home), emptyMap(), emptySet(), "A", 100)
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("Home"))
    }

    @Test fun anotherDevicesAdditionComesLastAndHereStays() {
        val b = file(CarryJournal.line(work.key, 200, "B", CarryPlaces.data(work)))
        val got = CarryPlaces.apply(listOf(here, home), CarryJournal.fold(listOf(b)))
        assertEquals(listOf("Here", "Home", "Work"), got.map { it.name })
    }

    @Test fun renameAndRemovalFromElsewhereApply() {
        val a = file(CarryJournal.line(home.key, 100, "A", CarryPlaces.data(home)), CarryJournal.line(work.key, 100, "A", CarryPlaces.data(work)))
        val b = file(
            CarryJournal.line(home.key, 300, "B", CarryPlaces.data(home.copy(name = "House"))),
            CarryJournal.line(work.key, 300, "B", null),
        )
        val got = CarryPlaces.apply(listOf(home, work), CarryJournal.fold(listOf(a, b)))
        assertEquals(listOf("House"), got.map { it.name })
    }

    @Test fun removingOnlyTombstonesWhatThisDeviceHadTakenIn() {
        val a = file(CarryJournal.line(home.key, 100, "A", CarryPlaces.data(home)))
        // work arrived from B after A last applied
        val b = file(CarryJournal.line(work.key, 200, "B", CarryPlaces.data(work)))
        val fold = CarryJournal.fold(listOf(a, b))
        // A removes home; it had taken in only home
        val lines = CarryPlaces.lines(emptyList(), fold, setOf(home.key), "A", 300)
        val after = CarryJournal.live(listOf(a, b, file(*lines.toTypedArray())))
        assertEquals(setOf(work.key), after.keys)
    }

    @Test fun nothingToWriteWhenInStep() {
        val a = file(CarryJournal.line(home.key, 100, "A", CarryPlaces.data(home)))
        val fold = CarryJournal.fold(listOf(a))
        assertTrue(CarryPlaces.lines(listOf(home), fold, setOf(home.key), "A", 200).isEmpty())
    }
}
