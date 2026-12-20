package com.eumeter.eustudio.desktop

import com.eumeter.eustudio.Grooves
import com.eumeter.eustudio.LoopRange
import com.eumeter.eustudio.Note
import com.eumeter.eustudio.ProjectFiles
import com.eumeter.eustudio.ReverbEffect
import com.eumeter.eustudio.WaveInstrument
import com.eumeter.eustudio.studio.Studio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The studio itself, under no screen: every kind of change undone and done again, in the project and in its files; "Hear it" and Play from the press to the sound. */
class StudioActsTest {
    private fun with(body: (Studio, File) -> Unit) {
        val home = Files.createTempDirectory("eustudio-acts").toFile()
        // no window's thread here: the studio's work is done where it is asked for, or beside it
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), quiet = true)
        try { val dir = File(home, "band"); s.createFrom(dir, "Band", Grooves.feel("bright")!!); body(s, dir) } finally { s.close(); home.deleteRecursively() }
    }

    @Test fun everyKindOfChangeIsUndoneAndDoneAgain() = with { s, dir ->
        fun first(track: String) = s.project!!.arrangement.first { it.track == track }
        val take = FloatArray(44100) { (0.3 * Math.sin(it * 0.06)).toFloat() }
        val acts = listOf<Pair<String, () -> Unit>>(
            "a note" to { s.setPattern(s.project!!.patterns.getValue("tune").let { it.copy(notes = it.notes + Note(0.0, 1.0, 64, 0.8)) }) },
            "a track added" to { s.addPart(Grooves.Part.BEAT, null) },
            "a drawn track added" to { s.addWaveTrack() },
            "a track for recordings" to { s.addAudioTrack() },
            "a track removed" to { s.removeTrack("bass") },
            "a track renamed" to { s.setTrack(s.project!!.track("drums")!!.copy(name = "Kit")) },
            "a level" to { val t = s.project!!.track("drums")!!; s.setTrack(t.copy(gain = 0.7), false); s.setTrack(t.copy(gain = 0.4), false); s.commit() },
            "left or right" to { s.setTrack(s.project!!.track("drums")!!.copy(pan = -0.5)) },
            "mute" to { s.setTrack(s.project!!.track("drums")!!.copy(mute = true)) },
            "an effect" to { s.setTrack(s.project!!.track("drums")!!.copy(effects = listOf(ReverbEffect()))) },
            "the whole song's level" to { s.edit { it.copy(masterGain = 0.5) } },
            "a sound" to { val i = s.project!!.instruments.values.filterIsInstance<WaveInstrument>().first(); s.setInstrument(i.copy(wave = i.wave.map { 0.0 - it })) },
            "the speed" to { s.edit { it.copy(tempo = 93.0) } },
            "the key" to { s.edit { it.copy(key = "D minor") } },
            "what loops" to { s.setLoop(LoopRange(0.0, 8.0)) },
            "a block repeated" to { s.repeatPlacement(first("tune")) },
            "a block moved" to { s.moveBlock(first("tune"), "tune", 8.0, true) },
            "a block longer" to { s.stretchBlock(first("tune"), 1) },
            "a block taken off" to { s.removePlacement(first("chords")) },
            "a new block" to { s.selectTrack("tune"); s.newPattern() },
            "a block deleted" to { s.deletePattern("chords") },
            "a sound deleted" to { s.deleteInstrument(s.project!!.track("bass")!!.instrument) },
            "a take on the song" to { s.takeToTimeline(take) },
            "a take as an instrument" to { s.keepTake(take) },
            "taps" to { s.selectTrack("drums"); s.tapsToRhythm(listOf(0.0, 0.5, 1.0, 1.5)) },
        )
        for ((what, act) in acts) {
            val before = s.project!!
            act()
            val after = s.project!!; val written = ProjectFiles.read(dir).project
            assertNotEquals(what, before, after)
            assertTrue(what, s.canUndo)
            s.undo(); assertEquals("$what, undone", before, s.project); assertEquals("$what, undone, in the files", before, ProjectFiles.read(dir).project)
            s.redo(); assertEquals("$what, done again", after, s.project); assertEquals("$what, done again, in the files", written, ProjectFiles.read(dir).project)
            s.undo(); assertEquals(what, before, s.project)
        }
        // and what is taken out says so, with Undo, until it is used
        s.removeTrack("bass"); assertEquals("Track Bass removed", s.offer!!.said); s.undo(); assertNull(s.offer)
    }

    private fun heard(s: Studio, frames: Int = 8192): Float { val b = FloatArray(frames * 2); s.engine.render(b, frames); s.tick(); return b.maxOf { Math.abs(it) } }
    private fun made(s: Studio) { var n = 0; while (!s.engine.listening && n++ < 400) Thread.sleep(10) }

    @Test fun hearItSoundsStopsAndSaysWhyItCannot() = with { s, _ ->
        for (id in listOf("drums", "bass", "chords", "tune")) {
            s.selectTrack(id)
            // neither muted, nor turned down, nor another soloed keeps it silent
            s.setTrack(s.track!!.copy(mute = true, gain = 0.0))
            s.hear(); made(s)
            assertEquals(Studio.HEAR, s.hearing)
            assertTrue("$id is heard", heard(s) > 0.01f)
            assertEquals("it is still sounding and its button says Stop", Studio.HEAR, s.hearing)
            // the second press stops it
            s.hear(); heard(s); assertNull(s.hearing)
            assertTrue("$id is silent again", heard(s) < 0.001f)
        }
        // heard to its end, it is over by itself
        s.hear(); made(s); repeat(40) { heard(s) }
        assertNull(s.hearing)
        // a flat wave: said, not silence
        val i = s.instrument as WaveInstrument
        s.setInstrument(i.copy(wave = i.wave.map { 0.0 })); s.hear()
        var n = 0; while (s.hearing != null && n++ < 400) Thread.sleep(10)
        assertTrue(s.line, s.line.contains("flat line"))
        // Play stops while one sound is heard, and the other way round
        s.hear("feel", 60)
        s.togglePlay(); assertNull(s.hearing); assertTrue(s.engine.playing); s.stop()
    }

    @Test fun playSaysWhyThereIsNothingToHear() = with { s, dir ->
        s.create(File(dir.parentFile, "empty"), "Empty")
        s.togglePlay()
        assertFalse(s.engine.playing)
        assertTrue(s.line, s.line.startsWith("There is nothing to hear yet"))
    }
}
