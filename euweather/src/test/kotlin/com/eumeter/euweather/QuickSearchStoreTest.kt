package com.eumeter.euweather

import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * QUICK SEARCH's part of the store (Jim, 2026-11-26: "search up a place
 * without it getting added to list"): a place looked at is never one of the
 * places, what was kept for it goes when it is left, and the places looked
 * at lately are remembered until cleared. A store on a map; no network.
 */
class QuickSearchStoreTest {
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
        override fun arm() {}
    }

    private val lyon = Place("Lyon", "France", 45.76, 4.84)
    private val oslo = Place("Oslo", "Norway", 59.91, 10.75)

    @Test fun aPlaceLookedAtIsNeverSavedAndWhatWasKeptForItGoes() {
        val e = Env(MapPrefs(), Files.createTempDirectory("euweather-find").toFile())
        val s = Store(e, Locale.GERMANY)
        s.add(lyon)
        s.noteFound(oslo)
        assertEquals(listOf("Lyon"), s.places.map { it.name })
        assertNull(s.savedAt(oslo))
        assertEquals("Lyon", s.savedAt(lyon.copy(name = "Lyon centre"))?.name)   // the same spot is the saved page
        // what its page fetched while it was looked at…
        s.keep(oslo, """{"hourly":{"time":[]}}""")
        s.keepAs(oslo, "climate_1996_2025", "{}")
        s.keep(lyon, """{"hourly":{"time":[]}}""")
        s.forgetUnsaved(oslo)
        assertTrue(e.dir.listFiles()!!.none { it.name.contains(oslo.key) })
        // …and a saved place's never
        s.forgetUnsaved(lyon)
        assertTrue(e.dir.listFiles()!!.any { it.name.contains(lyon.key) })
    }

    @Test fun keptWhenExploreComparesIt() {
        val e = Env(MapPrefs(), Files.createTempDirectory("euweather-find").toFile())
        val s = Store(e, Locale.GERMANY)
        s.useExploration(Exploration(places = listOf(oslo)))
        s.keepAs(oslo, "climx", "{}")
        s.forgetUnsaved(oslo)
        assertTrue(e.dir.listFiles()!!.any { it.name.contains(oslo.key) })
    }

    @Test fun lookedAtLatelyNewestFirstOnceEachUntilCleared() {
        val prefs = MapPrefs()
        val dir = Files.createTempDirectory("euweather-find").toFile()
        val s = Store(Env(prefs, dir), Locale.GERMANY)
        s.noteFound(lyon); s.noteFound(oslo); s.noteFound(lyon)
        assertEquals(listOf("Lyon", "Oslo"), s.recentFinds.map { it.name })
        for (i in 0 until 20) s.noteFound(Place("P$i", "", 10.0 + i, 10.0))
        assertEquals(FINDS_KEPT, s.recentFinds.size)
        // read back after a restart
        assertEquals(FINDS_KEPT, Store(Env(prefs, dir), Locale.GERMANY).recentFinds.size)
        s.clearFinds()
        assertTrue(s.recentFinds.isEmpty())
        assertTrue(Store(Env(prefs, dir), Locale.GERMANY).recentFinds.isEmpty())
    }

    @Test fun locationIsOfferedOnlyWhileUndecided() {
        val s = Store(Env(MapPrefs(), Files.createTempDirectory("euweather-find").toFile()), Locale.GERMANY)
        assertTrue(s.locationUndecided)
        s.declineLocation()
        assertFalse(s.locationUndecided)
        val t = Store(Env(MapPrefs(), Files.createTempDirectory("euweather-find").toFile()), Locale.GERMANY)
        t.moveHere(45.0, 7.0, asked = true)
        assertFalse(t.locationUndecided)                 // there is a "Here"
        t.remove(t.places.first { it.here })
        assertFalse(t.locationUndecided)                 // and it was taken away: not asked again
    }

    @Test fun aLookSurvivesAsOneLine() {
        val p = Place("Saint-Étienne", "Auvergne-Rhône-Alpes, France", 45.43, 4.39)
        assertEquals(p, peekOf(peekCode(p)))
        assertNull(peekOf("nonsense"))
    }
}
