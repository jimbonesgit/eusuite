package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.CabinetOps
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * 2026-11-23: a new note, given a title and no body yet, vanished when Jim
 * switched to another tab and back: the editor's dispose (a tab switch) ran the
 * "empty untitled note is deleted" step, and that step ignored the title.
 */
class UntitledNoteKeptTest {
    private fun store() = DesktopStore(Files.createTempDirectory("untitled").toFile(), "desk").also { it.load() }
    private fun alive(s: DesktopStore, uid: String) =
        s.rows(T.METRICS).any { it.optString("uid") == uid && it.isLive }

    @Test fun `a titled note with no body is never deleted as empty`() {
        val s = store()
        val m = CabinetOps.createLooseNote(s, null)
        val uid = m.optString("uid")
        Ops.appendStandingVersion(s, m, text = "", note = "# Plans for Paris")
        CabinetOps.finishUntitled(s, uid)                      // the real leave
        assertTrue("titled note kept", alive(s, uid))
    }

    @Test fun `naming on the way out never deletes, even a truly empty note`() {
        val s = store()
        val uid = CabinetOps.createLooseNote(s, null).optString("uid")
        CabinetOps.finishUntitled(s, uid, deleteEmpty = false) // a dispose (tab switch)
        assertTrue(alive(s, uid))
    }

    @Test fun `a truly empty untitled note still goes when really left`() {
        val s = store()
        val uid = CabinetOps.createLooseNote(s, null).optString("uid")
        CabinetOps.finishUntitled(s, uid)
        assertFalse(alive(s, uid))
    }
}
