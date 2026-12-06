package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L

class ResumeTest {
    @Test fun `a video never opened starts at the beginning`() {
        assertNull(Resume.startAt(null, live = false, rememberShort = false))
    }

    @Test fun `a long video goes on where it was left`() {
        assertEquals(7 * MIN, Resume.startAt(Kept(7 * MIN, 40 * MIN), live = false, rememberShort = false))
    }

    @Test fun `a video watched to within three seconds of its end starts again`() {
        assertNull(Resume.startAt(Kept(40 * MIN - 2_000, 40 * MIN), live = false, rememberShort = false))
        assertEquals(40 * MIN - 3_000, Resume.startAt(Kept(40 * MIN - 3_000, 40 * MIN), live = false, rememberShort = false))
    }

    @Test fun `a video under six minutes starts again unless SmartTube's setting remembers short ones`() {
        assertNull(Resume.startAt(Kept(2 * MIN, 5 * MIN), live = false, rememberShort = false))
        assertEquals(2 * MIN, Resume.startAt(Kept(2 * MIN, 5 * MIN), live = false, rememberShort = true))
    }

    @Test fun `a live stream is never resumed`() {
        assertNull(Resume.startAt(Kept(7 * MIN, 40 * MIN), live = true, rememberShort = true))
    }

    @Test fun `a kept place of nothing, or with no length, is no place`() {
        assertNull(Resume.startAt(Kept(0, 40 * MIN), live = false, rememberShort = false))
        assertNull(Resume.startAt(Kept(5_000, 0), live = false, rememberShort = true))
    }

    @Test fun `what is kept is the place, with the speed`() {
        assertEquals(Kept(90_000, 10 * MIN, 1.5f), Resume.toKeep(90_000, 10 * MIN, live = false, speed = 1.5f))
    }

    @Test fun `with a second or less left, what is kept is watched to the end`() {
        assertEquals(Kept(10 * MIN, 10 * MIN, 1f), Resume.toKeep(10 * MIN - 800, 10 * MIN, live = false, speed = 1f))
        assertEquals(Kept(10 * MIN, 10 * MIN, 1f), Resume.toKeep(10 * MIN + 300, 10 * MIN, live = false, speed = 1f))
    }

    @Test fun `nothing is kept of a stream that is not open yet, or of a live one`() {
        assertNull(Resume.toKeep(0, -1, live = false, speed = 1f))
        assertNull(Resume.toKeep(-1, 10 * MIN, live = false, speed = 1f))
        assertNull(Resume.toKeep(90_000, 10 * MIN, live = true, speed = 1f))
    }

    @Test fun `an engine that does not know its speed keeps one`() {
        assertEquals(1f, Resume.toKeep(90_000, 10 * MIN, live = false, speed = -1f)!!.speed)
    }

    @Test fun `kept then opened again comes back to the same place`() {
        val kept = Resume.toKeep(23 * MIN, 50 * MIN, live = false, speed = 1f)
        assertEquals(23 * MIN, Resume.startAt(kept, live = false, rememberShort = false))
        // …and one watched to the end starts again.
        assertNull(Resume.startAt(Resume.toKeep(50 * MIN, 50 * MIN, live = false, speed = 1f), live = false, rememberShort = false))
    }

    @Test fun `the bar on a card is how far it was watched`() {
        assertEquals(0, Resume.percent(null))
        assertEquals(25, Resume.percent(Kept(10 * MIN, 40 * MIN)))
        assertEquals(100, Resume.percent(Kept(41 * MIN, 40 * MIN)))
        assertEquals(0, Resume.percent(Kept(5, 0)))
    }

    @Test fun `a video starts at the speed SmartTube remembers, its own when they keep one per video, and live at one`() {
        assertEquals(1.25f, Resume.startSpeed(null, perVideo = false, remembered = 1.25f, live = false))
        assertEquals(2f, Resume.startSpeed(Kept(1, 2, 2f), perVideo = true, remembered = 1.25f, live = false))
        assertEquals(1.25f, Resume.startSpeed(Kept(1, 2, 2f), perVideo = false, remembered = 1.25f, live = false))
        assertEquals(1.25f, Resume.startSpeed(null, perVideo = true, remembered = 1.25f, live = false))
        assertEquals(1f, Resume.startSpeed(Kept(1, 2, 2f), perVideo = true, remembered = 1.25f, live = true))
        assertEquals(1f, Resume.startSpeed(null, perVideo = false, remembered = -1f, live = false))
    }

    @Test fun `while playing the place is due every thirty seconds, and never while paused`() {
        var now = 0L
        val clock = KeepClock { now }
        now += Resume.KEEP_EVERY_MS - 1
        assertFalse(clock.due(playing = true))
        now += 1
        assertTrue(clock.due(playing = true))
        assertFalse(clock.due(playing = false))
        clock.kept()
        assertFalse(clock.due(playing = true))
    }
}

