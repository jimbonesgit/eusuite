package com.eumeter.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.eumeter.ui.theme.AmberGlow
import com.eumeter.ui.theme.OnSurfaceWarm
import com.eumeter.ui.theme.SurfaceOverlay
import com.eumeter.ui.theme.accentRoles
import com.eumeter.ui.theme.withAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The roles filled in after the theme colour: they follow it, and nothing
 *  the scheme already set moves. */
class AccentRolesTest {
    private val base = darkColorScheme(
        primary = AmberGlow, onSurface = OnSurfaceWarm, surfaceContainerHighest = SurfaceOverlay,
    )

    @Test fun `the roles are warm, not the stock purple`() {
        val s = accentRoles(base, dark = true)
        assertEquals(AmberGlow, s.surfaceTint)
        assertEquals(OnSurfaceWarm, s.onSecondaryContainer)
        // warm: red above green above blue
        val c = s.secondaryContainer
        assertTrue(c.red > c.green && c.green > c.blue)
        assertNotEquals(darkColorScheme().secondaryContainer, c)
    }

    /** Tonal buttons and selected chips are a quiet step up from the
     *  surface — never a fill of the accent (the day they were, the app
     *  read as rust: Jim, 2026-11-17 "looking so red"). */
    @Test fun `tonal is neutral - a grey lift, not the accent`() {
        val c = accentRoles(base, dark = true).secondaryContainer
        // lighter than the top surface step, so it reads on a dialog
        assertTrue(c.red > SurfaceOverlay.red && c.blue > SurfaceOverlay.blue)
        // and barely saturated: a warm grey, where the accent mix was ~70%
        val saturation = (c.red - c.blue) / c.red
        assertTrue("saturation $saturation", saturation < 0.3f)
    }

    @Test fun `a chosen theme colour carries into the tint but not into tonal`() {
        val teal = accentRoles(withAccent(base, "#1E88A8"), dark = true)
        assertEquals(teal.primary, teal.surfaceTint)
        assertEquals(accentRoles(base, dark = true).secondaryContainer, teal.secondaryContainer)
    }

    @Test fun `what was already set is untouched`() {
        val s = accentRoles(base, dark = true)
        assertEquals(base.primary, s.primary)
        assertEquals(base.surface, s.surface)
        assertEquals(base.tertiary, s.tertiary)
        assertEquals(Color(0xFF2E2820), s.surfaceContainerHighest)
    }
}
