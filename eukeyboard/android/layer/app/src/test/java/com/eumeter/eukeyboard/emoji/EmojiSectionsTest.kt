// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSectionsTest {
    private val shown = listOf("recents", "smileys", "people", "flags")

    private fun list() = EmojiSections<String>().apply {
        add("recents", 1)   // rows 0 (heading), 1
        add("smileys", 3)   // rows 2 (heading), 3, 4, 5
        add("people", 2)    // rows 6 (heading), 7, 8
    }

    @Test fun recentsComeFirstWhenThereAreAny() {
        assertEquals(listOf("recents", "smileys", "people", "flags"), EuEmoji.order(shown, "recents", recentsEmpty = false))
    }

    @Test fun withNothingUsedYetTheListBeginsAtTheFirstCategory() {
        assertEquals(listOf("smileys", "people", "flags"), EuEmoji.order(shown, "recents", recentsEmpty = true))
    }

    @Test fun theOrderOfTheOthersIsNeverChanged() {
        val odd = listOf("smileys", "recents", "flags", "people")
        assertEquals(listOf("recents", "smileys", "flags", "people"), EuEmoji.order(odd, "recents", recentsEmpty = false))
        assertEquals(listOf("smileys", "people"), EuEmoji.order(listOf("smileys", "people"), "recents", recentsEmpty = false))
    }

    @Test fun theSearchFieldIsAboutAFifthAndNeverTooNarrow() {
        assertEquals(2.75f, EuEmoji.searchWeight(11), 0.0001f)
        assertEquals(2f, EuEmoji.searchWeight(4), 0.0001f)
    }

    @Test fun rowsAreHeadingsAndPages() {
        val s = list()
        assertEquals(9, s.count)
        assertEquals(3, s.size)
        assertTrue(s.isHeading(0)); assertFalse(s.isHeading(1))
        assertTrue(s.isHeading(2)); assertFalse(s.isHeading(5))
        assertTrue(s.isHeading(6))
        assertEquals(-1, s.pageAt(2))
        assertEquals(0, s.pageAt(3))
        assertEquals(2, s.pageAt(5))
        assertEquals(1, s.pageAt(8))
    }

    @Test fun aRowBelongsToTheCategoryAboveIt() {
        val s = list()
        assertEquals("recents", s.categoryAt(0))
        assertEquals("recents", s.categoryAt(1))
        assertEquals("smileys", s.categoryAt(2))
        assertEquals("smileys", s.categoryAt(5))
        assertEquals("people", s.categoryAt(6))
        assertEquals("people", s.categoryAt(8))
    }

    @Test fun outsideTheListIsNothing() {
        val s = list()
        assertNull(s.categoryAt(-1)); assertNull(s.categoryAt(9))
        assertFalse(s.isHeading(9))
        assertEquals(-1, s.pageAt(9))
        assertEquals(-1, s.headingOf("flags"))
        assertEquals(-1, s.pagesOf("flags"))
        assertEquals(-1, s.rowOf("flags", 0))
        assertNull(EmojiSections<String>().categoryAt(0))
        assertNull(EmojiSections<String>().marked(0, atEnd = true))
    }

    @Test fun aCategoryIsFoundAtItsHeading() {
        val s = list()
        assertEquals(0, s.headingOf("recents"))
        assertEquals(2, s.headingOf("smileys"))
        assertEquals(6, s.headingOf("people"))
        assertEquals(3, s.pagesOf("smileys"))
        assertTrue("people" in s); assertFalse("flags" in s)
    }

    @Test fun aPageIsFoundInsideItsCategory() {
        val s = list()
        assertEquals(2, s.rowOf("smileys", -1))
        assertEquals(3, s.rowOf("smileys", 0))
        assertEquals(5, s.rowOf("smileys", 2))
        assertEquals(5, s.rowOf("smileys", 7))   // a page it no longer has: its last
        assertEquals(1, s.rowOf("recents", 0))
    }

    @Test fun addingTwiceChangesNothing() {
        val s = list()
        assertEquals(2, s.add("smileys", 9))
        assertEquals(9, s.count)
        assertEquals(9, s.add("flags", 1))
        assertEquals(11, s.count)
        assertEquals(listOf("recents", "smileys", "people", "flags"), s.categories())
    }

    @Test fun aCategoryWithNoPageIsStillAHeading() {
        val s = EmojiSections<String>()
        s.add("recents", 0); s.add("smileys", -3); s.add("people", 1)
        assertEquals(4, s.count)
        assertEquals("recents", s.categoryAt(0))
        assertEquals("smileys", s.categoryAt(1))
        assertEquals("people", s.categoryAt(2))
        assertEquals("people", s.categoryAt(3))
        assertEquals(0, s.rowOf("recents", 0))   // no page to go to: its heading
    }

    @Test fun theMarkedCategoryIsTheOneAtTheTop() {
        val s = list()
        assertEquals("recents", s.marked(1, atEnd = false))
        assertEquals("smileys", s.marked(5, atEnd = false))
        assertEquals("people", s.marked(6, atEnd = false))
    }

    @Test fun atTheVeryEndTheLastCategoryIsMarked() {
        assertEquals("people", list().marked(4, atEnd = true))
    }

    @Test fun clearedIsEmpty() {
        val s = list(); s.clear()
        assertEquals(0, s.count); assertEquals(0, s.size)
        assertEquals(0, s.add("smileys", 1))
    }
}
