package com.eumeter.euweather

import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.unitOf
import com.eumeter.euweather.desktop.DeskEnv
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * THE MAP'S LAYERS SAY ONLY WHAT IS KEPT (2026-12-21): a place's figure comes from its kept forecast or its kept
 * thirty years; a place never opened has none; and nothing is asked of the network for a layer. Made-up kept answers
 * in a temporary folder; the network is stood in to refuse, and every ask is counted.
 */
class MapLayersTest {
    @After fun back() { OpenMeteo.standIn = null }

    private val today = LocalDate.of(2026, 11, 21)
    // spots no other test loads (the loader remembers a place's days for the session)
    private val kept = Place("Kept", "", 11.11, 22.22); private val never = Place("Never opened", "", -33.33, 44.44)

    /** Thirty whole years of days as the archive answers: November's highs 20, the rest 10; lows 8 under; 2 mm every day. */
    private fun years(): String {
        val first = today.year - CLIMATE_YEARS
        val dates = generateSequence(LocalDate.of(first, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < today.year }.toList()
        fun col(v: (LocalDate) -> Int) = dates.joinToString(",", "[", "]") { "${v(it)}" }
        return """{"latitude":11.1,"longitude":22.2,"elevation":5,"daily":{"time":${dates.joinToString(",", "[", "]") { "\"$it\"" }},""" +
            """"temperature_2m_max":${col { if (it.monthValue == 11) 20 else 10 }},"temperature_2m_min":${col { if (it.monthValue == 11) 12 else 2 }},"precipitation_sum":${col { 2 }}}}"""
    }

    @Test fun `a layer speaks for the places it holds something for, and asks the network nothing`() = runBlocking {
        val home = kotlin.io.path.createTempDirectory("euweather-layers").toFile()
        var asked = 0
        OpenMeteo.standIn = { asked++; throw java.net.UnknownHostException("stood in") }
        try {
            val store = Store(DeskEnv(home), java.util.Locale.GERMANY)
            val u = store.units
            val first = today.year - CLIMATE_YEARS
            store.keepAs(kept, "climate_${first}_${today.year - 1}", years())
            val one = javaClass.getResource("/live/one.json")?.readText() ?: java.io.File("../euweather/src/test/resources/live/one.json").readText()
            store.keep(kept, one)
            val f = store.cached(kept)!!
            // an hour inside the kept forecast: its fourth
            val at = f.hourly.time.first().atZone(f.zone).toInstant().toEpochMilli() + 3 * 3_600_000L
            val both = listOf(kept, never)

            assertTrue(marksOf(store, MapLayer.DAY, both, today).isEmpty())

            val now = marksOf(store, MapLayer.NOW, both, today, at)
            assertEquals(setOf(kept.key), now.keys); assertEquals("${u.say(Kind.TEMP, f.hourly.temp[3])}°", now.getValue(kept.key).text)
            // the same kept forecast, long after its last hour: no figure, rather than an old one passed off as now
            assertTrue(marksOf(store, MapLayer.NOW, both, today, at + 400L * 86_400_000L).isEmpty())

            val high = marksOf(store, MapLayer.HIGH, both, today)
            assertEquals(setOf(kept.key), high.keys); assertEquals("${u.say(Kind.TEMP, 20f)}°", high.getValue(kept.key).text)
            assertEquals("${u.say(Kind.TEMP, 12f)}°", marksOf(store, MapLayer.LOW, both, today).getValue(kept.key).text)
            val rain = marksOf(store, MapLayer.RAIN, both, today)
            assertEquals("${u.say(Kind.RAIN, 60f)} ${u.unitOf(Kind.RAIN)}", rain.getValue(kept.key).text); assertFalse(never.key in rain)
            // another month reads that month
            assertEquals("${u.say(Kind.TEMP, 10f)}°", marksOf(store, MapLayer.HIGH, both, today.withMonth(6)).getValue(kept.key).text)

            assertEquals("nothing was asked of the network for any layer", 0, asked)
        } finally { home.deleteRecursively() }
    }
}
