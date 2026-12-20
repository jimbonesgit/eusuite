package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.look.EuFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The real screens, drawn off screen (no window, no sound card): a project
 * made, notes written by clicks on the grid, a wave drawn by a drag, a file
 * changed on disk while the piece plays. Each step is checked in the project
 * and in its files, not in the picture; the pictures go to EUSTUDIO_SHOTS
 * when set, for a person to look at.
 */
class SceneTest {
    private val shots = System.getenv("EUSTUDIO_SHOTS")?.let { File(it).apply { mkdirs() } }
    private val w = 1240
    private val h = 820

    private fun shot(scene: ImageComposeScene, name: String, t: Long) {
        val img = scene.render(t * 1_000_000)
        shots?.let { File(it, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    private fun pump(scene: ImageComposeScene, from: Long, n: Int = 20): Long {
        var t = from
        repeat(n) { scene.render(t * 1_000_000); Thread.sleep(10); t += 16 }
        return t
    }

    private fun click(scene: ImageComposeScene, x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Mouse)
    }

    private fun drag(scene: ImageComposeScene, from: Offset, to: Offset, steps: Int = 12) {
        scene.sendPointerEvent(PointerEventType.Move, from, type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Press, from, type = PointerType.Mouse)
        for (k in 1..steps) scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (k.toFloat() / steps), type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Release, to, type = PointerType.Mouse)
    }

    @Test fun makeDrawWriteAndFollowTheFiles() {
        val dir = File(Files.createTempDirectory("eustudio-scene").toFile(), "first-idea")
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
        val scene = ImageComposeScene(w, h, Density(1f)) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(s) } }
        }
        val walk = com.eumeter.eustudio.Walk(scene, false, w, h)
        try {
            var t = pump(scene, 0)
            shot(scene, "1-welcome", t)

            s.create(dir, "First idea")
            assertTrue(File(dir, "project.json").isFile && File(dir, "FORMAT.md").isFile)
            t = pump(scene, t, 30)
            shot(scene, "2-project", t)

            // NOTES: three clicks on the grid of the chosen pattern write three notes, and the file has them
            val gridTop = 430f
            click(scene, 64f + 40f, gridTop + 60f); t = pump(scene, t, 4)
            click(scene, 64f + 340f, gridTop + 110f); t = pump(scene, t, 4)
            click(scene, 64f + 640f, gridTop + 160f); t = pump(scene, t, 4)
            assertEquals(s.line, 3, s.pattern!!.notes.size)
            assertEquals(3, ProjectFiles.read(dir).project!!.patterns.getValue(s.patternId!!).notes.size)
            assertEquals(listOf(0.0), s.pattern!!.notes.map { it.start }.take(1))
            // a drag moves the first note two beats later; a double click on the second takes it away
            val before = s.pattern!!.notes.minBy { it.start }
            drag(scene, Offset(64f + 40f, gridTop + 60f), Offset(64f + 40f + 590f, gridTop + 60f)); t = pump(scene, t, 4)
            assertTrue(s.pattern!!.notes.none { it == before })
            assertEquals(3, s.pattern!!.notes.size)
            click(scene, 64f + 340f, gridTop + 110f); t = pump(scene, t, 4)
            assertEquals(3, s.pattern!!.notes.size)
            click(scene, 64f + 340f, gridTop + 110f); t = pump(scene, t, 4)
            assertEquals(2, s.pattern!!.notes.size)
            s.undo(); t = pump(scene, t, 4)
            assertEquals(3, s.pattern!!.notes.size)
            shot(scene, "3-notes", t)

            // the kit's rows are its pieces
            s.selectTrack("drums"); t = pump(scene, t, 10)
            click(scene, 64f + 20f, gridTop + 16f * 5 + 8f); t = pump(scene, t, 4)
            assertEquals(listOf(36), s.pattern!!.notes.map { it.pitch })
            shot(scene, "4-kit", t)

            // SOUND: a stroke across the wave's box changes the wave, and the file has it
            s.selectTrack("melody")
            walk.t = t; walk.press("Sound"); t = walk.t
            shot(scene, "5-sound", t)
            val wave = (s.instrument as WaveInstrument).wave
            drag(scene, Offset(30f, 520f), Offset(430f, 640f), 40); t = pump(scene, t, 10)
            val drawn = (s.instrument as WaveInstrument).wave
            assertNotEquals(wave, drawn)
            assertEquals(drawn, (ProjectFiles.read(dir).project!!.instruments.getValue("soft-wave") as WaveInstrument).wave)
            shot(scene, "6-drawn", t)

            walk.t = t; walk.press("Record"); t = walk.t
            shot(scene, "7-play-and-record", t)

            // THE HELPER'S SIDE: while the piece plays, a file is changed on disk; the window takes it up, keeps playing, and says so
            walk.t = t; walk.press("Notes"); t = walk.t
            s.selectTrack("melody"); s.toggleLoop(); s.togglePlay()
            val buf = FloatArray(4096)
            s.engine.render(buf, 2048); t = pump(scene, t, 4)
            assertTrue(s.playing)
            Thread.sleep(30)
            File(dir, "patterns/tune.json").writeText("""{ "name": "Tune", "length": 4, "notes": [
                { "start": 0, "length": 1, "pitch": 57 }, { "start": 1, "length": 1, "pitch": 60 }, { "start": 2, "length": 1, "pitch": 64 }, { "start": 3, "length": 1, "pitch": 62 },
                { "start": 3.5, "length": 0.5, "pitch": 60 } ] }""")
            File(dir, "project.json").writeText(File(dir, "project.json").readText().replace("\"tempo\": 100", "\"tempo\": 84"))
            var waited = 0
            while (s.project!!.tempo != 84.0 && waited++ < 60) { s.engine.render(buf, 2048); t = pump(scene, t, 5) }
            assertEquals(84.0, s.project!!.tempo, 0.0)
            assertEquals(5, s.project!!.patterns.getValue("tune").notes.size)
            assertTrue(s.line, s.line.startsWith("Changed on disk: tempo 100 → 84; pattern Tune: 3 → 5 notes"))
            s.engine.render(buf, 2048); t = pump(scene, t, 4)
            assertTrue("still playing after the files changed", s.playing)
            assertTrue(s.beat > 0.0)
            shot(scene, "8-followed", t)
            // Undo takes back only what was done here: the helper's change stays, and the drawn wave goes
            s.undo()
            assertEquals(84.0, s.project!!.tempo, 0.0)
            assertEquals(5, s.project!!.patterns.getValue("tune").notes.size)
            assertEquals(wave, (s.project!!.instruments.getValue("soft-wave") as WaveInstrument).wave)
            s.redo()
            // what came from outside has a way back of its own, and that is an act like any other
            s.putBackOutside()
            assertEquals(100.0, s.project!!.tempo, 0.0)
            assertEquals(100.0, ProjectFiles.read(dir).project!!.tempo, 0.0)

            // a broken file is said, and what was there stays
            Thread.sleep(30)
            File(dir, "patterns/tune.json").writeText("{ \"name\": \"Tune\", \"length\": 4, \"notes\": [ { \"start\": 0 ")
            waited = 0
            while (s.problems.isEmpty() && waited++ < 60) t = pump(scene, t, 5)
            assertTrue(s.line, s.line.contains("patterns/tune.json") && s.line.contains("not valid JSON"))
            walk.t = t; walk.press("More"); walk.press("Work with a helper…"); t = walk.t
            shot(scene, "9-helper-and-a-problem", t)
            s.stop()
        } finally {
            scene.close()
            dir.parentFile.deleteRecursively()
        }
    }

    /** Jim, 2026-12-17: a starter for someone with no music experience; blocks repeated, copied and pasted; Record pressed and watched. */
    @Test fun aFeelStartsABandBlocksRepeatAndPasteAndRecordIsWatched() {
        val home = Files.createTempDirectory("eustudio-feel").toFile()
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
        val scene = ImageComposeScene(w, h, Density(1f)) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(s) } }
        }
        try {
            var t = pump(scene, 0)
            shot(scene, "feel-1-welcome", t)
            val dir = File(home, "bright")
            s.createFrom(dir, "Bright", com.eumeter.eustudio.Grooves.feel("bright")!!)
            t = pump(scene, t, 30)
            shot(scene, "feel-2-band", t)
            val p = s.project!!
            assertEquals(listOf("Drums", "Bass", "Chords", "Your tune"), p.tracks.map { it.name })
            assertEquals("tune", s.trackId)

            // Repeat: the tune once more after itself
            val tune = p.arrangement.first { it.track == "tune" }
            s.repeatPlacement(tune); t = pump(scene, t, 4)
            assertEquals(listOf(0.0, 16.0), s.project!!.arrangement.filter { it.track == "tune" }.map { it.at }.sorted())
            // Copy the beat: it may go where drums play, never on the bass
            s.copiedBlock = s.project!!.arrangement.first { it.track == "drums" }
            assertTrue(!s.pasteBlock("bass", 32.0))
            assertTrue(s.line, s.line.contains("drum block"))
            assertTrue(s.pasteBlock("drums", 32.0))
            assertTrue(s.project!!.arrangement.any { it.track == "drums" && it.at == 32.0 })
            assertEquals(s.project!!.arrangement.toSet(), ProjectFiles.read(dir).project!!.arrangement.toSet())

            // RECORD: pressed, the piece plays from the tune and what is played shows before it stops; pressed again, it is kept
            s.selectTrack("tune"); s.placed = s.project!!.arrangement.first { it.track == "tune" && it.at == 0.0 }; s.patternId = "tune"
            s.recordKeys()
            assertTrue(s.keysRecording)
            val buf = FloatArray(4096)
            s.engine.render(buf, 2048); s.noteOn(64); repeat(6) { s.engine.render(buf, 2048) }
            t = pump(scene, t, 6)
            assertEquals(listOf(64), s.recordedSoFar().map { it.pitch })
            shot(scene, "feel-3-recording", t)
            s.noteOff(64)
            s.recordKeys(); t = pump(scene, t, 6)
            assertTrue(!s.keysRecording)
            assertEquals(listOf(64), s.project!!.patterns.getValue("tune").notes.map { it.pitch })
            shot(scene, "feel-4-kept", t)
        } finally {
            scene.close()
            home.deleteRecursively()
        }
    }
}
