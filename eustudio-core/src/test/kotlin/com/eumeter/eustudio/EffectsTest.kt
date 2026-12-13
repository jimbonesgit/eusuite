package com.eumeter.eustudio

import com.eumeter.eustudio.TestKit.SR
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The effects as numbers: what each does to a click, a tone and to silence,
 * that none ever gives a sample that is not a number, that one switched off
 * changes no sample, and that the piece comes out the same from the engine a
 * sound card pulls as from the export.
 */
class EffectsTest {

    private val all: List<Effect> = listOf(FilterEffect(), FilterEffect(high = true), DelayEffect(), ReverbEffect(), CompressorEffect(), LimiterEffect())

    private fun fx(e: Effect, tempo: Double = 120.0): Fx = Fx.make(e, SR).also { it.set(e, tempo) }

    /** [x] through [f], a buffer of [block] at a time, as the engine hands it over. */
    private fun run(f: Fx, x: FloatArray, block: Int = 256): FloatArray {
        val out = x.copyOf()
        val piece = FloatArray(block)
        var at = 0
        while (at < out.size) {
            val n = minOf(block, out.size - at)
            System.arraycopy(out, at, piece, 0, n)
            f.process(piece, null, n)
            System.arraycopy(piece, 0, out, at, n)
            at += n
        }
        return out
    }

    private fun click(frames: Int) = FloatArray(frames).also { it[0] = 1f }
    private fun tone(hz: Double, amp: Double, frames: Int) = FloatArray(frames) { (amp * Math.sin(2.0 * Math.PI * hz * it / SR)).toFloat() }
    private fun noise(amp: Float, frames: Int, seed: Long = 3) = java.util.Random(seed).let { r -> FloatArray(frames) { (r.nextFloat() * 2f - 1f) * amp } }
    private fun energy(x: FloatArray, from: Int, to: Int): Double { var e = 0.0; for (i in from until minOf(to, x.size)) e += x[i].toDouble() * x[i]; return e }

    // ── each effect alone ────────────────────────────────────────────────

    @Test fun `silence in gives silence out, from every effect, in one channel and in two`() {
        for (e in all) {
            val f = fx(e)
            val l = FloatArray(SR); val r = FloatArray(SR)
            f.process(l, null, l.size)
            assertTrue("${e.type}: one channel", l.all { it == 0f })
            f.process(l, r, l.size)
            assertTrue("${e.type}: two channels", l.all { it == 0f } && r.all { it == 0f })
            assertTrue("${e.type} holds nothing", f.idle)
        }
    }

    @Test fun `after a sound has gone through and died away each effect holds nothing again, and gives exact silence`() {
        for (e in all) {
            val f = fx(e)
            val x = FloatArray(SR * 40)
            System.arraycopy(noise(0.5f, SR / 2), 0, x, 0, SR / 2)
            val y = run(f, x)
            assertFalse("${e.type} held something while it sounded", fx(e).also { it.process(noise(0.5f, 4096), null, 4096) }.idle)
            assertTrue("${e.type} came to rest", f.idle)
            assertTrue("${e.type} ends in exact silence", (y.size - SR until y.size).all { y[it] == 0f })
        }
    }

    @Test fun `no effect ever gives a sample that is not a number, at the ends of every setting, fed far too loud`() {
        val extremes: List<Effect> = listOf(
            FilterEffect(false, 20.0, 1.0), FilterEffect(false, 20000.0, 1.0), FilterEffect(true, 20.0, 1.0), FilterEffect(true, 20000.0, 0.0),
            DelayEffect(time = 0.001, feedback = 0.9, mix = 1.0), DelayEffect(time = 2.0, feedback = 0.9, mix = 1.0), DelayEffect(beats = 16.0, feedback = 5.0, mix = 9.0),
            ReverbEffect(1.0, 0.0, 1.0), ReverbEffect(0.0, 1.0, 1.0), ReverbEffect(7.0, -3.0, 4.0),
            CompressorEffect(0.001, 20.0, 0.0001, 0.001, 4.0), CompressorEffect(1.0, 1.0, 1.0, 5.0, 0.0), CompressorEffect(-1.0, 1000.0, 0.0, 0.0, 99.0),
            LimiterEffect(0.01, 0.001), LimiterEffect(1.0, 5.0),
        )
        for (e in extremes) {
            val f = fx(e)
            val l = noise(4f, SR * 3, 5); val r = noise(4f, SR * 3, 6)
            var at = 0
            val a = FloatArray(333); val b = FloatArray(333)
            while (at < l.size) {
                val n = minOf(333, l.size - at)
                System.arraycopy(l, at, a, 0, n); System.arraycopy(r, at, b, 0, n)
                f.process(a, b, n)
                for (i in 0 until n) assertTrue("$e at $at", a[i].isFinite() && b[i].isFinite())
                at += n
            }
        }
    }

