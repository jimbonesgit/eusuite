package com.eumeter.euweather

import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.yearEndGap
import com.eumeter.euweather.desktop.DeskEnv
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * THE END OF DECEMBER IS ASKED FOR ONCE MORE, AND ONCE ONLY (2027-01-01): thirty years kept in the first week of January
 * lack the year's last days. Made-up places (each test its own: a place's days are remembered for the session) in a
 * temporary folder; the network is stood in, and every ask is kept.
 */
class YearEndTest {
    private val home = kotlin.io.path.createTempDirectory("euweather-yearend").toFile()
    private val store = Store(DeskEnv(home), java.util.Locale.UK)
    private val asks = ArrayList<String>()
    private val seventh = LocalDate.of(2027, 1, 7)
    private val three = listOf("temperature_2m_max", "temperature_2m_min", "precipitation_sum")
    private val nine = Measure.entries.mapNotNull { it.archive }

    @After fun back() { OpenMeteo.standIn = null; home.deleteRecursively() }

    /** Every day from [from] to [to] with the figure 5 in every column; null after [known]. */
    private fun answer(from: LocalDate, to: LocalDate, known: LocalDate, cols: List<String> = nine): String {
        val dates = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
        return """{"latitude":1.0,"longitude":2.0,"elevation":5,"daily":{"time":${dates.joinToString(",", "[", "]") { "\"$it\"" }},""" +
            cols.joinToString(",") { c -> "\"$c\":" + dates.joinToString(",", "[", "]") { if (it <= known) "5" else "null" } } + "}}"
    }
    private fun keep(p: Place, kind: String = "climate_1997_2026", cols: List<String> = nine) =
        store.keepAs(p, kind, answer(LocalDate.of(1997, 1, 1), LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 26), cols))

    /** The archive, knowing every day up to [known]; [down] = it cannot be reached. */
    private fun archive(known: LocalDate, down: Boolean = false) {
        OpenMeteo.standIn = { url ->
            asks += url; if (down) throw java.net.UnknownHostException("stood in")
            fun day(k: String) = LocalDate.parse(Regex("$k=([0-9-]+)").find(url)!!.groupValues[1])
            answer(day("start_date"), day("end_date"), known, Regex("daily=([^&]+)").find(url)!!.groupValues[1].split(",")).toByteArray()
        }
    }
    private fun decembers() = asks.filter { "end_date=2026-12-31" in it }
    private fun open(p: Place, on: LocalDate, fetch: Boolean = true) = runBlocking { loadDays(store, p, on, extras = false, older = false, fetch = fetch)!! }
    private fun last(l: Loaded, m: Measure = Measure.HIGH) = l.table.col(m)[l.table.dates.indexOf(LocalDate.of(2026, 12, 31))]

    @Test fun `opened from 7 January, those days alone are asked for, once, and kept`() {
        val p = Place("One", "", 1.01, 2.0); keep(p); archive(LocalDate.of(2027, 1, 20))
        assertTrue(last(open(p, LocalDate.of(2027, 1, 6))).isNaN())
        assertEquals("the archive cannot have them yet", 0, decembers().size)
        val l = open(p, seventh)
        assertEquals(5f, last(l)); assertEquals(5f, last(l, Measure.SNOW))
        assertEquals(1, decembers().size); assertTrue(decembers()[0], "start_date=2026-12-27&" in decembers()[0])
        open(p, seventh.plusDays(1)); open(p, seventh.plusDays(9))
        assertEquals(1, decembers().size)
        assertEquals("written over nothing else", 10957, JSONObject(store.readKept(p, "climate_1997_2026")!!.first).getJSONObject("daily").getJSONArray("time").length())
    }

    @Test fun `days still missing are not asked for again`() {
        val p = Place("Two", "", 1.02, 2.0); keep(p); archive(LocalDate.of(2026, 12, 29))
        assertTrue(last(open(p, seventh)).isNaN())
        open(p, seventh); open(p, seventh.plusDays(1)); runBlocking { pastYears(store, p, 2027, fetch = true, today = seventh.plusDays(2)) }
        assertEquals(1, decembers().size)
    }

    @Test fun `an ask that failed waits for another day, and the years stand`() {
        val p = Place("Three", "", 1.03, 2.0); keep(p); archive(seventh, down = true)
        open(p, seventh); open(p, seventh); runBlocking { pastYears(store, p, 2027, fetch = true, today = seventh) }
        assertEquals(1, decembers().size)
        archive(LocalDate.of(2027, 1, 20))
        assertEquals(5f, last(open(p, seventh.plusDays(1))))
        assertEquals(2, decembers().size)
    }

    @Test fun `a look that may not fetch asks nothing, and does not keep the page from asking`() {
        val p = Place("Four", "", 1.04, 2.0); keep(p); archive(LocalDate.of(2027, 1, 20))
        open(p, seventh, fetch = false); runBlocking { pastYears(store, p, 2027, fetch = false, today = seventh) }
        assertEquals(0, asks.size)
        assertEquals(5f, last(open(p, seventh)))
    }

    @Test fun `Climate asks too, and a place kept in two files is filled by the one request`() {
        val p = Place("Five", "", 1.05, 2.0); keep(p, cols = three); keep(p, "climx_1997_2026", nine - three.toSet()); archive(LocalDate.of(2027, 1, 20))
        val s = runBlocking { pastYears(store, p, 2027, fetch = true, today = seventh) }!!.first
        assertEquals(5f, s.max.last()); assertEquals(5f, s.snow.last())
        assertEquals(1, asks.size)
    }

    @Test fun `a whole file, one with a column the archive never had, and an unreadable one have no gap`() {
        val a = LocalDate.of(2026, 1, 1); val z = LocalDate.of(2026, 12, 31)
        assertNull(yearEndGap(answer(a, z, z), 2026))
        assertNull(yearEndGap(answer(a, z, a), 2026))
        assertNull(yearEndGap("{\"daily\":{}}", 2026)); assertNull(yearEndGap("not json", 2026))
        assertEquals("a file cut short", LocalDate.of(2026, 12, 27), yearEndGap(answer(a, LocalDate.of(2026, 12, 26), z), 2026))
    }

    @Test fun `one day is a day`() {
        val u = store.units
        assertEquals("1 day", u.figure(Kind.COUNT, 1f)); assertEquals("2 days", u.figure(Kind.COUNT, 2f)); assertEquals("0 days", u.figure(Kind.COUNT, 0f)); assertEquals("1.5 days", u.figure(Kind.COUNT, 1.5f))
    }
}
