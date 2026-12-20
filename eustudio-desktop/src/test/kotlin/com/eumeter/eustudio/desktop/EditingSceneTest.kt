package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eustudio.Clip
import com.eumeter.eustudio.DelayEffect
import com.eumeter.eustudio.Effect
import com.eumeter.eustudio.LimiterEffect
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.Wav
import com.eumeter.look.EuFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.io.File
import java.nio.file.Files

/**
 * The real screens, off screen (no window, no sound card, no dialog of the
 * system's), driven by real pointer and key events: a click choosing a note,
 * a double click removing it, a line of notes drawn, choosing several notes,
 * moving them together, copy, cut, paste, Delete, undo and redo, velocity in
 * the lane under the grid, deleting a pattern and an instrument (asked first,
 * Undo offered), listening back to a take, export. Each step is checked in
 * the project and in its files.
 */
class EditingSceneTest {
    private val shots = System.getenv("EUSTUDIO_SHOTS")?.let { File(it).apply { mkdirs() } }
    private val w = 1240
    private val h = 820

    private class Rig(val s: Studio, val scene: ImageComposeScene, val dir: File, private val shots: File?) {
        var t = 0L
        fun pump(n: Int = 6) { repeat(n) { scene.render(t * 1_000_000); Thread.sleep(8); t += 16 } }
        fun shot(name: String) {
            pump(4)
            val img = scene.render(t * 1_000_000)
            shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        }
        /** Found by its words, as a person finds it. */
        private val walk = com.eumeter.eustudio.Walk(scene, false, 1240, 820)
        fun <T> walked(what: com.eumeter.eustudio.Walk.() -> T): T { walk.t = t; return walk.what().also { t = walk.t } }
        fun press(text: String, nth: Int = 0) = walked { press(text, nth) }
        fun where(text: String, nth: Int = 0) = walked { where(text, nth) }
        private fun mods(shift: Boolean, ctrl: Boolean, alt: Boolean = false) = PointerKeyboardModifiers(isCtrlPressed = ctrl, isShiftPressed = shift, isAltPressed = alt)
        /** Longer than two clicks may be apart and still be a double click. */
        fun pause() { Thread.sleep(500) }
        fun click(x: Float, y: Float, shift: Boolean = false, ctrl: Boolean = false, right: Boolean = false) {
            val m = mods(shift, ctrl)
            val held = if (right) PointerButtons(isSecondaryPressed = true) else PointerButtons(isPrimaryPressed = true)
            val which = if (right) PointerButton.Secondary else PointerButton.Primary
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m, buttons = held, button = which)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m, buttons = PointerButtons(), button = which)
            pump()
        }
        fun drag(from: Offset, to: Offset, shift: Boolean = false, ctrl: Boolean = false, steps: Int = 12, alt: Boolean = false) {
            val m = mods(shift, ctrl, alt)
            scene.sendPointerEvent(PointerEventType.Move, from, type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Press, from, type = PointerType.Mouse, keyboardModifiers = m)
            for (k in 1..steps) scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k.toFloat() / steps), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Release, to, type = PointerType.Mouse, keyboardModifiers = m)
            pump()
        }
        /** One press held through every one of [points] in turn, let go at the last. */
        fun path(points: List<Offset>, alt: Boolean = false, per: Int = 8) {
            val m = mods(false, false, alt)
            scene.sendPointerEvent(PointerEventType.Move, points[0], type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Press, points[0], type = PointerType.Mouse, keyboardModifiers = m)
            for (i in 1 until points.size) for (k in 1..per)
                scene.sendPointerEvent(PointerEventType.Move, points[i - 1] + (points[i] - points[i - 1]) * (k.toFloat() / per), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Release, points.last(), type = PointerType.Mouse, keyboardModifiers = m)
            pump()
        }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        /** A key pressed and let go, as the window would hand it over. */
        fun key(code: Int, ctrl: Boolean = false, shift: Boolean = false) {
            val m = (if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or (if (shift) InputEvent.SHIFT_DOWN_MASK else 0)
            for (id in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED))
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, KeyEvent(comp, id, t, m, code, KeyEvent.CHAR_UNDEFINED))!!))
            pump()
        }
        fun starts() = s.pattern!!.notes.map { it.start }
        fun pitches() = s.pattern!!.notes.map { it.pitch }
        fun onDisk() = ProjectFiles.read(dir).project!!
        fun close() { scene.close(); dir.parentFile.deleteRecursively() }
    }

    private fun rig(): Rig {
        val dir = File(Files.createTempDirectory("eustudio-edit").toFile(), "first-idea")
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
        val scene = ImageComposeScene(w, h, Density(1f)) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(s) } }
        }
        val r = Rig(s, scene, dir, shots)
        r.pump(20)
        s.create(dir, "First idea")
        r.pump(30)
        return r
    }

    // where things are in a 1240 × 820 window: the grid's canvas begins right of the row names, a beat of the
    // starting 4-beat pattern is 292 px wide, the velocity lane is the strip above the foot of the Notes tab
    private val gx = 64f
    private val gy = 430f
    private val beat = 292f
    private val laneTop = 737f
    private val laneBottom = 783f
    /** The draw tool's button in the pattern's row. */
    private fun Rig.pencil() = press(if (s.drawTool) "Drawing a line of notes" else "Draw a line of notes")

    /** A stroke that goes a beat along, then two rows down, [beats] times over: from the middle of one beat to the middle of the next. */
    private fun stairs(x: Float, y: Float, beats: Int = 3): List<Offset> {
        val out = arrayListOf(Offset(x, y))
        for (k in 1..beats) { out += Offset(x + k * beat, y + (k - 1) * 32f); out += Offset(x + k * beat, y + k * 32f) }
        return out
    }

    /** Three notes, one beat each, at beats 0, 1 and 2, on three different rows. */
    private fun three(r: Rig) {
        r.click(gx + 40f, gy + 60f); r.click(gx + 40f + beat, gy + 110f); r.click(gx + 40f + 2 * beat, gy + 160f)
        assertEquals(listOf(0.0, 1.0, 2.0), r.starts())
        // each was heard as it was written; the sound card's part is played here, so that what follows starts from silence
        val b = FloatArray(8192); repeat(20) { r.s.engine.render(b, 4096) }
    }

    @Test fun choosingMovingCopyingAndUndoingNotes() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            val first = r.pitches()

            // CHOOSING: Shift+click takes a note and does not remove it; Ctrl+click adds another, and again drops it
            r.click(gx + 40f, gy + 60f, shift = true)
            assertEquals(3, s.pattern!!.notes.size)
            assertEquals(listOf(0.0), s.chosen.map { it.start })
            r.click(gx + 40f + beat, gy + 110f, ctrl = true)
            assertEquals(2, s.chosen.size)
            r.click(gx + 40f + beat, gy + 110f, ctrl = true)
            assertEquals(listOf(0.0), s.chosen.map { it.start })
            r.shot("e1-one-chosen")
            // Escape chooses none
            r.key(KeyEvent.VK_ESCAPE)
            assertTrue(s.chosen.isEmpty())

            // A BAND drawn with Shift from an empty place takes what it touches, and writes no note
            r.drag(Offset(gx + 20f, gy + 30f), Offset(gx + 40f + beat + 30f, gy + 125f), shift = true)
            assertEquals(3, s.pattern!!.notes.size)
            assertEquals(listOf(0.0, 1.0), s.chosen.map { it.start }.sorted())
            // a second band with Ctrl adds to what is chosen
            r.drag(Offset(gx + 2 * beat + 10f, gy + 140f), Offset(gx + 2 * beat + 120f, gy + 175f), ctrl = true)
            assertEquals(3, s.chosen.size)
            r.shot("e2-three-chosen")

            // MOVING TOGETHER: one of the chosen notes dragged a beat later and two rows down takes the others along
            r.drag(Offset(gx + 40f, gy + 60f), Offset(gx + 40f + beat, gy + 60f + 32f))
            assertEquals(listOf(1.0, 2.0, 3.0), r.starts())
            assertEquals(first.map { it - 2 }, r.pitches())
            assertEquals(3, s.chosen.size)
            assertEquals(s.pattern, r.onDisk().patterns.getValue(s.patternId!!))
            // pushed far past the end, the group stops whole: the last note on the pattern's last step
            r.drag(Offset(gx + 40f + beat, gy + 92f), Offset(gx + 40f + 3.6f * beat, gy + 92f))
            assertEquals(listOf(1.75, 2.75, 3.75), r.starts())

            // UNDO AND REDO by the keys: two steps back, two forward, one back
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf(1.0, 2.0, 3.0), r.starts())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0), r.starts())
            assertEquals(first, r.pitches())
            assertTrue(s.canRedo)
            r.key(KeyEvent.VK_Z, ctrl = true, shift = true)
            assertEquals(listOf(1.0, 2.0, 3.0), r.starts())
            assertEquals("Redone", s.line)
            r.key(KeyEvent.VK_Y, ctrl = true)
            assertEquals(listOf(1.75, 2.75, 3.75), r.starts())
            assertFalse(s.canRedo)
            assertEquals(listOf(1.75, 2.75, 3.75), r.onDisk().patterns.getValue(s.patternId!!).notes.map { it.start })
            r.key(KeyEvent.VK_Z, ctrl = true); r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0), r.starts())
            // a new act ends what could be redone
            assertTrue(s.canRedo)

            // COPY AND PASTE: all three (Ctrl+A, Ctrl+C), pasted after themselves; in four beats only the first fits, and that is said
            r.key(KeyEvent.VK_A, ctrl = true)
            assertEquals(3, s.chosen.size)
            r.key(KeyEvent.VK_C, ctrl = true)
            assertEquals("3 notes copied", s.line)
            r.key(KeyEvent.VK_V, ctrl = true)
            assertFalse(s.canRedo)
            assertEquals(listOf(0.0, 1.0, 2.0, 3.0), r.starts())
            assertTrue(s.line, s.line.startsWith("1 note pasted") && s.line.contains("2 did not fit"))
            r.key(KeyEvent.VK_Z, ctrl = true)
            // in a pattern of two bars the phrase repeats in time, the pasted notes are the chosen ones, and a second paste follows the first
            s.setPattern(s.pattern!!.copy(length = 8.0)); r.pump()
            r.key(KeyEvent.VK_A, ctrl = true); r.key(KeyEvent.VK_C, ctrl = true); r.key(KeyEvent.VK_V, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0), r.starts())
            assertEquals(first + first, r.pitches())
            assertEquals(listOf(3.0, 4.0, 5.0), s.chosen.map { it.start }.sorted())
            r.key(KeyEvent.VK_V, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0), r.starts())
            assertEquals(8, r.onDisk().patterns.getValue(s.patternId!!).notes.size)
            r.shot("e3-pasted")

            // CUT takes the chosen notes away and Ctrl+V puts them back where they were
            r.key(KeyEvent.VK_A, ctrl = true)
            r.key(KeyEvent.VK_X, ctrl = true)
            assertTrue(s.pattern!!.notes.isEmpty())
            assertEquals("8 notes cut", s.line)
            r.key(KeyEvent.VK_V, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0), r.starts())

            // DELETE removes the chosen notes (the pasted ones are chosen), and it is undone like anything else
            r.key(KeyEvent.VK_DELETE)
            assertTrue(s.pattern!!.notes.isEmpty())
            assertTrue(r.onDisk().patterns.getValue(s.patternId!!).notes.isEmpty())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(8, s.pattern!!.notes.size)

        } finally { r.close() }
    }

    @Test fun aClickChoosesANoteAndADoubleClickRemovesIt() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            // notes just written are not chosen
            assertTrue(s.chosen.isEmpty())
            // A PLAIN CLICK ON A NOTE CHOOSES IT, and takes nothing away (until 2026-12-07 it removed the note)
            r.click(gx + 40f, gy + 60f)
            assertEquals(3, s.pattern!!.notes.size)
            assertEquals(listOf(0.0), s.chosen.map { it.start })
            assertFalse(s.canRedo)
            r.shot("f1-clicked-is-chosen")
            // a click on another chooses that one instead
            r.pause()
            r.click(gx + 40f + beat, gy + 110f)
            assertEquals(listOf(1.0), s.chosen.map { it.start })
            // and Shift still adds to what is chosen, Ctrl still drops
            r.click(gx + 40f, gy + 60f, shift = true)
            assertEquals(2, s.chosen.size)
            // a click on one of several chosen notes leaves that one alone chosen
            r.click(gx + 40f, gy + 60f)
            assertEquals(listOf(0.0), s.chosen.map { it.start })
            assertEquals(3, s.pattern!!.notes.size)

            // THE CHOSEN NOTE DRAGGED moves, stays the chosen one, and is one step of undo
            r.pause()
            r.drag(Offset(gx + 40f, gy + 60f), Offset(gx + 40f + 3 * beat, gy + 60f))
            assertEquals(listOf(1.0, 2.0, 3.0), r.starts().sorted())
            assertEquals(listOf(3.0), s.chosen.map { it.start })
            assertEquals(s.pattern!!.notes.toSet(), r.onDisk().patterns.getValue(s.patternId!!).notes.toSet())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf(0.0, 1.0, 2.0), r.starts())
            // its right end dragged makes it longer, chosen or not
            r.drag(Offset(gx + beat - 3f, gy + 60f), Offset(gx + 2 * beat - 3f, gy + 60f))
            assertEquals(2.0, s.pattern!!.notes.first { it.start == 0.0 }.length, 0.0)
            r.key(KeyEvent.VK_Z, ctrl = true)

            // DELETE removes the note a click chose
            r.pause()
            r.click(gx + 40f + beat, gy + 110f)
            r.key(KeyEvent.VK_DELETE)
            assertEquals(listOf(0.0, 2.0), r.starts())
            assertEquals("1 note removed", s.line)
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(3, s.pattern!!.notes.size)

            // A DOUBLE CLICK removes the note under it
            r.pause()
            r.click(gx + 40f + beat, gy + 110f); r.click(gx + 40f + beat, gy + 110f)
            assertEquals(listOf(0.0, 2.0), r.starts())
            assertTrue(s.chosen.isEmpty())
            assertEquals(2, r.onDisk().patterns.getValue(s.patternId!!).notes.size)
            // (the place is empty now: a third click there writes a note, as a click on an empty place always did)
            r.pause()
            r.click(gx + 40f + beat, gy + 110f)
            assertEquals(3, s.pattern!!.notes.size)
            // two slow clicks are two clicks: the note is chosen, not removed
            r.pause()
            r.click(gx + 40f, gy + 60f); r.pause(); r.click(gx + 40f, gy + 60f)
            assertEquals(3, s.pattern!!.notes.size)

            // THE RIGHT BUTTON removes a note, as it always did
            r.click(gx + 40f + 2 * beat, gy + 160f, right = true)
            assertEquals(listOf(0.0, 1.0), r.starts().sorted())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(3, s.pattern!!.notes.size)
        } finally { r.close() }
    }

    @Test fun aLineOfNotesIsDrawnWithTheDrawToolAndKeepsToTheKey() {
        val r = rig()
        val s = r.s
        try {
            s.grid = 1.0
            // without the tool a drag from an empty place writes one note and moves it, as before
            r.drag(Offset(gx + 40f, gy + 60f), Offset(gx + 40f + 2 * beat, gy + 60f))
            assertEquals(listOf(2.0), r.starts())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertTrue(s.pattern!!.notes.isEmpty())

            // THE DRAW TOOL (the pencil in the pattern's row): one drag falling across the grid lays a note at every beat
            r.pencil()
            assertTrue(s.drawTool)
            r.path(stairs(gx + 0.5f * beat, gy + 40f))
            val drawn = s.pattern!!.notes
            assertEquals(listOf(0.0, 1.0, 2.0, 3.0), r.starts())
            // it follows the pointer down: two rows a beat
            val top = drawn[0].pitch
            assertEquals(listOf(top, top - 2, top - 4, top - 6), r.pitches())
            assertTrue(drawn.all { it.length == 1.0 })
            assertEquals(s.pattern, r.onDisk().patterns.getValue(s.patternId!!))
            r.shot("f2-line-drawn")
            // the whole line is one step of undo, and comes back with redo
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertTrue(s.pattern!!.notes.isEmpty())
            r.key(KeyEvent.VK_Y, ctrl = true)
            assertEquals(drawn, s.pattern!!.notes)
            r.key(KeyEvent.VK_Z, ctrl = true)

            // a level stroke is one held note
            r.drag(Offset(gx + 40f, gy + 40f), Offset(gx + 40f + 2 * beat, gy + 40f), steps = 20)
            assertEquals(1, s.pattern!!.notes.size)
            assertEquals(3.0, s.pattern!!.notes[0].length, 0.0)
            r.key(KeyEvent.VK_Z, ctrl = true)

            // IN THE PROJECT'S KEY: with a key that names a scale the line lands only on its notes
            s.edit { it.copy(key = "F# major") }; r.pump()
            assertTrue(s.inKey)
            r.path(stairs(gx + 0.5f * beat, gy + 40f))
            assertEquals(4, s.pattern!!.notes.size)
            assertTrue(r.pitches() != listOf(top, top - 2, top - 4, top - 6))
            assertTrue(r.pitches().toString(), r.pitches().all { Math.floorMod(it, 12) in setOf(6, 8, 10, 11, 1, 3, 5) })
            r.shot("f3-line-in-key")
            r.key(KeyEvent.VK_Z, ctrl = true)
            // the chip beside the pencil lets go of the key: the same stroke lands on every row it passed
            s.inKey = false; r.pump()
            r.path(stairs(gx + 0.5f * beat, gy + 40f))
            assertEquals(listOf(top, top - 2, top - 4, top - 6), r.pitches())
            r.key(KeyEvent.VK_Z, ctrl = true)

            // with the tool on, a note is still chosen by a click and moved by a drag
            s.edit { it.copy(key = null) }
            r.click(gx + 40f, gy + 40f)
            assertEquals(1, s.pattern!!.notes.size)
            r.pause()
            r.click(gx + 40f, gy + 40f)
            assertEquals(1, s.chosen.size)
            r.key(KeyEvent.VK_ESCAPE)

            // the tool off: Alt held does the same for one drag
            r.pencil()
            assertFalse(s.drawTool)
            r.path(stairs(gx + 1.5f * beat, gy + 200f, beats = 2), alt = true)
            assertEquals(4, s.pattern!!.notes.size)

            // ON A KIT every step is a stroke of its own, level or not
            s.selectTrack("drums"); r.pump(10)
            s.drawTool = true; s.grid = 0.5
            r.drag(Offset(gx + 20f, gy + 16f * 5 + 8f), Offset(gx + 20f + 1.5f * beat, gy + 16f * 5 + 8f), steps = 20)
            assertEquals(listOf(0.0, 0.5, 1.0, 1.5), r.starts())
            assertEquals(listOf(36, 36, 36, 36), r.pitches())
            r.shot("f4-line-on-a-kit")
        } finally { r.close() }
    }

    @Test fun velocityIsDrawnUnderTheGrid() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            assertEquals(listOf(0.8, 0.8, 0.8), s.pattern!!.notes.map { it.velocity })
            // a press in the lane under the first note, halfway up
            r.click(gx + 40f, (laneTop + laneBottom) / 2)
            val v = s.pattern!!.notes.map { it.velocity }
            assertTrue("$v", v[0] in 0.4..0.6 && v[1] == 0.8 && v[2] == 0.8)
            assertEquals(v, r.onDisk().patterns.getValue(s.patternId!!).notes.map { it.velocity })
            // one stroke along the top of the lane, across all three
            r.drag(Offset(gx + 30f, laneTop + 1f), Offset(gx + 2 * beat + 60f, laneTop + 1f), steps = 30)
            assertEquals(listOf(1.0, 1.0, 1.0), s.pattern!!.notes.map { it.velocity })
            // one undo for the whole stroke
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(v, s.pattern!!.notes.map { it.velocity })
            // with a note chosen, only it is changed: a press under another note does nothing, one under it does
            r.click(gx + 40f + beat, gy + 110f, shift = true)
            assertEquals(1, s.chosen.size)
            r.click(gx + 40f, laneBottom - 2f)
            assertEquals(v, s.pattern!!.notes.map { it.velocity })
            r.click(gx + 40f + beat, laneBottom - 2f)
            assertTrue(s.pattern!!.notes[1].velocity < 0.1)
            // it is still the chosen note, as it now is
            assertEquals(setOf(s.pattern!!.notes[1]), s.chosen)
            r.shot("e4-velocity")
        } finally { r.close() }
    }

    @Test fun deletingAPatternAndAnInstrumentAsksFirstAndOffersUndo() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            val whole = s.project!!
            val id = s.patternId!!
            assertTrue(File(r.dir, "patterns/$id.json").isFile)

            // THE PATTERN: its bin asks; Cancel leaves everything
            r.press("Delete this block…")
            r.shot("e5-ask-pattern")
            assertEquals(whole, s.project)
            r.press("Cancel")
            assertEquals(whole, s.project)
            // asked again and answered Delete: the pattern, its block and its file go, and the line offers Undo
            r.press("Delete this block…")
            r.press("Delete")
            assertFalse(id in s.project!!.patterns)
            assertTrue(s.project!!.arrangement.none { it.pattern == id })
            assertFalse(File(r.dir, "patterns/$id.json").exists())
            assertEquals(emptyList<Any>(), ProjectFiles.read(r.dir).errors)
            assertEquals("Block Tune deleted", s.line)
            assertTrue(s.offerUndo)
            r.shot("e6-pattern-deleted")
            // the Undo offered beside those words
            r.walked { assertTrue(sees("Block Tune deleted")) }
            r.press("Undo", 1)
            assertEquals(whole, s.project)
            assertEquals(whole, r.onDisk())
            assertFalse(s.offerUndo)
            // and Redo deletes it again, Undo brings it back again (the button pressed is gone, and the keys with it, until
            // a press anywhere; the real window takes its keys a step earlier and does not depend on that)
            r.click(600f, 280f)
            r.key(KeyEvent.VK_Y, ctrl = true)
            assertFalse(File(r.dir, "patterns/$id.json").exists())
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(whole, r.onDisk())

            // THE INSTRUMENT, from the Sound tab: asked with what goes with it
            r.press("Sound")
            val inst = s.instrument!!.id
            r.press("More for Melody"); r.press("Delete sound…")
            r.shot("e7-ask-instrument")
            assertEquals(whole, s.project)
            r.press("Delete")
            val after = s.project!!
            assertFalse(inst in after.instruments)
            assertTrue(after.tracks.none { it.instrument == inst })
            assertTrue(after.arrangement.none { it.track == "melody" })
            assertEquals(whole.patterns, after.patterns)
            assertFalse(File(r.dir, "instruments/$inst.json").exists())
            assertEquals(emptyList<Any>(), ProjectFiles.read(r.dir).errors)
            assertEquals("Sound Soft wave deleted", s.line)
            // the track that is left is the chosen one
            assertEquals("drums", s.trackId)
            r.shot("e8-instrument-deleted")
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(whole, s.project)
            assertEquals(whole, r.onDisk())
        } finally { r.close() }
    }

    @Test fun aTakeIsListenedToAndThePieceExportedFromTheWindow() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            // LISTENING BACK: a take (as the microphone would leave it), the Record tab, Hear it
            r.press("Record")
            val take = FloatArray(22050) { Math.sin(it * 0.06).toFloat() * 0.3f }
            s.lastTake = take
            r.pump(10)
            val project = s.project
            r.press("Hear it")
            assertTrue(s.engine.listening)
            // the sound card's part, played here: what comes out is the take, and nothing was made of it
            val buf = FloatArray(4096 * 2)
            s.engine.render(buf, 4096)
            for (i in 0 until 4096) assertEquals(take[i], buf[i * 2], 0f)
            r.pump()
            assertTrue(s.listening)
            r.shot("e9-listening")
            assertEquals(project, s.project)
            assertNotNull(s.lastTake)
            // the same button stops it
            r.press("Stop")
            s.engine.render(buf, 4096); r.pump()
            assertFalse(s.listening)
            assertEquals(0f, buf[2000], 0f)
            // listened to the end, it is over by itself
            r.press("Hear it")
            repeat(8) { s.engine.render(buf, 4096) }
            r.pump()
            assertFalse(s.listening)
            // let go, it is gone and silent
            r.press("Hear it")
            s.dropTake(); s.engine.render(buf, 4096); r.pump()
            assertNull(s.lastTake)
            assertFalse(s.engine.listening)

            // EXPORT: the button asks where (here the test answers for the system's dialog), then the file is the whole piece
            val out = File(r.dir.parentFile, "exported")
            var suggested: File? = null
            s.askSave = { f, chosen -> suggested = f; chosen(out) }
            r.press("Export…")
            assertEquals(File(r.dir.parentFile, "first-idea.wav").absolutePath, suggested!!.absolutePath)
            var waited = 0
            while ((s.exporting || !s.line.startsWith("Exported")) && waited++ < 400) r.pump(2)
            val wav = File(r.dir.parentFile, "exported.wav")
            assertTrue(s.line, s.line.startsWith("Exported ${wav.path}: ") && s.line.contains("seconds, loudest sample"))
            val data = Wav.read(wav)
            assertEquals(44100, data.sampleRate); assertEquals(2, data.channels)
            // the same samples the render tool writes
            val tool = File(r.dir.parentFile, "tool.wav")
            com.eumeter.eustudio.Render.toWav(s.project!!, r.dir, tool)
            assertTrue(wav.readBytes().contentEquals(tool.readBytes()))
            assertTrue(data.mono.any { Math.abs(it) > 0.01f })
            // the project's own files were not touched by it
            assertEquals(s.project, r.onDisk())
            // a name without .wav that would land on a file already there is not written over
            val size = wav.length()
            wav.writeBytes(ByteArray(10))
            s.export(out); r.pump()
            assertTrue(s.line, s.line.contains("already there"))
            assertEquals(10L, wav.length())
            assertTrue(size > 10)
        } finally { r.close() }
    }

    @Test fun effectsOnATrackAndOnTheWholeMixAreAddedSetAndUndone() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            val plain = s.project!!
            val file = File(r.dir, "project.json")
            assertFalse(file.readText().contains("effects"))
            // THE MIX: every track's level, then the chosen track's effects on the left, the whole song's on the right
            r.press("Mix")
            /** A knob's slider, by its name ([nth] of that name), dragged from its middle by [by] points. */
            fun knob(name: String, nth: Int, by: Float) { val o = r.where(name, nth); val at = Offset(o.right + 8f + 75f, o.center.y); r.drag(at, at + Offset(by, 0f)) }
            r.shot("g1-effects-none")

            // "Add an effect" on the track, and Delay in its menu: the track has a delay, and so has the file
            r.press("Add an effect")
            r.shot("g2-effects-menu")
            r.press("Delay: echoes")
            assertEquals(listOf<Effect>(DelayEffect()), s.track!!.effects)
            assertEquals(s.project, r.onDisk())
            assertTrue(file.readText().contains("\"type\": \"delay\""))
            // its Mix slider dragged to the right: louder echoes, written when the pointer lets go, one step of undo
            knob("Mix", 1, 60f)
            val mix = (s.track!!.effects[0] as DelayEffect).mix
            assertTrue("$mix", mix > 0.8)
            assertEquals(mix, (r.onDisk().tracks[0].effects[0] as DelayEffect).mix, 0.0)
            r.click(600f, 280f)
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf<Effect>(DelayEffect()), s.track!!.effects)
            r.key(KeyEvent.VK_Y, ctrl = true)
            assertEquals(mix, (s.track!!.effects[0] as DelayEffect).mix, 0.0)
            // its switch: off, it stays in the list and in the file, and is passed by
            r.where("Delay").let { r.click(it.left - 28f, it.center.y) }
            assertFalse(s.track!!.effects[0].on)
            assertTrue(file.readText().contains("\"on\": false"))
            r.where("Delay").let { r.click(it.left - 28f, it.center.y) }
            assertTrue(s.track!!.effects[0].on)

            // THE WHOLE MIX: a limiter from its own menu, and its level
            r.press("Add an effect", 1); r.press("Limiter: ")
            assertEquals(listOf<Effect>(LimiterEffect()), s.project!!.masterEffects)
            knob("Level", 2, -60f)
            assertTrue("${s.project!!.masterGain}", s.project!!.masterGain < 0.6)
            assertEquals(s.project, r.onDisk())
            // a second effect on the track, moved before the first by its arrow: the order is the order the sound takes
            r.press("Add an effect"); r.press("Reverb: ")
            assertEquals(listOf("delay", "reverb"), s.track!!.effects.map { it.type })
            r.shot("g3-effects")
            r.press("Earlier: the sound reaches it sooner", 1)
            assertEquals(listOf("reverb", "delay"), s.track!!.effects.map { it.type })
            // the bin takes one out, and Undo brings it back
            r.press("Remove this reverb")
            assertEquals(listOf("delay"), s.track!!.effects.map { it.type })
            r.click(600f, 280f)
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(listOf("reverb", "delay"), s.track!!.effects.map { it.type })

            // WHAT IS HEARD is what an export holds: the window's engine gives the samples the render gives
            val export = com.eumeter.eustudio.Render.project(s.project!!, r.dir)
            assertTrue(export.seconds > com.eumeter.eustudio.Render.project(plain, r.dir).seconds + 0.5)
            // (the engine has sounded since: a level changed glides there, so it is let arrive first)
            val buf = FloatArray(2048)
            repeat(80) { s.engine.render(buf, 1024) }
            s.seek(0.0); s.togglePlay()
            val live = FloatArray(export.frames * 2)
            var at = 0
            while (at < export.frames) { val n = minOf(1024, export.frames - at); s.engine.render(buf, n); System.arraycopy(buf, 0, live, at * 2, n * 2); at += n }
            assertTrue(live.contentEquals(export.samples.copyOf(export.frames * 2)))
            s.stop()

            // THE HELPER'S SIDE: an effect written into the file is taken up and said
            Thread.sleep(30)
            file.writeText(file.readText().replace("\"type\": \"reverb\", \"on\": true", "\"type\": \"reverb\", \"on\": false"))
            var waited = 0
            while (s.track!!.effects[0].on && waited++ < 60) r.pump(5)
            assertFalse(s.track!!.effects[0].on)
            assertTrue(s.line, s.line.startsWith("Changed on disk: track Melody: effects changed"))
            r.shot("g4-effects-followed")
        } finally { r.close() }
    }

    @Test fun aRecordingIsLaidOnTheTimelineMovedTrimmedAndIsInTheExport() {
        val r = rig()
        val s = r.s
        try {
            three(r)
            val buf = FloatArray(4096)
            // A TAKE (as the microphone would leave it: three seconds of a tone that grows), laid on the timeline at the playhead
            val take = FloatArray(3 * 44100) { (0.4 * it / (3 * 44100) * Math.sin(it * 0.05)).toFloat() }
            s.seek(4.0); s.engine.render(buf, 64); r.pump()
            s.takeToTimeline(take); r.pump(10)
            val made = s.project!!
            // an ordinary WAV file in the project's samples, a track of its own with no instrument, and the recording on it at beat 4
            assertTrue(File(r.dir, "samples/take-1.wav").isFile)
            assertEquals(3.0, Wav.read(File(r.dir, "samples/take-1.wav")).seconds, 0.001)
            assertEquals(listOf("Melody", "Drums", "Recording"), made.tracks.map { it.name })
            assertEquals("", made.tracks[2].instrument)
            assertEquals(listOf(Clip("recording", "samples/take-1.wav", 4.0, 0.0, 3.0)), made.clips)
            assertEquals(made, r.onDisk())
            assertEquals(emptyList<Any>(), ProjectFiles.read(r.dir).errors)
            assertEquals(s.clipChosen, made.clips[0])
            r.shot("h1-recording-on-the-timeline")

            // on the timeline's third row a beat is 18 px from x = 176; at tempo 100 its three seconds are five beats, 90 px
            val y = 217f
            // DRAGGED BY ITS MIDDLE it moves: two beats later
            r.drag(Offset(293f, y), Offset(329f, y))
            assertEquals(6.0, s.project!!.clips[0].at, 0.0)
            assertEquals(3.0, s.project!!.clips[0].length, 0.0)
            assertEquals(s.project, r.onDisk())
            // BY ITS RIGHT END it is trimmed: less of it plays, from the same place
            r.drag(Offset(371f, y), Offset(356f, y))
            assertEquals(Clip("recording", "samples/take-1.wav", 6.0, 0.0, 2.4), s.project!!.clips[0])
            // BY ITS LEFT END: the sound stays where it is in time and begins later
            r.drag(Offset(286f, y), Offset(302f, y))
            assertEquals(Clip("recording", "samples/take-1.wav", 7.0, 0.6, 1.8), s.project!!.clips[0])
            assertEquals(s.project, r.onDisk())
            // and never further out than the recording goes: pulled far to the left it stops at its own beginning
            r.drag(Offset(304f, y), Offset(190f, y))
            assertEquals(Clip("recording", "samples/take-1.wav", 6.0, 0.0, 2.4), s.project!!.clips[0])
            r.shot("h2-recording-trimmed")
            // the file itself was never touched
            assertEquals(3.0, Wav.read(File(r.dir, "samples/take-1.wav")).seconds, 0.001)
            // each of those was one step of undo
            repeat(4) { r.key(KeyEvent.VK_Z, ctrl = true) }
            assertEquals(made, s.project)
            repeat(4) { r.key(KeyEvent.VK_Y, ctrl = true) }
            assertEquals(Clip("recording", "samples/take-1.wav", 6.0, 0.0, 2.4), s.project!!.clips[0])

            // IT IS IN THE PIECE: what the window's engine plays is what the export holds, and the recording is heard in it
            val export = com.eumeter.eustudio.Render.project(s.project!!, r.dir)
            assertEquals(6.0 * 0.6 + 2.4, export.seconds, 0.02)
            assertTrue(export.peak > 0.2f)
            s.seek(0.0); s.togglePlay()
            val live = FloatArray(export.frames * 2)
            var at = 0
            while (at < export.frames) { val n = minOf(1024, export.frames - at); s.engine.render(buf, n); System.arraycopy(buf, 0, live, at * 2, n * 2); at += n }
            assertTrue(live.contentEquals(export.samples.copyOf(export.frames * 2)))
            s.stop(); s.engine.render(buf, 1024)

            // THE RIGHT BUTTON takes it off the timeline (its file stays), Undo puts it back, and so does Delete on the chosen one
            r.click(300f, y, right = true)
            assertTrue(s.project!!.clips.isEmpty())
            assertTrue(File(r.dir, "samples/take-1.wav").isFile)
            r.key(KeyEvent.VK_Z, ctrl = true)
            assertEquals(1, s.project!!.clips.size)
            r.click(300f, y)
            assertEquals(s.project!!.clips[0], s.clipChosen)
            r.key(KeyEvent.VK_DELETE)
            assertTrue(s.project!!.clips.isEmpty())

            // A SOUND FILE FROM ELSEWHERE (the test answers for the system's dialog): copied into the project, laid at the bar the playhead is in
            val outside = File(r.dir.parentFile, "My Guitar.wav")
            Wav.write(outside, FloatArray(2 * 44100) { (0.3 * Math.sin(it * 0.03)).toFloat() }, 1, 44100)
            s.askOpen = { chosen -> chosen(outside) }
            s.seek(9.0); s.engine.render(buf, 64); r.pump()
            s.importAsk(); r.pump(10)
            assertTrue(File(r.dir, "samples/my-guitar.wav").isFile)
            assertEquals(listOf(Clip("recording", "samples/my-guitar.wav", 8.0, 0.0, 2.0)), s.project!!.clips)
            assertEquals(3, s.project!!.tracks.size)
            assertEquals(s.project, r.onDisk())
            assertTrue(s.line, s.line.startsWith("samples/my-guitar.wav (2 s) is on Recording at bar 3"))
            // something that is not a WAV file is said, and nothing is placed
            val not = File(r.dir.parentFile, "notes.wav").apply { writeText("not sound") }
            s.askOpen = { chosen -> chosen(not) }
            s.importAsk(); r.pump()
            assertTrue(s.line, s.line.startsWith("notes.wav cannot be read as a WAV file"))
            assertEquals(1, s.project!!.clips.size)

            // THE HELPER'S SIDE: a recording moved in the file is followed
            Thread.sleep(30)
            val file = File(r.dir, "project.json")
            file.writeText(file.readText().replace("\"file\": \"samples/my-guitar.wav\", \"at\": 8", "\"file\": \"samples/my-guitar.wav\", \"at\": 2"))
            var waited = 0
            while (s.project!!.clips[0].at != 2.0 && waited++ < 60) r.pump(5)
            assertEquals(2.0, s.project!!.clips[0].at, 0.0)
            assertTrue(s.line, s.line.startsWith("Changed on disk: a recording on the timeline moved or trimmed"))
            // the track removed takes its recordings off the timeline with it
            s.removeTrack("recording"); r.pump()
            assertTrue(s.project!!.clips.isEmpty())
            r.shot("h3-recording-gone")
        } finally { r.close() }
    }
}