class UpNextTest {
    private val queued = card("q")
    private val suggested = card("s")

    @Test fun `next is what is queued, then what YouTube says follows, then nothing`() {
        assertEquals(AtEnd.Play(queued, fromQueue = true), UpNext.next(queued, suggested))
        assertEquals(AtEnd.Play(suggested, fromQueue = false), UpNext.next(null, suggested))
        assertEquals(AtEnd.Stay, UpNext.next(null, null))
    }

    @Test fun `play the next plays on at the end`() {
        assertEquals(AtEnd.Play(suggested, fromQueue = false), UpNext.atEnd(EndMode.ALL, null, suggested))
        assertEquals(AtEnd.Stay, UpNext.atEnd(EndMode.ALL, null, null))
    }

    @Test fun `play it again repeats whatever is queued`() {
        assertEquals(AtEnd.Replay, UpNext.atEnd(EndMode.ONE, queued, suggested))
    }

    @Test fun `stop stays, and does not go on to a suggestion`() {
        assertEquals(AtEnd.Stay, UpNext.atEnd(EndMode.PAUSE, null, suggested))
    }

    @Test fun `close closes, and does not go on to a suggestion`() {
        assertEquals(AtEnd.Close, UpNext.atEnd(EndMode.CLOSE, null, suggested))
    }

    @Test fun `a queued video plays even under stop or close, unless SmartTube's queue setting says the mode holds`() {
        assertEquals(AtEnd.Play(queued, fromQueue = true), UpNext.atEnd(EndMode.PAUSE, queued, suggested))
        assertEquals(AtEnd.Play(queued, fromQueue = true), UpNext.atEnd(EndMode.CLOSE, queued, suggested))
        assertEquals(AtEnd.Stay, UpNext.atEnd(EndMode.PAUSE, queued, suggested, queueKeepsMode = true))
        assertEquals(AtEnd.Close, UpNext.atEnd(EndMode.CLOSE, queued, suggested, queueKeepsMode = true))
    }

    @Test fun `the playlist mode plays only what is queued`() {
        assertEquals(AtEnd.Stay, UpNext.atEnd(EndMode.LIST, null, suggested))
        assertEquals(AtEnd.Play(queued, fromQueue = true), UpNext.atEnd(EndMode.LIST, queued, suggested))
    }

    @Test fun `modes that need a playlist play on without one, as SmartTube's do`() {
        assertEquals(AtEnd.Play(suggested, fromQueue = false), UpNext.atEnd(EndMode.SHUFFLE, null, suggested))
        assertEquals(AtEnd.Play(suggested, fromQueue = false), UpNext.atEnd(EndMode.REVERSE_LIST, null, suggested))
    }

    @Test fun `SmartTube's numbers map to the modes and an unknown one is play the next`() {
        assertEquals(listOf(EndMode.PAUSE, EndMode.CLOSE, EndMode.ALL, EndMode.ONE, EndMode.SHUFFLE, EndMode.LIST, EndMode.REVERSE_LIST), (0..6).map { EndMode.of(it) })
        assertEquals(EndMode.ALL, EndMode.of(42))
        assertEquals(2, EndMode.ALL.code)
    }

    @Test fun `previous goes to the start past ten seconds, to the video before within them`() {
        assertEquals(GoBack.Restart, UpNext.previous(10_001, queued))
        assertEquals(GoBack.Play(queued), UpNext.previous(10_000, queued))
        assertEquals(GoBack.Restart, UpNext.previous(4_000, null))
        assertEquals(GoBack.Nothing, UpNext.previous(0, null))
    }
}

class TrailTest {
    private val trail = Trail()

    @Test fun `an empty trail has nothing either way`() {
        assertNull(trail.current); assertNull(trail.next()); assertNull(trail.previous())
    }

    @Test fun `videos opened one after another can be walked back and forward`() {
        trail.opened(card("a")); trail.opened(card("b")); trail.opened(card("c"))
        assertEquals("b", trail.previous()!!.videoId)
        trail.opened(trail.previous()!!, fromTrail = true)
        assertEquals("b", trail.current!!.videoId)
        assertEquals("a", trail.previous()!!.videoId)
        assertEquals("c", trail.next()!!.videoId)
    }

    @Test fun `opening something new from the middle drops what was ahead`() {
        trail.opened(card("a")); trail.opened(card("b")); trail.opened(card("c"))
        trail.opened(card("a"), fromTrail = true)
        trail.opened(card("x"))
        assertNull(trail.next())
        assertEquals("a", trail.previous()!!.videoId)
    }

