package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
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
 * system's), driven by real pointer and key events: choosing several notes,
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
        private fun mods(shift: Boolean, ctrl: Boolean) = PointerKeyboardModifiers(isCtrlPressed = ctrl, isShiftPressed = shift)
        fun click(x: Float, y: Float, shift: Boolean = false, ctrl: Boolean = false) {
            val m = mods(shift, ctrl)
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Mouse, keyboardModifiers = m)
            pump()
        }
        fun drag(from: Offset, to: Offset, shift: Boolean = false, ctrl: Boolean = false, steps: Int = 12) {
            val m = mods(shift, ctrl)
            scene.sendPointerEvent(PointerEventType.Move, from, type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Press, from, type = PointerType.Mouse, keyboardModifiers = m)
            for (k in 1..steps) scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k.toFloat() / steps), type = PointerType.Mouse, keyboardModifiers = m)
            scene.sendPointerEvent(PointerEventType.Release, to, type = PointerType.Mouse, keyboardModifiers = m)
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
        val s = Studio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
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

    /** Three notes, one beat each, at beats 0, 1 and 2, on three different rows. */
    private fun three(r: Rig) {
        r.click(gx + 40f, gy + 60f); r.click(gx + 40f + beat, gy + 110f); r.click(gx + 40f + 2 * beat, gy + 160f)
        assertEquals(listOf(0.0, 1.0, 2.0), r.starts())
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

            // THE OLD WAYS STILL HOLD: a plain click on a note takes it away, a plain click on an empty place writes one
            r.key(KeyEvent.VK_A, ctrl = true); r.key(KeyEvent.VK_ESCAPE)
            val before = s.pattern!!.notes.size
            r.click(gx + 20f, gy + 60f)
            assertEquals(before - 1, s.pattern!!.notes.size)
            r.click(gx + 20f, gy + 60f)
            assertEquals(before, s.pattern!!.notes.size)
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
            r.click(788f, 389f); r.pump(20)
            r.shot("e5-ask-pattern")
            assertEquals(whole, s.project)
            r.click(764f, 467f); r.pump(20)
            assertEquals(whole, s.project)
            // asked again and answered Delete: the pattern, its block and its file go, and the line offers Undo
            r.click(788f, 389f); r.pump(20)
            r.click(840f, 467f); r.pump(20)
            assertFalse(id in s.project!!.patterns)
            assertTrue(s.project!!.arrangement.none { it.pattern == id })
            assertFalse(File(r.dir, "patterns/$id.json").exists())
            assertEquals(emptyList<Any>(), ProjectFiles.read(r.dir).errors)
            assertEquals("Pattern Tune deleted", s.line)
            assertTrue(s.offerUndo)
            r.shot("e6-pattern-deleted")
            // the Undo offered beside those words
            r.click(184f, 806f); r.pump(10)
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
            r.click(180f, 350f); r.pump(10)
            val inst = s.instrument!!.id
            r.click(323f, 454f); r.pump(20)
            r.shot("e7-ask-instrument")
            assertEquals(whole, s.project)
            r.click(840f, 467f); r.pump(20)
            val after = s.project!!
            assertFalse(inst in after.instruments)
            assertTrue(after.tracks.none { it.instrument == inst })
            assertTrue(after.arrangement.none { it.track == "melody" })
            assertEquals(whole.patterns, after.patterns)
            assertFalse(File(r.dir, "instruments/$inst.json").exists())
            assertEquals(emptyList<Any>(), ProjectFiles.read(r.dir).errors)
            assertEquals("Instrument Soft wave deleted", s.line)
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
            // LISTENING BACK: a take (as the microphone would leave it), the Play and record tab, Listen
            r.click(300f, 350f); r.pump(10)
            val take = FloatArray(22050) { Math.sin(it * 0.06).toFloat() * 0.3f }
            s.lastTake = take
            r.pump(10)
            val project = s.project
            r.click(204f, 480f)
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
            r.click(204f, 480f)
            s.engine.render(buf, 4096); r.pump()
            assertFalse(s.listening)
            assertEquals(0f, buf[2000], 0f)
            // listened to the end, it is over by itself
            r.click(204f, 480f)
            repeat(8) { s.engine.render(buf, 4096) }
            r.pump()
            assertFalse(s.listening)
            // let go, it is gone and silent
            r.click(204f, 480f)
            s.dropTake(); s.engine.render(buf, 4096); r.pump()
            assertNull(s.lastTake)
            assertFalse(s.engine.listening)

            // EXPORT: the button asks where (here the test answers for the system's dialog), then the file is the whole piece
            val out = File(r.dir.parentFile, "exported")
            var suggested: File? = null
            s.askSave = { f, chosen -> suggested = f; chosen(out) }
            r.click(1110f, 24f)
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
}