    @Test fun `a low-pass keeps the low tone and takes the high one away, a high-pass the other way round`() {
        val low = tone(100.0, 0.5, SR); val high = tone(8000.0, 0.5, SR)
        val lp = FilterEffect(false, 1000.0); val hp = FilterEffect(true, 1000.0)
        assertEquals(0.5, TestKit.strength(run(fx(lp), low), 100.0, 0.2, 0.9), 0.01)
        assertTrue(TestKit.strength(run(fx(lp), high), 8000.0, 0.2, 0.9) < 0.5 * 0.03)
        assertEquals(0.5, TestKit.strength(run(fx(hp), high), 8000.0, 0.2, 0.9), 0.01)
        assertTrue(TestKit.strength(run(fx(hp), low), 100.0, 0.2, 0.9) < 0.5 * 0.03)
        // at the cutoff itself, with no resonance, both let through 0.707 of the tone (3 dB down)
        val at = tone(1000.0, 0.5, SR)
        assertEquals(0.5 * 0.7071, TestKit.strength(run(fx(lp), at), 1000.0, 0.2, 0.9), 0.005)
        assertEquals(0.5 * 0.7071, TestKit.strength(run(fx(hp), at), 1000.0, 0.2, 0.9), 0.005)
        // resonance is a peak there
        assertTrue(TestKit.strength(run(fx(lp.copy(resonance = 0.8)), at), 1000.0, 0.2, 0.9) > 0.5 * 3)
    }

    @Test fun `a delay answers a click with echoes, each as much quieter as its feedback says`() {
        val e = DelayEffect(time = 0.1, feedback = 0.5, mix = 0.4)
        val y = run(fx(e), click(SR))
        val d = 4410
        assertEquals(1f, y[0], 0f)                 // the sound itself passes untouched
        assertEquals(0.4f, y[d], 1e-7f)            // the first echo, as loud as the mix says
        assertEquals(0.2f, y[2 * d], 1e-7f)        // then half of that
        assertEquals(0.1f, y[3 * d], 1e-7f)
        // and nothing anywhere between
        for (i in y.indices) if (i % d != 0) assertEquals("at $i", 0f, y[i], 0f)
        // the energy of it all: 1 + 0.4² (1 + ¼ + 1/16 + …) as far as a second reaches
        assertEquals(1.0 + 0.16 * (1 - Math.pow(0.25, 9.0)) / 0.75, energy(y, 0, y.size), 1e-5)
    }

    @Test fun `a delay written in beats follows the tempo`() {
        val e = DelayEffect(time = 0.3, beats = 0.5)
        assertEquals(0.25, e.seconds(120.0), 1e-12)
        assertEquals(0.5, e.seconds(60.0), 1e-12)
        assertEquals(0.3, e.copy(beats = null).seconds(60.0), 1e-12)
        val y = run(fx(e, tempo = 60.0), click(SR))
        assertEquals(e.mix.toFloat(), y[SR / 2], 1e-7f)
        // never longer than the line it has
        assertEquals(DelayEffect.MAX_TIME, e.copy(beats = 16.0).seconds(60.0), 0.0)
    }

