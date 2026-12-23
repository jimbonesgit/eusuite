package com.eumeter.eutube.subtitles

import com.eumeter.eutube.subtitles.SubtitlePlace.Kept
import com.eumeter.eutube.subtitles.SubtitlePlace.Stop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of where the subtitles stand (Jim, 2026-12-23): always three places, in the order Top, Bottom, Where you
 * set them; the third is moved by the second button and kept; Top and Bottom are never moved.
 */
class SubtitlePlaceTest {
    private val none = Float.NaN

    /** The TV as it is: SmartTube's setting, and what ours keeps. */
    private class Tv(var setting: Float, var kept: Kept = Kept()) {
        fun press(): Stop {
            val t = SubtitlePlace.turn(setting, kept.yours, kept.tv)
            setting = t.place; kept = kept.copy(yours = t.yours, tv = t.stop)
            return t.stop
        }
        fun move(to: Float) { kept = kept.moved(to, onPhone = false); setting = kept.yours }
    }

    @Test fun `the round is always the three, in the order top, bottom, where you set them`() {
        assertEquals(listOf(Stop.TOP, Stop.BOTTOM, Stop.YOURS), SubtitlePlace.ORDER)
        assertEquals(Stop.BOTTOM, SubtitlePlace.after(Stop.TOP))
        assertEquals(Stop.YOURS, SubtitlePlace.after(Stop.BOTTOM))
        assertEquals(Stop.TOP, SubtitlePlace.after(Stop.YOURS))
    }

    @Test fun `from SmartTube's default, the bottom, three presses are three different places and Bottom is one of them`() {
        // The first build went only between the person's place and the top here: Bottom was left out as "already there".
        val tv = Tv(SubtitlePlace.BOTTOM)
        val seen = (1..3).map { tv.press() to tv.setting }
        assertEquals(listOf(Stop.YOURS, Stop.TOP, Stop.BOTTOM), seen.map { it.first })
        assertEquals(3, seen.map { it.second }.toSet().size)
        assertEquals(listOf(SubtitlePlace.START, SubtitlePlace.TOP, SubtitlePlace.BOTTOM), seen.map { it.second })
        assertEquals(Stop.YOURS, tv.press())                                   // and round again
    }

    @Test fun `from every setting there is, six presses pass each of the three places twice`() {
        var v = 0f
        while (v <= 0.975f) {
            for (yours in listOf(none, 0.1f, 0.3f, 0.45f, 0.8f)) {
                val tv = Tv(v, Kept(yours = yours))
                val stops = (1..6).map { tv.press() }
                for (stop in Stop.values()) assertEquals("from $v with $yours: $stops", 2, stops.count { it == stop })
                for (i in 1 until stops.size) assertEquals(SubtitlePlace.after(stops[i - 1]), stops[i])
            }
            v += 0.025f
        }
    }

    @Test fun `before anything was set the third place is neither the top nor the bottom, and is known as not set`() {
        assertFalse(SubtitlePlace.isSet(none))
        val start = SubtitlePlace.lift(Stop.YOURS, none)
        assertEquals(SubtitlePlace.START, start, 0f)
        assertNotEquals(SubtitlePlace.TOP, start); assertNotEquals(SubtitlePlace.BOTTOM, start); assertNotEquals(SubtitlePlace.PHONE_BOTTOM, start)
        val tv = Tv(SubtitlePlace.BOTTOM)
        assertEquals(Stop.YOURS, tv.press())
        assertFalse("going there by the round sets nothing", SubtitlePlace.isSet(tv.kept.yours))
    }

    @Test fun `moving sets the third place, puts the round on it, and the round then passes through it`() {
        val tv = Tv(SubtitlePlace.BOTTOM)
        tv.move(0.55f)
        assertEquals(0.55f, tv.setting, 0.0001f); assertEquals(Stop.YOURS, tv.kept.tv); assertTrue(SubtitlePlace.isSet(tv.kept.yours))
        assertEquals(Stop.TOP, tv.press()); assertEquals(SubtitlePlace.TOP, tv.setting, 0f)
        assertEquals(Stop.BOTTOM, tv.press()); assertEquals(SubtitlePlace.BOTTOM, tv.setting, 0f)
        assertEquals(Stop.YOURS, tv.press()); assertEquals(0.55f, tv.setting, 0.0001f)
    }

    @Test fun `moving never alters the top or the bottom, even when the third place is put on one of them`() {
        for (to in listOf(SubtitlePlace.TOP, SubtitlePlace.BOTTOM, 0f, 0.9f)) {
            val tv = Tv(0.1f); tv.move(to)
            assertEquals(SubtitlePlace.TOP, SubtitlePlace.lift(Stop.TOP, tv.kept.yours), 0f)
            assertEquals(SubtitlePlace.BOTTOM, SubtitlePlace.lift(Stop.BOTTOM, tv.kept.yours), 0f)
            assertEquals(listOf(Stop.TOP, Stop.BOTTOM, Stop.YOURS, Stop.TOP), (1..4).map { tv.press() })   // still three steps, though two look alike
        }
    }

