package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.RecentActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * The capture → acknowledgement path, end to end.
 *
 * The UI wiring itself cannot be unit-tested here (no Compose test harness in
 * this module), so this pins the half that carries the meaning: a capture
 * produces a row with a uid, and that uid is what the home strip needs to
 * show a line and offer Undo. If a capture ever stopped returning a usable
 * row, the strip would silently show nothing — which is exactly the "where is
 * it?" failure mode.
 */
class RecentStripWiringTest {

    @Test
    fun `every capture kind yields a row the strip can announce and undo`() {
        val folder = Files.createTempDirectory("recent-wiring").toFile()
        try {
            val store = DesktopStore(folder, "me", "this computer", 1L)
            store.load()
            val recent = RecentActions()

            val pulse = Ops.logPulse(store, 72, null, null)
            recent.add("Pulse 72", T.PULSES, pulse.optString("uid"), store)
            val hue = Ops.logHue(store, 0xFF3366CC.toInt(), null)
            recent.add("Colour", T.HUES, hue.optString("uid"), store)
            val note = Ops.addQuickNote(store, "a thought", null)
            recent.add("Quick note", T.NOTES, note.optString("uid"), store)

            assertEquals(
                "each capture must produce one announceable line",
                3, recent.entries.value.size,
            )
            assertTrue(
                "every line must carry a uid, or its Undo is dead",
                recent.entries.value.all { it.uid.isNotBlank() },
            )

            // And Undo must actually reach the row it names.
            recent.entries.value.forEach { recent.undo(it.id) }
            assertTrue(recent.entries.value.all { it.undone })
            assertEquals(0, store.rows(T.PULSES).count { it.isLive })
        } finally {
            folder.deleteRecursively()
        }
    }
}
