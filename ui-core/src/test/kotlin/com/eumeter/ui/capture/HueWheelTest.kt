package com.eumeter.ui.capture

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wheel is the desktop form of the phone's arc, and it must agree with
 * it: hue by angle, saturation and value by distance from the centre. If
 * these drift, the same gesture picks a different colour on each device.
 */
class HueWheelTest {

    private val size = 200f
    private val centre = Offset(size / 2f, size / 2f)

    private fun at(dx: Float, dy: Float) = wheelColorAt(Offset(centre.x + dx, centre.y + dy), size, size)

    @Test fun `outside the disc picks nothing`() {
        assertNull("a click past the rim is not a colour", at(120f, 0f))
        assertNull(wheelColorAt(Offset(0f, 0f), size, size))   // corner
    }

    @Test fun `inside the disc always picks something`() {
        assertNotNull(at(0f, 0f))
        assertNotNull(at(40f, 0f))
        assertNotNull(at(0f, -60f))
    }

    @Test fun `the centre is white`() {
        val c = at(0f, 0f)!!
        assertEquals(1f, c.red, 0.02f)
        assertEquals(1f, c.green, 0.02f)
        assertEquals(1f, c.blue, 0.02f)
    }

    @Test fun `the rim goes black`() {
        // At the very edge the black band has fully faded in.
        val c = at(99f, 0f)!!
        assertTrue("rim should be near-black", c.red + c.green + c.blue < 0.1f)
    }

    @Test fun `saturation rises with distance from the centre`() {
        // Sample along one radius, inside the white band.
        val near = at(5f, 0f)!!
        val mid = at(35f, 0f)!!
        fun spread(c: Color) = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
        assertTrue("colour should get more saturated outward", spread(mid) > spread(near))
    }

    @Test fun `angle selects hue, and opposite angles differ`() {
        val right = at(40f, 0f)!!
        val left = at(-40f, 0f)!!
        assertTrue("opposite sides of the wheel are different hues", right != left)
    }

    @Test fun `the wheel covers the same sweep as the phone's arc`() {
        // hueColor(270) .. hueColor(0) is the arc's range; the wheel's
        // angular mapping must reach both ends.
        val hues = (0 until 360 step 30).mapNotNull { deg ->
            val rad = Math.toRadians(deg.toDouble())
            at((40f * kotlin.math.cos(rad)).toFloat(), (40f * kotlin.math.sin(rad)).toFloat())
        }
        assertEquals("every angle yields a colour", 12, hues.size)
        assertTrue("and they are not all the same", hues.distinct().size > 8)
    }
}
