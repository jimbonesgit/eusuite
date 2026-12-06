package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentsTest {
    private val length = 600_000L
    private val acts = HashMap<String, SegmentAct>().apply {
        put("sponsor", SegmentAct.SKIP_AND_SAY); put("intro", SegmentAct.SKIP); put("preview", SegmentAct.ASK); put("filler", SegmentAct.NOTHING)
    }
    private fun watch(vararg segments: Segment, ignoredMs: Long = 0, skipOnce: Boolean = false) =
        SegmentWatch(segments.toList(), { acts[it] ?: SegmentAct.NOTHING }, ignoredMs, skipOnce)

    private val sponsor = Segment(60_000, 90_000, "sponsor")

    @Test fun `outside every part nothing happens`() {
        assertEquals(SegmentMove.None, watch(sponsor).at(10_000, length, 1f, playing = true))
        assertEquals(SegmentMove.None, watch().at(10_000, length, 1f, playing = true))
        assertTrue(watch().isEmpty)
    }

    @Test fun `playing into a skipped part jumps to its end, and says so when the setting says to`() {
        assertEquals(SegmentMove.Skip(90_000, "sponsor", say = true), watch(sponsor).at(60_300, length, 1f, playing = true))
        assertEquals(SegmentMove.Skip(20_000, "intro", say = false), watch(Segment(0, 20_000, "intro")).at(100, length, 1f, playing = true))
    }

    @Test fun `a part is only caught in its first two seconds, so a place sought deeper inside it plays`() {
        val w = watch(sponsor)
        assertEquals(SegmentMove.None, w.at(62_001, length, 1f, playing = true))
        assertEquals(SegmentMove.Skip(90_000, "sponsor", say = true), w.at(62_000, length, 1f, playing = true))
    }

    @Test fun `faster playback widens the catch`() {
        assertEquals(SegmentMove.Skip(90_000, "sponsor", say = true), watch(sponsor).at(63_500, length, 2f, playing = true))
    }

    @Test fun `nothing is skipped while paused`() {
        assertEquals(SegmentMove.None, watch(sponsor).at(60_300, length, 1f, playing = false))
    }

    @Test fun `the same jump is not asked for twice while the engine is still getting there`() {
        val w = watch(sponsor)
        assertTrue(w.at(60_300, length, 1f, playing = true) is SegmentMove.Skip)
        assertEquals(SegmentMove.None, w.at(60_550, length, 1f, playing = true))
        // Once out of it and back at its start (sought by hand), it is skipped again.
        assertEquals(SegmentMove.None, w.at(90_100, length, 1f, playing = true))
        assertTrue(w.at(60_100, length, 1f, playing = true) is SegmentMove.Skip)
    }

    @Test fun `with skip once, a part skipped is not skipped again`() {
        val w = watch(sponsor, skipOnce = true)
        assertTrue(w.at(60_300, length, 1f, playing = true) is SegmentMove.Skip)
        assertEquals(SegmentMove.None, w.at(90_100, length, 1f, playing = true))
        assertEquals(SegmentMove.None, w.at(60_100, length, 1f, playing = true))
    }

    @Test fun `skipped parts that follow within three seconds go in one jump`() {
        val w = watch(sponsor, Segment(92_000, 120_000, "intro"), Segment(200_000, 210_000, "sponsor"))
        assertEquals(SegmentMove.Skip(120_000, "intro", say = false), w.at(60_000, length, 1f, playing = true))
    }

    @Test fun `a part farther on is its own jump`() {
        val w = watch(sponsor, Segment(96_000, 120_000, "intro"))
        assertEquals(SegmentMove.Skip(90_000, "sponsor", say = true), w.at(60_000, length, 1f, playing = true))
    }

    @Test fun `a part too short for the setting is left to play`() {
        assertEquals(SegmentMove.None, watch(Segment(60_000, 63_000, "sponsor"), ignoredMs = 5_000).at(60_100, length, 1f, playing = true))
        assertTrue(watch(Segment(60_000, 70_000, "sponsor"), ignoredMs = 5_000).at(60_100, length, 1f, playing = true) is SegmentMove.Skip)
    }

    @Test fun `a part past the video's end jumps to the end, not beyond`() {
        assertEquals(SegmentMove.Skip(length, "sponsor", say = true), watch(Segment(590_000, 602_000, "sponsor")).at(590_500, length, 1f, playing = true))
    }

    @Test fun `an asked-about part is offered for as long as it lasts, playing or paused, and never skipped by itself`() {
        val w = watch(Segment(100_000, 130_000, "preview"))
        assertEquals(SegmentMove.Offer(130_000, "preview"), w.at(100_200, length, 1f, playing = true))
        assertEquals(SegmentMove.Offer(130_000, "preview"), w.at(115_000, length, 1f, playing = true))
        assertEquals(SegmentMove.Offer(130_000, "preview"), w.at(115_000, length, 1f, playing = false))
        assertEquals(SegmentMove.None, w.at(129_500, length, 1f, playing = true))     // under a second left: not worth a button
        assertEquals(SegmentMove.None, w.at(130_000, length, 1f, playing = true))
    }

    @Test fun `a part set to do nothing does nothing`() {
        assertEquals(SegmentMove.None, watch(Segment(100_000, 130_000, "filler")).at(100_200, length, 1f, playing = true))
        assertEquals(SegmentMove.None, watch(Segment(100_000, 130_000, "a category of tomorrow")).at(100_200, length, 1f, playing = true))
    }

    @Test fun `parts with no length are dropped and the rest are taken in order`() {
        val w = watch(Segment(200_000, 210_000, "sponsor"), Segment(50_000, 50_000, "sponsor"), Segment(10_000, 20_000, "intro"))
        assertEquals(listOf(10_000f / length, 200_000f / length), w.marks(length) { true }.map { it.start })
    }

    @Test fun `the bar is marked where the parts are, for the categories the settings mark`() {
        val w = watch(sponsor, Segment(300_000, 660_000, "intro"), Segment(700_000, 800_000, "intro"))
        assertEquals(listOf(SegmentMark(0.1f, 0.15f, "sponsor"), SegmentMark(0.5f, 1f, "intro")), w.marks(length) { true })
        assertEquals(listOf(SegmentMark(0.1f, 0.15f, "sponsor")), w.marks(length) { it == "sponsor" })
        assertTrue(w.marks(0) { true }.isEmpty())
    }
}
