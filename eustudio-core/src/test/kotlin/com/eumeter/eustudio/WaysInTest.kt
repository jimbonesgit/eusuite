package com.eumeter.eustudio

import com.eumeter.eustudio.TestKit.SR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WaysInTest {

    @Test fun `a hummed line becomes its notes`() {
        val line = listOf(60.0 to 0.4, 62.0 to 0.4, 64.0 to 0.4, 60.0 to 0.8, 67.0 to 0.5)
        val sung = Hum.notes(TestKit.hum(line), SR)
        assertEquals(sung.toString(), 5, sung.size)
        var t = 0.2
        for ((k, n) in sung.withIndex()) {
            assertEquals("pitch of note $k", line[k].first, n.pitch, 0.25)
            assertEquals("start of note $k", t, n.start, 0.04)
            assertEquals("length of note $k", line[k].second, n.length, 0.06)
            t += line[k].second + 0.06
        }
    }

    @Test fun `low and high voices, a little out of tune, and notes joined without a breath`() {
        val low = Hum.notes(TestKit.hum(listOf(43.3 to 0.5, 45.3 to 0.5, 48.3 to 0.5)), SR)
        assertEquals(listOf(43, 45, 48), low.map { Math.round(it.pitch).toInt() })
        val high = Hum.notes(TestKit.hum(listOf(76.0 to 0.3, 79.0 to 0.3, 84.0 to 0.3)), SR)
        assertEquals(listOf(76, 79, 84), high.map { Math.round(it.pitch).toInt() })
        val joined = Hum.notes(TestKit.hum(listOf(60.0 to 0.4, 64.0 to 0.4, 62.0 to 0.4), gap = 0.0), SR)
        assertEquals(joined.toString(), listOf(60, 64, 62), joined.map { Math.round(it.pitch).toInt() })
        assertEquals(0.6, joined[1].start, 0.05)
    }

    @Test fun `silence, noise and a too-short take give no notes`() {
        assertEquals(emptyList<SungNote>(), Hum.notes(FloatArray(SR), SR))
        val rnd = java.util.Random(3)
        assertEquals(emptyList<SungNote>(), Hum.notes(FloatArray(SR) { (rnd.nextGaussian() * 0.2).toFloat() }, SR))
        assertEquals(emptyList<SungNote>(), Hum.notes(FloatArray(100), SR))
    }

    @Test fun `sung notes go to the grid, and what was sung is kept beside them`() {
        // at 120 a minute a beat is half a second; sung a little late, a little long, a little flat
        val sung = listOf(SungNote(1.02, 0.47, 59.8), SungNote(1.55, 0.21, 62.3), SungNote(1.77, 0.3, 64.1), SungNote(2.52, 1.4, 67.0))
        val h = Hum.toPattern(sung, tempo = 120.0, grid = 0.5)
        assertEquals(listOf(Note(0.0, 1.0, 60), Note(1.0, 0.5, 62), Note(1.5, 0.5, 64), Note(3.0, 3.0, 67)), h.notes)
        assertEquals(8.0, h.length, 0.0)
        assertEquals(HeardNote(0.0, 0.94, 59.8), h.heard[0])
        assertEquals(HeardNote(1.06, 0.42, 62.3), h.heard[1])
        // from the take's own start instead of the first note
        assertEquals(2.0, Hum.toPattern(sung, 120.0, 0.5, fromFirst = false).notes[0].start, 0.0)
        // two quick notes the grid would put on one line: the second moves a step on
        val quick = Hum.toPattern(listOf(SungNote(0.0, 0.1, 60.0), SungNote(0.1, 0.1, 62.0)), 120.0, 1.0)
        assertEquals(listOf(Note(0.0, 1.0, 60), Note(1.0, 1.0, 62)), quick.notes)
    }

    @Test fun `a hum goes all the way to a pattern that plays the same tune`() {
        val line = listOf(57.0 to 0.45, 60.0 to 0.45, 64.0 to 0.95)
        val h = Hum.toPattern(Hum.notes(TestKit.hum(line, gap = 0.05), SR), tempo = 120.0, grid = 0.25)
        assertEquals(listOf(57, 60, 64), h.notes.map { it.pitch })
        assertEquals(listOf(0.0, 1.0, 2.0), h.notes.map { it.start })
        val p = TestKit.one(h.notes, length = h.length)
        val x = TestKit.left(Render.project(p, null))
        assertEquals(Pitch.hz(60.0), TestKit.pitchByCrossings(x, 0.55, 0.95), 1.0)
    }

    // ── tapping ──────────────────────────────────────────────────────────

    /** Taps on a desk: short bursts that die away in a few hundredths of a second, over a little room noise. */
    private fun taps(times: List<Double>, seed: Long = 5): FloatArray {
        val rnd = java.util.Random(seed)
        val out = FloatArray(((times.last() + 0.5) * SR).toInt()) { (rnd.nextGaussian() * 0.002).toFloat() }
        for (t in times) {
            val at = (t * SR).toInt()
            for (i in 0 until 3000) out[at + i] += (rnd.nextGaussian() * 0.4 * Math.exp(-i / 400.0)).toFloat()
        }
        return out
    }

    @Test fun `taps in a recording are found where they fell`() {
        val times = listOf(0.3, 0.9, 1.2, 1.5, 2.1, 2.25, 2.7)
        val found = Tap.onsets(taps(times), SR)
        assertEquals(found.toString(), times.size, found.size)
        for (k in times.indices) assertEquals(times[k], found[k], 0.012)
        assertEquals(emptyList<Double>(), Tap.onsets(FloatArray(SR), SR))
    }

    @Test fun `the tempo a person kept is found from their taps, steady or not quite`() {
        val beat = 60.0 / 96
        val steady = listOf(0.0, 1.0, 1.5, 2.0, 3.0, 4.0, 4.5, 5.0, 6.0, 7.0).map { it * beat }
        assertEquals(96.0, Tap.tempo(steady)!!, 0.01)
        val rnd = java.util.Random(11)
        val human = steady.map { it + rnd.nextGaussian() * 0.012 }
        assertEquals(96.0, Tap.tempo(human)!!, 1.5)
        // plain beats, fast and slow
        assertEquals(140.0, Tap.tempo(List(8) { it * 60.0 / 140 })!!, 0.01)
        assertEquals(72.0, Tap.tempo(List(8) { it * 60.0 / 72 })!!, 0.01)
        assertNull(Tap.tempo(listOf(0.0, 0.5)))
    }

    @Test fun `taps become a pattern on the grid`() {
        val beat = 60.0 / 100
        val times = listOf(0.5, 0.5 + beat * 1.02, 0.5 + beat * 1.49, 0.5 + beat * 2.0, 0.5 + beat * 3.03, 0.5 + beat * 4.0)
        val h = Tap.toPattern(times, tempo = 100.0, grid = 0.25, pitch = 36)
        assertEquals(listOf(0.0, 1.0, 1.5, 2.0, 3.0, 4.0), h.notes.map { it.start })
        assertTrue(h.notes.all { it.pitch == 36 && it.length == 0.25 })
        assertEquals(8.0, h.length, 0.0)
        assertEquals(6, h.heard.size)
        assertEquals(1.02, h.heard[1].start, 0.001)
        // recording to pattern in one go
        val found = Tap.onsets(taps(times), SR)
        val whole = Tap.toPattern(found, Tap.tempo(found)!!, 0.25, 38)
        assertEquals(listOf(0.0, 1.0, 1.5, 2.0, 3.0, 4.0), whole.notes.map { it.start })
    }

    // ── notes played in time ─────────────────────────────────────────────

    @Test fun `keys going down and up in time become notes, set on the grid of a pattern that goes round`() {
        val take = NoteTake()
        take.noteOn(60, 0.9, 0.02); take.noteOn(64, 0.7, 0.03)
        take.noteOff(60, 0.98); take.noteOff(64, 2.1)
        take.noteOn(67, 0.5, 3.9)
        take.noteOn(67, 0.6, 3.95)     // struck again before it came up
        take.noteOff(72, 5.0)          // a key that never went down
        val notes = take.finish(4.4)
        assertEquals(4, notes.size)
        assertEquals(Note(0.02, 0.96, 60, 0.9), notes[0].copy(length = Math.round(notes[0].length * 100) / 100.0))
        assertEquals(0.45, notes[3].length, 1e-9)
        val grid = NoteTake.onGrid(notes, 0.5, 4.0)
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), grid.map { it.start })     // 3.9 and 3.95 are nearest the pattern's beginning
        assertEquals(listOf(1.0, 2.0, 0.5, 0.5), grid.map { it.length })
    }

    // ── the tools ────────────────────────────────────────────────────────

    private fun run(vararg args: String): Pair<Int, String> { val b = StringBuilder(); return Tool.run(args.toList(), b) to b.toString() }

    @Test fun `the tools make, check, describe and render a project`() {
        val folder = File(TestKit.tempDir(), "first")
        assertEquals(0, run("new", folder.path, "First idea").first)
        assertTrue(File(folder, "FORMAT.md").isFile)
        assertEquals(0 to "ok: nothing wrong\n", run("validate", folder.path))
        assertEquals(1, run("new", folder.path).first)

        File(folder, "patterns/tune.json").writeText("""{ "name": "Tune", "length": 4, "notes": [
            { "start": 0, "length": 1, "pitch": 60 }, { "start": 1, "length": 1, "pitch": 64 }, { "start": 2, "length": 2, "pitch": 67 } ] }""")
        File(folder, "patterns/beat.json").writeText("""{ "name": "Beat", "length": 4, "notes": [
            { "start": 0, "length": 0.25, "pitch": 36 }, { "start": 2, "length": 0.25, "pitch": 38 } ] }""")
        val (code, said) = run("describe", folder.path)
        assertEquals(0, code)
        for (want in listOf("\"First idea\": 100 beats a minute, 4/4", "It lasts 1 bars (4 beats, 2.4 seconds)", "1. Melody [melody]: played by Soft wave [soft-wave]",
            "bar 1 to bar 2: Tune [tune], 3 notes", "Tune [tune]: 4 beats (1 bars); 3 notes, C4 to G4; in order (pitch@beat): C4@0 E4@1 G4@2", "Kick on C2 (36)"))
            assertTrue("expected \"$want\" in\n$said", said.contains(want))

        val wav = File(folder, "out.wav")
        val (rc, rs) = run("render", folder.path, wav.path)
        assertEquals(rs, 0, rc)
        assertTrue(rs, rs.contains("seconds, loudest sample 0."))
        assertTrue(Wav.read(wav).seconds > 2.4)

        File(folder, "project.json").writeText(File(folder, "project.json").readText().replace("\"tempo\": 100", "\"tempo\": 1000"))
        val (vc, vs) = run("validate", folder.path)
        assertEquals(1, vc)
        assertEquals("project.json: tempo: must be a number from 20 to 400 (found 1000)\n1 problem\n", vs)
        assertEquals(2, run("sing").first)
        assertEquals(1, run("validate", File(folder, "nowhere").path).first)
    }

    @Test fun `what changed between two readings is said in a line`() {
        val a = Starter.project("c")
        assertNull(Describe.changes(a, a))
        val tune = a.patterns.getValue("tune")
        val b = a.copy(tempo = 120.0, patterns = a.patterns + ("tune" to tune.copy(notes = listOf(Note(0.0, 1.0, 60)))),
            tracks = a.tracks.map { if (it.id == "drums") it.copy(mute = true) else it })
        assertEquals("tempo 100 → 120; track Drums: muted; pattern Tune: 0 → 1 note", Describe.changes(a, b))
        val c = b.copy(instruments = b.instruments + ("soft-wave" to (b.instruments.getValue("soft-wave") as WaveInstrument).copy(wave = TestKit.sine(16))),
            patterns = b.patterns + ("bass" to Pattern("bass", "Bass", 4.0)), arrangement = b.arrangement + Placement("melody", "bass", 4.0), key = "A minor")
        assertEquals("key A minor; instrument Soft wave changed (its wave); new pattern Bass (0 notes); timeline: 2 → 3 placements", Describe.changes(b, c))
    }
}
