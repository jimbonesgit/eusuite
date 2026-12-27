// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import android.content.SharedPreferences
import helium314.keyboard.keyboard.KeyboardActionListener.SwipeAction
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/** "Coming from": one table of starting values that never touches what a person set (docs/EUKEYBOARD.md §26). */
class EuFromTest {
    private val prefs = Kept()
    private val seen = EuPrefs(prefs)
    private fun come(id: String) { prefs.edit().putString(EuStart.PREF, id).apply() }
    @After fun back() { EuStart.from = EuFrom.of(EuFrom.NONE) }

    /** HeliBoard's default for a setting, found by the name both files give it. */
    private fun default(key: String): Any? {
        val name = Settings::class.java.declaredFields.filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .first { it.isAccessible = true; it.get(null) == key && it.name.startsWith("PREF_") }.name
        return Defaults::class.java.getDeclaredField(name).apply { isAccessible = true }.get(null)
    }

    @Test fun everyValueIsOfTheKindItsSettingHas() {
        for (o in EuFrom.ALL) for ((k, v) in o.settings) assertEquals("${o.id}: $k", default(k)!!.javaClass, v.javaClass)
    }

    @Test fun everyValueIsOneHeliBoardKnows() {
        fun kinds(s: String) = s.split("|").map { it.split(":").also { p -> assertEquals(2, p.size); p[1].toBooleanStrict() }[0] }.toSet()
        for (o in EuFrom.ALL) {
            o.settings[Settings.PREF_SPACE_HORIZONTAL_SWIPE]?.let { SwipeAction.valueOf(it as String) }
            for (k in listOf(Settings.PREF_POPUP_KEYS_ORDER, Settings.PREF_POPUP_KEYS_HINT_ORDER))
                o.settings[k]?.let { assertEquals(o.id, kinds(default(k) as String), kinds(it as String)) }
        }
    }

    @Test fun noneOfTheseIsEukeyboardAsItAlwaysStarted() {
        val none = EuFrom.of(null)
        assertEquals(EuFrom.NONE, none.id)
        assertTrue(none.settings.isEmpty() && none.layouts.isEmpty() && none.hints == null && none.rows == null)
        assertEquals("eu_functional_keys", EuStart.layout("functional_keys"))
        assertEquals("eu_symbols_shifted", EuStart.layout("symbols_shifted"))
        assertEquals("symbols", EuStart.layout("symbols"))
        assertEquals(EuFrom.NONE, EuFrom.of("a start of a later build").id)
        assertEquals(EuFrom.HELIBOARD, EuFrom.of("heliboard").id)          // stored by the choice of two before this one
        assertEquals(EuFrom.GBOARD, EuFrom.of("gboard").id)
    }

    @Test fun aSettingOfThePersonsWinsInEveryStart() {
        for (o in EuFrom.ALL) for ((k, v) in o.settings) {
            prefs.map.clear(); come(o.id)
            if (v is Boolean) {
                assertEquals("${o.id}: $k starts", v, seen.getBoolean(k, !v))
                prefs.edit().putBoolean(k, !v).apply(); assertEquals("${o.id}: $k kept", !v, seen.getBoolean(k, v))
            } else {
                assertEquals("${o.id}: $k starts", v, seen.getString(k, "theirs"))
                prefs.edit().putString(k, "mine").apply(); assertEquals("${o.id}: $k kept", "mine", seen.getString(k, ""))
            }
        }
    }

    @Test fun choosingWritesNothingAndChoosingAgainUndoesIt() {
        come(EuFrom.IPHONE)
        assertTrue(seen.getBoolean(Settings.PREF_SOUND_ON, false))
        assertFalse("the person did not set it", seen.contains(Settings.PREF_SOUND_ON))
        assertEquals("a backup holds the person's settings only", setOf(EuStart.PREF), seen.all.keys)
        come(EuFrom.NONE)
        assertFalse(seen.getBoolean(Settings.PREF_SOUND_ON, false))
    }

    private val mine = mapOf<String, Any>(Settings.PREF_SHOW_NUMBER_ROW to false, Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX + "a" to 0.8f,
        Settings.PREF_LAYOUT_PREFIX + "SYMBOLS" to "custom.x\tof my\\own\n", Settings.PREF_AUTO_CORRECTION to true)
    private fun set(v: Map<String, Any>) = v.forEach { (k, x) -> prefs.map[k] = x }

    @Test fun whatIsOnesOwnIsNamedAndNothingElse() {
        val own = EuFrom.own(EuFrom.of(EuFrom.SAMSUNG), mine + (Settings.PREF_POPUP_ON to true))
        assertEquals("the same value as the start's is no difference, and autocorrection is none of its business",
            mine.keys - Settings.PREF_AUTO_CORRECTION, own.keys)
    }

