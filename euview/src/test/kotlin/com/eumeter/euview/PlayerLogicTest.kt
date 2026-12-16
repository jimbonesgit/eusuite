package com.eumeter.euview

import com.eumeter.ui.files.PlayerLogic
import com.eumeter.ui.files.ResumeBook
import com.eumeter.ui.files.ZoomMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {

    @Test fun clockFormats() {
        assertEquals("0:00", PlayerLogic.clock(0))
        assertEquals("0:00", PlayerLogic.clock(-500))
        assertEquals("0:07", PlayerLogic.clock(7_900))
        assertEquals("12:34", PlayerLogic.clock((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", PlayerLogic.clock((3600 + 2 * 60 + 3) * 1000L))
        assertEquals("−0:53", PlayerLogic.clock(53_000, remaining = true))
    }

    @Test fun speedLabels() {
        assertEquals("1×", PlayerLogic.speedLabel(1f))
        assertEquals("0.5×", PlayerLogic.speedLabel(0.5f))
        assertEquals("0.75×", PlayerLogic.speedLabel(0.75f))
        assertEquals("1.25×", PlayerLogic.speedLabel(1.25f))
        assertEquals("2×", PlayerLogic.speedLabel(2f))
        assertEquals(1.5f, PlayerLogic.nearestSpeed(1.4f))
        assertEquals(2f, PlayerLogic.nearestSpeed(3f))
        assertEquals(0.5f, PlayerLogic.SPEEDS.first())
        assertEquals(2f, PlayerLogic.SPEEDS.last())
    }

    @Test fun seekStaysInsideTheFile() {
        assertEquals(0L, PlayerLogic.seekTarget(4_000, -10_000, 60_000))
        assertEquals(60_000L, PlayerLogic.seekTarget(55_000, 10_000, 60_000))
        assertEquals(25_000L, PlayerLogic.seekTarget(15_000, 10_000, 60_000))
        // unknown length: only the start bounds it
        assertEquals(1_000_010_000L, PlayerLogic.seekTarget(1_000_000_000, 10_000, 0))
    }

    @Test fun pictureIsFittedNeverStretched() {
        // landscape video, phone on its side: full height, pillarboxed
        val (w1, h1) = PlayerLogic.fit(16f / 9f, 2400f, 1000f)
        assertEquals(1000f, h1, 0.01f); assertEquals(1777.78f, w1, 0.1f)
        // landscape video, phone upright: full width, letterboxed
        val (w2, h2) = PlayerLogic.fit(16f / 9f, 1080f, 2000f)
        assertEquals(1080f, w2, 0.01f); assertEquals(607.5f, h2, 0.1f)
        // tall phone video in a slightly short box: full height (the old layout squashed it)
        val (w3, h3) = PlayerLogic.fit(9f / 16f, 1080f, 1800f)
        assertEquals(1800f, h3, 0.01f); assertEquals(1012.5f, w3, 0.1f)
        // unknown aspect is taken as 16:9; an empty box is nothing
        assertEquals(PlayerLogic.fit(16f / 9f, 1600f, 1600f), PlayerLogic.fit(0f, 1600f, 1600f))
        assertEquals(0f to 0f, PlayerLogic.fit(1f, 0f, 100f))
    }

    @Test fun tapSides() {
        assertEquals(-1, PlayerLogic.side(10f, 900f))
        assertEquals(0, PlayerLogic.side(450f, 900f))
        assertEquals(1, PlayerLogic.side(890f, 900f))
        assertEquals(0, PlayerLogic.side(5f, 0f))
    }

    @Test fun whatIsWorthResuming() {
        assertFalse("a short clip starts over", PlayerLogic.worthResuming(30_000, 45_000))
        assertFalse("the first seconds aren't a place", PlayerLogic.worthResuming(3_000, 600_000))
        assertFalse("played out", PlayerLogic.worthResuming(595_000, 600_000))
        assertTrue(PlayerLogic.worthResuming(120_000, 600_000))
        assertTrue("unknown length", PlayerLogic.worthResuming(120_000, 0))
    }

    private class MapKv : ResumeBook.Kv {
        val m = LinkedHashMap<String, String>()
        override fun all() = m.toMap()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
        override fun remove(keys: Collection<String>) { keys.forEach { m.remove(it) } }
    }

    @Test fun resumeBookRemembersAndForgets() {
        val kv = MapKv()
        var t = 1000L
        val book = ResumeBook(kv, cap = 3) { t++ }
        val film = ResumeBook.fileKey("film.mkv", 1_234_567, "content://a/1")
        book.save(film, "media-ms", 90_000)
        assertEquals(90_000L, book.load(film, "media-ms"))
        assertNull("kinds of place are kept apart", book.load(film, "pdf-page"))
        book.save(film, "media-ms", null)
        assertNull(book.load(film, "media-ms"))
    }

    @Test fun sameFileFromAnotherAppIsTheSameFile() {
        // name + size, not the address: two shares of one video resume alike
        assertEquals(
            ResumeBook.fileKey("film.mkv", 1_234_567, "content://telegram/9"),
            ResumeBook.fileKey("film.mkv", 1_234_567, "content://files/77"),
        )
        // no size: the address is all there is
        assertTrue(ResumeBook.fileKey("x.mp4", null, "content://a/1") != ResumeBook.fileKey("x.mp4", null, "content://b/1"))
    }

    @Test fun resumeBookKeepsOnlyTheNewest() {
        val kv = MapKv()
        var t = 0L
        val book = ResumeBook(kv, cap = 3) { t++ }
        for (i in 1..5) book.save("f$i", "media-ms", i * 10_000L)
        assertEquals(3, kv.m.size)
        assertNull(book.load("f1", "media-ms"))
        assertNull(book.load("f2", "media-ms"))
        assertEquals(50_000L, book.load("f5", "media-ms"))
    }

    @Test fun zoomMath() {
        // fit a 4000×3000 photo in a 1000×2000 screen
        assertEquals(1000f to 750f, ZoomMath.fit(4000f, 3000f, 1000f, 2000f))
        // zooming 2× about a point 100 px right of centre from no offset moves the content 100 px left
        assertEquals(-100f, ZoomMath.zoomAbout(0f, 100f, 2f), 0.001f)
        // zooming about the centre keeps the offset scaled
        assertEquals(40f, ZoomMath.zoomAbout(20f, 0f, 2f), 0.001f)
        // a 1000-wide picture at 2× in a 1000 viewport may shift 500 either way, at fit not at all
        assertEquals(500f, ZoomMath.maxShift(1000f, 2f, 1000f), 0.001f)
        assertEquals(0f, ZoomMath.maxShift(1000f, 1f, 1000f), 0.001f)
        assertEquals(500f, ZoomMath.clamp(900f, 1000f, 2f, 1000f), 0.001f)
        // pages render sharper in steps as the zoom grows, never past the cap
        assertEquals(1080, ZoomMath.renderWidth(1080, 1f))
        assertEquals(2160, ZoomMath.renderWidth(1080, 2f))
        assertEquals(2400, ZoomMath.renderWidth(1080, 4f))
    }

    @Test fun pinchZoomsThePictureAndKeepsItOnScreen() {
        // a 1000×500 picture fitted in a 1000×2000 box (a wide video, the phone upright)
        val fit = PlayerLogic.Zoom()
        assertFalse(fit.zoomed)
        // pinching in at fit does nothing; pinching out about the middle enlarges in place
        assertEquals(fit, PlayerLogic.zoom(fit, 0.5f, 0f, 0f, 0f, 0f, 1000f, 500f, 1000f, 2000f))
        val twice = PlayerLogic.zoom(fit, 2f, 0f, 0f, 0f, 0f, 1000f, 500f, 1000f, 2000f)
        assertEquals(PlayerLogic.Zoom(2f, 0f, 0f), twice)
        assertTrue(twice.zoomed)
        // about a point right of the middle: what was under the fingers stays there
        val right = PlayerLogic.zoom(fit, 2f, 200f, 0f, 0f, 0f, 1000f, 500f, 1000f, 2000f)
        assertEquals(-200f, right.x, 0.001f)
        // a drag can't pull an edge away from its side; the picture is still shorter than the box, so no up/down
        val dragged = PlayerLogic.zoom(twice, 1f, 0f, 0f, 5000f, 300f, 1000f, 500f, 1000f, 2000f)
        assertEquals(500f, dragged.x, 0.001f)
        assertEquals(0f, dragged.y, 0.001f)
        // never past the cap, and back at fit the place is forgotten
        assertEquals(8f, PlayerLogic.zoom(twice, 100f, 0f, 0f, 0f, 0f, 1000f, 500f, 1000f, 2000f).scale, 0.001f)
        assertEquals(fit, PlayerLogic.zoom(dragged, 0.1f, 0f, 0f, 0f, 0f, 1000f, 500f, 1000f, 2000f))
        // the phone was turned: the same place, brought back inside the new box
        val turned = PlayerLogic.zoom(dragged, 1f, 0f, 0f, 0f, 0f, 2000f, 1000f, 2000f, 1000f)
        assertEquals(500f, turned.x, 0.001f)
        assertEquals("2.4×", PlayerLogic.zoomLabel(2.44f))
    }

    // ── a finger drawn across the picture ──

    @Test fun aDragIsASeekOnlyWhenClearlySideways() {
        val slop = 20f
        assertEquals(PlayerLogic.Drag.UNDECIDED, PlayerLogic.dragKind(10f, 10f, slop))
        assertEquals(PlayerLogic.Drag.UNDECIDED, PlayerLogic.dragKind(20f, 0f, slop))
        assertEquals(PlayerLogic.Drag.SEEK, PlayerLogic.dragKind(30f, 5f, slop))
        assertEquals(PlayerLogic.Drag.SEEK, PlayerLogic.dragKind(-40f, -10f, slop))
        // up, down, or a diagonal: something else, never a seek
        assertEquals(PlayerLogic.Drag.OTHER, PlayerLogic.dragKind(3f, 40f, slop))
        assertEquals(PlayerLogic.Drag.OTHER, PlayerLogic.dragKind(25f, 25f, slop))
        assertEquals(PlayerLogic.Drag.OTHER, PlayerLogic.dragKind(-30f, 21f, slop))
    }

    @Test fun aWidthOfDragIsWorthATimeThatSuitsTheFile() {
        assertEquals(0L, PlayerLogic.dragSpan(0))
        // a short clip: the whole of it, no more
        assertEquals(30_000L, PlayerLogic.dragSpan(30_000))
        // an ordinary video: 90 s a width
        assertEquals(90_000L, PlayerLogic.dragSpan(5 * 60_000L))
        // a two-hour film: a tenth, 12 minutes
        assertEquals(12 * 60_000L, PlayerLogic.dragSpan(2 * 3600_000L))
    }

    @Test fun dragSeekMapsTheFingerToATime() {
        val tenMin = 10 * 60_000L
        // half the width forward: 45 s on
        assertEquals(60_000L + 45_000L, PlayerLogic.dragSeek(60_000, 500f, 1000f, tenMin))
        assertEquals(60_000L - 45_000L, PlayerLogic.dragSeek(60_000, -500f, 1000f, tenMin))
        // back where the finger began: exactly where it started
        assertEquals(60_000L, PlayerLogic.dragSeek(60_000, 0f, 1000f, tenMin))
        // never before the start, never past the end
        assertEquals(0L, PlayerLogic.dragSeek(10_000, -1000f, 1000f, tenMin))
        assertEquals(tenMin, PlayerLogic.dragSeek(tenMin - 10_000, 1000f, 1000f, tenMin))
        // nothing known (no length yet, no width): it stays
        assertEquals(7_000L, PlayerLogic.dragSeek(7_000, 300f, 1000f, 0))
        assertEquals(7_000L, PlayerLogic.dragSeek(7_000, 300f, 0f, tenMin))
        assertEquals(7_000L, PlayerLogic.dragSeek(7_000, Float.NaN, 1000f, tenMin))
    }

    @Test fun signedClockSaysWhichWay() {
        assertEquals("+0:42", PlayerLogic.signedClock(42_000))
        assertEquals("−1:05", PlayerLogic.signedClock(-65_000))
        assertEquals("+0:00", PlayerLogic.signedClock(0))
    }

    @Test fun fillCoversTheScreen() {
        // a 16:9 picture fitted in an upright phone (1080 × 2000): 1080 × 607.5, filled by height
        assertEquals(2000f / 607.5f, PlayerLogic.fillScale(1080f, 607.5f, 1080f, 2000f), 1e-3f)
        // a 16:9 picture on a 20:9 screen on its side: a little larger fills it
        assertEquals(2400f / 1920f, PlayerLogic.fillScale(1920f, 1080f, 2400f, 1080f), 1e-3f)
        // already covering: 1; never past the deepest zoom; nothing known: 1
        assertEquals(1f, PlayerLogic.fillScale(1000f, 500f, 1000f, 500f))
        assertEquals(ZoomMath.MAX, PlayerLogic.fillScale(10f, 1000f, 1000f, 1000f))
        assertEquals(1f, PlayerLogic.fillScale(0f, 0f, 1000f, 1000f))
        // filled, the picture still sits inside the zoom's own bounds
        val z = PlayerLogic.zoom(PlayerLogic.Zoom(PlayerLogic.fillScale(1920f, 1080f, 2400f, 1080f)), 1f, 0f, 0f, 0f, 0f, 1920f, 1080f, 2400f, 1080f)
        assertEquals(1.25f, z.scale, 1e-3f); assertEquals(0f, z.x); assertEquals(0f, z.y)
    }

    // ── tracks, and the end ──

    @Test fun tracksAreNamedByLanguageThenTheirOwnWords() {
        val en = java.util.Locale.ENGLISH
        assertEquals("English", PlayerLogic.trackLabel(null, "en", 1, en))
        assertEquals("French · Commentary", PlayerLogic.trackLabel("Commentary", "fr", 2, en))
        // the file's label only repeats the language: said once
        assertEquals("English", PlayerLogic.trackLabel("english", "en", 1, en))
        assertEquals("Film.srt", PlayerLogic.trackLabel("Film.srt", null, 1, en))
        // nothing known, or "undetermined": its number
        assertEquals("Track 3", PlayerLogic.trackLabel(null, "und", 3, en))
        assertEquals("Track 1", PlayerLogic.trackLabel("  ", null, 1, en))
        assertEquals(listOf("English", "English (2)", "French", "English (3)"), PlayerLogic.distinct(listOf("English", "English", "French", "English")))
    }

    @Test fun playTheNextNeedsAFolder() {
        assertEquals(listOf(PlayerLogic.WhenEnded.STOP, PlayerLogic.WhenEnded.REPEAT), PlayerLogic.whenEndedChoices(hasFolder = false))
        assertEquals(PlayerLogic.WhenEnded.NEXT, PlayerLogic.whenEndedChoices(hasFolder = true).last())
        assertEquals(PlayerLogic.WhenEnded.STOP, PlayerLogic.whenEnded(null, true))
        assertEquals(PlayerLogic.WhenEnded.STOP, PlayerLogic.whenEnded("something older", true))
        assertEquals(PlayerLogic.WhenEnded.REPEAT, PlayerLogic.whenEnded("REPEAT", false))
        assertEquals(PlayerLogic.WhenEnded.NEXT, PlayerLogic.whenEnded("NEXT", true))
        // chosen once for a folder, then a lone file is opened: it stops
        assertEquals(PlayerLogic.WhenEnded.STOP, PlayerLogic.whenEnded("NEXT", false))
    }

    @Test fun aFilesInfoInWords() {
        assertEquals("128 kbit/s", FileInfo.bitRate(128_000))
        assertEquals("4.5 Mbit/s", FileInfo.bitRate(4_500_000))
        assertNull(FileInfo.bitRate(0))
        assertEquals("1920 × 1080 pixels", FileInfo.pictureSize(1920, 1080, 0))
        // recorded with the phone upright: stored on its side, seen upright
        assertEquals("1080 × 1920 pixels", FileInfo.pictureSize(1920, 1080, 90))
        assertNull(FileInfo.pictureSize(null, 1080, 0))
        assertNull(FileInfo.pictureSize(0, 0, null))
    }
}
