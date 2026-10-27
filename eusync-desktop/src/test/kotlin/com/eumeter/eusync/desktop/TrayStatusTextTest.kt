package com.eumeter.eusync.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

/** The tooltip and the menu line both come from here — one status. */
class TrayStatusTextTest {
    @Test
    fun `while carrying the live line is shown`() {
        assertEquals("carrying changes…", trayStatusText(TrayKind.SYNCING, "carrying changes…"))
        assertEquals("Syncing…", trayStatusText(TrayKind.SYNCING, ""))
    }

    @Test
    fun `an error names itself`() {
        assertEquals("Error — record FAILED — no network", trayStatusText(TrayKind.ERROR, "record FAILED — no network"))
        assertEquals("Error — sync failed", trayStatusText(TrayKind.ERROR, ""))
    }

    @Test
    fun `offline is neither syncing nor an error`() {
        assertEquals(OFFLINE_NOTE, trayStatusText(TrayKind.OFFLINE, ""))
        assertEquals("Offline — waiting for a connection", trayStatusText(TrayKind.OFFLINE, ""))
    }

    @Test
    fun `at rest the note stands`() {
        assertEquals("record carried", trayStatusText(TrayKind.IDLE, "record carried"))
        assertEquals("Idle", trayStatusText(TrayKind.IDLE, ""))
    }
}
