package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The metronome's timing (Jim, 2026-11-23): the interval both ways, ticks that land on their frames and never drift. */
class MetronomeTest {
    /** The frames at which a tick starts in the first [frames] that [s] writes, asked for in [chunk]-sized pieces. */
    private fun starts(s: TickStream, frames: Int, chunk: Int): List<Long> {
        val all = ShortArray(frames)
        val buf = ShortArray(chunk)
        var at = 0
        while (at < frames) { s.fill(buf); buf.copyInto(all, at, 0, minOf(chunk, frames - at)); at += chunk }
        // a tick's first sample is 0 (it starts from nothing) and its second is not; inside a tick no 100 samples are all 0
        val out = ArrayList<Long>()
        var quiet = 1000
        for (i in all.indices) if (all[i].toInt() != 0) { if (quiet >= 100) out.add(i - 1L); quiet = 0 } else quiet++
        return out
    }

    @Test fun `beats a minute and seconds are the same interval said two ways`() {
        assertEquals(500_000L, Beat.fromBpm(120.0))
        assertEquals(500_000L, Beat.fromSeconds(0.5))
        assertEquals(5_000_000L, Beat.fromSeconds(5.0))
        assertEquals(12.0, Beat.bpm(5_000_000L), 1e-9)
        assertEquals(60_000_000L, Beat.fromBpm(1.0))
        assertEquals(461_538L, Beat.fromBpm(130.0))
        assertEquals("120", Beat.bpmText(500_000L))
        assertEquals("0.5", Beat.secondsText(500_000L))
        assertEquals("130", Beat.bpmText(Beat.fromBpm(130.0)!!))
        assertEquals("60", Beat.secondsText(60_000_000L))
    }

    @Test fun `typed values are read, and refused outside one an hour to 300 a minute`() {
        assertEquals(500_000L, Beat.parseBpm(" 120 "))
        assertEquals(Beat.fromBpm(92.5), Beat.parseBpm("92,5"))
        assertEquals(Beat.MIN_MICROS, Beat.parseBpm("300"))
        assertNull(Beat.parseBpm("301"))
        assertNull(Beat.parseBpm("0"))
        assertNull(Beat.parseBpm("fast"))
        assertEquals(5_000_000L, Beat.parseSeconds("5"))
        assertEquals(60_000_000L, Beat.parseSeconds("1:00"))
        assertEquals(Beat.MAX_MICROS, Beat.parseSeconds("1:00:00"))
        assertEquals(250_000L, Beat.parseSeconds("0.25"))
        assertNull(Beat.parseSeconds("0.1"))
        assertNull(Beat.parseSeconds("3601"))
    }

    @Test fun `the readout says beats when close together and the time between when slow`() {
        assertEquals("120" to "beats a minute", Beat.readout(500_000L))
        assertEquals("5 s" to "between ticks", Beat.readout(5_000_000L))
        assertEquals("1 min" to "between ticks", Beat.readout(60_000_000L))
        assertEquals("1 min 30 s" to "between ticks", Beat.readout(90_000_000L))
        assertEquals("2.5 s" to "between ticks", Beat.readout(2_500_000L))
    }

    @Test fun `plus and minus move one beat a minute and stay in range`() {
        assertEquals(Beat.fromBpm(121.0), Beat.step(500_000L, 1))
        assertEquals(Beat.fromBpm(119.0), Beat.step(500_000L, -1))
        assertEquals(Beat.MIN_MICROS, Beat.step(Beat.MIN_MICROS, 1))
        assertEquals(60_000_000L, Beat.step(60_000_000L, -1))
    }

    @Test fun `tick n is worked out from n, so the error never grows`() {
        val micros = Beat.fromBpm(130.0)!!          // 461 538 µs: not a whole number of frames
        for (n in listOf(0L, 1L, 7L, 1_000L, 187_200L /* a day at 130 a minute */, 10_000_000L)) {
            val exact = n.toDouble() * micros * Beat.RATE / 1e6
            assertTrue("tick $n", abs(Beat.frameOf(n, micros) - exact) < 1.0)
        }
        // a chain of rounded intervals would be minutes out by the ten-millionth tick
        val chained = 10_000_000L * Beat.frameOf(1, micros)
        assertTrue(abs(chained - Beat.frameOf(10_000_000L, micros)) > Beat.RATE)
    }

    @Test fun `the ticks land on their frames whatever size the player asks for`() {
        val micros = Beat.fromBpm(130.0)!!
        for (chunk in listOf(1, 441, 960, 4096)) {
            val s = TickStream(Beat.RATE, micros)
            val got = starts(s, Beat.RATE * 20, chunk)
            assertTrue("chunk $chunk: ${got.size} ticks", got.size >= 43)
            got.forEachIndexed { n, f -> assertEquals("chunk $chunk tick $n", Beat.frameOf(n.toLong(), micros), f) }
        }
    }

