package com.eumeter.euweather

import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Patch
import com.eumeter.euweather.core.RADAR_MAX_ZOOM
import com.eumeter.euweather.core.RadarFrame
import com.eumeter.euweather.core.readRadar
import com.eumeter.euweather.desktop.DeskBack
import com.eumeter.euweather.desktop.DeskHost
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * A radar picture on the desktop (shared/RadarView.kt `picture`, the desktop's own decoding): its nine tiles
 * fetched, decoded by Skia and read — and, when they cannot be had, WHY, kept for the page to say (2026-12-04:
 * a failed tile used to be dropped without a word, and the page showed an empty square). Every request is stood
 * in for here ([OpenMeteo.standIn]); the tiles are painted in the test. Nothing is asked of any service.
 */
class RadarPictureTest {
    @After fun back() { OpenMeteo.standIn = null; forgetRadar() }

    private val host = DeskHost(DeskBack())
    private val patch = Patch.around(52.52, 13.41, RADAR_MAX_ZOOM)
    private fun frame(id: String) = RadarFrame(1_794_601_200L, "https://tilecache.invalid/v2/radar/$id/256/{z}/{x}/{y}/2/1_1.png", false)

    /** A tile [size] px square: clear, with a band of rain across its middle. */
    private fun tile(size: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(size, size)
        s.canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(0f, size * 0.4f, size.toFloat(), size * 0.2f), org.jetbrains.skia.Paint().apply { color = 0xFF2A7BFF.toInt() })
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
    }

    @Test fun `nine tiles make a picture whose pixels are read`() = runBlocking {
        val asked = ArrayList<String>()
        OpenMeteo.standIn = { url -> synchronized(asked) { asked += url }; tile(256) }
        val p = picture(host, frame("a"), patch)
        assertEquals(9, asked.size)
        assertEquals(0, p.missing)
        assertEquals(9, p.tiles.count { it != null })
        // the band lies across every tile: rain within 25 km of the middle tile's place, or near it
        val read = readRadar(p.pixels, p.n, patch, 52.52, 13.41)
        assertFalse("an echo is found", read.nearestKm.isNaN())
        // a row inside the band is rain all the way across, a row outside it is clear
        assertTrue((0 until p.n).all { x -> p.pixels[(256 / 2) * p.n + x] ushr 24 >= 40 })
        assertTrue((0 until p.n).all { x -> p.pixels[10 * p.n + x] ushr 24 < 40 })
    }

    @Test fun `tiles of another size than asked for are read too`() = runBlocking {
        OpenMeteo.standIn = { tile(512) }
        val p = picture(host, frame("b"), patch)
        assertEquals(0, p.missing)
        assertTrue((0 until p.n).all { x -> p.pixels[(256 / 2) * p.n + x] ushr 24 >= 40 })
        assertTrue((0 until p.n).all { x -> p.pixels[10 * p.n + x] ushr 24 < 40 })
    }

    @Test fun `some tiles refused - the picture says how many and why`() = runBlocking {
        var n = 0
        OpenMeteo.standIn = { if (n++ % 3 == 0) throw IllegalStateException("The service answered 403") else tile(256) }
        val p = picture(host, frame("c"), patch)
        assertEquals(3, p.missing)
        assertEquals("the service answered 403", p.why)
    }

    @Test fun `no tile to be had - the reason comes back, not an empty picture`() = runBlocking {
        OpenMeteo.standIn = { throw java.net.UnknownHostException("tilecache.invalid") }
        try { picture(host, frame("d"), patch); fail("a picture came back") } catch (e: NoPicture) { assertEquals("no connection", e.why) }
        // what is not a picture (an error page with a good status) is said as that
        OpenMeteo.standIn = { "<html>blocked</html>".toByteArray() }
        try { picture(host, frame("e"), patch); fail("a picture came back") } catch (e: NoPicture) { assertEquals("the service sent something that is not a picture", e.why) }
    }
}
