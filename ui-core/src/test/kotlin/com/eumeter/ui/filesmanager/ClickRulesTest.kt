package com.eumeter.ui.filesmanager

import com.eumeter.look.FamilyTabsRules
import com.eumeter.ui.filesmanager.ClickRules.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickRulesTest {
    private val r = ClickRules()
    private fun click(key: String, at: Long, two: Boolean = false, picking: Boolean = false, dir: Boolean = false) = r.click(key, dir, two, picking, at)

    @Test fun oneClickOpensAndADoubleClickOpensOnce() {
        assertEquals(Act.OPEN, click("a", 1000))
        assertEquals(Act.NOTHING, click("a", 1150))
        // later, it opens again
        assertEquals(Act.OPEN, click("a", 1600))
        // another file at once is another file
        assertEquals(Act.OPEN, click("b", 1700))
    }

    @Test fun whereTwoAreNeededTheFirstChoosesAndTheSecondOpens() {
        assertEquals(Act.CHOOSE, click("a", 1000, two = true))
        assertEquals(Act.OPEN, click("a", 1200, two = true))
        assertEquals(Act.NOTHING, click("a", 1350, two = true))
        assertEquals(Act.CHOOSE, click("a", 2000, two = true))
        assertEquals("too slow: two single clicks", Act.CHOOSE, click("a", 2600, two = true))
        assertEquals(Act.CHOOSE, click("b", 2700, two = true))
    }

    @Test fun theSecondHalfOfAFoldersDoubleClickDoesNothingInTheNewFolder() {
        assertEquals(Act.OPEN, click("dir", 1000, dir = true))
        assertEquals(Act.NOTHING, click("whatever is there now", 1180))
        assertEquals(Act.OPEN, click("whatever is there now", 1500))
    }

    @Test fun whilePickingOneClickTicksAndADoubleClickStillOpens() {
        assertEquals(Act.TOGGLE, click("a", 1000, picking = true))
        assertEquals(Act.OPEN, click("a", 1200, picking = true))
    }

    @Test fun tabsSwapPastTheMiddleAndTheOneInViewStaysInView() {
        assertEquals(1, FamilyTabsRules.step(64f, 126f, 0, 3))
        assertEquals(0, FamilyTabsRules.step(60f, 126f, 0, 3))
        assertEquals(0, FamilyTabsRules.step(90f, 126f, 2, 3))
        assertEquals(-1, FamilyTabsRules.step(-90f, 126f, 1, 3))
        assertEquals(2, FamilyTabsRules.selectedAfterMove(1, 1, 2))
        assertEquals(1, FamilyTabsRules.selectedAfterMove(2, 1, 2))
        assertEquals(2, FamilyTabsRules.selectedAfterMove(1, 2, 0))
        assertTrue(FamilyTabsRules.out(60f, 30f)); assertFalse(FamilyTabsRules.out(30f, 30f))
    }
}