    @Test fun `silence between ticks, and a slow tick comes when it should`() {
        val s = TickStream(Beat.RATE, 5_000_000L)
        val buf = ShortArray(Beat.RATE * 11)
        s.fill(buf)
        assertEquals(3L, s.beats)                               // at 0 s, 5 s, 10 s
        val tick = Beat.RATE * Beat.TICK_MS / 1000
        assertTrue((tick until Beat.RATE * 5).all { buf[it].toInt() == 0 })
        assertTrue(buf[Beat.RATE * 5 + 10].toInt() != 0)
        assertTrue(buf[Beat.RATE * 10 + 10].toInt() != 0)
    }

    @Test fun `a new interval carries on from the last tick heard`() {
        val s = TickStream(Beat.RATE, 1_000_000L)
        s.fill(ShortArray(Beat.RATE * 2 + Beat.RATE / 4))       // ticks at 0, 1, 2 s; now at 2.25 s
        assertEquals(3L, s.beats)
        s.setInterval(500_000L)                                 // next at 2.5 s, then 3.0, 3.5
        s.fill(ShortArray(Beat.RATE / 4 - 1)); assertEquals(3L, s.beats)
        s.fill(ShortArray(1)); assertEquals(3L, s.beats)        // frame 2.5 s is the next to be written
        s.fill(ShortArray(1)); assertEquals(4L, s.beats)
        s.fill(ShortArray(Beat.RATE)); assertEquals(6L, s.beats)
        // shorter than the time already gone by since the last tick: it ticks at once, then keeps the new beat
        val t = TickStream(Beat.RATE, 5_000_000L)
        t.fill(ShortArray(Beat.RATE * 3)); assertEquals(1L, t.beats)
        t.setInterval(1_000_000L)
        t.fill(ShortArray(1)); assertEquals(2L, t.beats)
        t.fill(ShortArray(Beat.RATE)); assertEquals(3L, t.beats)
    }

    @Test fun `the tick is short, starts and ends at nothing, and the volume scales it`() {
        val tick = Beat.tick()
        assertEquals(Beat.RATE * Beat.TICK_MS / 1000, tick.size)
        assertEquals(0f, tick.first(), 0f); assertEquals(0f, tick.last(), 1e-6f)
        assertTrue(tick.maxOf { abs(it) } in 0.9f..1f)
        // heard over music: most of its first 15 ms sits near full scale (the old tick's energy was a thirtieth of this)
        val early = tick.take(Beat.RATE * 15 / 1000)
        assertTrue(kotlin.math.sqrt(early.sumOf { (it * it).toDouble() } / early.size) > 0.6)
        fun peak(volume: Float) = ShortArray(2000).also { TickStream(volume = volume).fill(it) }.maxOf { abs(it.toInt()) }
        assertEquals(0, peak(0f))
        assertTrue(peak(1f) > 3 * peak(0.5f))
        assertEquals(0.25f, Beat.gain(0.5f), 1e-6f)
    }

    /** Every sound offered (Jim, 2026-12-08): starts and ends at nothing, stays inside full scale, is heard, fits between the fastest ticks. */
    @Test fun everyTickSoundIsSound() {
        for (t in TickSound.entries) {
            val a = Beat.tick(t)
            assertTrue("${t.key} is not empty", a.size > 100)
            assertTrue("${t.key} fits in the shortest interval", a.size.toLong() * 1_000_000L / Beat.RATE <= Beat.MIN_MICROS)
            assertEquals("${t.key} starts at nothing", 0f, a.first(), 1e-6f)
            assertEquals("${t.key} ends at nothing", 0f, a.last(), 1e-6f)
            assertTrue("${t.key} stays inside full scale", a.all { it >= -1f && it <= 1f })
            assertTrue("${t.key} is heard", a.maxOf { kotlin.math.abs(it) } > 0.5f)
        }
        assertTrue("the first is the one it always had", Beat.tick(TickSound.WOODBLOCK).contentEquals(Beat.tick()))
        assertEquals(TickSound.WOODBLOCK, TickSound.of(null)); assertEquals(TickSound.WOODBLOCK, TickSound.of("nonsense")); assertEquals(TickSound.BELL, TickSound.of("bell"))
        assertEquals("the sounds differ", TickSound.entries.size, TickSound.entries.map { Beat.tick(it).toList() }.toSet().size)
    }

    /** A sound chosen while it runs is the sound of the next tick, on the same beat. */
    @Test fun aSoundChosenWhileRunningKeepsTheBeat() {
        val s = TickStream(Beat.RATE, 500_000L, 1f)
        val buf = ShortArray(Beat.RATE)            // one second: ticks at 0 and 0.5 s
        s.fill(buf); assertEquals(2L, s.beats)
        s.setSound(TickSound.BEEP)
        s.fill(buf); assertEquals(4L, s.beats)
        val beep = Beat.tick(TickSound.BEEP)
        assertEquals((beep[200] * Short.MAX_VALUE).toInt().toShort(), buf[200])
    }
}
