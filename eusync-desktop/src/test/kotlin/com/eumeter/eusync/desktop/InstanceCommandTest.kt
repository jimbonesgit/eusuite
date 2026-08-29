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
 * The compatibility rule is the important one and is pinned here: anything
 * that is not a known command must still mean SHOW_WINDOW. A second launch
 * sends a bare connect, and so does every caller written before commands
 * existed; if that ever became an error or a silent no-op, launching eusync
 * twice would stop raising its window with nothing to explain why.
 */
class InstanceCommandTest {

    @Test
    fun `a bare connect still raises the window`() {
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand(null))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand(""))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("   "))
    }

    @Test
    fun `an unknown command raises the window rather than failing`() {
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("sync"))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("please-sync"))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("{}"))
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
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("SYNC-QUICK"))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("sync_quick"))
        assertEquals(InstanceCommand.SHOW_WINDOW, parseInstanceCommand("sync-quickly"))
    }
}
