package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EditorFlush
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MainScaffold
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

/**
 * A SUBMITTED NOTE STANDS CLEARED (Jim, 2026-12-17: after a submit "it just kinda shows like saved whole note is
 * there"). A note with no period of its own was read back into the editor by its newest version, though the submit's
 * boundary had closed it. The real editor: open on a note, the submit's rows written, the editor must be empty and
 * stay empty, and leaving it must write nothing back.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class NoteSubmitHarnessTest {
    private fun <T> ui(step: () -> T): T {
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(step) }
        return out!!.getOrThrow()
    }

    @Test fun `the editor is empty after a submit, and stays so`() {
        val s = DesktopStore(Files.createTempDirectory("notesubmit").toFile(), writerId = "desk-1", deviceName = "desk").also { it.load() }
        val note = Ops.createMetric(s, "Daily", "NOTE")
        val uid = note.optString("uid")
        Ops.appendStandingVersion(s, note, "what was written")
        Thread.sleep(5)
        Prefs.setWorkspacesJson(JSONArray().put(JSONObject().put("tab", "STANDING").put("note", uid).put("active", true)).toString())
        val t0 = System.nanoTime()
        val scene = ui { ImageComposeScene(width = 1200, height = 900, density = Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}) } } }
        fun settle(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { ui { scene.render(System.nanoTime() - t0).close() }; Thread.sleep(8) }
        }
        fun rows() = s.entriesOf(uid).count { !it.optBoolean("isReset") }
        val after: Int
        try {
            settle(1_500)
            assertEquals("the control: the note is open", "what was written", EditorFlush.shown(uid))
            ui { Ops.submitStandingNote(s, s.rows(com.eumeter.desktop.model.T.METRICS).first { it.optString("uid") == uid }, "what was written") }
            after = rows()
            settle(3_000)
            assertEquals("cleared", "", EditorFlush.shown(uid))
        } finally { ui { scene.close() } }
        assertEquals("nothing written back", after, rows())
    }
}
