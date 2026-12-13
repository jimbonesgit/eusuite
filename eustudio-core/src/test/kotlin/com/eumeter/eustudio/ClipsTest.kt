package com.eumeter.eustudio

import com.eumeter.eustudio.TestKit.SR
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Recordings placed on the timeline: played as themselves at their place, trimmed, with the notes, through the track's effects, and in the files. */
class ClipsTest {

    /** A second and a half of a 330 Hz tone that grows from nothing to 0.5: every sample of it is unlike its neighbours, so a wrong place shows. */
    private fun take(folder: File, name: String = "take-1", rate: Int = SR, seconds: Double = 1.5): FloatArray {
        val n = (seconds * rate).toInt()
        val x = FloatArray(n) { (0.5 * it / n * Math.sin(2.0 * Math.PI * 330.0 * it / rate)).toFloat() }
        Wav.write(File(folder, "samples/$name.wav"), x, 1, rate)
        // as it is read back (16 bits)
        return Wav.read(File(folder, "samples/$name.wav")).mono
    }

    /** One track with no instrument, and [clips] on it. Tempo 120: a beat is half a second, 22050 frames. */
    private fun project(vararg clips: Clip, track: (Track) -> Track = { it }): Project =
        Project(name = "t", tempo = 120.0, masterGain = 1.0, tracks = listOf(track(Track("v", "Voice", ""))), clips = clips.toList())

    @Test fun `a recording plays as itself at its place on the timeline`() {
        val folder = TestKit.tempDir()
        val x = take(folder)
        val r = Render.project(project(Clip("v", "samples/take-1.wav", at = 2.0, length = 1.5)), folder)
        val l = TestKit.left(r); val rt = TestKit.right(r)
        // nothing before beat 2 (one second in), then the recording sample for sample, on both sides
        assertTrue((0 until SR).all { l[it] == 0f })
        for (i in 300 until x.size - 300) assertEquals("at $i", x[i], l[SR + i], 0f)
        assertArrayEquals(l, rt, 0f)
        // its first and last moment are faded, never cut: it begins and ends at nothing
        assertTrue(Math.abs(l[SR + x.size - 1]) <= Math.abs(x[x.size - 1]) / 100 + 1e-6f)
        // the piece ends where the recording ends
        assertEquals(2.5, r.seconds, 0.01)
        assertEquals(5.0, project(Clip("v", "samples/take-1.wav", at = 2.0, length = 1.5)).endBeats, 1e-9)
    }

    @Test fun `a trimmed recording plays only its part, and its level is its own times the track's`() {
        val folder = TestKit.tempDir()
        val x = take(folder)
        val c = Clip("v", "samples/take-1.wav", at = 0.0, start = 0.5, length = 0.25, gain = 0.5)
        val r = Render.project(project(c, track = { it.copy(gain = 0.5, pan = -1.0) }), folder)
        val l = TestKit.left(r)
        for (i in 300 until SR / 4 - 300) assertEquals(x[SR / 2 + i] * 0.25f, l[i], 1e-7f)
        assertEquals(0.25, r.seconds, 0.01)
        // panned hard left, the right side has none of it
        assertTrue(TestKit.right(r).all { it == 0f })
        // muted, nothing
        assertEquals(0f, Render.project(project(c, track = { it.copy(mute = true) }), folder).peak, 0f)
    }

    @Test fun `a recording keeps its speed when the tempo changes, and only its place moves`() {
        val folder = TestKit.tempDir()
        take(folder)
        val p = project(Clip("v", "samples/take-1.wav", at = 2.0, length = 1.0)).copy(tempo = 60.0)
        val l = TestKit.left(Render.project(p, folder))
        assertTrue((0 until 2 * SR).all { l[it] == 0f })
        assertEquals(330.0, TestKit.pitchByCrossings(l, 2.3, 2.9), 0.5)
        // one second of it is one beat at 60
        assertEquals(3.0, p.endBeats, 1e-9)
    }

    @Test fun `a recording made at another rate plays at its own speed and pitch`() {
        val folder = TestKit.tempDir()
        take(folder, "slow", rate = 22050)
        val r = Render.project(project(Clip("v", "samples/slow.wav", at = 0.0, length = 1.5)), folder)
        assertEquals(330.0, TestKit.pitchByCrossings(TestKit.left(r), 0.5, 1.4), 0.5)
        assertEquals(1.5, r.seconds, 0.01)
    }

