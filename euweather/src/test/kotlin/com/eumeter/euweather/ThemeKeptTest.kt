package com.eumeter.euweather

import com.eumeter.look.EuThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The theme is the family's one choice since 2026-12-22 (eu-look `EuThemeChoice`, drawn by `EuThemeRow`);
 * until then euweather had a control and an enum of its own. Nobody's theme may change by that: what the
 * old control kept under "theme" is read as the same choice, and what is kept now is what it would have kept.
 */
class ThemeKeptTest {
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

    private class Env(override val prefs: MapPrefs) : StoreEnv {
        override val dir: File = Files.createTempDirectory("euweather-theme").toFile()
        override val carryRoot: File = File(dir, "carry")
        override var carryEnabled = false
        override fun arm() = Unit
    }

    private fun storeWith(kept: String?) = MapPrefs().also { if (kept != null) it.map["theme"] = kept }.let { it to Store(Env(it)) }

    /** The three words euweather's own control wrote, exactly as it wrote them. */
    @Test fun whatTheOldControlKeptIsTheSameChoiceNow() {
        assertEquals(EuThemeChoice.DARK, storeWith("dark").second.theme)
        assertEquals(EuThemeChoice.LIGHT, storeWith("light").second.theme)
        assertEquals(EuThemeChoice.SYSTEM, storeWith("system").second.theme)
    }

    @Test fun darkWhenNothingIsKeptOrTheWordIsNotOne() {
        val (fresh, s) = storeWith(null)
        assertEquals(EuThemeChoice.DARK, s.theme)
        assertNull("opening the app writes no choice the person did not make", fresh.map["theme"])
        val (odd, t) = storeWith("sepia")
        assertEquals(EuThemeChoice.DARK, t.theme)
        assertEquals("a word that is not understood is left as it was", "sepia", odd.map["theme"])
    }

    @Test fun aChoiceIsKeptInTheOldWordsAndReadBack() {
        val (prefs, s) = storeWith(null)
        for ((choice, word) in listOf(EuThemeChoice.LIGHT to "light", EuThemeChoice.SYSTEM to "system", EuThemeChoice.DARK to "dark")) {
            s.useTheme(choice)
            assertEquals(choice, s.theme)
            assertEquals(word, prefs.map["theme"])                 // an older euweather reading this still understands it
            assertEquals(choice, Store(Env(prefs)).theme)          // and so does a restart
        }
    }

    /** One wording in every app: Dark first, then Light, then "As the device" (never "As the phone"). */
    @Test fun theWordsAreTheFamilys() {
        assertEquals(listOf("Dark", "Light", "As the device"), EuThemeChoice.entries.map { it.label })
        assertFalse(EuThemeChoice.entries.any { "phone" in it.label || "computer" in it.label })
    }
}
