package com.eumeter.eutube.subtitles

import com.eumeter.eutube.subtitles.SubtitlePlace.Stop
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rules of the button that moves the subtitles (TV) and of the phone's "Captions place". */
class SubtitlePlaceTest {
    @Test fun `from the bottom it goes to the top and back`() {
        val m = SubtitlePlace.Mover(); val yours = 0.1f
        assertEquals(listOf(Stop.YOURS, Stop.TOP), SubtitlePlace.stops(yours))
        assertEquals(yours, m.now(yours), 0f)
        assertEquals(Stop.TOP, m.next(yours)); assertEquals(SubtitlePlace.TOP, m.now(yours), 0f)
        assertEquals(Stop.YOURS, m.next(yours)); assertEquals(yours, m.now(yours), 0f)
    }

    @Test fun `from the middle it goes round all three, the person's own place one press after the last`() {
        val m = SubtitlePlace.Mover(); val yours = 0.4f
        assertEquals(Stop.TOP, m.next(yours)); assertEquals(SubtitlePlace.TOP, m.now(yours), 0f)
        assertEquals(Stop.BOTTOM, m.next(yours)); assertEquals(SubtitlePlace.BOTTOM, m.now(yours), 0f)
        assertEquals(Stop.YOURS, m.next(yours)); assertEquals(yours, m.now(yours), 0f)
        assertEquals(Stop.TOP, m.next(yours))
    }

    @Test fun `from the top it goes to the bottom and back`() {
        val m = SubtitlePlace.Mover(); val yours = 0.8f
        assertEquals(listOf(Stop.YOURS, Stop.BOTTOM), SubtitlePlace.stops(yours))
        assertEquals(Stop.BOTTOM, m.next(yours)); assertEquals(SubtitlePlace.BOTTOM, m.now(yours), 0f)
        assertEquals(Stop.YOURS, m.next(yours))
    }

    @Test fun `the move stands until it is changed, and gives way when the person changes their own setting`() {
        val m = SubtitlePlace.Mover()
        m.next(0.1f)
        repeat(3) { assertEquals(SubtitlePlace.TOP, m.now(0.1f), 0f) }
        assertEquals(0.3f, m.now(0.3f), 0f)          // their own list was used: that is where they go
        assertEquals(Stop.YOURS, m.stop(0.3f))
        assertEquals(Stop.TOP, m.next(0.3f))         // and the round starts again from there
    }

    @Test fun `on the TV each press answers the next value for SmartTube's own setting`() {
        val none = Float.NaN
        var t = SubtitlePlace.turn(0.1f, none)                  // first press, at SmartTube's default
        assertEquals(Stop.TOP, t.stop); assertEquals(SubtitlePlace.TOP, t.place, 0f); assertEquals(0.1f, t.yours, 0f)
        t = SubtitlePlace.turn(t.place, t.yours)                // and back to where they were
        assertEquals(Stop.YOURS, t.stop); assertEquals(0.1f, t.place, 0f)

        t = SubtitlePlace.turn(0.4f, none)                      // from the middle: all three
        assertEquals(Stop.TOP, t.stop)
        t = SubtitlePlace.turn(t.place, t.yours); assertEquals(Stop.BOTTOM, t.stop); assertEquals(SubtitlePlace.BOTTOM, t.place, 0f)
        t = SubtitlePlace.turn(t.place, t.yours); assertEquals(Stop.YOURS, t.stop); assertEquals(0.4f, t.place, 0f)
    }

    @Test fun `a value picked in SmartTube's list since is the person's new own place`() {
        var t = SubtitlePlace.turn(0.1f, Float.NaN)             // now at the top, 0.1 remembered
        t = SubtitlePlace.turn(0.3f, t.yours)                   // they picked 30% in the list, then pressed
        assertEquals(0.3f, t.yours, 0f); assertEquals(Stop.TOP, t.stop)
        t = SubtitlePlace.turn(t.place, t.yours); assertEquals(Stop.BOTTOM, t.stop)
        t = SubtitlePlace.turn(t.place, t.yours); assertEquals(0.3f, t.place, 0f)
    }

    @Test fun `every value the button sets is one of SmartTube's list (steps of 2,5 percent)`() {
        for (v in listOf(SubtitlePlace.TOP, SubtitlePlace.BOTTOM)) assertEquals(0f, (v * 1000) % 25, 0.001f)
    }

    @Test fun `the phone's captions go between the bottom and the top`() {
        val m = SubtitlePlace.Mover(); val yours = SubtitlePlace.PHONE_YOURS
        assertEquals(Stop.YOURS, m.stop(yours))
        assertEquals(Stop.TOP, m.next(yours))
        assertEquals(Stop.YOURS, m.next(yours))
    }
}
