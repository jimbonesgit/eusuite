package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The lounge's text, on records written by hand in the shape of SmartTube's own test record
 * (MediaServiceCore …/test/resources/lounge/bind.txt). Nothing here was captured from the service.
 */
class LoungeWireTest {
    private val opening = """
        271
        [[0,["c","F052B2115F9479B9","",8]
        ]
        ,[1,["S","S8sDQ9Oxs3ffI3RjBZYcRj0fLOQ7IzbM"]]
        ,[2,["loungeStatus",{"devices":"[{\"app\":\"lb-v4\",\"name\":\"Living room [eutube]\",\"type\":\"LOUNGE_SCREEN\"}]"}]]
        ,[3,["nowPlaying",{"videoId":"hWKr20RnVM0","state":"1","currentTime":"12.5","duration":"330"}]]
        ]
    """.trimIndent() + "\n"

    @Test fun theOpeningAnswerNamesTheSession() {
        val messages = LoungeWire.Chunks().feed(opening)
        assertEquals(listOf("c", "S", "loungeStatus", "nowPlaying"), messages.map { it.name })
        assertEquals("F052B2115F9479B9", messages.mapNotNull { LoungeWire.sessionId(it) }.single())
        assertEquals("S8sDQ9Oxs3ffI3RjBZYcRj0fLOQ7IzbM", messages.mapNotNull { LoungeWire.gsessionId(it) }.single())
        assertEquals(3, messages.last().index)
    }

    @Test fun theStreamIsReadInPiecesOfAnySize() {
        val chunks = LoungeWire.Chunks()
        val got = ArrayList<LoungeWire.Message>()
        for (piece in opening.chunked(7)) got += chunks.feed(piece)
        assertEquals(listOf(0, 1, 2, 3), got.map { it.index })
    }

    @Test fun bracketsAndQuotesInsideTextDoNotEndAMessage() {
        val text = "58\n[[4,[\"nowPlaying\",{\"videoId\":\"a]b\\\"[c\",\"state\":\"2\"}]]]\n"
        val event = LoungeWire.Chunks().feed(text).single().let { LoungeWire.event(it) } as RemoteEvent.NowPlaying
        assertEquals("a]b\"[c", event.videoId)
    }

    @Test fun severalListsInOnePieceAreAllRead() {
        val text = "20\n[[5,[\"noop\"]]\n]\n42\n[[6,[\"onVolumeChanged\",{\"volume\":\"35\",\"muted\":\"false\"}]]]\n"
        val messages = LoungeWire.Chunks().feed(text)
        assertEquals(listOf("noop", "onVolumeChanged"), messages.map { it.name })
        assertNull(LoungeWire.event(messages[0]))
        assertEquals(RemoteEvent.Volume(35), LoungeWire.event(messages[1]))
    }

    @Test fun whatIsNotAMessageIsPassedOver() {
        assertTrue(LoungeWire.Chunks().feed("12\n[[\"x\"],[7],7]\n").isEmpty())
        assertTrue(LoungeWire.Chunks().feed("not the service").isEmpty())
    }

    @Test fun nowPlayingIsReadInMilliseconds() {
        val event = LoungeWire.event(LoungeWire.Chunks().feed(opening).last())
        assertEquals(RemoteEvent.NowPlaying("hWKr20RnVM0", TvPhase.PLAYING, 12_500, 330_000), event)
    }

    @Test fun nowPlayingWithoutAVideoMeansNothingPlays() {
        val event = LoungeWire.event(LoungeWire.Chunks().feed("[[9,[\"nowPlaying\",{}]]]").single()) as RemoteEvent.NowPlaying
        assertNull(event.videoId)
        assertEquals(TvPhase.IDLE, event.phase)
    }

    @Test fun stateChangesCarryTheStatesSmartTubeWrites() {
        fun phase(state: String) = (LoungeWire.event(LoungeWire.Chunks().feed("[[1,[\"onStateChange\",{\"state\":\"$state\",\"currentTime\":\"3\",\"duration\":\"10.0\",\"cpn\":\"foo\"}]]]").single()) as RemoteEvent.StateChanged)
        assertEquals(RemoteEvent.StateChanged(TvPhase.PLAYING, 3_000, 10_000), phase("1"))
        assertEquals(TvPhase.PAUSED, phase("2").phase)
        assertEquals(TvPhase.BUFFERING, phase("3").phase)
        assertEquals(TvPhase.IDLE, phase("-1").phase)
    }

    @Test fun theScreenLeavingIsHeard() {
        assertEquals(RemoteEvent.ScreenGone, LoungeWire.event(LoungeWire.Chunks().feed("[[2,[\"loungeScreenDisconnected\"]]]").single()))
    }

    // ── what the remote says ──

