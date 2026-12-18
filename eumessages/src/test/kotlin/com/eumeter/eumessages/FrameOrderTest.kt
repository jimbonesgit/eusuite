package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Test

/** Each app as itself: a tile keeps its place; a new app comes at the end in the order its messages came; never A–Z. */
class FrameOrderTest {
    @Test fun tilesKeepTheirPlaceAndNewOnesComeAtTheEnd() {
        val (first, kept) = FrameOrder.order(listOf("wa" to 900L, "sig" to 500L, "tg" to 100L), emptyList())
        assertEquals(listOf("tg", "sig", "wa"), first)
        // a newer message moves nothing; a new app joins at the end
        val (next, kept2) = FrameOrder.order(listOf("tg" to 9_999L, "wa" to 900L, "sig" to 500L, "disc" to 10L), kept)
        assertEquals(listOf("tg", "sig", "wa", "disc"), next)
        // an app switched off steps out, and comes back to its own place
        assertEquals(listOf("tg", "wa", "disc"), FrameOrder.order(listOf("tg" to 1L, "wa" to 1L, "disc" to 1L), kept2).first)
        assertEquals(listOf("tg", "sig", "wa", "disc"), FrameOrder.order(listOf("disc" to 1L, "sig" to 1L, "wa" to 1L, "tg" to 1L), kept2).first)
        assertEquals(kept2, FrameOrder.read(FrameOrder.write(kept2)))
    }
}
