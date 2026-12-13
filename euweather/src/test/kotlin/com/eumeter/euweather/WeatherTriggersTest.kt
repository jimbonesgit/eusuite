package com.eumeter.euweather

import com.eumeter.common.EuApps
import com.eumeter.common.FamilyTriggers
import com.eumeter.euweather.core.ALERT_CONDITION
import com.eumeter.euweather.core.ALERT_FROST
import com.eumeter.euweather.core.ALERT_RAIN
import com.eumeter.euweather.core.Alert
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.WeatherTriggerOffers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * EUWEATHER'S NOTICES AS ROUTINE TRIGGERS (docs/ROUTINES.md §11.1b): what
 * is offered to eumeter, what a firing carries (the kind, a condition's id,
 * the notice's title; never a place or a forecast), and that it passes
 * eumeter's door as the family's rules read it.
 */
class WeatherTriggersTest {
    private val run = Condition("3f0c6c1e-8a55-4a56-9d5b-2f1f6f0a7b11", "A run", tempMin = 8f, tempMax = 18f, notify = true)
    private val quiet = Condition("c-quiet", "Washing", notify = false)
    private val t = LocalDateTime.of(2026, 12, 7, 15, 0)

    @Test fun `offers the three notices, a condition only when it notifies, in the person's order`() {
        val o = WeatherTriggerOffers.offers("this phone", listOf(quiet, run))
        assertEquals("euweather", o.app)
        assertEquals(listOf("rain", "frost", "condition"), o.triggers.map { it.id })
        assertEquals(listOf("Rain within two hours", "Frost tonight", "Weather you look out for begins"), o.triggers.map { it.label })
        val p = o.triggers[2].params.single()
        assertEquals(WeatherTriggerOffers.PARAM, p.key)
        assertEquals(listOf(FamilyTriggers.Choice(run.id, "A run")), p.choices)
        assertTrue(o.triggers.all { it.note!!.contains("this phone") })
        // it goes through the seam's own JSON whole
        val back = FamilyTriggers.parseOffers(FamilyTriggers.toJson(o).toString())
        assertNotNull(back)
        assertEquals(o.triggers.map { it.id }, back!!.triggers.map { it.id })
        assertEquals(p.choices, back.triggers[2].params.single().choices)
    }

    @Test fun `a firing names the notice and nothing of where or what the weather is`() {
        val rain = WeatherTriggerOffers.fire(Alert(ALERT_RAIN, t.toString(), t, "Rain from 15:00", "Until about 17:00."), 1_000L)
        assertEquals(FamilyTriggers.Fire("euweather", "rain", emptyMap(), 1_000L, "r:2026-12-07T15:00", "Rain from 15:00"), rain)
        val frost = WeatherTriggerOffers.fire(Alert(ALERT_FROST, "2026-12-07", t, "Frost tonight", "Down to -2° around 05:00."), 2_000L)
        assertEquals("f:2026-12-07", frost.fireId)
        assertTrue(frost.params.isEmpty())
        val window = WeatherTriggerOffers.fire(Alert(ALERT_CONDITION, "${run.id}@$t", t, "A run: 15:00–18:00", "8–18°, dry"), 3_000L)
        assertEquals(mapOf(WeatherTriggerOffers.PARAM to run.id), window.params)
        assertTrue(window.fireId.length <= 64)
        // the same notice told again is the same firing; another day's frost is another
        assertEquals(frost.fireId, WeatherTriggerOffers.fire(Alert(ALERT_FROST, "2026-12-07", t, "Frost tonight", ""), 9_000L).fireId)
        assertFalse(frost.fireId == WeatherTriggerOffers.fire(Alert(ALERT_FROST, "2026-12-08", t, "Frost tonight", ""), 9_000L).fireId)
    }

    @Test fun `eumeter's door takes it from euweather, and a routine's want matches the condition it named or any`() {
        val now = 10_000_000L
        val window = WeatherTriggerOffers.fire(Alert(ALERT_CONDITION, "${run.id}@$t", t, "A run: 15:00–18:00", ""), now)
        val sent = FamilyTriggers.parseFire(FamilyTriggers.toJson(window).toString())
        assertEquals(window, sent)
        assertEquals(FamilyTriggers.Verdict.OK, FamilyTriggers.vet(sent, EuApps.EUWEATHER, EuApps.EUMETER, now))
        // no other app can fire euweather's trigger
        assertEquals(FamilyTriggers.Verdict.NOT_ITS_OWN, FamilyTriggers.vet(sent, EuApps.EUTIME, EuApps.EUMETER, now))
        assertTrue(FamilyTriggers.wanted(listOf(FamilyTriggers.Want("condition", mapOf(WeatherTriggerOffers.PARAM to run.id))), window))
        assertTrue(FamilyTriggers.wanted(listOf(FamilyTriggers.Want("condition")), window))                       // any of them
        assertFalse(FamilyTriggers.wanted(listOf(FamilyTriggers.Want("condition", mapOf(WeatherTriggerOffers.PARAM to "another"))), window))
        assertFalse(FamilyTriggers.wanted(listOf(FamilyTriggers.Want("rain")), window))
        assertFalse(FamilyTriggers.wanted(emptyList(), window))                                                    // no routine uses it: nothing is sent
    }
}
