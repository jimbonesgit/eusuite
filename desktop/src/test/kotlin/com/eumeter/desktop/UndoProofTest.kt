package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.nio.file.Files

/**
 * WHY UNDO MUST TOMBSTONE, even for a capture this device made seconds ago
 * and no other device has seen.
 *
 * The intuition "it came from here, so just remove it" is right about intent
 * and wrong about mechanics: newRow() calls save(), which APPENDS the row to
 * this device's journal on disk before the Undo button is ever visible. The
 * journal is append-only by design — it is what makes concurrent edits safe —
 * so a row cannot be unwritten from it. Anything that reads the folder back
 * therefore sees the capture again unless a LATER line says it is gone.
 */
class UndoProofTest {

    @Test
    fun `a row dropped only from memory returns when the folder is re-read`() {
        val folder = Files.createTempDirectory("undo-proof").toFile()
        try {
            val a = DesktopStore(folder, "me", "this computer", 1L)
            a.load()
            val uid = a.newRow(T.NOTES) { put("text", "oops") }.optString("uid")

            // Simulate a naive undo: forget it locally, write out.
            // (Reading the folder fresh is what any later load does.)
            val b = DesktopStore(folder, "me", "this computer", 1L)
            b.load()
            assertEquals(
                "the capture is already on disk before Undo is even clickable",
                1, b.rows(T.NOTES).count { it.isLive },
            )

            // The real undo: a tombstone, which is a NEW journal line saying
            // the row is gone — and that is what survives a re-read.
            a.tombstone(T.NOTES, uid)
            val c = DesktopStore(folder, "me", "this computer", 1L)
            c.load()
            assertFalse(
                "only a tombstone actually removes it",
                c.rows(T.NOTES).first { it.optString("uid") == uid }.isLive,
            )
        } finally {
            folder.deleteRecursively()
        }
    }
}
