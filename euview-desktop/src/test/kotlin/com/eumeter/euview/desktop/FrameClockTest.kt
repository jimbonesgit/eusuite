package com.eumeter.euview.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A moving picture's clock (Animation.kt): which frame shows when, when it changes, when it rests; and Skia's frames behind it. */
class FrameClockTest {
    @Test fun eachFrameShowsForItsOwnTime() {
        val c = FrameClock(listOf(100, 200, 50))
        assertEquals(350L, c.lap)
        assertEquals(0, c.frameAt(0)); assertEquals(0, c.frameAt(99))
        assertEquals(1, c.frameAt(100)); assertEquals(1, c.frameAt(299))
        assertEquals(2, c.frameAt(300)); assertEquals(2, c.frameAt(349))
    }

    @Test fun itGoesRoundForEver() {
        val c = FrameClock(listOf(100, 200, 50))
        assertEquals(0, c.frameAt(350)); assertEquals(1, c.frameAt(350 + 150)); assertEquals(2, c.frameAt(350L * 1000 + 320))
        assertNull(c.length)
        assertFalse(c.over(Long.MAX_VALUE / 2))
    }

    @Test fun theNextChangeIsTheEndOfTheFrameOnShow() {
        val c = FrameClock(listOf(100, 200, 50))
        assertEquals(100L, c.nextChange(0)); assertEquals(100L, c.nextChange(99))
        assertEquals(300L, c.nextChange(100)); assertEquals(350L, c.nextChange(349))
        assertEquals(450L, c.nextChange(350)); assertEquals(700L + 300L, c.nextChange(700L + 100L))
        // always ahead: a player that sleeps until then never spins
        var t = 0L
        repeat(50) { val n = c.nextChange(t)!!; assertTrue(n > t); assertEquals(c.frameAt(n), (c.frameAt(t) + 1) % 3); t = n }
    }

    @Test fun aCountedOnePlaysThatOftenThenRestsOnItsLastFrame() {
        val c = FrameClock(listOf(100, 100), plays = 2)
        assertEquals(400L, c.length)
        assertEquals(1, c.frameAt(399)); assertEquals(400L, c.nextChange(399))
        assertTrue(c.over(400)); assertEquals(1, c.frameAt(400)); assertEquals(1, c.frameAt(10_000))
        assertNull(c.nextChange(400))
        // Skia counts repeats, the clock plays
        assertEquals(0, FrameClock.playsOf(-1)); assertEquals(1, FrameClock.playsOf(0)); assertEquals(4, FrameClock.playsOf(3))
    }

    @Test fun aFrameThatAsksForNoTimeIsGivenATenthOfASecond() {
        val c = FrameClock(listOf(0, 10, 20))
        assertEquals(listOf(100, 100, 20), c.durations)
        assertEquals(220L, c.lap)
    }

    @Test fun aStillPictureNeverMoves() {
        for (c in listOf(FrameClock(listOf(100)), FrameClock(emptyList()))) {
            assertFalse(c.moving); assertEquals(0, c.frameAt(5_000)); assertNull(c.nextChange(0)); assertTrue(c.over(0))
        }
    }

    @Test fun skiaGivesAGifItsFramesAndTheirTimes() {
        val tmp = java.nio.file.Files.createTempDirectory("euview-anim").toFile()
        val gif = TestGif.write(File(tmp, "three.gif"), listOf(0xD4860A, 0x2A241F, 0x3A7CA5), delayMs = 120)
        val a = DeskAnimation.of(gif.readBytes())
        assertNotNull(a); a!!
        assertEquals(3, a.clock.frames)
        assertEquals(listOf(120, 120, 120), a.clock.durations)
        assertEquals(0, a.clock.plays)                               // loops for ever
        assertEquals(TestGif.W to TestGif.H, a.width to a.height)
        // each frame is its own picture, in any order, and again after going round
        fun colour(i: Int): Int = a.frame(i)!!.let { b -> val px = IntArray(1); b.readPixels(px, startX = 5, startY = 5, width = 1, height = 1); px[0] and 0xFFFFFF }
        fun near(want: Int, got: Int) = assertTrue("${want.toString(16)} vs ${got.toString(16)}",
            (0..2).all { s -> Math.abs(((want shr (8 * s)) and 0xFF) - ((got shr (8 * s)) and 0xFF)) <= 12 })
        near(0xD4860A, colour(0)); near(0x2A241F, colour(1)); near(0x3A7CA5, colour(2))
        near(0xD4860A, colour(0)); near(0x3A7CA5, colour(2)); near(0x2A241F, colour(1))
        a.close()
        assertNull(a.frame(0))                                       // closed: nothing, and no crash
        // a still picture is not a moving one
        val still = File(tmp, "still.png").also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", it) }
        assertNull(DeskAnimation.of(still.readBytes()))
        assertNull(DeskAnimation.of("not a picture".toByteArray()))
    }
}

/** A small looping GIF of plain-coloured frames, written with Java's own GIF writer. */
object TestGif {
    const val W = 64; const val H = 48

    fun write(to: File, colours: List<Int>, delayMs: Int): File {
        val writer = javax.imageio.ImageIO.getImageWritersBySuffix("gif").next()
        javax.imageio.stream.FileImageOutputStream(to).use { out ->
            writer.output = out
            writer.prepareWriteSequence(null)
            for (c in colours) {
                val img = java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (x in 0 until W) for (y in 0 until H) img.setRGB(x, y, c)
                val meta = writer.getDefaultImageMetadata(javax.imageio.ImageTypeSpecifier.createFromRenderedImage(img), null)
                val name = meta.nativeMetadataFormatName
                val root = meta.getAsTree(name) as javax.imageio.metadata.IIOMetadataNode
                fun child(n: String): javax.imageio.metadata.IIOMetadataNode {
                    for (i in 0 until root.length) if (root.item(i).nodeName == n) return root.item(i) as javax.imageio.metadata.IIOMetadataNode
                    return javax.imageio.metadata.IIOMetadataNode(n).also { root.appendChild(it) }
                }
                child("GraphicControlExtension").apply {
                    setAttribute("disposalMethod", "none"); setAttribute("userInputFlag", "FALSE")
                    setAttribute("transparentColorFlag", "FALSE"); setAttribute("transparentColorIndex", "0")
                    setAttribute("delayTime", (delayMs / 10).toString())
                }
                // NETSCAPE2.0, loop count 0: for ever
                child("ApplicationExtensions").appendChild(javax.imageio.metadata.IIOMetadataNode("ApplicationExtension").apply {
                    setAttribute("applicationID", "NETSCAPE"); setAttribute("authenticationCode", "2.0")
                    userObject = byteArrayOf(1, 0, 0)
                })
                meta.setFromTree(name, root)
                writer.writeToSequence(javax.imageio.IIOImage(img, null, meta), null)
            }
            writer.endWriteSequence()
        }
        writer.dispose()
        return to
    }
}
