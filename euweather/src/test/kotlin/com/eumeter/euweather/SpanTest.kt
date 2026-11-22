package com.eumeter.euweather

import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.forecastLineName
import com.eumeter.euweather.core.graphSpans
import com.eumeter.euweather.core.hourTickEvery
import com.eumeter.euweather.core.movedWithin
import com.eumeter.euweather.core.spanStep
import com.eumeter.euweather.core.spanWords
import com.eumeter.look.euDragShift
import com.eumeter.look.euDragTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpanTest {
    @Test fun spansStopAtWhatTheForecastHas() {
        assertEquals(listOf(12, 24, 48, 72, 120, 168, 191), graphSpans(191))
        assertEquals(listOf(12, 24, 40), graphSpans(40))
        // exactly a step long: that step is "all of it", not twice
        assertEquals(listOf(12, 24, 48), graphSpans(48))
        assertEquals(listOf(8), graphSpans(8))
        assertTrue(graphSpans(1).isEmpty())
    }

    @Test fun keptSpanLandsOnTheNearestStep() {
        val s = graphSpans(191)
        assertEquals(2, spanStep(s, 48))
        assertEquals(6, spanStep(s, 191))
        // a "whole forecast" kept from a longer one lands on the end of a shorter one
        assertEquals(2, spanStep(graphSpans(40), 191))
        assertEquals(0, spanStep(emptyList(), 48))
    }

    @Test fun spansAreSaidPlainly() {
        assertEquals("12 hours", spanWords(12))
        assertEquals("24 hours", spanWords(24))
        assertEquals("2 days", spanWords(48))
        assertEquals("7.5 days", spanWords(180))
    }

    @Test fun hourTicksThinOutAsTheGraphWidens() {
        assertEquals(3, hourTickEvery(12))
        assertEquals(6, hourTickEvery(48))
        assertEquals(12, hourTickEvery(72))
        assertEquals(0, hourTickEvery(168))
    }

    @Test fun hereStaysFirstWhenPlacesMove() {
        data class P(val n: String, val here: Boolean = false)
        val list = listOf(P("here", true), P("a"), P("b"), P("c"))
        assertEquals(listOf("here", "b", "c", "a"), movedWithin(list, 1, 3) { it.here }.map { it.n })
        assertEquals(listOf("here", "c", "a", "b"), movedWithin(list, 3, 1) { it.here }.map { it.n })
        // nothing goes above Here; Here itself does not move
        assertEquals(listOf("here", "c", "a", "b"), movedWithin(list, 3, 0) { it.here }.map { it.n })
        assertSame(list, movedWithin(list, 0, 2) { it.here })
        assertSame(list, movedWithin(list, 1, 1) { it.here })
        assertSame(list, movedWithin(list, 1, 9) { it.here })
        // without a Here, the first place moves like any other
        val plain = listOf(P("a"), P("b"))
        assertEquals(listOf("b", "a"), movedWithin(plain, 0, 1) { it.here }.map { it.n })
    }

    @Test fun dragPassesARowOnceHalfWayOverIt() {
        val h = { _: Int -> 100 }
        assertEquals(1, euDragTarget(1, 49f, 4, h))
        assertEquals(2, euDragTarget(1, 51f, 4, h))
        assertEquals(3, euDragTarget(1, 160f, 4, h))
        assertEquals(3, euDragTarget(1, 900f, 4, h))           // never past the end
        assertEquals(0, euDragTarget(2, -160f, 4, h))
        // a row that may not move (Here) is never passed
        assertEquals(1, euDragTarget(3, -900f, 4, h) { it != 0 })
        assertEquals(-1, euDragTarget(5, 0f, 4, h))
        // rows of different heights: the next one's own half counts
        val tall = { i: Int -> if (i == 2) 300 else 60 }
        assertEquals(1, euDragTarget(1, 140f, 4, tall))
        assertEquals(2, euDragTarget(1, 160f, 4, tall))
    }

    @Test fun rowsBetweenSlideAsideByTheLiftedRowsHeight() {
        // lifted row 1 dragged down to 3: rows 2 and 3 move up by its height
        assertEquals(120f, euDragShift(1, 1, 3, 120f, 80), 0f)
        assertEquals(-80f, euDragShift(2, 1, 3, 120f, 80), 0f)
        assertEquals(-80f, euDragShift(3, 1, 3, 120f, 80), 0f)
        assertEquals(0f, euDragShift(0, 1, 3, 120f, 80), 0f)
        // lifted row 3 dragged up to 1: rows 1 and 2 move down
        assertEquals(80f, euDragShift(1, 3, 1, -150f, 80), 0f)
        assertEquals(0f, euDragShift(0, 3, 1, -150f, 80), 0f)
    }

    @Test fun theForecastsOwnLineIsNamed() {
        assertEquals("Best match", forecastLineName(null))
        assertEquals("ECMWF", forecastLineName(Model.ECMWF))
    }
}
