package com.eumeter.app.domain.sync

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class BackgroundFormatTest {

    @Test
    fun `names round-trip and strangers are ignored`() {
        val n = BackgroundFormat.fileName(1_700_000_000_000L, "a1b2-c3d4", "jpg")
        assertEquals("background-1700000000000-a1b2-c3d4.jpg", n)
        assertTrue(BackgroundFormat.isBackgroundName(n))
        assertEquals(BackgroundFormat.Parsed(1_700_000_000_000L, "a1b2-c3d4", "jpg"), BackgroundFormat.parse(n))
        assertFalse(BackgroundFormat.isBackgroundName("background.jpg"))
        assertFalse(BackgroundFormat.isBackgroundName("data.json"))
        assertFalse(BackgroundFormat.isBackgroundName("background-abc-w.jpg"))
        assertFalse(BackgroundFormat.isBackgroundName("background-2000-w.jpg"))
    }

    @Test
    fun `the newest stamp rules, the writer breaks a tie`() {
        val older = BackgroundFormat.fileName(1_700_000_001_000L, "aaa", "png")
        val newer = BackgroundFormat.fileName(1_700_000_002_000L, "aaa", "jpg")
        val tie = BackgroundFormat.fileName(1_700_000_002_000L, "bbb", "jpg")
        assertEquals(tie, BackgroundFormat.newest(listOf(older, newer, tie, "data.json", "journal")))
        assertNull(BackgroundFormat.newest(listOf("data.json")))
    }

    @Test
    fun `a none file removes the picture`() {
        val picture = BackgroundFormat.fileName(1_700_000_001_000L, "aaa", "jpg")
        val none = BackgroundFormat.fileName(1_700_000_002_000L, "bbb", BackgroundFormat.NONE_EXT)
        assertTrue(BackgroundFormat.showsNothing(listOf(picture, none)))
        assertFalse(BackgroundFormat.showsNothing(listOf(picture)))
        assertTrue(BackgroundFormat.showsNothing(emptyList()))
    }

    @Test
    fun `writer ids are squeezed into the name's alphabet`() {
        assertEquals("abcd_1", BackgroundFormat.safeWriter("ab/cd_1 ?"))
        assertEquals("w", BackgroundFormat.safeWriter("!!!"))
        assertTrue(BackgroundFormat.isBackgroundName(BackgroundFormat.fileName(1_700_000_000_005L, "x y", "img")))
    }
}
