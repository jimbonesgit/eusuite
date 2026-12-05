package com.eumeter.euweather

import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * The store's choices of 2026-11-22: the HOME place (what the widgets and
 * the notices are about), the first run's units, the clock, "Compare
 * models". A store on a map in memory and a temporary folder; no network.
 */
class StoreHomeTest {
    /** SharedPreferences' shape over a map: what a restart reads back is what was applied. */
    private class MapPrefs(val map: MutableMap<String, Any?> = HashMap()) : StorePrefs {
        override fun getString(key: String, def: String?): String? = map[key] as? String ?: def
        @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, def: Set<String>?): Set<String>? = map[key] as? Set<String> ?: def
        override fun getInt(key: String, def: Int): Int = map[key] as? Int ?: def
        override fun getBoolean(key: String, def: Boolean): Boolean = map[key] as? Boolean ?: def
        override fun edit(): StorePrefs.Editor = object : StorePrefs.Editor {
            val puts = LinkedHashMap<String, Any?>()
            override fun putString(key: String, value: String?): StorePrefs.Editor { puts[key] = value; return this }
            override fun putStringSet(key: String, value: Set<String>?): StorePrefs.Editor { puts[key] = value; return this }
            override fun putInt(key: String, value: Int): StorePrefs.Editor { puts[key] = value; return this }
            override fun putBoolean(key: String, value: Boolean): StorePrefs.Editor { puts[key] = value; return this }
            override fun apply() { for ((k, v) in puts) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    private class Env(override val prefs: MapPrefs, override val dir: File) : StoreEnv {
        override val carryRoot: File = File(dir, "carry")
        override var carryEnabled = false
        var armed = 0
        override fun arm() { armed++ }
    }

    private fun env(prefs: MapPrefs = MapPrefs()) = Env(prefs, Files.createTempDirectory("euweather-home").toFile())
    private val lyon = Place("Lyon", "France", 45.76, 4.84)
    private val kyoto = Place("Kyoto", "Japan", 35.01, 135.77)

    @Test fun homeIsTheFirstPlaceUntilChosenAndNeverThePageLookedAt() {
        val e = env()
        val s = Store(e, Locale.GERMANY)
        assertNull(s.home)
        s.add(lyon); s.add(kyoto)
        assertEquals("Kyoto", s.selected?.name)          // the page last added is the one shown…
        assertEquals("Lyon", s.home?.name)               // …and the widget stays on the first
        s.select(kyoto)
        assertEquals("Lyon", s.home?.name)               // looking at another city moves nothing
        s.useHome(kyoto)
        assertEquals("Kyoto", s.home?.name)
        assertTrue(e.armed > 0)                          // the refresh is told its place changed
        assertEquals("Kyoto", Store(e, Locale.GERMANY).home?.name)   // kept across a restart
    }

    @Test fun hereIsHomeOnceThereIsOne() {
        val s = Store(env(), Locale.GERMANY)
        s.add(lyon)
        s.moveHere(48.86, 2.35, asked = true)
        assertTrue(s.home!!.here)
        // a home the person chose stands, here or not
        s.useHome(lyon)
        assertEquals("Lyon", s.home?.name)
        s.moveHere(50.0, 3.0)
        assertEquals("Lyon", s.home?.name)
    }

    @Test fun aRemovedHomeFallsBackToTheRule() {
        val e = env()
        val s = Store(e, Locale.GERMANY)
        s.add(lyon); s.add(kyoto); s.useHome(kyoto)
        s.remove(kyoto)
        assertEquals("Lyon", s.home?.name)
        // and adding the same town again later does not quietly make it home
        s.add(kyoto)
        assertEquals("Lyon", Store(e, Locale.GERMANY).home?.name)
    }

    /** A store from before there was a home (it only knew the page last shown): the widget goes to the rule's place, not to that page. */
    @Test fun anOlderStoreGetsTheRuleNotTheLastPageLookedAt() {
        val e = env()
        Store(e, Locale.GERMANY).apply { add(lyon); add(kyoto); select(kyoto) }
        e.prefs.map.remove("home")
        val again = Store(e, Locale.GERMANY)
        assertEquals("Kyoto", again.selected?.name)
        assertEquals("Lyon", again.home?.name)
    }

    @Test fun unitsFollowWhereTheWeatherIsNeverTheLanguage() {
        val imperial = Units(TempUnit.F, WindUnit.MPH, RainUnit.IN)
        // a desktop: no region; the computer's zone says Germany (the language may well be en_US)
        assertEquals(Units(), Store(env(), null) { "Europe/Berlin" }.units)
        assertEquals(imperial, Store(env(), null) { "America/Chicago" }.units)
        assertEquals(Units(), Store(env(), null) { "UTC" }.units)
        // a real region (the phone's SIM) decides before anything else
        assertEquals(imperial, Store(env(), Locale.US) { "Europe/Berlin" }.units)
        // the home place's forecast says where home is: kept for home, the units follow it
        val e = env()
        val s = Store(e, null) { "America/New_York" }
        assertEquals(imperial, s.units)
        val leipzig = Place("Leipzig", "Germany", 51.34, 12.37)
        s.add(leipzig)
        s.keep(leipzig, """{"latitude":51.34,"longitude":12.37,"timezone":"Europe/Berlin","hourly":{}}""")
        assertEquals(Units(), s.units)
        // and at the next start, from the kept answer, whatever the computer's zone
        assertEquals(Units(), Store(e, null) { "America/New_York" }.units)
    }

    @Test fun unitsWrittenBeforeTheChoiceWasRecordedArePutRight() {
        // Jim's desktop on 2026-11-27: °F, mph, in written at the first start from en_US, never chosen; home near Leipzig
        val e = env(MapPrefs(hashMapOf("temp" to TempUnit.F.key, "wind" to WindUnit.MPH.key, "rain" to RainUnit.IN.key)))
        val first = Store(e, null) { "America/New_York" }
        val leipzig = Place("Leipzig", "Germany", 51.34, 12.37)
        first.add(leipzig)
        assertEquals(TempUnit.F, first.units.temp)
        File(e.dir, "forecast_${leipzig.key}.json").writeText("""{"latitude":51.34,"timezone":"Europe/Berlin"}""")
        val s = Store(e, null) { "America/Los_Angeles" }
        assertEquals(Units(), s.units)
        assertEquals(TempUnit.C.key, e.prefs.map["temp"])
        assertFalse(s.unitsChosen)
    }

    @Test fun aChoiceIsThePersonsWhereverThePlace() {
        val e = env()
        val s = Store(e, null) { "Europe/Berlin" }
        s.useUnits(Units(TempUnit.F, WindUnit.KMH, RainUnit.MM))
        assertTrue(s.unitsChosen)
        val leipzig = Place("Leipzig", "Germany", 51.34, 12.37)
        s.add(leipzig)
        s.keep(leipzig, """{"timezone":"Europe/Berlin"}""")
        assertEquals(TempUnit.F, s.units.temp)
        assertEquals(TempUnit.F, Store(e, Locale.GERMANY) { "Europe/Berlin" }.units.temp)
    }

    @Test fun theClockFollowsTheDeviceUntilChosen() {
        val e = env()
        val s = Store(e, Locale.GERMANY)
        assertTrue(s.h24(true)); assertFalse(s.h24(false))
        s.useClock(ClockMode.H12)
        assertFalse(Store(e, Locale.GERMANY).h24(true))
        s.useClock(ClockMode.H24)
        assertTrue(Store(e, Locale.GERMANY).h24(false))
    }

    @Test fun theModelsAreDrawnUntilPutAway() {
        val e = env()
        val s = Store(e, Locale.GERMANY)
        assertTrue(s.hiddenModels.isEmpty())                       // every model's line, by default
        s.showModels(false)
        assertEquals(com.eumeter.euweather.core.Model.entries.toSet(), Store(e, Locale.GERMANY).hiddenModels)
        s.showModels(true)
        assertTrue(Store(e, Locale.GERMANY).hiddenModels.isEmpty())
    }
}