    @Test fun `a room answers a click with a tail that dies away, longer in a larger room`() {
        fun tail(size: Double, damp: Double = 0.5): FloatArray = run(fx(ReverbEffect(size, damp, 1.0)), click(SR * 6))
        val small = tail(0.2); val large = tail(0.9)
        // the click itself passes untouched, and the room answers only after its shortest echo
        assertEquals(1f, small[0], 0f)
        assertTrue((1 until 1000).all { small[it] == 0f })
        assertTrue(energy(small, 1000, SR) > 1e-4)
        // it only ever dies away: each half second holds less than the one before
        for (room in listOf(small, large)) {
            var before = energy(room, 1000, SR / 2)
            for (k in 1 until 6) {
                val now = energy(room, k * SR / 2, (k + 1) * SR / 2)
                assertTrue("half second $k: $now after $before", now < before * 0.9 || before < 1e-12)
                before = now
            }
        }
        // the larger room still rings where the smaller is long gone
        assertTrue(energy(large, SR, 2 * SR) > energy(small, SR, 2 * SR) * 50)
        // more damping takes the tail's brightness (and so its energy) sooner
        assertTrue(energy(tail(0.9, 1.0), SR, 2 * SR) < energy(tail(0.9, 0.0), SR, 2 * SR))
        // no room at all (mix 0) is the sound itself, sample for sample
        val x = noise(0.5f, SR)
        assertArrayEquals(x, run(fx(ReverbEffect(0.9, 0.5, 0.0)), x), 0f)
        // in two channels the two sides of the room differ, as they do for two ears
        val f = fx(ReverbEffect(0.6, 0.5, 1.0))
        val l = click(SR); val r = click(SR)
        f.process(l, r, SR)
        assertTrue((2000 until SR).any { Math.abs(l[it] - r[it]) > 1e-4f })
        assertEquals(energy(l, 0, SR), energy(r, 0, SR), energy(l, 0, SR) * 0.2)
    }

    @Test fun `a compressor lets a loud tone rise only as its ratio says and leaves a quiet one alone`() {
        // four times over the threshold at 4:1 comes out the fourth root of four times over it
        val e = CompressorEffect(threshold = 0.2, ratio = 4.0, attack = 0.001, release = 2.0)
        val loud = run(fx(e), tone(440.0, 0.8, SR))
        assertEquals(0.2 * Math.pow(4.0, 0.25), TestKit.peak(loud, 0.5, 0.95).toDouble(), 0.01)
        // with a ratio of 1 nothing is taken; with make-up gain the whole is that much louder
        assertEquals(0.8, TestKit.peak(run(fx(e.copy(ratio = 1.0)), tone(440.0, 0.8, SR)), 0.5, 0.95).toDouble(), 0.001)
        assertEquals(0.2 * Math.pow(4.0, 0.25) * 2, TestKit.peak(run(fx(e.copy(gain = 2.0)), tone(440.0, 0.8, SR)), 0.5, 0.95).toDouble(), 0.02)
        // under the threshold it is the sound itself, sample for sample
        val quiet = tone(440.0, 0.15, SR)
        assertArrayEquals(quiet, run(fx(e), quiet), 0f)
        // it takes hold over its attack and not before: the first peak passes
        val slow = run(fx(e.copy(attack = 0.05)), tone(440.0, 0.8, SR))
        assertTrue(TestKit.peak(slow, 0.0, 0.004) > 0.7f)
        assertTrue(TestKit.peak(slow, 0.5, 0.95) < 0.35f)
    }

    @Test fun `nothing passes a limiter's ceiling, and what is under it is untouched`() {
        val e = LimiterEffect(ceiling = 0.5, release = 0.05)
        val wild = noise(3f, SR)
        val y = run(fx(e), wild)
        assertTrue(y.all { Math.abs(it) <= 0.5f })
        assertTrue(TestKit.peak(y, 0.0, 1.0) > 0.49f)
        val under = tone(440.0, 0.45, SR)
        assertArrayEquals(under, run(fx(e), under), 0f)
        // a loud passage is turned down and let up again afterwards: a quiet tone after it comes back to itself
        val x = FloatArray(SR) { i -> ((if (i < SR / 4) 2.0 else 0.2) * Math.sin(2.0 * Math.PI * 440 * i / SR)).toFloat() }
        val z = run(fx(e), x)
        assertEquals(0.5, TestKit.peak(z, 0.05, 0.24).toDouble(), 0.001)
        assertEquals(0.2, TestKit.peak(z, 0.8, 0.99).toDouble(), 0.002)
        // two channels are turned down together, so the picture does not lean
        val f = fx(e)
        val l = tone(440.0, 2.0, 4096); val r = tone(440.0, 0.5, 4096)
        f.process(l, r, 4096)
        assertEquals(4.0, TestKit.peak(l, 0.02, 0.09).toDouble() / TestKit.peak(r, 0.02, 0.09), 0.05)
    }

