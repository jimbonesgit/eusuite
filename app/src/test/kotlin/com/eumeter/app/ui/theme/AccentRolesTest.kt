package com.eumeter.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.eumeter.ui.theme.AmberGlow
import com.eumeter.ui.theme.OnSurfaceWarm
import com.eumeter.ui.theme.SurfaceOverlay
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

    @Test fun `the amber gives warm roles, not the stock purple`() {
        val s = accentRoles(base, dark = true)
        assertEquals(AmberGlow, s.surfaceTint)
        assertEquals(OnSurfaceWarm, s.onSecondaryContainer)
        // warm: red above green above blue
        val c = s.secondaryContainer
        assertTrue(c.red > c.green && c.green > c.blue)
        assertNotEquals(darkColorScheme().secondaryContainer, c)
    }

    @Test fun `a chosen theme colour carries into them`() {
        val teal = accentRoles(withAccent(base, "#1E88A8"), dark = true)
        assertEquals(teal.primary, teal.surfaceTint)
        assertNotEquals(accentRoles(base, dark = true).secondaryContainer, teal.secondaryContainer)
        assertTrue(teal.secondaryContainer.blue > teal.secondaryContainer.red)
    }

    @Test fun `what was already set is untouched`() {
        val s = accentRoles(base, dark = true)
        assertEquals(base.primary, s.primary)
        assertEquals(base.surface, s.surface)
        assertEquals(base.tertiary, s.tertiary)
        assertEquals(Color(0xFF2E2820), s.surfaceContainerHighest)
    }
}
