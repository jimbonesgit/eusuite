package com.eumeter.euweather

import com.eumeter.euweather.core.BoxCol
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.PRESETS
import com.eumeter.euweather.core.TOPICS
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.climateBox
import com.eumeter.euweather.core.climateRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Explore's climate table (the box of a Wikipedia climate section) and its questions by subject. */
class ClimateBoxTest {
    /** Four whole years: the high is the month's number, the low ten less; 2 mm on every other day. */
    private fun table(gap: (LocalDate) -> Boolean = { false }): DayTable {
        val dates = generateSequence(LocalDate.of(2001, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2005 }.toList()
        fun col(f: (LocalDate) -> Float) = FloatArray(dates.size) { i -> if (gap(dates[i])) Float.NaN else f(dates[i]) }
        return DayTable(dates, linkedMapOf(
            Measure.HIGH to col { d -> if (d == LocalDate.of(2003, 7, 9)) 40f else d.monthValue.toFloat() },
            Measure.LOW to col { d -> d.monthValue - 10f },
            Measure.RAIN to col { d -> if (d.toEpochDay() % 2 == 0L) 2f else 0.5f },
        ))
    }

    @Test fun theTableIsTheArticlesBox() {
        val box = climateBox(table(), 2001, 2004).associateBy { it.col }
        // nothing is claimed of what was not fetched
        assertTrue(BoxCol.SNOW !in box && BoxCol.SUN !in box)
        assertEquals(40f, box[BoxCol.RECORD_HIGH]!!.months[6], 0f)
        assertEquals(40f, box[BoxCol.RECORD_HIGH]!!.year, 0f)
        assertEquals(-9f, box[BoxCol.RECORD_LOW]!!.year, 0f)
        assertEquals(1f, box[BoxCol.HIGH]!!.months[0], 1e-4f)
        assertEquals(31 * 1.25f, box[BoxCol.RAIN]!!.months[0], 1.2f)
        assertEquals(182.6f, box[BoxCol.RAIN_DAYS]!!.year, 1.5f)
        // the year of a total is its months added up
        assertEquals(box[BoxCol.RAIN]!!.months.sum(), box[BoxCol.RAIN]!!.year, 1e-2f)
    }

    @Test fun aMonthHardlyKnownIsLeftUnsaid() {
        val box = climateBox(table { it.monthValue == 3 && it.year > 2001 }, 2001, 2004).associateBy { it.col }
        assertTrue(box[BoxCol.HIGH]!!.months[2].isNaN())
        assertTrue(box[BoxCol.HIGH]!!.year.isNaN())
        assertEquals(4f, box[BoxCol.HIGH]!!.months[3], 1e-4f)
    }

    @Test fun twelveMonthsThenTheYear() {
        val (cols, rows) = climateRows(climateBox(table(), 2001, 2004), Units())
        assertEquals(13, rows.size)
        assertEquals("Year", rows.last().first().text)
        assertTrue(rows.all { it.size == cols.size })
    }

    @Test fun everyQuestionHasItsSubjectOnce() {
        assertEquals(PRESETS.map { it.id }.sorted(), TOPICS.flatMap { t -> t.presets.map { it.id } }.sorted())
        assertEquals(PRESETS.size, PRESETS.map { it.id }.toSet().size)
    }
}