    @Test fun `an effect gives the same samples whatever sizes of buffer it is handed`() {
        for (e in all) {
            val x = FloatArray(SR * 3)
            System.arraycopy(noise(0.6f, SR), 0, x, 0, SR)
            assertArrayEquals(e.type, run(fx(e), x, 256), run(fx(e), x, 77), 0f)
            assertArrayEquals(e.type, run(fx(e), x, 256), run(fx(e), x, 4096), 0f)
        }
    }

    // ── in the piece ─────────────────────────────────────────────────────

    private val notes = listOf(Note(0.0, 0.5, 69, 1.0), Note(1.0, 0.5, 72, 0.8), Note(2.5, 0.25, 64, 0.9))
    private val chain: List<Effect> = listOf(FilterEffect(false, 2500.0, 0.3), DelayEffect(time = 0.2, feedback = 0.4, mix = 0.5), ReverbEffect(0.5, 0.4, 0.3))
    private val mastering: List<Effect> = listOf(ReverbEffect(0.3, 0.5, 0.15), CompressorEffect(0.2, 3.0), LimiterEffect(0.7))

    private fun withEffects(track: List<Effect>, master: List<Effect>): Project =
        TestKit.one(notes, wave = TestKit.square(), track = { it.copy(effects = track) }).copy(masterEffects = master)

    @Test fun `effects that are switched off change no sample of the piece`() {
        val plain = Render.project(withEffects(emptyList(), emptyList()), null)
        val off = Render.project(withEffects(chain.map { it.switched(false) }, mastering.map { it.switched(false) }), null)
        assertEquals(plain.frames, off.frames)
        assertArrayEquals(plain.samples.copyOf(plain.frames * 2), off.samples.copyOf(off.frames * 2), 0f)
        // and one switched on does
        val on = Render.project(withEffects(chain.take(1), emptyList()), null)
        assertFalse(plain.samples.copyOf(plain.frames * 2).contentEquals(on.samples.copyOf(plain.frames * 2)))
    }

    @Test fun `a track's echoes and room are heard after its last note, and the piece ends when they have died away`() {
        val dry = Render.project(withEffects(emptyList(), emptyList()), null)
        val wet = Render.project(withEffects(listOf(DelayEffect(time = 0.5, feedback = 0.5, mix = 0.5)), emptyList()), null)
        // the dry piece is over with its last placement (4 beats at 120: 2 seconds); the echoes go on for seconds after
        assertTrue(dry.seconds < 2.2)
        assertTrue("${wet.seconds}", wet.seconds > 5.0 && wet.seconds < 12.0)
        val x = TestKit.left(wet)
        // the last note starts at 1.25 s: its first echo half a second later, at half its level
        assertTrue(TestKit.peak(x, 1.75, 1.87) > 0.15f)
        assertTrue(TestKit.peak(x, 2.25, 2.37) > 0.07f)
        // by the end there is nothing left to hear
        assertTrue(TestKit.peak(x, wet.seconds - 0.2, wet.seconds) < 2 * Fx.GONE)
        assertTrue(wet.samples.all { it.isFinite() })
        // a muted track's echoes are muted with it
        val muted = Render.project(TestKit.one(notes, track = { it.copy(mute = true, effects = chain) }), null)
        assertEquals(0f, muted.peak, 0f)
    }

