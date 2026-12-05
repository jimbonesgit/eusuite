package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteModelTest {
    private val transport = FakeTransport()
    private val store = FakeStore()
    private var clock = 1_000L
    private val seen = ArrayList<RemoteUi>()
    private fun model() = RemoteModel(transport, store, { clock }) { seen += it }
    private val tv = RemoteDevice("screen-1", "Living room")
    private val other = RemoteDevice("screen-2", "Bedroom")

    /** A model already linked to [tv]. */
    private fun linked(): RemoteModel = model().also {
        it.pair("123 456 789 012"); transport.pairings.last().onResult(tv); transport.sessions.last().onEvent(RemoteEvent.Connected)
    }

    // ── the code ──

    @Test fun codeIsTwelveDigitsHoweverTyped() {
        assertEquals("123456789012", RemoteModel.pairingCode("123 456 789 012"))
        assertEquals("123456789012", RemoteModel.pairingCode("123-456-789-012"))
        assertEquals("123456789012", RemoteModel.pairingCode(" 123456789012\n"))
    }

    @Test fun shortLongOrLetteredCodesAreNotCodes() {
        assertNull(RemoteModel.pairingCode("123 456 789"))
        assertNull(RemoteModel.pairingCode("1234567890123"))
        assertNull(RemoteModel.pairingCode("12345678901a"))
        assertNull(RemoteModel.pairingCode(""))
    }

    @Test fun codeIsShownInThrees() {
        assertEquals("123 456 7", RemoteModel.showCode("1234567"))
        assertEquals("123 456 789 012", RemoteModel.showCode("123456789012345"))
        assertEquals("", RemoteModel.showCode(""))
    }

    @Test fun aBadCodeAsksNothingAndSaysSo() {
        val m = model()
        assertFalse(m.pair("12345"))
        assertTrue(m.ui.codeProblem)
        assertTrue(transport.pairings.isEmpty())
        m.codeEdited()
        assertFalse(m.ui.codeProblem)
    }

    // ── linking ──

    @Test fun pairingRemembersTheScreenAndConnects() {
        val m = model()
        assertTrue(m.pair("123 456 789 012"))
        assertEquals(Link.PAIRING, m.ui.link)
        assertEquals("123456789012", transport.pairings.single().code)
        transport.pairings.single().onResult(tv)
        assertEquals(listOf(tv), m.ui.devices)
        assertEquals(Link.CONNECTING, m.ui.link)
        assertEquals(tv, transport.sessions.single().device)
        transport.sessions.single().onEvent(RemoteEvent.Connected)
        assertEquals(Link.ON, m.ui.link)
        assertTrue(m.ui.connected)
    }

    @Test fun knownScreensSurviveARestart() {
        linked()
        val again = model()
        assertEquals(listOf(tv), again.ui.devices)
        assertEquals(Link.OFF, again.ui.link)
    }

    @Test fun aFailedPairingSaysWhyAndRemembersNothing() {
        val m = model()
        m.pair("123456789012")
        transport.pairings.single().onError("HTTP 404")
        assertEquals(Link.FAILED, m.ui.link)
        assertEquals("HTTP 404", m.ui.error)
        assertNull(m.ui.device)
        assertTrue(m.ui.devices.isEmpty())
    }

    @Test fun aScreenLinkedAgainKeepsItsGivenNameAndGoesFirst() {
        val m = linked()
        m.rename(tv, "Big screen")
        m.pair("999999999999"); transport.pairings.last().onResult(other)
        assertEquals(listOf("Bedroom", "Big screen"), m.ui.devices.map { it.name })
        m.pair("123456789012"); transport.pairings.last().onResult(tv)
        assertEquals(listOf("Big screen", "Bedroom"), m.ui.devices.map { it.name })
        assertEquals(listOf("Big screen", "Bedroom"), model().ui.devices.map { it.name })
    }

    @Test fun renamingToNothingIsIgnored() {
        val m = linked()
        m.rename(tv, "   ")
        assertEquals("Living room", m.ui.devices.single().name)
    }

    @Test fun namesWithTabsAndLineEndsSurviveTheStore() {
        val m = linked()
        m.rename(tv, "Up\tstairs\\TV")
        assertEquals("Up\tstairs\\TV", model().ui.devices.single().name)
    }

    @Test fun connectingElsewhereClosesTheOldSession() {
        val m = linked()
        val first = transport.sessions.last()
        m.connect(other)
        assertTrue(first.cancelled)
        first.onEvent(RemoteEvent.Volume(10))            // a late word from the old screen
        assertNull(m.ui.volume)
        assertEquals(other, m.ui.device)
    }

    @Test fun forgettingTheLinkedScreenEndsTheLink() {
        val m = linked()
        m.forget(tv)
        assertTrue(transport.sessions.last().cancelled)
        assertEquals(Link.OFF, m.ui.link)
        assertTrue(m.ui.devices.isEmpty())
        assertTrue(model().ui.devices.isEmpty())
    }

    @Test fun forgettingAnotherScreenLeavesTheLink() {
        val m = linked()
        m.pair("999999999999"); transport.pairings.last().onResult(other); transport.sessions.last().onEvent(RemoteEvent.Connected)
        m.forget(tv)
        assertEquals(Link.ON, m.ui.link)
        assertEquals(listOf(other), m.ui.devices)
    }

    @Test fun disconnectKeepsTheScreensAndDropsTheRest() {
        val m = linked()
        m.playOn(card("a"))
        m.disconnect()
        assertTrue(transport.sessions.last().cancelled)
        assertEquals(RemoteUi(devices = listOf(tv)), m.ui)
    }

    @Test fun aLostLinkSaysWhyAndCanBeTriedAgain() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.Lost("timeout"))
        assertEquals(Link.FAILED, m.ui.link)
        assertEquals("timeout", m.ui.error)
        assertEquals(tv, m.ui.device)
        m.retry()
        assertEquals(Link.CONNECTING, m.ui.link)
        assertEquals(2, transport.sessions.size)
    }

    @Test fun theScreenClosingIsToldApartFromAFailure() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.ScreenGone)
        assertEquals(Link.FAILED, m.ui.link)
        assertTrue(m.ui.screenGone)
        assertNull(m.ui.error)
    }

    // ── play this on the TV ──

    @Test fun onlyYouTubeVideosCanBeSent() {
        assertTrue(RemoteModel.canSend(card("a")))
        assertFalse(RemoteModel.canSend(Card(videoId = "src:s1:x", title = "Episode", mediaUrl = "https://example.org/a.mp3", fromSource = true)))
        val m = linked()
        assertFalse(m.playOn(Card(videoId = "src:s1:x", title = "Episode", fromSource = true)))
        assertTrue(transport.sent.isEmpty())
        assertNull(m.ui.waiting)
    }

    @Test fun linkedAVideoIsSentAtOnce() {
        val m = linked()
        assertTrue(m.playOn(card("a", "First")))
        assertEquals(listOf<RemoteCommand>(RemoteCommand.PlayNow("a")), transport.sent)
        assertEquals("a", m.ui.videoId)
        assertEquals("First", m.ui.title)
        assertEquals(TvPhase.BUFFERING, m.ui.phase)
        assertNull(m.ui.waiting)
    }

    @Test fun withNoScreenKnownTheVideoWaitsForOneToBeLinked() {
        val m = model()
        assertFalse(m.playOn(card("a", "First")))
        assertEquals(Queued("a", "First"), m.ui.waiting)
        m.pair("123456789012")
        assertEquals(Queued("a", "First"), m.ui.waiting)
        transport.pairings.last().onResult(tv)
        assertTrue(transport.sent.isEmpty())
        transport.sessions.last().onEvent(RemoteEvent.Connected)
        assertEquals(listOf<RemoteCommand>(RemoteCommand.PlayNow("a")), transport.sent)
        assertNull(m.ui.waiting)
    }

    @Test fun withOneScreenKnownItIsLinkedWithoutAsking() {
        linked()
        val m = model()                                   // a fresh start: known, not linked
        assertTrue(m.playOn(card("a")))
        assertEquals(Link.CONNECTING, m.ui.link)
        transport.sessions.last().onEvent(RemoteEvent.Connected)
        assertEquals(RemoteCommand.PlayNow("a"), transport.sent.last())
    }

    @Test fun withSeveralScreensKnownThePersonChooses() {
        val first = linked()
        first.pair("999999999999"); transport.pairings.last().onResult(other)
        val sessions = transport.sessions.size
        val m = model()
        assertFalse(m.playOn(card("a")))
        assertEquals(sessions, transport.sessions.size)
        m.connect(other); transport.sessions.last().onEvent(RemoteEvent.Connected)
        assertEquals(RemoteCommand.PlayNow("a"), transport.sent.last())
    }

    @Test fun theLastVideoChosenWhileLinkingIsTheOneSent() {
        val m = model()
        m.pair("123456789012")
        assertTrue(m.playOn(card("a")))
        assertTrue(m.playOn(card("b")))
        transport.pairings.last().onResult(tv); transport.sessions.last().onEvent(RemoteEvent.Connected)
        assertEquals(listOf<RemoteCommand>(RemoteCommand.PlayNow("b")), transport.sent)
    }

    @Test fun whatWaitsCanBeDropped() {
        val m = model()
        m.playOn(card("a"))
        m.dropWaiting()
        m.pair("123456789012"); transport.pairings.last().onResult(tv); transport.sessions.last().onEvent(RemoteEvent.Connected)
        assertTrue(transport.sent.isEmpty())
    }

    @Test fun queueingGoesBehindWhatPlaysAndPlaysWhenNothingDoes() {
        val m = linked()
        assertTrue(m.queueOn(card("a", "First")))        // nothing playing: it plays
        assertEquals(RemoteCommand.PlayNow("a"), transport.sent.last())
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 0, 60_000))
        assertTrue(m.queueOn(card("b", "Second")))
        assertEquals(RemoteCommand.AddToQueue("b"), transport.sent.last())
        assertEquals(listOf("First", "Second"), m.ui.queue.map { it.title })
        m.queueOn(card("b", "Second"))                    // once is enough
        assertEquals(2, transport.sent.size)
    }

    @Test fun playingNowReplacesTheQueue() {
        val m = linked()
        m.playOn(card("a")); transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 0, 60_000))
        m.queueOn(card("b"))
        m.playOn(card("c"))
        assertEquals(listOf("c"), m.ui.queue.map { it.videoId })
    }

    // ── the controls ──

    @Test fun nothingIsSentWithoutALink() {
        val m = model()
        m.playPause(); m.next(); m.previous(); m.stop(); m.volume(50); m.seekTo(1000); m.skip(10)
        assertTrue(transport.sent.isEmpty())
    }

    @Test fun playPauseFollowsWhatTheScreenSays() {
        val m = linked()
        val screen = transport.sessions.last()
        screen.onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 0, 60_000))
        m.playPause()
        assertEquals(RemoteCommand.Pause, transport.sent.last())
        assertEquals(TvPhase.PLAYING, m.ui.phase)        // until the screen says otherwise
        screen.onEvent(RemoteEvent.StateChanged(TvPhase.PAUSED, 5_000, 60_000))
        m.playPause()
        assertEquals(RemoteCommand.Play, transport.sent.last())
    }

    @Test fun seekingStaysInsideTheVideo() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PAUSED, 30_000, 60_000))
        m.seekTo(90_000)
        assertEquals(RemoteCommand.SeekTo(60_000), transport.sent.last())
        m.seekTo(-5)
        assertEquals(RemoteCommand.SeekTo(0), transport.sent.last())
        assertEquals(0, m.ui.positionMs)
    }

    @Test fun noSeekingBeforeTheLengthIsKnown() {
        val m = linked()
        m.playOn(card("a"))
        m.seekTo(10_000); m.skip(10)
        assertEquals(1, transport.sent.size)
    }

    @Test fun thePositionRunsOnBetweenReportsWhilePlaying() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 10_000, 60_000))
        clock += 4_000
        m.tick()
        assertEquals(14_000, m.ui.positionMs)
        clock += 100_000
        m.tick()
        assertEquals(60_000, m.ui.positionMs)            // never past the end
    }

    @Test fun thePositionStandsStillWhilePaused() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PAUSED, 10_000, 60_000))
        clock += 4_000
        m.tick()
        assertEquals(10_000, m.ui.positionMs)
    }

    @Test fun skipCountsFromWhereItIsNow() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 10_000, 60_000))
        clock += 5_000
        m.skip(10)
        assertEquals(RemoteCommand.SeekTo(25_000), transport.sent.last())
        m.skip(-10)
        assertEquals(RemoteCommand.SeekTo(15_000), transport.sent.last())
    }

    @Test fun aReportWithoutALengthKeepsTheKnownOne() {
        val m = linked()
        val screen = transport.sessions.last()
        screen.onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 0, 60_000))
        screen.onEvent(RemoteEvent.StateChanged(TvPhase.PAUSED, 7_000, 0))
        assertEquals(60_000, m.ui.durationMs)
        assertEquals(7_000, m.ui.positionMs)
    }

    @Test fun volumeStaysBetweenNoughtAndAHundred() {
        val m = linked()
        m.volume(140)
        assertEquals(RemoteCommand.SetVolume(100), transport.sent.last())
        assertEquals(100, m.ui.volume)
        m.volumeBy(-250)
        assertEquals(RemoteCommand.SetVolume(0), transport.sent.last())
    }

    @Test fun volumeStepsWaitUntilTheScreenHasSaidItsVolume() {
        val m = linked()
        m.volumeBy(5)
        assertTrue(transport.sent.isEmpty())
        transport.sessions.last().onEvent(RemoteEvent.Volume(40))
        m.volumeBy(5)
        assertEquals(RemoteCommand.SetVolume(45), transport.sent.last())
    }

    @Test fun stopEmptiesWhatPlaysAndKeepsTheLink() {
        val m = linked()
        m.playOn(card("a"))
        m.stop()
        assertEquals(RemoteCommand.Stop, transport.sent.last())
        assertNull(m.ui.videoId)
        assertTrue(m.ui.queue.isEmpty())
        assertEquals(Link.ON, m.ui.link)
    }

    @Test fun aVideoSomeoneElseStartedHasNoTitleHere() {
        val m = linked()
        transport.sessions.last().onEvent(RemoteEvent.NowPlaying("zzz", TvPhase.PLAYING, 0, 10_000))
        assertEquals("zzz", m.ui.videoId)
        assertNull(m.ui.title)
    }

    @Test fun theScreenSayingNothingPlaysClearsIt() {
        val m = linked()
        val screen = transport.sessions.last()
        screen.onEvent(RemoteEvent.NowPlaying("a", TvPhase.PLAYING, 0, 10_000))
        screen.onEvent(RemoteEvent.NowPlaying(null, TvPhase.IDLE, 0, 0))
        assertNull(m.ui.videoId)
        assertEquals(TvPhase.IDLE, m.ui.phase)
        assertFalse(m.ui.canSeek)
    }
}
