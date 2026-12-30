package com.eumeter.eutube.errors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** What is kept of a playback error says what went wrong and never which video, whose account or which address. All values made up. */
class PlaybackErrorsTest {
    // Planted: none of these may be found in anything kept.
    private val videoId = "aB3dE_fG-hI"
    private val token = "MnQBzzPlantedPoTokenValue0123456789abcdefABCDEF-_"
    private val cookie = "CgtQbGFudGVkVmlzaXRvcg%3D%3D"
    private val signature = "AJfQdSswRgIhAPlantedSignature00112233"
    private val ip4 = "203.0.113.77"
    private val ip6 = "2001:db8:85a3:0:0:8a2e:370:7334"
    private val machine = "rr3---sn-planted7x"
    private val planted = listOf(videoId, token, cookie, signature, ip4, ip6, machine, "planted.person@example.invalid", "ya29.PlantedBearer", "shortKey77", "plantCpn9")

    private fun clean(kept: String) = planted.forEach { assertFalse("'$it' was kept in: $kept", kept.contains(it)) }

    @Test fun `an address keeps its site and nothing else`() {
        val kept = PlaybackErrors.scrub("Unable to connect to https://$machine.googlevideo.com/videoplayback?expire=1790000000&ip=$ip4&id=o-$signature&pot=$token&sig=$signature&cpn=$videoId")
        clean(kept)
        assertEquals("Unable to connect to (address at googlevideo.com)", kept)
        assertEquals("(address at a network address)", PlaybackErrors.scrub("http://$ip4:8080/x?v=$videoId"))
        assertEquals("(address at a network address)", PlaybackErrors.scrub("https://[$ip6]/x"))
    }

    @Test fun `named values, cookies and sign-in headers go, their names stay`() {
        val kept = PlaybackErrors.scrub("403 for videoId=$videoId visitorData: $cookie; Cookie: VISITOR_INFO1_LIVE=$cookie; Authorization: Bearer ya29.PlantedBearer poToken=\"$token\" user=planted.person@example.invalid key=shortKey77 cpn: plantCpn9")
        clean(kept)
        assertTrue(kept, kept.contains("videoId=" + PlaybackErrors.OUT))
        assertTrue(kept, kept.startsWith("403 for "))
    }

    @Test fun `a bare id, token or network address goes even with no name beside it`() {
        clean(PlaybackErrors.scrub("video $videoId failed with $token from $ip4 and $ip6, then Bearer ya29.PlantedBearer for planted.person@example.invalid"))
    }

    @Test fun `an id that is only letters, or only small ones and a digit, goes too`() {
        for (id in listOf("aBqDeXgHiJk", "QwErTyUiOpA", "a1bqzxcvkle", "ABCDEFG8HIJ", "-aBqDeXgHi_", "xYzPlantCpn90Qrs")) {
            assertEquals("video " + PlaybackErrors.OUT + " failed", PlaybackErrors.scrub("video $id failed"))
            assertFalse(PlaybackErrors.scrub("{\"videoId\":\"$id\"}").contains(id))
        }
    }

    @Test fun `a machine named without an address, and a person's own site, go`() {
        assertEquals("Unable to resolve host \"googlevideo.com\": No address associated with hostname",
            PlaybackErrors.scrub("Unable to resolve host \"$machine.googlevideo.com\": No address associated with hostname"))
        assertEquals("Unable to resolve host \"a site\"", PlaybackErrors.scrub("Unable to resolve host \"films.planted-home.example\""))
        assertEquals("Failed to connect to a site/(network address):443", PlaybackErrors.scrub("Failed to connect to films.planted-home.example/$ip4:443"))
        assertEquals("Response code: 403 at (address at a site)", PlaybackErrors.scrub("Response code: 403 at https://films.planted-home.example/a/b.mp4?x=1"))
        assertEquals("(address at youtube.com)", PlaybackErrors.scrub("https://www.youtube.com/watch?v=$videoId"))
    }

    @Test fun `what says what went wrong stays`() {
        for (plain in listOf("Response code: 403", "Unexpected NullPointerException", "Buffer too small (5242880 < 7208383)",
                "SabrReloadPlayerError", "UnrecognizedInputFormatException", "Http2ConnectionShutdownException", "loadFormatInfo error",
                "Unsupported format", "ERROR_CODE_DECODER_INIT_FAILED", "timeout after 8000 ms", "SourceBuffer closed", "Unable to instantiate decoder OMX.qcom.video.decoder.avc")) {
            assertEquals(plain, PlaybackErrors.scrub(plain))
        }
    }

    @Test fun `an error is written with its causes and where, and its messages are scrubbed`() {
        val cause = IllegalStateException("Response code: 403 at https://$machine.googlevideo.com/videoplayback?pot=$token")
        val text = PlaybackErrors.describe("Source error (which part is not known)", RuntimeException("for $videoId", cause))
        clean(text)
        assertTrue(text, text.startsWith("Source error (which part is not known)\njava.lang.RuntimeException: for " + PlaybackErrors.OUT))
        assertTrue(text, text.contains("caused by java.lang.IllegalStateException: Response code: 403 at (address at googlevideo.com)"))
        assertTrue(text, text.contains("\n  at com.eumeter.eutube.errors.PlaybackErrorsTest."))
        assertEquals("Subtitles went", PlaybackErrors.describe("Subtitles went", null))
    }

    @Test fun `the last thirty are kept, the oldest go, the same again is counted`() {
        var list = listOf<String>()
        for (i in 1..40) list = PlaybackErrors.add(list, i.toLong(), "error $i\nsecond line\twith a tab \\ and a stroke")
        assertEquals(PlaybackErrors.MOST, list.size)
        assertEquals("error 11\nsecond line\twith a tab \\ and a stroke", PlaybackErrors.text(list.first()))
        assertEquals(40L, PlaybackErrors.time(list.last()))
        list = PlaybackErrors.add(list, 41, PlaybackErrors.text(list.last()))
        list = PlaybackErrors.add(list, 42, PlaybackErrors.text(list.last()))
        assertEquals(PlaybackErrors.MOST, list.size)
        assertEquals(3, PlaybackErrors.times(list.last()))
        assertEquals(42L, PlaybackErrors.time(list.last()))
    }

    @Test fun `the list comes back as it was written, and what is not a record is left out`() {
        var list = listOf<String>()
        for (i in 1..3) list = PlaybackErrors.add(list, 1000L * i, "error $i\nline")
        assertEquals(list, PlaybackErrors.decode(PlaybackErrors.encode(list)))
        assertEquals(emptyList<String>(), PlaybackErrors.decode(null))
        assertEquals(emptyList<String>(), PlaybackErrors.decode("not a record"))
        assertEquals(PlaybackErrors.MOST, PlaybackErrors.decode((1..50).joinToString("\n") { PlaybackErrors.record(it.toLong(), 1, "e$it") }).size)
    }

    @Test fun `the page is the newest first, each with its time`() {
        var list = listOf<String>()
        list = PlaybackErrors.add(list, 0, "first")
        list = PlaybackErrors.add(list, 86_400_000L * 400, "second")
        list = PlaybackErrors.add(list, 86_400_000L * 401, "second")
        val page = PlaybackErrors.page(list, SimpleDateFormat("yyyy", Locale.ROOT).also { it.timeZone = java.util.TimeZone.getTimeZone("UTC") })
        assertEquals("1971  (2 times, this the last)\nsecond\n\n1970\nfirst", page)
    }
}