    @Test fun `the transport started in the middle of a recording plays it from there, and round a loop`() {
        val folder = TestKit.tempDir()
        val x = take(folder)
        val p = project(Clip("v", "samples/take-1.wav", at = 0.0, length = 1.5)).copy(loop = LoopRange(1.0, 2.0))
        val engine = Engine(SR)
        engine.setScore(Score.build(p, folder, SR))
        engine.seekBeats(1.0)
        engine.play()
        val buf = FloatArray(SR * 2)
        engine.render(buf, SR / 4)
        // from beat 1 (half a second into it); it fades in over its first moment, never starting with a jump
        assertTrue(Math.abs(buf[0]) < 0.01f)
        for (i in 300 until SR / 4) assertEquals(x[SR / 2 + i], buf[i * 2], 0f)
        // stopped, it falls away over a moment instead of being cut, and then there is nothing
        engine.stop()
        engine.render(buf, 1024)
        var step = 0f
        for (i in 1 until 1024) step = maxOf(step, Math.abs(buf[i * 2] - buf[(i - 1) * 2]))
        assertTrue("a jump of $step", step < 0.06f)
        assertTrue((300 until 1024).all { buf[it * 2] == 0f })
        // looping from beat 1 to beat 2: after half a second it is back at beat 1
        engine.looping = true
        engine.seekBeats(1.0); engine.play()
        engine.render(buf, SR)
        for (i in 300 until SR / 2 - 300) assertEquals(x[SR / 2 + i], buf[(SR / 2 + i) * 2], 0f)
    }

    @Test fun `a recording goes through its track's effects with the notes the track plays`() {
        val folder = TestKit.tempDir()
        take(folder)
        val notes = listOf(Note(0.0, 1.0, 81, 1.0))
        val base = TestKit.one(notes)
        val clip = Clip("a", "samples/take-1.wav", at = 0.0, length = 1.5)
        val both = TestKit.left(Render.project(base.copy(clips = listOf(clip)), folder))
        // the note (880 Hz) and the recording (330 Hz) are both there
        assertTrue(TestKit.strength(both, 880.0, 0.1, 0.45) > 0.3)
        assertTrue(TestKit.strength(both, 330.0, 0.9, 1.4) > 0.2)
        // a high-pass on the track takes the recording's low tone away; an echo makes the piece outlast it
        val thin = TestKit.left(Render.project(base.copy(clips = listOf(clip), tracks = base.tracks.map { it.copy(effects = listOf(FilterEffect(true, 4000.0))) }), folder))
        assertTrue(TestKit.strength(thin, 330.0, 0.9, 1.4) < 0.01)
        val echoed = Render.project(project(clip.copy(track = "v"), track = { it.copy(effects = listOf(DelayEffect(time = 0.5))) }), folder)
        assertTrue("${echoed.seconds} s", echoed.seconds > 2.5)
        assertTrue(TestKit.peak(TestKit.left(echoed), 1.6, 1.9) > 0.05f)
    }

    @Test fun `the piece with recordings is the same from the engine a sound card pulls as from the export`() {
        val folder = TestKit.tempDir()
        take(folder)
        val p = TestKit.one(listOf(Note(0.0, 1.0, 69, 1.0), Note(2.0, 1.0, 72, 1.0))).copy(clips = listOf(
            Clip("a", "samples/take-1.wav", at = 0.5, start = 0.2, length = 1.0), Clip("a", "samples/take-1.wav", at = 1.0, length = 1.5, gain = 0.5)),
            masterEffects = listOf(ReverbEffect()))
        val export = Render.project(p, folder)
        val engine = Engine(SR)
        engine.setScore(Score.build(p, folder, SR))
        engine.play()
        val live = FloatArray(export.frames * 2)
        val buf = FloatArray(2048)
        val sizes = intArrayOf(5, 1000, 64, 333)
        var at = 0; var k = 0
        while (at < export.frames) { val n = minOf(sizes[k++ % 4], export.frames - at); engine.render(buf, n); System.arraycopy(buf, 0, live, at * 2, n * 2); at += n }
        assertArrayEquals(export.samples.copyOf(export.frames * 2), live, 0f)
    }

