package com.eumeter.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A panel just made asks home to show it — once, and only while the ask is new. */
class RevealAskTest {
    @Test fun `an ask is held until home has shown it`() {
        val store = ActiveRoomStore()
        store.askReveal(7L, now = 1_000L)
        assertEquals(7L, store.revealPanelId.value)
        assertTrue(store.revealIsFresh(now = 1_300L))
        store.revealDone(7L)
        assertNull(store.revealPanelId.value)
    }

    @Test fun `a newer ask is not cleared by the older one finishing`() {
        val store = ActiveRoomStore()
        store.askReveal(7L, now = 1_000L)
        store.askReveal(8L, now = 1_100L)
        store.revealDone(7L)
        assertEquals(8L, store.revealPanelId.value)
    }

    @Test fun `an old ask no longer moves the page`() {
        val store = ActiveRoomStore()
        store.askReveal(7L, now = 1_000L)
        assertFalse(store.revealIsFresh(now = 1_000L + ActiveRoomStore.REVEAL_FRESH_MS + 1))
    }

    @Test fun `nothing asked is not fresh`() {
        assertFalse(ActiveRoomStore().revealIsFresh(now = 1_000_000L))
    }
}
