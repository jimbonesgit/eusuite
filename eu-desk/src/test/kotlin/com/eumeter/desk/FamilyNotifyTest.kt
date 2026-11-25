package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A family app's desktop notification (eu-desk FamilyNotify): the orb it carries, and the words as gdbus reads them. */
class FamilyNotifyTest {
    @Test fun `the orb is a picture with a clear rim and a bright heart`() {
        val img = javax.imageio.ImageIO.read(FamilyNotify::class.java.getResourceAsStream("/eu-orb.png"))
        assertNotNull(img)
        assertEquals(img.width, img.height)
        assertEquals("nothing at the corner", 0, img.getRGB(0, 0) ushr 24)
        assertEquals("nothing at the edge", 0, img.getRGB(img.width / 2, 0) ushr 24)
        val heart = img.getRGB(img.width / 2, img.height / 2)
        assertEquals("solid at the heart", 255, heart ushr 24)
        // cream to amber, never the logo's orange-red: red and green both strong, blue least
        val r = heart shr 16 and 0xFF; val g = heart shr 8 and 0xFF; val b = heart and 0xFF
        assertTrue(r > 240 && g > 220 && b < g)
    }

    @Test fun `words are quoted so nothing in them is read as code`() {
        assertEquals("""'it\'s'""", FamilyNotify.gv("it's"))
        assertEquals("""'a\\b\nc'""", FamilyNotify.gv("a\\b\nc"))
        assertEquals("'true'", FamilyNotify.gv("true"))
    }

    @Test fun `a notification names its app, carries the icon given, and says when it is urgent`() {
        val plain = FamilyNotify.command("eutime", "Tea", "Timer done", icon = "/run/orb.png")
        assertEquals("'eutime'", plain[9])
        assertEquals("'/run/orb.png'", plain[11])
        assertEquals("'Tea'", plain[12])
        assertEquals("{'desktop-entry': <'eutime'>}", plain[15])
        val urgent = FamilyNotify.command("eutime", "Wake", "Alarm", urgent = true, icon = "")
        assertEquals("{'desktop-entry': <'eutime'>, 'urgency': <byte 2>}", urgent[15])
    }
}
