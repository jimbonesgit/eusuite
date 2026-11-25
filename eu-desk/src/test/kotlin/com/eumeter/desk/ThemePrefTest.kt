package com.eumeter.desk

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Each app's own theme choice on the desktop: nothing kept until chosen (the look reads that as dark). */
class ThemePrefTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun pointAtTemp() { ThemePref.dir = tmp.newFolder("theme") }
    @After fun reset() { ThemePref.dir = null }

    @Test fun nothingUntilChosenThenKeptPerApp() {
        assertNull(ThemePref.get("eufiles"))
        ThemePref.set("eufiles", "light")
        assertEquals("light", ThemePref.get("eufiles"))
        assertNull(ThemePref.get("euview"))
        ThemePref.set("eufiles", "system")
        assertEquals("system", ThemePref.get("eufiles"))
    }

    @Test fun aChoiceUnderTheFormerNameStillHolds() {
        ThemePref.file("eulock").apply { parentFile.mkdirs(); writeText("light\n") }
        assertEquals("light", ThemePref.get("eusafe"))
    }

    @Test fun anEmptyFileIsNoChoice() {
        ThemePref.file("eufiles").apply { parentFile.mkdirs(); writeText("\n") }
        assertNull(ThemePref.get("eufiles"))
    }
}
