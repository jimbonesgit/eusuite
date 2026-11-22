package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plain rules behind the 2026-11-22 usability pass: send state's words, finding in a thread, delete's chip, a file's type. */
class UsabilityTest {
    // ── U8: how a message written here went ─────────────────────────────────
    @Test fun aSentMessageSaysNothingAndTheOthersSayWhatTheyAre() {
        assertNull(Sending.line(Sending.SENT, "WhatsApp"))
        assertEquals("Sending…", Sending.line(Sending.SENDING, "Signal"))
        assertEquals("Not sent", Sending.line(Sending.FAILED, "Text messages"))
        // a hand-off is never called sent
        assertEquals("Handed to WhatsApp", Sending.line(Sending.HANDED, "WhatsApp"))
    }

    @Test fun earlierRowsReadAsSent() { assertEquals(0, Sending.SENT) }      // the column's default: what every old bubble was drawn as

    // ── U24: finding inside a conversation ──────────────────────────────────
    private val thread = listOf("see you Tuesday", null, "Dinner on tuesday with Anna?", "ok", "anna says hi")   // newest first; null = a day line

    @Test fun everyWordInAnyOrderFindsTheMessage() {
        assertEquals(listOf(2), ThreadFind.matches(thread, "anna tuesday"))
        assertEquals(listOf(0, 2), ThreadFind.matches(thread, "TUESDAY"))
    }

    @Test fun withNoMessageHoldingEveryWordAnyWordWillDo() {
        // the inbox showed the newest message holding any of them: the thread opens on that same one
        assertEquals(listOf(0, 2, 4), ThreadFind.matches(thread, "anna tuesday zebra"))
        assertEquals(emptyList<Int>(), ThreadFind.matches(thread, "zebra"))
        assertEquals(emptyList<Int>(), ThreadFind.matches(thread, "   "))
    }

    @Test fun nextAndPreviousGoRound() {
        assertEquals(1, ThreadFind.step(0, 3, 1))
        assertEquals(0, ThreadFind.step(2, 3, 1))
        assertEquals(2, ThreadFind.step(0, 3, -1))
        assertEquals(-1, ThreadFind.step(0, 0, 1))
        assertEquals("2 of 3", ThreadFind.label(1, 3))
        assertEquals("None", ThreadFind.label(-1, 0))
    }

    @Test fun theWordsAreMarkedWhereTheyStand() {
        assertEquals(listOf(10 to 17, 23 to 27), ThreadFind.spans("Dinner on tuesday with Anna?", "tuesday anna"))
        assertEquals(listOf(0 to 2, 2 to 4), ThreadFind.spans("anan", "an"))
    }

    // ── U94: delete's chip ──────────────────────────────────────────────────
    @Test fun deleteNamesTheOneAndCountsTheMany() {
        assertEquals("Deleted “Anna”", Deleting.words(listOf("Anna")))
        assertEquals("Deleted 3 conversations", Deleting.words(listOf("a", "b", "c")))
    }

    // ── U17: a file handed to the conversation's app ────────────────────────
    @Test fun severalFilesShareTheNarrowestTypeTheyAgreeOn() {
        assertEquals("image/png", Pictures.commonType(listOf("image/png", "image/png")))
        assertEquals("image/*", Pictures.commonType(listOf("image/png", "image/jpeg")))
        assertEquals("*/*", Pictures.commonType(listOf("image/png", "application/pdf")))
        assertEquals("jpg", Pictures.extensionOf("image/jpeg"))
        assertEquals("png", Pictures.extensionOf("image/png"))
        assertEquals("jpg", Pictures.extensionOf("application/octet-stream"))
    }
}
