package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EditorFlush
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.MainScaffold
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.awt.event.InputEvent.CTRL_DOWN_MASK
import java.awt.event.InputEvent.SHIFT_DOWN_MASK
import java.awt.event.KeyEvent.VK_BACK_SPACE
import java.awt.event.KeyEvent.VK_DELETE
import java.awt.event.KeyEvent.VK_END
import java.awt.event.KeyEvent.VK_HOME
import java.awt.event.KeyEvent.VK_LEFT
import java.awt.event.KeyEvent.VK_UP
import java.awt.event.KeyEvent.VK_Z
import java.nio.file.Files
import kotlin.random.Random

/**
 * AN EDIT IS NEVER LOST TO A TAB SWITCH (Jim, 2026-11-28: "if i make changes on a tab of standing note eumeter, jump
 * tab without doing ctrl s and go back, its gone?? … like a deletion was, multiple times over").
 *
 * The REAL scaffold and the REAL editor, driven by real key events: typing, deleting, deleting a selection, undo, on
 * one page or several; then the workspace tab is switched (at once, 50 ms or 300 ms after the edit, or after the
 * autosave), maybe to a tab holding the same note, maybe while a reload of the record arrives, and switched back.
 * After every return the editor must show exactly what it showed when it was left, and the record's newest version
 * must hold it too. Also across closing the tab and across a restart.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class NoteEditTabSwitchHarnessTest {

    private class H(val s: DesktopStore, val uid: String, val otherUid: String) {
        lateinit var scene: ImageComposeScene
        val t0 = System.nanoTime()
        fun open() {
            scene = ImageComposeScene(width = 1200, height = 900, density = Density(1f)) {
                EumeterTheme { MainScaffold(s, onRelink = {}) }
            }
        }
        fun settle(ms: Long) {
            val end = System.currentTimeMillis() + ms
            do { scene.render(System.nanoTime() - t0).close(); Thread.sleep(4) } while (System.currentTimeMillis() < end)
        }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
            .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        private fun send(id: Int, code: Int, ch: Char, mods: Int = 0) = scene.sendKeyEvent(
            androidx.compose.ui.input.key.KeyEvent(
                toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, System.currentTimeMillis(), mods, code, ch))!!,
            ),
        )
        fun type(text: String) {
            for (ch in text) {
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                send(java.awt.event.KeyEvent.KEY_PRESSED, code, ch)
                send(java.awt.event.KeyEvent.KEY_TYPED, 0, ch)
                send(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)
                scene.render(System.nanoTime() - t0).close()
            }
        }
        fun press(code: Int, mods: Int = 0) {
            send(java.awt.event.KeyEvent.KEY_PRESSED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED, mods)
            send(java.awt.event.KeyEvent.KEY_RELEASED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED, mods)
            scene.render(System.nanoTime() - t0).close()
        }
        fun click(x: Float, y: Float) {
            val at = Offset(x, y)
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.sendPointerEvent(PointerEventType.Press, at, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true), button = androidx.compose.ui.input.pointer.PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, at, button = androidx.compose.ui.input.pointer.PointerButton.Primary)
            scene.render(System.nanoTime() - t0).close()
        }
        fun ctrl(k: Key) { Hotkeys.handler?.invoke(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = true)) }
        fun shown(): String? = EditorFlush.shown(uid)
        fun head(): String = s.entriesOf(uid).filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
            .maxByOrNull { it.optLong("timestamp") }?.optString("valueText").orEmpty()
        fun shot(name: String) {
            val img = scene.render(System.nanoTime() - t0)
            java.io.File("build/noteswitch").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData()!!.bytes)
            img.close()
        }
    }

    private fun seeded(paged: Boolean, sameNoteInOtherTab: Boolean): H {
        val dir = Files.createTempDirectory("noteswitch").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        val note = Ops.createMetric(s, "Paged note", "NOTE")
        Ops.appendStandingVersion(
            s, note,
            if (paged) listOf("Alpha", "Beta").joinToString("\n") { p -> "## $p\n" + (1..6).joinToString("\n") { "$p line $it of the page." } }
            else (1..8).joinToString("\n") { "Line $it of a plain note." },
        )
        val other = Ops.createMetric(s, "Other note", "NOTE")
        Ops.appendStandingVersion(s, other, "The other note.")
        val first = JSONObject().put("tab", "STANDING").put("note", note.optString("uid")).put("active", true)
        val second = JSONObject().put("tab", "STANDING").put("note", if (sameNoteInOtherTab) note.optString("uid") else other.optString("uid"))
        Prefs.setWorkspacesJson(JSONArray().put(first).put(second).toString())
        return H(s, note.optString("uid"), other.optString("uid")).also { it.open() }
    }

    /** A foreign writer's change to ANOTHER note lands in the folder and the record reloads (a sync arriving). */
    private fun foreignReload(h: H, n: Int) {
        val journal = java.io.File(h.s.folder, com.eumeter.app.domain.sync.Journal.DIR_NAME).apply { mkdirs() }.resolve("phone-1.jsonl")
        if (!journal.exists()) journal.writeText(com.eumeter.app.domain.sync.Journal.headerLine("phone-1") + "\n")
        val other = h.s.row(com.eumeter.desktop.model.T.METRICS, h.otherUid) ?: return
        val row = JSONObject().put("uid", "phone-row-$n").put("writerId", "phone-1")
            .put("updatedAt", com.eumeter.app.domain.sync.SyncStamp.now()).put("timestamp", 1_000L + n)
            .put("metricId", other.optLong("id")).put("metricUid", h.otherUid).put("valueText", "The other note, $n.")
            .put("isSummary", false).put("isReset", false).put("isBackfill", false)
        journal.appendText(com.eumeter.app.domain.sync.Journal.line(com.eumeter.desktop.model.T.ENTRIES, row) + "\n")
        h.s.load()
    }

    /** One random edit through the keyboard, as a person makes it. */
    private fun edit(h: H, r: Random) {
        when (r.nextInt(8)) {
            0, 1 -> h.type(listOf(" word", "new", "x", " typed here", "Ü", "\n- item").random(r))
            2 -> repeat(1 + r.nextInt(4)) { h.press(VK_BACK_SPACE) }
            3 -> h.press(VK_DELETE)
            4 -> { repeat(1 + r.nextInt(12)) { h.press(VK_LEFT, SHIFT_DOWN_MASK) }; h.press(VK_BACK_SPACE) }
            5 -> { h.press(VK_UP, SHIFT_DOWN_MASK); h.press(VK_DELETE) }
            6 -> h.press(VK_Z, CTRL_DOWN_MASK)
            7 -> h.press(if (r.nextBoolean()) VK_HOME else VK_END, if (r.nextBoolean()) CTRL_DOWN_MASK else 0)
        }
    }

    private fun sequences(paged: Boolean, sameNote: Boolean, reload: Boolean, seed: Int, rounds: Int) {
        val h = seeded(paged, sameNote)
        val r = Random(seed)
        val failures = mutableListOf<String>()
        try {
            h.settle(2_000)
            h.shot("open-$paged-$sameNote-$reload-$seed")
            for (round in 0 until rounds) {
                // into the writing (a click puts the caret somewhere in the text, as a person does)
                if (paged && r.nextInt(4) == 0) { h.click(if (r.nextBoolean()) 180f else 270f, 169f); h.settle(120) }
                h.click(300f + r.nextInt(500), 260f + r.nextInt(140)); h.settle(30)
                val before = h.shown()
                repeat(1 + r.nextInt(4)) { edit(h, r) }
                val wait = listOf(0L, 0L, 50L, 300L, 2_600L).random(r)
                if (wait > 0) h.settle(wait)
                val left = h.shown() ?: error("no editor open (round $round)")
                h.ctrl(Key.Tab)
                if (reload && r.nextBoolean()) foreignReload(h, round)
                h.settle(listOf(16L, 200L, 600L).random(r))
                val storedAway = h.head()
                h.ctrl(Key.Tab)
                if (reload && r.nextBoolean()) foreignReload(h, 1000 + round)
                h.settle(listOf(30L, 400L, 900L).random(r))
                val back = h.shown()
                val stored = h.head()
                if (back != left || stored != left || storedAway != left) {
                    h.shot("lost-$paged-$sameNote-$reload-$seed-$round")
                    failures += "round $round (wait $wait ms, edited=${before != left}):\n  left  =${left.q()}\n  back  =${back?.q()}\n  stored=${stored.q()}\n  storedWhileAway=${storedAway.q()}"
                    if (failures.size >= 3) break
                }
            }
        } finally { h.scene.close() }
        assertEquals("edits lost on a tab switch:\n" + failures.joinToString("\n"), 0, failures.size)
    }

    private fun String.q() = "\"" + replace("\n", "⏎") + "\""

    @Test fun `plain note - edit then switch tab and back keeps every edit`() = sequences(paged = false, sameNote = false, reload = false, seed = 1, rounds = 25)
    @Test fun `paged note - edit then switch tab and back keeps every edit`() = sequences(paged = true, sameNote = false, reload = false, seed = 2, rounds = 25)
    @Test fun `same note in the other tab - edits kept both ways`() = sequences(paged = true, sameNote = true, reload = false, seed = 3, rounds = 25)
    @Test fun `a reload arriving while switching keeps every edit`() = sequences(paged = true, sameNote = false, reload = true, seed = 4, rounds = 25)

    /** One edit, one switch away and back: what was shown when leaving is what is shown on return. */
    private fun oneSwitch(paged: Boolean, edit: H.() -> Unit): Pair<String, String?> {
        val h = seeded(paged, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            h.click(400f, 300f); h.settle(30)
            val before = h.shown()
            h.edit()
            val left = h.shown()!!
            assertNotEquals("the edit reached the editor (the control)", before, left)
            h.ctrl(Key.Tab); h.settle(300)
            h.ctrl(Key.Tab); h.settle(900)
            return left to h.shown()
        } finally { h.scene.close() }
    }

    /** DELETING EVERYTHING is an edit like any other: still there on the return — not the old text put back behind
     *  the person's back. (A select-all-and-delete is now also saved by the leave; see the EMPTIED ON PURPOSE tests.) */
    @Test fun `select all and delete survives a tab switch`() {
        val (left, back) = oneSwitch(paged = false) { press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); press(VK_BACK_SPACE) }
        assertEquals("", left)
        assertEquals(left, back)
    }

    /** Backspace and Delete, one character at a time, until nothing is left (wherever the caret stands): a run of
     *  single deletions, never "on purpose". */
    private fun H.backspaceToEmpty() {
        repeat(shown()!!.length + 2) { press(VK_BACK_SPACE); press(VK_DELETE) }
    }

    private fun versions(h: H): List<String> = h.s.entriesOf(h.uid)
        .filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }
        .sortedBy { it.optLong("timestamp") }.map { it.optString("valueText") }

    /** A new line (or a space) at the end of a page is kept, on that page or another. */
    @Test fun `a new line at the end of a page survives a tab switch`() {
        val (left, back) = oneSwitch(paged = true) { press(VK_END, CTRL_DOWN_MASK); type("\n") }
        assertEquals(left, back)
    }

    /** A space left at the end of one page, then the other page opened: both pages come back as they were. */
    @Test fun `a space at the end of another page survives a tab switch`() {
        val (left, back) = oneSwitch(paged = true) {
            click(180f, 169f); settle(200); click(400f, 300f); settle(30)
            press(VK_END, CTRL_DOWN_MASK); type(" ")
            click(270f, 169f); settle(200)
        }
        assertEquals(left, back)
    }

    /** Emptied by a run of Backspace (not on purpose), left, come back to, and left again: still empty, still
     *  unsaved — and Ctrl+S then saves it. */
    @Test fun `an emptied note stays empty across two switches and saves by hand`() {
        val h = seeded(paged = false, sameNoteInOtherTab = true)
        try {
            h.settle(2_000)
            h.click(400f, 300f); h.settle(30)
            h.backspaceToEmpty(); h.settle(50)
            assertEquals("", h.shown())
            repeat(2) {
                h.ctrl(Key.Tab); h.settle(400)
                assertNotEquals("the other tab on the same note shows the record, not this tab's unsaved edit", "", h.shown())
                h.ctrl(Key.Tab); h.settle(900)
                assertEquals("", h.shown())
            }
            h.click(400f, 300f); h.settle(30); h.press(java.awt.event.KeyEvent.VK_S, CTRL_DOWN_MASK); h.settle(300)
            assertEquals("", h.head())
        } finally { h.scene.close() }
    }

    // ── EMPTIED ON PURPOSE (Jim, 2026-11-29: "if its clearly selected all deleted intentionally then can") ──
    // A select-all followed by Delete, Backspace or Cut, in one step, is saved by the autosave and the leave-save like
    // any edit: a new version, undoable, the history keeps the old text. Every other way to empty keeps never-blank.

    private fun emptiedOnPurpose(empty: H.() -> Unit, leave: H.() -> Unit) {
        val h = seeded(paged = false, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            val old = h.head()
            h.click(400f, 300f); h.settle(30)
            h.empty()
            assertEquals("the emptying reached the editor (the control)", "", h.shown())
            h.leave()
            assertEquals("the person's select-all-and-delete is saved", "", h.head())
            assertEquals("the old text stays in the history", old, versions(h).dropLast(1).last())
            assertEquals("", h.shown())
        } finally { h.scene.close() }
    }

    @Test fun `select all then Backspace is saved by the autosave`() =
        emptiedOnPurpose({ press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); press(VK_BACK_SPACE) }) { settle(2_600) }

    @Test fun `select all then Delete is saved by the leave on a tab switch`() =
        emptiedOnPurpose({ press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); press(VK_DELETE) }) {
            ctrl(Key.Tab); settle(300); ctrl(Key.Tab); settle(900)
        }

    @Test fun `select all then Cut is saved by the autosave`() =
        emptiedOnPurpose({ press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); press(java.awt.event.KeyEvent.VK_X, CTRL_DOWN_MASK) }) { settle(2_600) }

    @Test fun `select all then Delete is saved when the window closes`() =
        emptiedOnPurpose({ press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); press(VK_DELETE) }) { EditorFlush.all() }

    /** The saved emptying is undoable: Ctrl+Z puts the words back, and they are saved again. */
    @Test fun `a saved select-all-and-delete is undone by Ctrl+Z`() {
        val h = seeded(paged = false, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            val old = h.head()
            h.click(400f, 300f); h.settle(30)
            h.press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); h.press(VK_BACK_SPACE); h.settle(2_600)
            assertEquals("", h.head())
            h.press(VK_Z, CTRL_DOWN_MASK); h.settle(2_600)
            assertEquals(old, h.shown())
            assertEquals(old, h.head())
        } finally { h.scene.close() }
    }

    /** NOT on purpose: a run of Backspace, the autosave's wait, a tab switch, the window's close — the record keeps
     *  its text (and the editor its emptiness, unsaved, for Ctrl+S). */
    @Test fun `a run of Backspace to empty is never saved by itself`() {
        val h = seeded(paged = false, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            val old = h.head()
            h.click(400f, 300f); h.settle(30)
            h.backspaceToEmpty()
            assertEquals("", h.shown())
            h.settle(2_600)
            h.ctrl(Key.Tab); h.settle(300); h.ctrl(Key.Tab); h.settle(900)
            EditorFlush.all()
            assertEquals(old, h.head())
            assertEquals("", h.shown())
        } finally { h.scene.close() }
    }

    /** On purpose, then a letter typed and rubbed out: the last step was a Backspace, so it is not on purpose any more. */
    @Test fun `select all and delete then type and rub out is not on purpose`() {
        val h = seeded(paged = false, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            val old = h.head()
            h.click(400f, 300f); h.settle(30)
            h.press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); h.press(VK_DELETE)
            h.type("x"); h.press(VK_BACK_SPACE)
            assertEquals("", h.shown())
            h.settle(2_600)
            h.ctrl(Key.Tab); h.settle(300); h.ctrl(Key.Tab); h.settle(900)
            assertEquals(old, h.head())
        } finally { h.scene.close() }
    }

    /** A select-all that leaves the field and an empty editor restored on another note (2026-09-15's wipe): the
     *  restore is not the person's act, so the other note is never blanked. */
    @Test fun `an emptying on one note never lets another note be blanked`() {
        val h = seeded(paged = false, sameNoteInOtherTab = false)
        try {
            h.settle(2_000)
            val otherBefore = h.s.entriesOf(h.otherUid).maxByOrNull { it.optLong("timestamp") }?.optString("valueText")
            h.click(400f, 300f); h.settle(30)
            h.press(java.awt.event.KeyEvent.VK_A, CTRL_DOWN_MASK); h.press(VK_BACK_SPACE)
            h.ctrl(Key.Tab); h.settle(2_600); h.ctrl(Key.Tab); h.settle(900)
            EditorFlush.all()
            assertEquals(otherBefore, h.s.entriesOf(h.otherUid).maxByOrNull { it.optLong("timestamp") }?.optString("valueText"))
        } finally { h.scene.close() }
    }

    /** Closing the note's tab and a restart: what was typed is what comes back. */
    @Test fun `edit kept across closing the tab and a restart`() {
        val h = seeded(paged = true, sameNoteInOtherTab = false)
        val left: String
        try {
            h.settle(2_000)
            h.click(400f, 300f); h.settle(30)
            h.type(" before restart"); h.press(VK_BACK_SPACE); h.press(VK_BACK_SPACE)
            left = h.shown()!!
            assertNotEquals("the typing reached the editor (the control)", h.head(), left)
        } finally { h.scene.close() }   // the window goes without a dispose promise: Main's flush, as on close
        EditorFlush.all()
        assertEquals(left, h.head())
        h.open()
        try {
            h.settle(2_000)
            assertEquals(left, h.shown())
            h.click(400f, 300f); h.settle(30)
            h.type(" then closed")
            val typed = h.shown()!!
            h.ctrl(Key.W); h.settle(500)
            assertEquals(typed, h.head())
        } finally { h.scene.close() }
    }
}