    @Test fun `recordings on the timeline are written into project json and read back the same`() {
        val folder = TestKit.tempDir()
        take(folder)
        val plain = TestKit.one(listOf(Note(0.0, 1.0, 69)))
        assertFalse(ProjectFiles.projectJson(plain).contains("clips"))
        val p = plain.copy(tracks = plain.tracks + Track("v", "Voice", ""), clips = listOf(
            Clip("v", "samples/take-1.wav", at = 4.0, start = 0.25, length = 1.0, gain = 0.8), Clip("a", "samples/take-1.wav", at = 0.0, length = 1.5, extra = mapOf("who" to "me"))))
        ProjectFiles.write(folder, p)
        val back = ProjectFiles.read(folder)
        assertTrue(back.errors.toString(), back.errors.isEmpty())
        // written in the order of the tracks, then of time
        assertEquals(p.copy(clips = p.clips.reversed()), back.project)
        val text = File(folder, "project.json").readText()
        assertTrue(text, text.contains("{ \"track\": \"v\", \"file\": \"samples/take-1.wav\", \"at\": 4, \"start\": 0.25, \"length\": 1, \"gain\": 0.8 }"))
        // the track without an instrument is written without one, and is no problem
        assertTrue(text, text.contains("{ \"id\": \"v\", \"name\": \"Voice\", \"gain\": 1"))
        // the watcher's stamp changes when a recording's file does
        val stamp = ProjectFiles.stamp(folder)
        take(folder, seconds = 1.0)
        assertTrue(stamp != ProjectFiles.stamp(folder))
    }

    @Test fun `what is wrong with a recording on the timeline is said with its place, and the rest still loads`() {
        val folder = TestKit.tempDir()
        take(folder)
        ProjectFiles.write(folder, TestKit.one(listOf(Note(0.0, 1.0, 69))))
        val f = File(folder, "project.json")
        f.writeText(f.readText().trimEnd().removeSuffix("}") + """, "clips": [
            { "track": "a", "file": "samples/take-1.wav", "at": 0 },
            { "track": "a", "file": "samples/take-1.wav", "at": 1, "start": 1, "length": 3 },
            { "track": "nobody", "file": "samples/take-1.wav", "at": 0 },
            { "track": "a", "file": "samples/gone.wav", "at": 0, "length": 2 },
            { "track": "a", "file": "../outside.wav", "at": 0, "length": 2 },
            { "track": "a", "file": "samples/take-1.wav", "at": 2, "start": 9 }
        ] }""")
        val back = ProjectFiles.read(folder)
        val said = back.errors.map { it.toString() }
        assertTrue(said.toString(), said.any { it.startsWith("project.json: clips[1].length: is more than is left of the recording after \"start\" (0.5 s)") })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: clips[2].track: there is no track with the id \"nobody\"") })
        assertTrue(said.toString(), said.any { it == "project.json: clips[3].file: there is no file samples/gone.wav" })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: clips[4].file: must be a path inside the project folder") })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: clips[5].start: is past the end of the recording (1.5 s long)") })
        assertEquals(5, said.size)
        val clips = back.project!!.clips
        // a length not written is the whole of the recording; one too long is what is left of it
        assertEquals(1.5, clips[0].length, 0.0)
        assertEquals(0.5, clips[1].length, 0.0)
        // it still plays, without what cannot be played
        val r = Render.project(back.project!!, folder)
        assertTrue(r.samples.all { it.isFinite() } && r.peak > 0.1f)
    }

    @Test fun `an instrument deleted takes its tracks' recordings with it, and two hands and the words follow`() {
        val folder = TestKit.tempDir()
        take(folder)
        val base = TestKit.one(listOf(Note(0.0, 1.0, 69)))
        val clip = Clip("a", "samples/take-1.wav", at = 2.0, length = 1.5)
        val p = base.copy(clips = listOf(clip))
        assertTrue(Removal.instrument(p, "w").clips.isEmpty())
        assertTrue(Removal.askInstrument(p, "w"), Removal.askInstrument(p, "w").contains("and the 2 blocks placed on it"))
        assertEquals("recordings on the timeline: 0 → 1", Describe.changes(base, p))
        assertEquals("a recording on the timeline moved or trimmed", Describe.changes(p, p.copy(clips = listOf(clip.copy(at = 3.0)))))
        assertEquals(listOf(clip), Merge.three(base, p, base.copy(tempo = 90.0)).clips)
        val words = Describe.project(p)
        assertTrue(words, words.contains("bar 1 beat 3 to bar 2 beat 2: the recording samples/take-1.wav, 1.5 s of it"))
        assertTrue(Describe.project(Project(tracks = listOf(Track("v", "Voice", "")))).contains("Voice [v]: no instrument (it plays the recordings placed on it)"))
    }
}
