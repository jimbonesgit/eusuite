package com.eumeter.euweather.desktop

import com.eumeter.euweather.Store
import com.eumeter.euweather.core.Place
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * The desktop's half of the shared store: its settings file, its folder,
 * the `use` door and what a backup leaves out. Fixtures only — nothing here
 * asks a weather service.
 */
class DeskStoreTest {
    private fun home(): File = Files.createTempDirectory("euweather-desk").toFile()

    @Test fun settingsSurviveARestartInTheSameKeys() {
        val dir = home()
        val p = DeskPrefs(File(dir, "euweather.properties"))
        p.edit().putString("theme", "light").putStringSet("lines", setOf("feels", "wind")).putInt("graph_span", 72).putBoolean("tell_rain", true).apply()
        val again = DeskPrefs(File(dir, "euweather.properties"))
        assertEquals("light", again.getString("theme", null))
        assertEquals(setOf("feels", "wind"), again.getStringSet("lines", emptySet()))
        assertEquals(72, again.getInt("graph_span", 0))
        assertTrue(again.getBoolean("tell_rain", false))
        // a null put removes the key, as SharedPreferences does
        again.edit().putString("theme", null).apply()
        assertNull(DeskPrefs(File(dir, "euweather.properties")).getString("theme", null))
    }

    /**
     * The theme went to the family's one control on 2026-12-22. A settings file written before that, by the
     * old control, opens in the theme it named; a new choice is written in the same words.
     */
    @Test fun aThemeChosenBeforeTheFamilysControlIsKept() {
        for ((word, choice) in listOf("light" to com.eumeter.look.EuThemeChoice.LIGHT, "system" to com.eumeter.look.EuThemeChoice.SYSTEM, "dark" to com.eumeter.look.EuThemeChoice.DARK)) {
            val dir = home()
            File(dir, "euweather.properties").writeText("theme=$word\n")
            assertEquals(choice, Store(DeskEnv(dir)).theme)
        }
        val dir = home()
        assertEquals(com.eumeter.look.EuThemeChoice.DARK, Store(DeskEnv(dir)).theme)      // nothing kept: dark
        Store(DeskEnv(dir)).useTheme(com.eumeter.look.EuThemeChoice.SYSTEM)
        assertEquals("system", DeskPrefs(File(dir, "euweather.properties")).getString("theme", null))
        assertEquals(com.eumeter.look.EuThemeChoice.SYSTEM, Store(DeskEnv(dir)).theme)
    }

    /** Settings › Chance of rain is the shared store's: kept, read again, and only one of the offered figures. */
    @Test fun chanceOfRainSettingIsKept() {
        val dir = home()
        val s = Store(DeskEnv(dir))
        assertEquals(10, s.dayChanceFrom)
        s.useDayChanceFrom(0)
        assertEquals(0, Store(DeskEnv(dir)).dayChanceFrom)
        s.useDayChanceFrom(30)
        s.useDayChanceFrom(37)                          // not offered: ignored
        assertEquals(30, Store(DeskEnv(dir)).dayChanceFrom)
        DeskPrefs(File(dir, "euweather.properties")).edit().putInt("day_chance_from", 15).apply()
        assertEquals(10, Store(DeskEnv(dir)).dayChanceFrom)   // a stray value: back to the default
    }

    @Test fun placesAndTheirOrderAreKeptInTheFolder() {
        val dir = home()
        val s = Store(DeskEnv(dir))
        s.add(Place("Lyon", "France", 45.76, 4.84))
        s.add(Place("Kyoto", "Japan", 35.01, 135.77))
        s.move(1, 0)
        val again = Store(DeskEnv(dir))
        assertEquals(listOf("Kyoto", "Lyon"), again.places.map { it.name })
        assertEquals("35.01_135.77", again.selected?.key)
    }

    @Test fun aKeptAnswerIsWrittenWholeBesideTheSettings() {
        val dir = home()
        val s = Store(DeskEnv(dir))
        val p = Place("Lyon", "", 45.76, 4.84)
        s.keepAs(p, "climate_2016_2025", "{\"daily\":{}}")
        assertEquals("{\"daily\":{}}", s.readKept(p, "climate_2016_2025")?.first)
        assertTrue(File(dir, "climate_2016_2025_${p.key}.json").isFile)
        assertFalse(dir.listFiles()!!.any { it.name.endsWith(".tmp") })
    }

    @Test fun carryingWritesThisComputersJournalOnlyWhenOn() {
        val dir = home()
        val s = Store(DeskEnv(dir))
        s.add(Place("Lyon", "", 45.76, 4.84))
        assertFalse(File(dir, "carry").exists())
        s.useCarrying(true)
        s.add(Place("Kyoto", "", 35.01, 135.77))
        val journals = File(dir, "carry").walkTopDown().filter { it.isFile }.toList()
        assertEquals(1, journals.size)
        assertTrue(journals[0].readText().contains("Kyoto"))
    }

    @Test fun useIsOffUntilBothSwitchesAreOn() {
        val s = Store(DeskEnv(home()))
        assertEquals("off", DeskUse.answer(s, JSONObject().put("op", "use")).optString("error"))
        s.useKeepingHistory(true)
        assertEquals("off", DeskUse.answer(s, JSONObject().put("op", "use")).optString("error"))
        s.useOfferingHistory(true)
        val a = DeskUse.answer(s, JSONObject().put("op", "use").put("arg", "0..1000"), now = 5000)
        assertTrue(a.optBoolean("ok"))
        assertEquals(1000L, a.optLong("through"))
        assertEquals("bad-window", DeskUse.answer(s, JSONObject().put("op", "use").put("arg", "later")).optString("error"))
    }

    @Test fun aBackupLeavesOutOnlyTheServicesOwnAnswers() {
        assertTrue(backupSkips("forecast_45.76_4.84.json"))
        assertTrue(backupSkips("models_45.76_4.84.json"))
        assertTrue(backupSkips("history/2026-11.csv.tmp"))
        assertFalse(backupSkips("euweather.properties"))
        assertFalse(backupSkips("climate_2016_2025_45.76_4.84.json"))
        assertFalse(backupSkips("history/2026-11.csv"))
        assertFalse(backupSkips("carry/places/forecast_x.jsonl"))
    }

    @Test fun aPlaceLinkNamesItsPage() {
        assertEquals("45.76_4.84", pageOf("eu://euweather/place/45.76_4.84"))
        assertNull(pageOf("eu://eutime/item/abc"))
        assertNull(pageOf(null))
    }

    @Test fun theClockFollowsTheLocale() {
        assertTrue(DeskHost.is24HourHere(Locale.GERMANY) { null })
        assertFalse(DeskHost.is24HourHere(Locale.US) { null })
        assertTrue("the computer's own clock goes before its language", DeskHost.is24HourHere(Locale.US) { "'24h'" })
    }
}
