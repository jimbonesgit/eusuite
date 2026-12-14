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

    @Test fun `the phone's captions go between the bottom and the top`() {
        val m = SubtitlePlace.Mover(); val yours = SubtitlePlace.PHONE_YOURS
        assertEquals(Stop.YOURS, m.stop(yours))
        assertEquals(Stop.TOP, m.next(yours))
        assertEquals(Stop.YOURS, m.next(yours))
    }
}
