package com.eumeter.euclock.core

import com.eumeter.look.euFitScale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The tab's word is drawn smaller by exactly what its tab lacks (eu-look EuFitLabel): whole at any width. */
class FitLabelTest {
    @Test fun aWordThatFitsKeepsItsSize() { assertEquals(1f, euFitScale(60, 64), 0f); assertEquals(1f, euFitScale(64, 64), 0f) }
    @Test fun aWordTooWideIsDrawnToItsRoom() {
        // "Metronome" at a large system font on a 320 dp phone: 118 px of word, 56 px of tab
        val k = euFitScale(118, 56)
        assertEquals(56f, 118 * k, 0.01f)
    }
    @Test fun noRoomAndNoWordAreSafe() { assertEquals(0f, euFitScale(10, 0), 0f); assertEquals(1f, euFitScale(0, 0), 0f); assertEquals(0f, euFitScale(10, -3), 0f) }
}
