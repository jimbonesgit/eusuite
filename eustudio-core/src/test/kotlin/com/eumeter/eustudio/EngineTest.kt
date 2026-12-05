package com.eumeter.eustudio

import com.eumeter.eustudio.TestKit.SR
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EngineTest {

    @Test fun `a note sounds at its pitch`() {
        for (pitch in listOf(45, 57, 69, 81, 93)) {
            val r = Render.project(TestKit.one(listOf(Note(0.0, 2.0, pitch, 1.0))), null)
            val hz = Pitch.hz(pitch.toDouble())
            assertEquals("pitch $pitch", hz, TestKit.pitchByCrossings(TestKit.left(r), 0.1, 0.9), hz * 0.001)
        }
    }

    @Test fun `a drawn sine holds its own pitch and nothing else, at the level its gains say`() {
        val x = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 2.0, 69, 1.0))), null))
        // instrument gain 0.5, velocity 1, track 1, master 1, a centred pan plays both sides in full
        assertEquals(0.5, TestKit.strength(x, 440.0, 0.1, 0.9), 0.005)
        assertTrue(TestKit.strength(x, 880.0, 0.1, 0.9) < 0.001)
        assertTrue(TestKit.strength(x, 1320.0, 0.1, 0.9) < 0.001)
    }

    @Test fun `velocity, track gain and master gain each scale the level`() {
        val p = TestKit.one(listOf(Note(0.0, 2.0, 69, 0.5)), track = { it.copy(gain = 0.5) }).copy(masterGain = 0.5)
        assertEquals(0.5 * 0.5 * 0.5 * 0.5, TestKit.strength(TestKit.left(Render.project(p, null)), 440.0, 0.1, 0.9), 0.002)
    }

    @Test fun `a wave with corners played high has no false tones folded back`() {
        // a square at 3520 Hz: its overtones at 3, 5 … times would pass half the sample rate from the seventh on
        val x = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 2.0, 105, 1.0)), wave = TestKit.square()), null))
        val f = Pitch.hz(105.0)
        val fundamental = TestKit.strength(x, f, 0.1, 0.9)
        assertTrue(fundamental > 0.3)
        assertTrue("the third overtone is kept", TestKit.strength(x, 3 * f, 0.1, 0.9) > fundamental * 0.2)
        // where the 7th, 9th and 11th would fold back to
        for (k in listOf(7, 9, 11)) {
            val folded = Math.abs(SR - k * f)
            assertTrue("fold of overtone $k at $folded Hz", TestKit.strength(x, folded, 0.1, 0.9) < fundamental * 0.003)
        }
        // low down, the same wave keeps its corners: many overtones
        val low = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 2.0, 45, 1.0)), wave = TestKit.square()), null))
        assertTrue(TestKit.strength(low, 110.0 * 31, 0.1, 0.9) > TestKit.strength(low, 110.0, 0.1, 0.9) / 31 * 0.8)
    }

    @Test fun `the envelope rises, falls to its sustain, holds, and dies away after the note`() {
        // one beat at 60 a minute is one second
        val env = Envelope(attack = 0.2, decay = 0.2, sustain = 0.5, release = 0.4)
        val x = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 1.0, 69, 1.0)), tempo = 60.0, envelope = env), null))
        val full = 0.5
        assertEquals(full * 0.5, TestKit.peak(x, 0.095, 0.105).toDouble(), 0.03)   // halfway up
        assertEquals(full, TestKit.peak(x, 0.195, 0.21).toDouble(), 0.02)           // the top
        assertEquals(full * 0.75, TestKit.peak(x, 0.295, 0.305).toDouble(), 0.03)   // halfway down to the sustain
        assertEquals(full * 0.5, TestKit.peak(x, 0.6, 0.9).toDouble(), 0.01)        // held
        assertEquals(full * 0.25, TestKit.peak(x, 1.195, 1.205).toDouble(), 0.03)   // halfway through dying away
        assertEquals(0.0, TestKit.peak(x, 1.41, 9.0).toDouble(), 0.0)               // gone
    }

    @Test fun `a drawn loudness shape multiplies the note`() {
        val p = TestKit.one(listOf(Note(0.0, 2.0, 69, 1.0)), tempo = 60.0,
            instrument = { it.copy(drawnEnvelope = DrawnEnvelope(1.0, listOf(1.0, 0.0, 0.5))) })
        val x = TestKit.left(Render.project(p, null))
        assertEquals(0.25, TestKit.peak(x, 0.245, 0.255).toDouble(), 0.02)
        assertEquals(0.0, TestKit.peak(x, 0.499, 0.501).toDouble(), 0.01)
        assertEquals(0.25, TestKit.peak(x, 1.2, 1.9).toDouble(), 0.01)   // the last point is held
    }

    @Test fun `the low-pass filter takes the high overtones away`() {
        val open = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 2.0, 45, 1.0)), wave = TestKit.square()), null))
        val shut = TestKit.left(Render.project(TestKit.one(listOf(Note(0.0, 2.0, 45, 1.0)), wave = TestKit.square(), instrument = { it.copy(filter = Filter(300.0)) }), null))
        assertEquals(TestKit.strength(open, 110.0, 0.2, 0.9), TestKit.strength(shut, 110.0, 0.2, 0.9), 0.05)
        assertTrue(TestKit.strength(shut, 110.0 * 21, 0.2, 0.9) < TestKit.strength(open, 110.0 * 21, 0.2, 0.9) * 0.05)
    }

    @Test fun `notes begin and end without a click`() {
        val r = Render.project(TestKit.one(listOf(Note(0.0, 0.5, 69, 1.0), Note(1.0, 0.5, 76, 1.0), Note(1.0, 0.25, 60, 1.0))), null)
        val x = TestKit.left(r)
        assertEquals(0f, x[0], 0.01f)
        // the steepest a full-level sine of the highest note here can be, with room: nothing in the render is steeper
        val steepest = 2.0 * Math.PI * Pitch.hz(76.0) / SR * 1.0 * 1.5
        var worst = 0.0
        for (i in 1 until x.size) worst = maxOf(worst, Math.abs(x[i] - x[i - 1]).toDouble())
        assertTrue("steepest step $worst", worst < steepest)
        assertEquals(0f, x[x.size - 1], 0f)
    }

    @Test fun `a muted track is silent, and a solo silences the others`() {
        val notes = listOf(Note(0.0, 1.0, 69, 1.0))
        val muted = Render.project(TestKit.one(notes, track = { it.copy(mute = true) }), null)
        assertTrue(muted.samples.all { it == 0f })
        val two = TestKit.one(notes).let { p ->
            p.copy(tracks = p.tracks + Track("b", "B", "w", solo = true),
                arrangement = p.arrangement + Placement("b", "q", 0.0),
                patterns = p.patterns + ("q" to Pattern("q", "Q", 4.0, listOf(Note(0.0, 1.0, 81, 1.0)))))
        }
        val x = TestKit.left(Render.project(two, null))
        assertTrue(TestKit.strength(x, 440.0, 0.1, 0.4) < 0.001)
        assertEquals(0.5, TestKit.strength(x, 880.0, 0.1, 0.4), 0.01)
    }

    @Test fun `pan moves a track to one side`() {
        val r = Render.project(TestKit.one(listOf(Note(0.0, 1.0, 69, 1.0)), track = { it.copy(pan = -1.0) }), null)
        assertEquals(0.5, TestKit.strength(TestKit.left(r), 440.0, 0.1, 0.4), 0.01)
        assertTrue(TestKit.right(r).all { it == 0f })
        val half = Render.project(TestKit.one(listOf(Note(0.0, 1.0, 69, 1.0)), track = { it.copy(pan = 0.5) }), null)
        assertEquals(0.25, TestKit.strength(TestKit.left(half), 440.0, 0.1, 0.4), 0.01)
        assertEquals(0.5, TestKit.strength(TestKit.right(half), 440.0, 0.1, 0.4), 0.01)
    }

    @Test fun `several notes sound together`() {
        val chord = listOf(Note(0.0, 2.0, 60, 0.5), Note(0.0, 2.0, 64, 0.5), Note(0.0, 2.0, 67, 0.5), Note(0.0, 2.0, 72, 0.5))
        val x = TestKit.left(Render.project(TestKit.one(chord), null))
        for (n in chord) assertEquals(0.25, TestKit.strength(x, Pitch.hz(n.pitch.toDouble()), 0.1, 0.9), 0.02)
    }

    @Test fun `notes fall where the tempo and the timeline put them`() {
        // at 120 a minute a beat is half a second: the pattern placed at beat 4, its note on its beat 1, sounds from 2.5 s
        val p = TestKit.one(listOf(Note(1.0, 1.0, 69, 1.0))).let { it.copy(arrangement = listOf(Placement("a", "p", 4.0))) }
        val x = TestKit.left(Render.project(p, null))
        assertEquals(0f, TestKit.peak(x, 0.0, 2.4999), 0f)
        assertTrue(TestKit.peak(x, 2.5, 2.51) > 0.3f)
        assertTrue(TestKit.peak(x, 2.99, 3.0) > 0.3f)
        assertEquals(0f, TestKit.peak(x, 3.01, 9.0), 0f)
    }

    @Test fun `a placement longer than its pattern repeats it, a shorter one cuts it`() {
        val base = TestKit.one(listOf(Note(0.0, 0.5, 69, 1.0), Note(2.0, 2.0, 81, 1.0)), length = 4.0)
        val twice = TestKit.left(Render.project(base.copy(arrangement = listOf(Placement("a", "p", 0.0, 8.0))), null))
        assertTrue(TestKit.strength(twice, 440.0, 2.0, 2.25) > 0.4)      // beat 4: the first note again
        assertTrue(TestKit.strength(twice, 880.0, 3.1, 3.9) > 0.4)
        val cut = TestKit.left(Render.project(base.copy(arrangement = listOf(Placement("a", "p", 0.0, 3.0))), null))
        assertTrue(TestKit.strength(cut, 880.0, 1.05, 1.45) > 0.4)       // the long note starts at beat 2 …
        assertEquals(0f, TestKit.peak(cut, 1.51, 9.0), 0f)                // … and is let go where the placement ends, beat 3
    }

    @Test fun `the same project renders the same samples, whatever size the buffers asked for`() {
        val p = Starter.project("d").let { s ->
            s.copy(patterns = mapOf(
                "tune" to s.patterns.getValue("tune").copy(notes = listOf(Note(0.0, 1.0, 60), Note(1.0, 0.5, 64), Note(1.5, 2.0, 67), Note(2.25, 1.0, 72, 0.4))),
                "beat" to s.patterns.getValue("beat").copy(notes = listOf(Note(0.0, 0.25, 36), Note(1.0, 0.25, 38), Note(0.5, 0.25, 42), Note(2.0, 0.25, 36), Note(3.0, 0.25, 39), Note(3.5, 0.25, 46))),
            ))
        }
        val a = Render.project(p, null)
        val b = Render.project(p, null)
        assertTrue(a.peak > 0.2f)
        assertArrayEquals(a.samples.copyOf(a.frames * 2), b.samples.copyOf(b.frames * 2), 0f)
        // pulled in uneven pieces, as an audio line might
        val engine = Engine(SR)
        engine.setScore(Score.build(p, null))
        engine.play()
        val out = FloatArray(a.frames * 2)
        val piece = FloatArray(2000)
        var done = 0
        var k = 0
        while (done < a.frames) {
            val n = minOf(listOf(1, 37, 256, 300, 999, 64)[k++ % 6], a.frames - done)
            engine.render(piece, n)
            System.arraycopy(piece, 0, out, done * 2, n * 2)
            done += n
        }
        assertArrayEquals(a.samples.copyOf(a.frames * 2), out, 0f)
    }

    @Test fun `a recording is played at pitch, from its start to its end`() {
        val folder = TestKit.tempDir()
        val tone = FloatArray(SR) { (0.5 * Math.sin(2.0 * Math.PI * 440 * it / SR)).toFloat() }
        Wav.write(File(folder, "samples/a.wav"), tone, 1, SR)
        fun project(pitch: Int, inst: SamplerInstrument) = Project(
            tempo = 60.0, masterGain = 1.0, tracks = listOf(Track("t", "T", "s")), arrangement = listOf(Placement("t", "p", 0.0)),
            instruments = mapOf("s" to inst), patterns = mapOf("p" to Pattern("p", "P", 4.0, listOf(Note(0.0, 3.0, pitch, 1.0)))),
        )
        val plain = SamplerInstrument("s", "S", "samples/a.wav", rootPitch = 69, gain = 1.0)
        val same = TestKit.left(Render.project(project(69, plain), folder))
        assertEquals(440.0, TestKit.pitchByCrossings(same, 0.1, 0.9), 0.5)
        assertEquals(0.5, TestKit.strength(same, 440.0, 0.1, 0.9), 0.01)
        assertEquals(0f, TestKit.peak(same, 1.001, 9.0), 0f)                        // the recording is a second long
        val up = TestKit.left(Render.project(project(81, plain), folder))
        assertEquals(880.0, TestKit.pitchByCrossings(up, 0.1, 0.45), 1.0)
        assertEquals(0f, TestKit.peak(up, 0.501, 9.0), 0f)                          // an octave up it is over in half the time
        val part = TestKit.left(Render.project(project(69, plain.copy(start = 0.25, end = 0.5)), folder))
        assertEquals(0f, TestKit.peak(part, 0.251, 9.0), 0f)
        val looped = TestKit.left(Render.project(project(69, plain.copy(start = 0.25, end = 0.5, loop = true)), folder))
        assertTrue(TestKit.strength(looped, 440.0, 2.0, 2.9) > 0.4)                 // goes round for as long as the note is held
        assertEquals(0f, TestKit.peak(looped, 3.06, 9.0), 0f)
        // a recording at another sample rate still sounds at its own pitch
        Wav.write(File(folder, "samples/b.wav"), FloatArray(22050) { (0.5 * Math.sin(2.0 * Math.PI * 440 * it / 22050)).toFloat() }, 1, 22050)
        val other = TestKit.left(Render.project(project(69, plain.copy(sample = "samples/b.wav")), folder))
        assertEquals(440.0, TestKit.pitchByCrossings(other, 0.1, 0.9), 0.5)
    }

    @Test fun `the kit's pieces are strokes that ring out and stop`() {
        fun stroke(pitch: Int): FloatArray {
            val p = Project(tempo = 120.0, masterGain = 1.0, tracks = listOf(Track("d", "D", "kit")), arrangement = listOf(Placement("d", "p", 0.0)),
                instruments = mapOf("kit" to Starter.kit()), patterns = mapOf("p" to Pattern("p", "P", 4.0, listOf(Note(0.0, 0.1, pitch, 1.0)))))
            return TestKit.left(Render.project(p, null))
        }
        val kick = stroke(36)
        assertTrue(TestKit.peak(kick, 0.0, 0.1) > 0.4f)
        assertEquals(0f, kick[0], 0.01f)
        assertEquals(0f, TestKit.peak(kick, 0.36, 9.0), 0f)                         // its decay is 0.35 s, whatever the note's length
        // a kick is low, a hat is high: where most of each one's strength lies
        val hat = stroke(42)
        assertTrue(TestKit.peak(hat, 0.0, 0.05) > 0.05f)
        assertEquals(0f, TestKit.peak(hat, 0.06, 9.0), 0f)
        assertTrue(TestKit.strength(kick, 55.0, 0.05, 0.3) > 10 * TestKit.strength(kick, 8000.0, 0.05, 0.3))
        fun crossings(x: FloatArray, to: Int): Int { var n = 0; for (i in 1 until to) if ((x[i - 1] < 0) != (x[i] < 0)) n++; return n }
        assertTrue(crossings(hat, 2000) > 20 * crossings(kick, 2000))
        // a pitch the kit has no piece for is silent
        assertTrue(stroke(60).all { it == 0f })
    }

    @Test fun `the transport plays, stops without a click, seeks and goes round`() {
        val p = TestKit.one(listOf(Note(0.0, 4.0, 69, 1.0)))
        val engine = Engine(SR)
        engine.setScore(Score.build(p, null))
        val buf = FloatArray(SR * 4)
        engine.render(buf, 1000)
        assertTrue("silent until played", buf.take(2000).all { it == 0f })
        engine.play()
        engine.render(buf, SR / 2)
        assertEquals(1.0, engine.positionBeats, 0.001)
        assertTrue(Math.abs(buf[SR - 2]) + Math.abs(buf[SR - 4]) > 0.01f)
        engine.stop()
        engine.render(buf, 1000)
        // the note falls away over its release instead of stopping dead
        var worst = 0f
        for (i in 1 until 1000) worst = maxOf(worst, Math.abs(buf[i * 2] - buf[i * 2 - 2]))
        assertTrue(worst < 0.06f)
        assertEquals(0f, buf[1998], 0f)
        assertEquals(1.0, engine.positionBeats, 0.03)
        assertFalse(engine.playing)
        // going round: two beats of a loop played for five beats lands one beat in
        engine.setScore(Score.build(p.copy(loop = LoopRange(0.0, 2.0)), null))
        engine.looping = true
        engine.seekBeats(0.0)
        engine.play()
        engine.render(buf, SR / 2 * 5 / 2)
        engine.render(buf, SR / 2 * 5 / 2)
        assertEquals(1.0, engine.positionBeats, 0.001)
        assertTrue(engine.playing)
        // a new tempo keeps the place in the music
        engine.setScore(Score.build(p.copy(tempo = 60.0, loop = LoopRange(0.0, 2.0)), null))
        engine.render(buf, 1)
        assertEquals(1.0, engine.positionBeats, 0.001)
        // without the loop the piece ends by itself once its last note has died away
        engine.looping = false
        engine.render(buf, SR); engine.render(buf, SR); engine.render(buf, SR); engine.render(buf, SR)
        assertFalse(engine.playing)
    }

    @Test fun `notes played by hand sound until let go, with the transport stopped`() {
        val engine = Engine(SR)
        engine.setScore(Score.build(TestKit.one(emptyList()), null))
        val buf = FloatArray(SR * 2)
        engine.noteOn(0, 69, 1f)
        engine.render(buf, SR / 2)
        val x = FloatArray(SR / 2) { buf[it * 2] }
        assertEquals(0.5, TestKit.strength(x, 440.0, 0.1, 0.45), 0.01)
        engine.noteOff(0, 69)
        engine.render(buf, SR / 2)
        assertEquals(0f, buf[SR - 2], 0f)
        // a track that does not exist is ignored
        engine.noteOn(5, 69, 1f)
        engine.render(buf, 500)
        assertTrue(buf.take(1000).all { it == 0f })
    }

    @Test fun `the master's ceiling never lets a sample past one`() {
        val loud = TestKit.one(List(8) { Note(0.0, 2.0, 57 + it * 3, 1.0) }).copy(masterGain = 4.0)
        val r = Render.project(loud, null)
        assertTrue(r.peak > 1f)
        assertTrue(r.samples.all { Math.abs(it) <= 1f })
    }

    @Test fun `rendering makes no garbage`() {
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean ?: return
        val p = Starter.project("g").let { s ->
            s.copy(loop = LoopRange(0.0, 4.0), patterns = mapOf(
                "tune" to s.patterns.getValue("tune").copy(notes = List(16) { Note(it * 0.25, 0.5, 55 + it, 0.5) }),
                "beat" to s.patterns.getValue("beat").copy(notes = List(16) { Note(it * 0.25, 0.25, listOf(36, 42, 38, 46)[it % 4]) }),
            ))
        }
        val engine = Engine(SR)
        engine.setScore(Score.build(p, null))
        engine.looping = true
        engine.play()
        val buf = FloatArray(1024)
        repeat(3000) { engine.render(buf, 512) }   // warm: the loop has gone round many times
        val id = Thread.currentThread().id
        val before = bean.getThreadAllocatedBytes(id)
        repeat(3000) { k -> if (k % 100 == 0) { engine.noteOn(0, 60, 0.5f); engine.noteOff(0, 60) }; engine.render(buf, 512) }
        val made = bean.getThreadAllocatedBytes(id) - before
        // 35 seconds of sound: anything made per block or per note would be megabytes
        assertTrue("allocated $made bytes while rendering", made < 20_000)
    }

    @Test fun `the wav render is the piece, in a file any program reads`() {
        val folder = TestKit.tempDir()
        val out = File(folder, "out.wav")
        val r = Render.toWav(TestKit.one(listOf(Note(0.0, 1.0, 69, 1.0))), null, out)
        val back = Wav.read(out)
        assertEquals(2, back.channels); assertEquals(SR, back.sampleRate); assertEquals(r.frames, back.mono.size)
        assertEquals(440.0, TestKit.pitchByCrossings(back.mono, 0.1, 0.45), 0.5)
    }
}