    @Test fun `every kind stands in a track's list and in the master's, and the piece stays under the limiter`() {
        val everything: List<Effect> = listOf(FilterEffect(true, 200.0), CompressorEffect(0.1, 4.0, gain = 2.0), DelayEffect(beats = 0.5), ReverbEffect(), LimiterEffect(0.4))
        val r = Render.project(withEffects(everything, everything).copy(masterGain = 1.0), null)
        assertTrue(r.samples.all { it.isFinite() })
        assertTrue(r.peak > 0.05f && r.peak <= 0.4f)
    }

    @Test fun `the piece with effects is the same from the engine a sound card pulls as from the export, whatever the buffer sizes`() {
        val p = withEffects(chain, mastering)
        val export = Render.project(p, null)
        for (sizes in listOf(intArrayOf(256), intArrayOf(1, 7, 300, 4096, 13, 1024), intArrayOf(97))) {
            val engine = Engine(SR)
            engine.setScore(Score.build(p, null, SR))
            engine.play()
            val live = FloatArray(export.frames * 2)
            val buf = FloatArray(4096 * 2)
            var at = 0; var k = 0
            while (at < export.frames) {
                val n = minOf(sizes[k++ % sizes.size], export.frames - at)
                engine.render(buf, n)
                System.arraycopy(buf, 0, live, at * 2, n * 2)
                at += n
            }
            assertArrayEquals("buffers of ${sizes.joinToString()}", export.samples.copyOf(export.frames * 2), live, 0f)
        }
        // and twice over it is the same piece
        assertArrayEquals(export.samples.copyOf(export.frames * 2), Render.project(p, null).samples.copyOf(export.frames * 2), 0f)
    }

    @Test fun `an echo goes on through a change to the project, and a setting changed is taken up`() {
        val bank = SoundBank()
        val p = withEffects(listOf(DelayEffect(time = 0.5, feedback = 0.6, mix = 0.5)), emptyList())
        val engine = Engine(SR)
        engine.setScore(Score.build(p, null, SR, bank))
        engine.play()
        val buf = FloatArray(SR * 2)
        engine.render(buf, SR)                       // the first second: two notes have sounded
        // a note is moved in the window: a new score, the same effect, and what it holds is still there
        val moved = p.copy(patterns = p.patterns + ("p" to p.patterns.getValue("p").copy(notes = notes.dropLast(1))))
        engine.setScore(Score.build(moved, null, SR, bank))
        engine.render(buf, SR)
        // the notes were at 0 and 0.5 s, a quarter second each, and the third (at 1.25 s) is gone: 1.55 to 1.7 s is the second note's second echo alone
        var top = 0f
        for (i in (0.55 * SR).toInt() until (0.7 * SR).toInt()) top = maxOf(top, Math.abs(buf[i * 2]))
        assertTrue("the echo of the second note is still heard: $top", top > 0.03f)
        // the same score built with another bank is another effect, starting from nothing: the engine clears what it has not run before
        val fresh = Engine(SR)
        val score = Score.build(moved, null, SR, bank)
        fresh.setScore(score)
        val quiet = FloatArray(2048)
        fresh.render(quiet, 1024)
        assertTrue(quiet.all { it == 0f })
    }

    @Test fun `nothing is allocated while a piece with effects renders`() {
        val p = withEffects(chain, mastering)
        val engine = Engine(SR)
        engine.setScore(Score.build(p, null, SR))
        engine.looping = true
        engine.play()
        val buf = FloatArray(1024)
        repeat(200) { engine.render(buf, 512) }
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        val before = bean.getThreadAllocatedBytes(id)
        repeat(3000) { engine.render(buf, 512) }
        val made = bean.getThreadAllocatedBytes(id) - before
        assertTrue("allocated $made bytes while rendering", made < 20_000)
    }

    // ── in the files ─────────────────────────────────────────────────────

