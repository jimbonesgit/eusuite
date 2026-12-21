package com.eumeter.app.data

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.look.EuThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Test

/** The theme is the family's three (docs/SWEEP_2026-12-20.md E1), and nobody's look changes by itself. */
class ThemeChoiceTest {
    @Test
    fun `what a phone kept before the change reads as it was`() {
        assertEquals(EuThemeChoice.DARK, SettingsDataStore.themeChoiceOf(null, null))
        assertEquals(EuThemeChoice.DARK, SettingsDataStore.themeChoiceOf(null, true))
        assertEquals(EuThemeChoice.LIGHT, SettingsDataStore.themeChoiceOf(null, false))
        assertEquals(EuThemeChoice.LIGHT, SettingsDataStore.themeChoiceOf(false, false))
    }

    @Test
    fun `as the device follows the phone, whatever was kept beneath`() {
        assertEquals(EuThemeChoice.SYSTEM, SettingsDataStore.themeChoiceOf(true, false))
        assertEquals(true, SettingsDataStore.drawDark(EuThemeChoice.SYSTEM, deviceDark = true))
        assertEquals(false, SettingsDataStore.drawDark(EuThemeChoice.SYSTEM, deviceDark = false))
        assertEquals(true, SettingsDataStore.drawDark(EuThemeChoice.DARK, deviceDark = false))
        assertEquals(false, SettingsDataStore.drawDark(EuThemeChoice.LIGHT, deviceDark = true))
    }

    @Test
    fun `the words are one everywhere`() {
        assertEquals(listOf("Dark", "Light", "As the device"), EuThemeChoice.entries.map { it.label })
        assertEquals("As the device", EuThemeChoice.SYSTEM.label("phone"))
    }
}
