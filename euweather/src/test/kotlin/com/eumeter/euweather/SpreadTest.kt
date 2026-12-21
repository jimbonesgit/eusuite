package com.eumeter.euweather

import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Deep
import com.eumeter.euweather.core.MIN_FOR_QUARTILES
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.WorldView
import com.eumeter.euweather.core.YearValue
import com.eumeter.euweather.core.byYear
import com.eumeter.euweather.core.dayBand
import com.eumeter.euweather.core.deepsOf
import com.eumeter.euweather.core.monthDays
import com.eumeter.euweather.core.often
import com.eumeter.euweather.core.rankIn
import com.eumeter.euweather.core.roundStep
import com.eumeter.euweather.core.spreadOf
import com.eumeter.euweather.core.yearCourse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The spread behind Explore's figures: made-up days, with gaps and short records. Nothing is fetched. */
class SpreadTest {
    private fun years(vararg v: Float, from: Int = 2001) = v.mapIndexed { i, x -> YearValue(from + i, x) }

    /** Every day from [from] to [to] (whole years); the high is [high] of the date, the low 8 under it, rain [rain]. */
    private fun table(from: Int, to: Int, high: (LocalDate) -> Float, rain: (LocalDate) -> Float = { 0f }): DayTable {
        val dates = generateSequence(LocalDate.of(from, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= to }.toList()
        return DayTable(dates, linkedMapOf(Measure.HIGH to FloatArray(dates.size) { high(dates[it]) }, Measure.LOW to FloatArray(dates.size) { high(dates[it]) - 8f }, Measure.RAIN to FloatArray(dates.size) { rain(dates[it]) }))
    }

    @Test fun oneYearIsNoSpread() {
        assertNull(spreadOf(emptyList()))
        assertNull(spreadOf(years(12f)))
        assertNull("an unknown year is not a year", spreadOf(years(12f, Float.NaN)))
    }

    @Test fun aFewYearsGiveARangeOnly() {
        val s = spreadOf(years(10f, 14f, 12f))!!
        assertEquals(3, s.n); assertEquals(10f, s.min.value); assertEquals(2001, s.min.year); assertEquals(14f, s.max.value); assertEquals(2002, s.max.year)
        assertEquals(12f, s.median, 1e-4f); assertEquals(12f, s.mean, 1e-4f)
        assertFalse("no middle half from three years", s.hasQuartiles); assertTrue(s.q1.isNaN() && s.q3.isNaN() && s.sd.isNaN()); assertTrue(s.unusual.isEmpty())
        assertNotNull(spreadOf(years(1f, 2f))); assertFalse(spreadOf(years(1f, 2f, 3f, 4f))!!.hasQuartiles)
        assertTrue(spreadOf(List(MIN_FOR_QUARTILES) { YearValue(2000 + it, it.toFloat()) })!!.hasQuartiles)
    }

    @Test fun quartilesAndSd() {
        // 1..9: median 5, quartiles 3 and 7, sample sd = sqrt(60 / 8)
        val s = spreadOf(years(5f, 1f, 9f, 3f, 7f, 2f, 8f, 4f, 6f), leftOut = listOf(2011, 2010))!!
        assertEquals(9, s.n); assertEquals(5f, s.median, 1e-4f); assertEquals(3f, s.q1, 1e-4f); assertEquals(7f, s.q3, 1e-4f)
        assertEquals(5f, s.mean, 1e-4f); assertEquals(Math.sqrt(7.5).toFloat(), s.sd, 1e-4f)
        assertTrue(s.unusual.isEmpty()); assertEquals(listOf(2010, 2011), s.leftOut); assertEquals(2001, s.firstYear); assertEquals(2009, s.lastYear)
        assertEquals(4, rankIn(5f, years(5f, 1f, 9f, 3f, 7f, 2f, 8f, 4f, 6f)))
    }

    @Test fun theUnusualYearsAreNamed() {
        val s = spreadOf(years(10f, 11f, 12f, 11f, 10f, 12f, 11f, 10f, 12f, 25f, -4f))!!
        assertEquals(listOf(2011, 2010), s.unusual.map { it.year })
        // the same years, too few of them: nothing is called unusual
        assertTrue(spreadOf(years(10f, 11f, 12f, 11f, 10f, 12f, 25f))!!.unusual.isEmpty())
        // every year the same: no fences to be beyond
        assertTrue(spreadOf(List(12) { YearValue(2000 + it, 7f) })!!.unusual.isEmpty())
    }

    @Test fun aMonthOfEachYear() {
        // July's high is the year's last two digits; rain 2 mm every other day
        val t = table(2001, 2010, { if (it.monthValue == 7) (it.year - 2000).toFloat() else 0f }, { if (it.dayOfMonth % 2 == 0) 2f else 0f })
        val july = byYear(t, Deep.HIGH, 7, 2001, 2010)
        assertEquals((1..10).map { it.toFloat() }, july.values.map { it.value }); assertTrue(july.leftOut.isEmpty())
        val s = july.spread!!; assertEquals(10, s.n); assertEquals(5.5f, s.median, 1e-4f); assertEquals(2010, s.max.year)
        assertEquals(30f, byYear(t, Deep.RAIN, 7, 2001, 2010).of(2005), 1e-3f)       // 15 even days of 31
        assertEquals(15f, byYear(t, Deep.WET_DAYS, 7, 2001, 2010).of(2005), 1e-3f)
        assertEquals(31f, byYear(t, Deep.FROST_DAYS, 7, 2001, 2010).of(2005), 1e-3f) // low = high - 8 < 0
        assertEquals(0f, byYear(t, Deep.FROST_DAYS, 7, 2001, 2010).of(2009), 1e-3f)
        assertEquals(9f, byYear(t, Deep.HOTTEST, 7, 2001, 2010).of(2009), 1e-3f); assertEquals(1f, byYear(t, Deep.COLDEST, 7, 2001, 2010).of(2009), 1e-3f)
        // the whole year: 31 days of the year's figure, the rest 0
        assertEquals(31f * 4 / 366, byYear(t, Deep.HIGH, 0, 2001, 2010).of(2004), 1e-3f)
        assertEquals(listOf(Deep.HIGH, Deep.LOW, Deep.RAIN, Deep.WET_DAYS, Deep.FROST_DAYS, Deep.HOTTEST, Deep.COLDEST, Deep.MEAN), deepsOf(t))
    }

    @Test fun gapsAreLeftOutNotGuessed() {
        val dates = generateSequence(LocalDate.of(2001, 1, 1)) { it.plusDays(1) }.takeWhile { it.year <= 2006 }.toList()
        val hi = FloatArray(dates.size) { i ->
            val d = dates[i]
            when {
                d.year == 2002 && d.monthValue == 7 && d.dayOfMonth <= 10 -> Float.NaN  // 21 of 31 known: under 90%
                d.year == 2003 && d.monthValue == 7 && d.dayOfMonth <= 3 -> Float.NaN   // 28 of 31: counted
                d.year == 2004 && d.monthValue == 7 -> Float.NaN                        // none
                else -> 20f
            }
        }
        val t = DayTable(dates, linkedMapOf(Measure.HIGH to hi, Measure.RAIN to FloatArray(dates.size) { if (hi[it].isNaN()) Float.NaN else 1f }))
        val july = byYear(t, Deep.HIGH, 7, 2001, 2006)
        assertEquals(listOf(2001, 2003, 2005, 2006), july.values.map { it.year }); assertEquals(listOf(2002, 2004), july.leftOut)
        assertEquals(4, july.spread!!.n); assertEquals(listOf(2002, 2004), july.spread!!.leftOut); assertFalse(july.spread!!.hasQuartiles)
        assertEquals("three unknown days make the month no drier", 31f, byYear(t, Deep.RAIN, 7, 2001, 2006).of(2003), 1e-3f)
        // years the table doesn't have at all are left out, not zero
        assertEquals(listOf(1999, 2000), byYear(t, Deep.HIGH, 7, 1999, 2001).leftOut)
        // a record of one year: a figure, and no spread
        val one = byYear(t, Deep.HIGH, 7, 2001, 2001); assertEquals(1, one.values.size); assertNull(one.spread)
        assertTrue(byYear(t, Deep.HIGH, 7, 2005, 2001).values.isEmpty())
    }

    @Test fun aMonthsDaysAndTheirBand() {
        val t = table(2001, 2010, { it.dayOfMonth + (it.year - 2000) / 10f })
        val d = monthDays(t, Measure.HIGH, 2, 2004)
        assertEquals(29, d.size); assertEquals(1.4f, d[0], 1e-4f); assertEquals(29.4f, d[28], 1e-4f)
        assertEquals(28, monthDays(t, Measure.HIGH, 2, 2005).size)
        assertTrue(monthDays(t, Measure.HIGH, 2, 2020).all { it.isNaN() })
        val band = dayBand(t, Measure.HIGH, 2, 2001, 2010)
        assertEquals(29, band.size); assertEquals(10, band[0]!!.n); assertEquals(1.1f, band[0]!!.min, 1e-4f); assertEquals(2f, band[0]!!.max, 1e-4f)
        assertEquals("29 February: the leap years only", 2, band[28]!!.n)
        assertNull("one leap year is no band", dayBand(t, Measure.HIGH, 2, 2001, 2004)[28])
    }

    @Test fun aYearsCourse() {
        val t = table(2001, 2010, { it.monthValue + (it.year - 2000).toFloat() })
        val c = yearCourse(t, Deep.HIGH, 2003, 2001, 2010)
        assertEquals(12, c.size); assertEquals(4f, c[0].value, 1e-4f); assertEquals(15f, c[11].value, 1e-4f)
        assertEquals(2f, c[0].spread!!.min.value, 1e-4f); assertEquals(11f, c[0].spread!!.max.value, 1e-4f)
        // a year outside the years compared is still drawn, on its own
        assertEquals(11f, yearCourse(t, Deep.HIGH, 2010, 2001, 2009)[0].value, 1e-4f)
        assertTrue(yearCourse(t, Deep.HIGH, 2030, 2001, 2010)[0].value.isNaN())
    }

    @Test fun howOften() {
        val t = table(2001, 2004, { (it.dayOfMonth % 10).toFloat() }, { if (it.dayOfMonth <= 3) 12f else 0.2f })
        val o = often(t, Measure.HIGH, 7, 2001, 2004)!!
        assertEquals(124, o.days); assertEquals(0, o.dry); assertEquals(124, o.bins.sumOf { it.count }); assertEquals(1f, o.step, 1e-6f)
        assertEquals(0f, o.bins.first().from, 1e-6f); assertEquals(4, o.bins.first().years); assertEquals(12, o.bins.first().count) // the 10th, 20th, 30th of four Julys
        val r = often(t, Measure.RAIN, 7, 2001, 2004)!!
        assertEquals(124, r.days); assertEquals(112, r.dry); assertEquals(12, r.bins.sumOf { it.count }); assertTrue(r.bins.first().from >= 1f)
        assertNull(often(t, Measure.HIGH, 7, 2010, 2012))
        assertEquals(2f, roundStep(20f), 1e-6f); assertEquals(0.5f, roundStep(5f), 1e-6f); assertEquals(1f, roundStep(0f), 1e-6f)
    }

    @Test fun theMapsView() {
        val w = 720f; val h = 280f
        val whole = WorldView()
        assertEquals(360f, whole.sx(0.5f, w), 1e-3f); assertEquals(0.25f, whole.fx(180f, w), 1e-5f)
        assertEquals(whole, whole.panned(50f, 50f, w, h))                       // the whole world has nowhere to go
        val z = whole.zoomedAbout(2f, 180f, 70f, w, h)
        assertEquals(2f, z.zoom, 1e-5f); assertEquals("the point under the finger stays", 0.25f, z.fx(180f, w), 1e-4f); assertEquals(0.25f, z.fy(70f, h), 1e-4f)
        assertEquals(WorldView.MAX_ZOOM, whole.zoomedAbout(100f, 0f, 0f, w, h).zoom, 1e-5f); assertEquals(1f, z.zoomedAbout(0.01f, 0f, 0f, w, h).zoom, 1e-5f)
        val p = z.panned(-100000f, 0f, w, h); assertEquals("never past the edge", 0.75f, p.x, 1e-5f)
        assertEquals(z.x + 36f / (2 * w), z.panned(-36f, 0f, w, h).x, 1e-5f)
        // a tap reads back the spot drawn there
        val v = WorldView(4f, 0.6f, 0.4f).clamped()
        assertEquals(13.4, v.lon(v.sx(com.eumeter.euweather.core.World.x(13.4), w), w), 1e-3); assertEquals(52.5, v.lat(v.sy(com.eumeter.euweather.core.World.y(52.5), h), h), 1e-3)
    }
}