    @Test fun `a video opened again is in the trail once, at the end`() {
        trail.opened(card("a")); trail.opened(card("b")); trail.opened(card("a"))
        assertEquals("a", trail.current!!.videoId)
        assertEquals("b", trail.previous()!!.videoId)
        trail.opened(card("b"), fromTrail = true)
        assertNull(trail.previous())
    }

    @Test fun `the same video opened twice in a row does not make a step`() {
        trail.opened(card("a")); trail.opened(card("a", "Its full title"))
        assertNull(trail.previous())
        assertEquals("Its full title", trail.current!!.title)
    }

    @Test fun `the trail forgets its oldest past its size`() {
        val short = Trail(most = 3)
        listOf("a", "b", "c", "d").forEach { short.opened(card(it)) }
        short.opened(card("c"), fromTrail = true); short.opened(card("b"), fromTrail = true)
        assertNull(short.previous())
        assertEquals("c", short.next()!!.videoId)
    }
}

class ChoicesTest {
    @Test fun `speeds read as people write them`() {
        assertEquals(listOf("0.25×", "0.5×", "1×", "1.05×", "1.25×", "2×"), listOf(0.25f, 0.5f, 1f, 1.05f, 1.25f, 2f).map(Choices::speedLabel))
    }

    @Test fun `the speed in use is marked in SmartTube's list`() {
        val list = Choices.speeds(listOf(0.5f, 1f, 1.5f, 2f), 1.5f)
        assertEquals(listOf("0.5×", "1×", "1.5×", "2×"), list.map { it.label })
        assertEquals("1.5×", Choices.chosenLabel(list))
        assertEquals(150, list.single { it.chosen }.key)
    }

    @Test fun `a speed their list lacks is shown among them, in order`() {
        val list = Choices.speeds(listOf(0.5f, 1f, 2f), 1.3f)
        assertEquals(listOf("0.5×", "1×", "1.3×", "2×"), list.map { it.label })
        assertEquals("1.3×", Choices.chosenLabel(list))
    }

    @Test fun `tracks keep their titles and their places, off under our word`() {
        val list = Choices.tracks(listOf(Track(null, isDefault = true, selected = false), Track("1080p", false, true), Track("720p", false, false)), "Off")
        assertEquals(listOf(Choice(0, "Off", false), Choice(1, "1080p", true), Choice(2, "720p", false)), list)
    }

    @Test fun `a track with no title is left out and the others keep their places`() {
        val list = Choices.tracks(listOf(Track("  ", false, false), Track(null, false, false), Track("English", false, true)), "Off")
        assertEquals(listOf(Choice(2, "English", true)), list)
    }

    @Test fun `the same title is listed once, as the selected one of them`() {
        val list = Choices.tracks(listOf(Track("720p", false, false), Track("720p", false, true), Track("480p", false, false)), "Off")
        assertEquals(listOf(Choice(1, "720p", true), Choice(2, "480p", false)), list)
    }

    @Test fun `with nothing selected, off is what is in effect`() {
        val list = Choices.tracks(listOf(Track(null, true, false), Track("English", false, false)), "Off")
        assertEquals("Off", Choices.chosenLabel(list))
        assertNull(Choices.chosenLabel(Choices.tracks(listOf(Track("English", false, false)), "Off")))
        assertTrue(Choices.tracks(emptyList(), "Off").isEmpty())
    }
}

class CaptionLinesTest {
    private val lines = CaptionLines()

    @Test fun `plain captions pass as they are`() {
        assertEquals(listOf("Hello there."), lines.clean(listOf("Hello there.")))
        assertEquals(listOf("A new sentence."), lines.clean(listOf("A new sentence.")))
    }

    @Test fun `rolling captions show each line once`() {
        assertEquals(listOf("so today we are"), lines.clean(listOf("so today we are")))
        // The next cue repeats the line above and adds one.
        assertEquals(listOf("going to look at"), lines.clean(listOf("so today we are\ngoing to look at")))
        assertEquals(listOf("the inside of it"), lines.clean(listOf("going to look at\nthe inside of it")))
    }

    @Test fun `a cue that only carries the line over is held back`() {
        assertTrue(lines.clean(listOf("so today we are\n")).isEmpty())
        assertEquals(listOf("going to look at"), lines.clean(listOf("so today we are\ngoing to look at")))
    }

    @Test fun `two fresh lines are shown whole`() {
        assertEquals(listOf("first line\nsecond line"), lines.clean(listOf("first line\nsecond line")))
    }

    @Test fun `after a reset nothing is taken out`() {
        lines.clean(listOf("hello"))
        lines.reset()
        assertEquals(listOf("hello again"), lines.clean(listOf("hello again")))
    }
}
