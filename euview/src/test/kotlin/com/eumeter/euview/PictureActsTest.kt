package com.eumeter.euview

import android.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** PictureActs.kt's pure parts: a quarter turn by the orientation tag, a picture's kind, its folder, the order swiped in. */
class PictureActsTest {
    @Test fun fourQuarterTurnsComeBackRound() {
        for (start in 1..8) {
            var o = start
            repeat(4) { o = PictureActs.turned(o, clockwise = true) }
            assertEquals(start, o)
            assertEquals(start, PictureActs.turned(PictureActs.turned(start, true), false))
        }
    }

    @Test fun aTurnFollowsTheCameraOrientations() {
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, PictureActs.turned(ExifInterface.ORIENTATION_NORMAL, true))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_180, PictureActs.turned(ExifInterface.ORIENTATION_ROTATE_90, true))
        assertEquals(ExifInterface.ORIENTATION_ROTATE_270, PictureActs.turned(ExifInterface.ORIENTATION_NORMAL, false))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, PictureActs.turned(ExifInterface.ORIENTATION_ROTATE_270, true))
        // a mirrored picture stays mirrored
        assertEquals(ExifInterface.ORIENTATION_TRANSVERSE, PictureActs.turned(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, true))
        assertEquals(ExifInterface.ORIENTATION_FLIP_VERTICAL, PictureActs.turned(ExifInterface.ORIENTATION_TRANSVERSE, true))
        // an unknown value is taken as upright
        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, PictureActs.turned(0, true))
    }

    @Test fun kindByItsFirstBytes() {
        assertEquals("jpeg", PictureActs.format(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("png", PictureActs.format(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals("webp", PictureActs.format("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)))
        assertNull(PictureActs.format("GIF89a".toByteArray()))
        assertNull(PictureActs.format(ByteArray(0)))
    }

    @Test fun theFolderOfADocument() {
        assertEquals("primary:DCIM/Camera", PictureActs.parentDocId("primary:DCIM/Camera/a.jpg"))
        assertEquals("primary:DCIM", PictureActs.parentDocId("primary:DCIM/Camera"))
        assertEquals("primary:", PictureActs.parentDocId("primary:a.jpg"))
        assertEquals("1A2B-3C4D:Pictures", PictureActs.parentDocId("1A2B-3C4D:Pictures/x.png"))
        // a volume's top has no folder above it; an id that is not a path has none euview can know
        assertNull(PictureActs.parentDocId("primary:"))
        assertNull(PictureActs.parentDocId("12345"))
    }

    @Test fun swipedNewestFirst() {
        assertEquals(listOf("c", "a", "b"), PictureActs.order(listOf("a" to 20L, "b" to 10L, "c" to 30L)))
        // dates that tie keep the order they came in
        assertEquals(listOf("a", "b"), PictureActs.order(listOf("a" to 5L, "b" to 5L)))
    }

    @Test fun infoFigures() {
        assertEquals(" (12.0 MP)", PictureActs.megapixels(4000, 3000))
        assertEquals("", PictureActs.megapixels(640, 480))
        assertEquals("48.85661, 2.35222", PictureActs.place(48.856613, 2.352222))
        assertEquals("1/250 s", PictureActs.exposure(0.004))
        assertEquals("2 s", PictureActs.exposure(2.0))
        assertNull(PictureActs.exifDate("not a date"))
        assertNull(PictureActs.exifDate(null))
    }
}
