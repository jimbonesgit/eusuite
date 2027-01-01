package com.eumeter.eusync.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * THE SEAM BETWEEN THE TWO DESKTOP APPS.
 *
 * eusync's single-instance socket used to mean exactly one thing — "raise
 * the window" — and now carries commands, so eumeter's sync button can ask
 * for a carry without stealing focus.
 *
 * The compatibility rule is pinned here: a bare connect must still mean
 * SHOW_WINDOW. Every caller written before commands existed sends that,
 * eumeter's "Open eusync" among them. Until 2026-12-26 so did any word not
 * known here; a window is not the answer to not understanding (Jim: eusync
 * works best "when you dont even need to notice it").
 */
class InstanceCommandTest {

    @Test
    fun `a bare connect still raises the window`() {
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand(null))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("show"))
    }

    @Test
    fun `a blank or unknown word does nothing`() {
        assertEquals(InstanceCommand.LOOK_RECORD, parseInstanceCommand("look-record"))
        for (w in listOf("", "   ", "sync", "please-sync", "{}")) assertEquals(InstanceCommand.NOTHING, parseInstanceCommand(w))
    }

    @Test
    fun `the two sync speeds are recognised`() {
        assertEquals(InstanceCommand.SYNC_QUICK, parseInstanceCommand("sync-quick"))
        assertEquals(InstanceCommand.SYNC_FULL, parseInstanceCommand("sync-full"))
    }

    /** The sender writes a trailing newline; a reader may hand it back with
     *  surrounding whitespace depending on how the line was framed. */
    @Test
    fun `surrounding whitespace does not change the command`() {
        assertEquals(InstanceCommand.SYNC_QUICK, parseInstanceCommand("  sync-quick  "))
        assertEquals(InstanceCommand.SYNC_FULL, parseInstanceCommand("sync-full\t"))
    }

    /** Commands are exact: a near-miss must not be guessed into a sync,
     *  because the full check is expensive and the quick one writes. */
    @Test
    fun `case and near-misses are not guessed at`() {
        assertEquals(InstanceCommand.NOTHING, parseInstanceCommand("SYNC-QUICK"))
        assertEquals(InstanceCommand.NOTHING, parseInstanceCommand("sync_quick"))
        assertEquals(InstanceCommand.NOTHING, parseInstanceCommand("sync-quickly"))
    }
}
