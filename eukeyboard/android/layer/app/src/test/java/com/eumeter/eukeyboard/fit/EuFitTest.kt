// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The starting geometry against what was measured on Gboard (docs/EUKEYBOARD.md §15), and the language key's rule. */
class EuFitTest {
    // HeliBoard's own keyboard at 100% on a 1080 px wide phone: 61.8% of the width (its floor), 667 px
    private val own = 667

    /** Gboard's row centres, px above the bottom of a 1080 x 2340 screen, as measured. */
    private val gboard420 = listOf(2340 - 1656f, 2340 - 1810f, 2340 - 1965f, 2340 - 2120f)
    private val gboard450 = listOf(2340 - 1692f, 2340 - 1833f, 2340 - 1975f, 2340 - 2119f)

    // Android keeps 48 dp under a keyboard's window for the navigation bar, a gesture line or three buttons alike
    private fun near(want: List<Float>, s: EuFit.Scales, density: Float, tolerance: Float) {
        val got = EuFit.centres(s, own, false).map { it + 48f * density }
        want.zip(got).forEach { (w, g) -> assertTrue("row centre $g px above the bottom, Gboard $w", abs(w - g) <= tolerance) }
    }

    @Test fun rowsSitWhereGboardsDoAt420() = near(gboard420, EuFit.gboard(1080, 2340, 2.625f, false, own)!!, 2.625f, 6f)

    @Test fun rowsSitWhereGboardsDoAt450() = near(gboard450, EuFit.gboard(1080, 2340, 2.8125f, false, own)!!, 2.8125f, 6f)

    @Test fun theScreensHeightDoesNotMoveTheKeys() =
        assertEquals(EuFit.gboard(1080, 2340, 2.625f, false, own), EuFit.gboard(1080, 2800, 2.625f, false, own))

    @Test fun theRowPitchFollowsTheScreensWidthAsGboardsDoes() {
        assertEquals(59f, EuFit.rows(411f, false).first)
        assertEquals(59f, EuFit.rows(400f, false).first)
        assertEquals(50.7f, EuFit.rows(397f, false).first)
        assertEquals(50.7f, EuFit.rows(360f, false).first)
        assertEquals(48.1f, EuFit.rows(339f, false).first)
        assertEquals(43f, EuFit.rows(411f, true).first)
    }

    @Test fun everyFactorCanBeSetBackByHand() {
        for (density in listOf(1.5f, 2f, 2.625f, 2.8125f, 3f, 3.5f, 4f)) for (land in listOf(false, true)) {
            val s = EuFit.gboard(if (land) 2340 else 1080, if (land) 1080 else 2340, density, land, if (land) 497 else own) ?: continue
            assertTrue(s.height in 0.3f..1.5f); assertTrue(s.bottom in 0f..5f); assertTrue(s.gap in 0.5f..2.5f); assertTrue(s.side in 0f..3f)
        }
    }

    @Test fun aTabletKeepsHeliBoardsOwn() = assertNull(EuFit.gboard(1600, 2560, 2f, false, 500))

    @Test fun nonsenseIsNoAnswer() {
        assertNull(EuFit.gboard(0, 2340, 2.6f, false, own))
        assertNull(EuFit.gboard(1080, 2340, 0f, false, own))
        assertNull(EuFit.gboard(1080, 2340, 2.6f, false, 0))
        assertNotNull(EuFit.gboard(1080, 2340, 2.6f, false, own))
    }

    // the language key
    private val four = listOf("en", "fr", "ja12", "jaq")

    @Test fun afterTypingInAnotherLanguageTheKeyGoesBackToTheBase() {
        assertEquals("en", EuFit.next(four, "fr", "en", used = true, base = "en"))
        assertEquals("en", EuFit.next(four, "ja12", "fr", used = true, base = "en"))   // not to French, typed in before
        assertEquals("en", EuFit.next(four, "jaq", null, used = true, base = "en"))
    }

    @Test fun fromTheBaseItGoesToTheOtherLanguageUsedBefore() {
        assertEquals("ja12", EuFit.next(four, "en", "ja12", used = true, base = "en"))
        assertEquals("fr", EuFit.next(four, "en", null, used = true, base = "en"))
        assertEquals("fr", EuFit.next(four, "en", "en", used = true, base = "en"))
    }

    @Test fun withoutTypingItGoesOnThroughTheListSoEveryLanguageIsReached() {
        assertEquals("fr", EuFit.next(four, "en", "ja12", used = false, base = "en"))
        assertEquals("ja12", EuFit.next(four, "fr", "en", used = false, base = "en"))
        assertEquals("jaq", EuFit.next(four, "ja12", "fr", used = false, base = "en"))
        assertEquals("en", EuFit.next(four, "jaq", "fr", used = false, base = "en"))
    }

    @Test fun theBaseNeedNotBeTheFirstInTheList() {
        assertEquals("fr", EuFit.next(four, "en", "ja12", used = true, base = "fr"))
        assertEquals("en", EuFit.next(four, "fr", "en", used = true, base = "fr"))
    }

    @Test fun thePlainRoundNeverGoesBack() {
        assertEquals("ja12", EuFit.next(four, "fr", "en", used = true, base = null))
        assertEquals("en", EuFit.next(four, "jaq", "en", used = true, base = null))
    }

    @Test fun aLanguageSwitchedOffIsNotGoneBackTo() {
        assertEquals("ja12", EuFit.next(listOf("fr", "ja12"), "fr", "en", used = true, base = "en"))
        assertEquals("fr", EuFit.next(listOf("fr"), "fr", null, used = true, base = "fr"))
        assertNull(EuFit.next(emptyList<String>(), "fr", null, used = true, base = "fr"))
        assertEquals("en", EuFit.next(four, "gone", "gone", used = false, base = "en"))
        assertEquals("fr", EuFit.next(four, "en", "gone", used = true, base = "en"))
    }
}