    @Test fun followingPutsAsideAndUndoGivesBackToTheLetter() {
        set(mine); come(EuFrom.SAMSUNG); val before = prefs.map.toMap()
        EuFrom.follow(prefs, EuFrom.own(EuFrom.of(EuFrom.SAMSUNG), prefs.all.filterValues { it != null }))
        assertTrue(seen.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, false))
        assertEquals("what the start has no word on is left alone", true, prefs.map[Settings.PREF_AUTO_CORRECTION])
        EuFrom.undo(prefs)
        assertEquals(before, prefs.map.toMap())
    }

    @Test fun followingInASecondStartLosesNothingOfTheFirst() {
        set(mapOf(Settings.PREF_SHOW_NUMBER_ROW to false, Settings.PREF_SOUND_ON to false)); val before = prefs.map.toMap()
        for (id in listOf(EuFrom.SAMSUNG, EuFrom.IPHONE)) { come(id); EuFrom.follow(prefs, EuFrom.own(EuFrom.of(id), prefs.all)) }
        EuFrom.undo(prefs)
        assertEquals(before + (EuStart.PREF to EuFrom.IPHONE), prefs.map.toMap())
    }

    @Test fun undoDoesNotOverwriteWhatWasSetSince() {
        set(mapOf(Settings.PREF_SHOW_NUMBER_ROW to false, Settings.PREF_POPUP_ON to false)); come(EuFrom.SAMSUNG)
        EuFrom.follow(prefs, EuFrom.own(EuFrom.of(EuFrom.SAMSUNG), prefs.all))
        prefs.edit().putBoolean(Settings.PREF_SHOW_NUMBER_ROW, true).apply()
        EuFrom.undo(prefs)
        assertEquals(true, prefs.map[Settings.PREF_SHOW_NUMBER_ROW]); assertEquals(false, prefs.map[Settings.PREF_POPUP_ON])
    }

    @Test fun everySizeStaysWithinItsSlider() {
        for (o in EuFrom.ALL) for (density in listOf(1.5f, 2f, 2.625f, 2.8125f, 3f, 3.5f, 4f)) for (rows in 4..5) {
            val own = 667 * rows / 4
            val s = EuFit.start(1080, 2340, density, false, own, o.rows, rows) ?: continue
            val (pitch, _) = o.rows ?: EuFit.rows(1080 / density, false)
            val shrink = if (o.rows == null) 1f else EuFit.rows(1080 / density, false).first / 59f
            assertTrue(s.height in 0.3f..1.5f && s.bottom in 0f..5f && s.gap in 0.5f..2.5f && s.side in 0f..3f)
            if (s.height > 0.31f && s.height < 1.49f && s.bottom < 4.9f && s.gap < 2.45f && s.gap > 0.55f) {
                // HeliBoard's own arithmetic, turned round: the rows come out as far apart as the start says
                val high = own * s.height
                val got = (high - EuFit.TOP * high - EuFit.BOTTOM * high * s.bottom + EuFit.GAP * s.gap * high) / rows
                assertEquals("${o.id} at $density, $rows rows", pitch * shrink * density, got, 1.5f)
            }
        }
    }

    // the layouts, read as HeliBoard reads them
    private val layouts = File("src/main/assets/layouts")
    @Test fun everyLayoutNamedIsThereAndReads() {
        for (o in EuFrom.ALL) for ((own, name) in o.layouts) {
            val at = layouts.walk().filter { it.nameWithoutExtension == name }.toList()
            assertEquals("${o.id}: $name", 1, at.size)
            assertTrue("$own is one HeliBoard asks for", layouts.walk().any { it.nameWithoutExtension == own && it.parentFile == at[0].parentFile })
            if (at[0].extension == "json") assertNotNull(LayoutParser.parseJsonString(at[0].readText()))
            else assertEquals(name, 3, LayoutParser.parseSimpleString(at[0].readText()).onEach { assertTrue(it.isNotEmpty()) }.size)
        }
    }

    /** What the person types must still be reachable: every sign of ASCII stands on one of a start's two pages, or beside the space bar. */
    @Test fun noStartLosesASign() {
        val pages = { o: EuFrom.Origin -> listOf("symbols", "symbols_shifted").joinToString("\n") { p ->
            EuStart.from = o; layouts.walk().first { it.isFile && it.nameWithoutExtension == EuStart.layout(p) }.readText() } }
        for (o in EuFrom.ALL) {
            val all = pages(o)
            val lost = "!\"#%&'()*+-/:;<=>?@[\\]^_`{|}~".filter { it !in all }
            assertEquals(o.id, "", lost); assertTrue(o.id, "$$$" in all)
        }
    }

    @Test fun theSmallSignsLieOneToALetter() {
        val rows = EuFrom.of(EuFrom.SWIFTKEY).hints!!.map { LayoutParser.parseSimpleString(it.replace(' ', '\n')).single().size }
        assertEquals(listOf(10, 9, 7), rows)
    }

    /** SharedPreferences in memory. */
    private class Kept : SharedPreferences {
        val map = sortedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun contains(key: String?) = key in map
        @Suppress("UNCHECKED_CAST") private fun <T> get(k: String?, d: T): T = if (k in map) map[k] as T else d
        override fun getString(key: String?, d: String?) = get(key, d)
        override fun getStringSet(key: String?, d: MutableSet<String>?) = get(key, d)
        override fun getInt(key: String?, d: Int) = get(key, d)
        override fun getLong(key: String?, d: Long) = get(key, d)
        override fun getFloat(key: String?, d: Float) = get(key, d)
        override fun getBoolean(key: String?, d: Boolean) = get(key, d)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit() = object : SharedPreferences.Editor {
            private val put = mutableMapOf<String, Any?>()
            private fun p(k: String?, v: Any?) = apply { put[k!!] = v }
            override fun putString(k: String?, v: String?) = p(k, v)
            override fun putStringSet(k: String?, v: MutableSet<String>?) = p(k, v)
            override fun putInt(k: String?, v: Int) = p(k, v)
            override fun putLong(k: String?, v: Long) = p(k, v)
            override fun putFloat(k: String?, v: Float) = p(k, v)
            override fun putBoolean(k: String?, v: Boolean) = p(k, v)
            override fun remove(k: String?) = p(k, null)
            override fun clear() = apply { map.keys.forEach { put[it] = null } }
            override fun commit(): Boolean { put.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }; return true }
            override fun apply() { commit() }
        }
    }
}
