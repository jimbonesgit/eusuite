package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRulesTest {
    private val video = Card(videoId = "v1", title = "A video", subtitle = "Its channel")
    private fun ui(phase: Phase, positionMs: Long = 30_000, durationMs: Long = 600_000) = PlayerUi(phase = phase, positionMs = positionMs, durationMs = durationMs)
    private fun of(ui: PlayerUi, speed: Float = 1f, next: Boolean = false, previous: Boolean = false, visible: Boolean = true) =
        SessionRules.of(ui, video, speed, next, previous, visible)

    @Test fun `it says what is playing, by whom, how long and where`() {
        val s = of(ui(Phase.PLAYING))
        assertEquals("v1", s.mediaId); assertEquals("A video", s.title); assertEquals("Its channel", s.artist)
        assertEquals(600_000, s.durationMs); assertEquals(30_000, s.positionMs)
        assertEquals(SessionPlay.PLAYING, s.play)
    }

    @Test fun `each phase of the player is a state of the session`() {
        assertEquals(
            listOf(SessionPlay.BUFFERING, SessionPlay.PLAYING, SessionPlay.PAUSED, SessionPlay.BUFFERING, SessionPlay.STOPPED, SessionPlay.ERROR),
            listOf(Phase.LOADING, Phase.PLAYING, Phase.PAUSED, Phase.BUFFERING, Phase.ENDED, Phase.FAILED).map { of(ui(it)).play })
    }

    @Test fun `the place moves by itself only while playing, at the speed chosen`() {
        assertEquals(1.5f, of(ui(Phase.PLAYING), speed = 1.5f).rate)
        assertEquals(0f, of(ui(Phase.PAUSED), speed = 1.5f).rate)
        assertEquals(0f, of(ui(Phase.BUFFERING), speed = 1.5f).rate)
        assertEquals(1f, of(ui(Phase.PLAYING), speed = -1f).rate)
    }

    @Test fun `play, pause and seek are offered once there is something to play`() {
        assertTrue(of(ui(Phase.PAUSED)).canPlayPause); assertTrue(of(ui(Phase.PAUSED)).canSeek)
        assertTrue(of(ui(Phase.ENDED)).canPlayPause)
        assertFalse(of(ui(Phase.LOADING)).canPlayPause); assertFalse(of(ui(Phase.LOADING)).canSeek)
        assertFalse(of(ui(Phase.FAILED)).canPlayPause)
        assertFalse(of(ui(Phase.PLAYING, durationMs = 0)).canSeek)
    }

    @Test fun `next is offered when something follows, previous whenever it can at least go to the start`() {
        assertFalse(of(ui(Phase.PLAYING)).canNext)
        assertTrue(of(ui(Phase.PLAYING), next = true).canNext)
        assertTrue(of(ui(Phase.PLAYING)).canPrevious)
        assertFalse(of(ui(Phase.LOADING)).canPrevious)
        assertTrue(of(ui(Phase.LOADING), previous = true).canPrevious)
    }

    @Test fun `away from the screen the session stands down and offers nothing`() {
        val s = of(ui(Phase.PAUSED), next = true, previous = true, visible = false)
        assertFalse(s.active)
        assertFalse(s.canPlayPause || s.canSeek || s.canNext || s.canPrevious)
        assertTrue(of(ui(Phase.PAUSED)).active)
    }

    @Test fun `the first state is always told`() {
        assertTrue(SessionRules.changed(null, 0, of(ui(Phase.PLAYING)), 0))
    }

    @Test fun `a place that moved as the clock said is not told again`() {
        val at30 = of(ui(Phase.PLAYING, positionMs = 30_000))
        assertFalse(SessionRules.changed(at30, 1_000, of(ui(Phase.PLAYING, positionMs = 30_250)), 1_250))
        assertFalse(SessionRules.changed(at30, 1_000, of(ui(Phase.PLAYING, positionMs = 90_000)), 61_000))
    }

    @Test fun `at another speed the clock runs at that speed`() {
        val at30 = of(ui(Phase.PLAYING, positionMs = 30_000), speed = 2f)
        assertFalse(SessionRules.changed(at30, 0, of(ui(Phase.PLAYING, positionMs = 50_000), speed = 2f), 10_000))
        assertTrue(SessionRules.changed(at30, 0, of(ui(Phase.PLAYING, positionMs = 40_000), speed = 2f), 10_000))
    }

    @Test fun `a seek, or a stall, is told`() {
        val at30 = of(ui(Phase.PLAYING, positionMs = 30_000))
        assertTrue(SessionRules.changed(at30, 1_000, of(ui(Phase.PLAYING, positionMs = 120_000)), 1_250))
        assertTrue(SessionRules.changed(at30, 1_000, of(ui(Phase.PLAYING, positionMs = 30_000)), 3_000))
    }

    @Test fun `paused, the place stays and only a seek is told`() {
        val paused = of(ui(Phase.PAUSED, positionMs = 30_000))
        assertFalse(SessionRules.changed(paused, 0, of(ui(Phase.PAUSED, positionMs = 30_000)), 60_000))
        assertTrue(SessionRules.changed(paused, 0, of(ui(Phase.PAUSED, positionMs = 45_000)), 60_000))
    }

    @Test fun `any other change is told at once`() {
        val playing = of(ui(Phase.PLAYING))
        assertTrue(SessionRules.changed(playing, 0, of(ui(Phase.PAUSED)), 0))
        assertTrue(SessionRules.changed(playing, 0, of(ui(Phase.PLAYING), speed = 1.25f), 0))
        assertTrue(SessionRules.changed(playing, 0, of(ui(Phase.PLAYING), next = true), 0))
        assertTrue(SessionRules.changed(playing, 0, of(ui(Phase.PLAYING), visible = false), 0))
    }

    @Test fun `what describes the video is told when the video, its words or its length change, not when the place does`() {
        val playing = of(ui(Phase.PLAYING))
        assertTrue(SessionRules.describesAnother(null, playing))
        assertFalse(SessionRules.describesAnother(playing, of(ui(Phase.PAUSED, positionMs = 99_000))))
        assertTrue(SessionRules.describesAnother(playing, of(ui(Phase.PLAYING, durationMs = 700_000))))
        assertTrue(SessionRules.describesAnother(playing, SessionRules.of(ui(Phase.PLAYING), video.copy(title = "Its full title"), 1f, false, false, true)))
        assertTrue(SessionRules.describesAnother(playing, SessionRules.of(ui(Phase.PLAYING), video.copy(videoId = "v2"), 1f, false, false, true)))
    }
}