    @Test fun `effects are written into project json and read back the same, and a project without any is the file it always was`() {
        val folder = TestKit.tempDir()
        val plain = TestKit.one(notes)
        val before = ProjectFiles.projectJson(plain)
        assertFalse(before.contains("effects"))
        val everything: List<Effect> = listOf(FilterEffect(true, 300.0, 0.25), DelayEffect(0.25, 0.75, 0.5, 0.4, on = false), ReverbEffect(0.8, 0.2, 0.35),
            CompressorEffect(0.3, 6.0, 0.02, 0.2, 1.5), LimiterEffect(0.8, 0.2, extra = mapOf("why" to "the chorus was too loud")))
        val p = plain.copy(tracks = plain.tracks.map { it.copy(effects = everything) }, masterEffects = everything.reversed())
        ProjectFiles.write(folder, p)
        val back = ProjectFiles.read(folder)
        // the key "why" (in the track's list and in the master's), kept and said as a note
        assertEquals(2, back.problems.size)
        assertTrue(back.errors.isEmpty())
        assertEquals(p, back.project)
        val text = File(folder, "project.json").readText()
        assertTrue(text, text.contains("\"type\": \"delay\"") && text.contains("\"mode\": \"highpass\"") && text.contains("\"why\": \"the chorus was too loud\""))
    }

    @Test fun `what is wrong in an effect is said with its place, the rest still loads, and a kind not known is kept as written`() {
        val folder = TestKit.tempDir()
        ProjectFiles.write(folder, TestKit.one(notes))
        val f = File(folder, "project.json")
        f.writeText(f.readText()
            .replace("\"solo\": false", "\"solo\": false, \"effects\": [ { \"type\": \"delay\", \"feedback\": 3 }, { \"type\": \"shimmer\", \"amount\": 2 }, { \"type\": \"filter\", \"mode\": \"band\", \"cutoff\": 500 }, 7 ]")
            .replace("\"gain\": 1 }", "\"gain\": 1, \"effects\": [ { \"type\": \"limiter\", \"ceiling\": 0.5 } ] }"))
        val back = ProjectFiles.read(folder)
        val said = back.errors.map { it.toString() }
        assertTrue(said.toString(), said.any { it.startsWith("project.json: tracks[0].effects[0].feedback: must be a number from 0 to 0.9") })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: tracks[0].effects[1].type: must be one of \"filter\", \"delay\", \"reverb\", \"compressor\", \"limiter\" (found \"shimmer\")") })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: tracks[0].effects[2].mode: must be \"lowpass\" or \"highpass\"") })
        assertTrue(said.toString(), said.any { it.startsWith("project.json: tracks[0].effects[3]: must be an object") })
        val p = back.project!!
        assertEquals(listOf("delay", "shimmer", "filter"), p.tracks[0].effects.map { it.type })
        assertEquals(DelayEffect.MAX_FEEDBACK, (p.tracks[0].effects[0] as DelayEffect).feedback, 0.0)
        assertEquals(listOf(LimiterEffect(0.5)), p.masterEffects)
        // it plays, without the one it does not know
        assertTrue(Render.project(p, folder).samples.all { it.isFinite() })
        // and written again the unknown one is still there, as it was
        ProjectFiles.write(folder, p)
        assertTrue(f.readText().contains("{ \"type\": \"shimmer\", \"amount\": 2 }") || f.readText().contains("\"type\": \"shimmer\""))
        assertEquals(UnknownEffect("shimmer", mapOf("amount" to 2.0)), ProjectFiles.read(folder).project!!.tracks[0].effects[1])
    }

    @Test fun `two hands - a helper's effect on the master and the window's on a track are both kept, and the change is said`() {
        val base = TestKit.one(notes)
        val theirs = base.copy(masterEffects = listOf(LimiterEffect()))
        val mine = base.copy(tracks = base.tracks.map { it.copy(effects = listOf(ReverbEffect())) })
        val both = Merge.three(base, theirs, mine)
        assertEquals(listOf(LimiterEffect()), both.masterEffects)
        assertEquals(listOf(ReverbEffect()), both.tracks[0].effects)
        assertEquals("the mix's effects changed", Describe.changes(base, theirs))
        assertEquals("track A: effects changed", Describe.changes(base, mine))
        val words = Describe.project(both)
        assertTrue(words, words.contains("The whole mix passes through: limiter at 0.9.") && words.contains("through: reverb, size 0.5, damp 0.5, mix 0.25"))
    }
}