    @Test fun `a value picked in SmartTube's own list that is neither top nor bottom is the person's place`() {
        val tv = Tv(0.1f); tv.move(0.55f); tv.press()                       // at the top, 0.55 kept
        tv.setting = 0.25f                                                  // they picked 25 % in SmartTube's list
        assertEquals(Stop.TOP, tv.press())                                  // that was "where you set them": on to the top
        assertEquals(0.25f, tv.kept.yours, 0f)
        tv.press(); assertEquals(Stop.YOURS, tv.press()); assertEquals(0.25f, tv.setting, 0f)
        tv.setting = SubtitlePlace.TOP                                      // the top picked in the list is the top
        assertEquals(Stop.BOTTOM, tv.press()); assertEquals(0.25f, tv.kept.yours, 0f)
    }

    @Test fun `every value the buttons set is one of SmartTube's list (steps of 2,5 percent)`() {
        fun onList(v: Float) = assertEquals("$v", 0f, Math.abs(v * 40 - Math.round(v * 40)), 0.001f)
        for (v in listOf(SubtitlePlace.TOP, SubtitlePlace.BOTTOM, SubtitlePlace.START)) onList(v)
        var at = 0.31f
        repeat(60) { at = SubtitlePlace.nudge(at, 1); onList(at) }
        assertEquals(SubtitlePlace.HIGHEST, at, 0.0001f)                    // and it stops where two lines still fit
        repeat(60) { at = SubtitlePlace.nudge(at, -1); onList(at) }
        assertEquals(SubtitlePlace.LOWEST, at, 0.0001f)
    }

    @Test fun `the arrows move by one step, a finger by as much of the picture as it went`() {
        assertEquals(0.325f, SubtitlePlace.nudge(0.3f, 1), 0.0001f)
        assertEquals(0.275f, SubtitlePlace.nudge(0.3f, -1), 0.0001f)
        assertEquals(0.5f, SubtitlePlace.dragged(0.3f, 0.2f), 0.0001f)      // up a fifth of the picture
        assertEquals(0.1f, SubtitlePlace.dragged(0.3f, -0.21f), 0.0001f)    // down, to the nearest step
        assertEquals(SubtitlePlace.LOWEST, SubtitlePlace.dragged(0.3f, -2f), 0f)
        assertEquals(SubtitlePlace.HIGHEST, SubtitlePlace.dragged(0.3f, 2f), 0f)
    }

    @Test fun `what is kept comes back the same after a restart`() {
        val store = HashMap<String, String>()
        fun write(k: Kept) { for ((key, word) in k.words()) if (word == null) store.remove(key) else store[key] = word }
        fun read() = Kept.of { store[it] }

        assertEquals(Kept(), read())                                        // nothing stored: none set, the phone at the bottom
        assertFalse(SubtitlePlace.isSet(read().yours)); assertNull(read().tv); assertEquals(Stop.BOTTOM, read().phone)

        write(Kept().moved(0.55f, onPhone = false))
        assertEquals(0.55f, read().yours, 0.0001f); assertEquals(Stop.YOURS, read().tv); assertEquals(Stop.BOTTOM, read().phone)

        write(read().copy(tv = Stop.TOP)); assertEquals(Stop.TOP, read().tv); assertEquals(0.55f, read().yours, 0.0001f)
        write(read().moved(0.2f, onPhone = true))
        assertEquals(0.2f, read().yours, 0.0001f); assertEquals(Stop.YOURS, read().phone); assertEquals(Stop.TOP, read().tv)
    }

    @Test fun `a damaged store, and the first build's memory, are as if nothing was set`() {
        assertEquals(Kept(), Kept.of { mapOf("set" to "high", "tv" to "left", "phone" to "")[it] })
        assertEquals(Kept(), Kept.of { mapOf("set" to "NaN")[it] })
        assertEquals(Kept(), Kept.of { mapOf("yours" to "0.1")[it] })      // "where they were before the first press" was never a set place
        assertEquals(SubtitlePlace.HIGHEST, Kept.of { mapOf("set" to "7")[it] }.yours, 0f)
    }

    @Test fun `the phone's captions go round the same three, from its own bottom`() {
        var kept = Kept()
        fun press(): Float { kept = kept.copy(phone = SubtitlePlace.after(kept.phone)); return SubtitlePlace.lift(kept.phone, kept.yours, SubtitlePlace.PHONE_BOTTOM) }
        assertEquals(SubtitlePlace.PHONE_BOTTOM, SubtitlePlace.lift(kept.phone, kept.yours, SubtitlePlace.PHONE_BOTTOM), 0f)
        assertEquals(listOf(SubtitlePlace.START, SubtitlePlace.TOP, SubtitlePlace.PHONE_BOTTOM), (1..3).map { press() })
        kept = kept.moved(0.4f, onPhone = true)
        assertEquals(Stop.YOURS, kept.phone)
        assertEquals(listOf(SubtitlePlace.TOP, SubtitlePlace.PHONE_BOTTOM, 0.4f), (1..3).map { press() })
    }
}