    @Test fun playNowIsTheCommandSmartTubeOpensAVideoOn() {
        val f = LoungeWire.fields(RemoteCommand.PlayNow("hWKr20RnVM0", 42_900), 0)
        assertEquals("setPlaylist", f["req0__sc"])
        assertEquals("hWKr20RnVM0", f["req0_videoId"])
        assertEquals("42", f["req0_currentTime"])
        assertEquals("0", f["req0_currentIndex"])
        assertEquals("1", f["count"])
        assertEquals("0", f["ofs"])
    }

    @Test fun everyCommandHasItsName() {
        fun name(c: RemoteCommand) = LoungeWire.fields(c, 3)["req0__sc"]
        assertEquals("addVideo", name(RemoteCommand.AddToQueue("a")))
        assertEquals("play", name(RemoteCommand.Play))
        assertEquals("pause", name(RemoteCommand.Pause))
        assertEquals("seekTo", name(RemoteCommand.SeekTo(1)))
        assertEquals("next", name(RemoteCommand.Next))
        assertEquals("previous", name(RemoteCommand.Previous))
        assertEquals("setVolume", name(RemoteCommand.SetVolume(5)))
        assertEquals("stopVideo", name(RemoteCommand.Stop))
        assertEquals("3", LoungeWire.fields(RemoteCommand.Play, 3)["ofs"])
    }

    @Test fun seekAndVolumeCarryTheirNumbers() {
        assertEquals("75", LoungeWire.fields(RemoteCommand.SeekTo(75_400), 0)["req0_newTime"])
        assertEquals("100", LoungeWire.fields(RemoteCommand.SetVolume(130), 0)["req0_volume"])
        assertEquals("a", LoungeWire.fields(RemoteCommand.AddToQueue("a"), 0)["req0_videoId"])
    }

    @Test fun formsEscapeBothSides() {
        assertEquals("name=Pixel%207%20%C2%B7%20eutube&a%26b=1%3D2", LoungeWire.form(linkedMapOf("name" to "Pixel 7 · eutube", "a&b" to "1=2")))
    }

    @Test fun theOpeningRequestSaysItIsARemote() {
        val says = LoungeWire.openFields("id-1", "Phone", "token")
        assertEquals("REMOTE_CONTROL", says["device"])
        assertEquals("token", says["loungeIdToken"])
        assertEquals("id-1", says["id"])
        val q = LoungeWire.openQuery(100)
        assertEquals("100", q["RID"])
        assertNull("the token is not in the address", q["loungeIdToken"])
    }

    @Test fun theListeningRequestCarriesTheSessionAndTheLastNumberHeard() {
        val q = LoungeWire.bindQuery("id-1", "Phone", "token", rid = 0, sid = "SID", gsession = "G", listen = true, lastIndex = 7)
        assertEquals("rpc", q["RID"])
        assertEquals("SID", q["SID"])
        assertEquals("G", q["gsessionid"])
        assertEquals("7", q["AID"])
        assertEquals("xmlhttp", q["TYPE"])
    }

    // ── joining ──

    @Test fun aScreenIsReadFromThePairingAnswer() {
        val screen = LoungeWire.parseScreen("""{"screen":{"screenId":"ls0ul5","loungeToken":"AGdO5p9b","name":"Living room [eutube]","expiration":1610550515437}}""")!!
        assertEquals(RemoteDevice("ls0ul5", "Living room [eutube]"), screen.device)
        assertEquals("AGdO5p9b", screen.token)
    }

    @Test fun anAnswerWithoutAScreenIsNone() {
        assertNull(LoungeWire.parseScreen("""{"error":"nope"}"""))
        assertNull(LoungeWire.parseScreen("<html>"))
        assertNull(LoungeWire.parseScreen("""{"screen":{"screenId":"x"}}"""))
    }

    @Test fun aNamelessScreenIsNamedByItsId() {
        assertEquals("ls0ul5", LoungeWire.parseScreen("""{"screen":{"screenId":"ls0ul5","loungeToken":"t"}}""")!!.device.name)
    }

    @Test fun theTokenIsReadInSmartTubesOwnShape() {
        // The shape of MediaServiceCore …/test/resources/lounge/get_lounge_token_batch.json.
        val json = """{"screens":[{"screenId":"other","loungeToken":"no"},{"screenId":"ls0ul5","refreshIntervalMs":1123200000,"loungeToken":"AGdO5p9b","expiration":1610550515437}]}"""
        assertEquals("AGdO5p9b", LoungeWire.parseToken(json, "ls0ul5"))
        assertNull(LoungeWire.parseToken("""{"screens":[]}""", "ls0ul5"))
        assertNull(LoungeWire.parseToken("", "ls0ul5"))
    }
}
