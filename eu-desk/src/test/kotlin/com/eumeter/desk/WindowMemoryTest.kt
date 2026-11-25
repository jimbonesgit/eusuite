package com.eumeter.desk

import java.awt.Dimension
import java.awt.Rectangle
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a family app's window was left (eu-desk WindowMemory): what is kept, and what is refused. */
class WindowMemoryTest {
    private fun file(): File = File(Files.createTempDirectory("eu-window").toFile(), "app/window.properties")

    @Test fun `nothing kept yet is nothing to restore`() {
        assertNull(WindowMemory.read(file()))
    }

    @Test fun `size, place and maximised come back as written`() {
        val f = file()
        val s = WindowMemory.Saved(120, 80, 900, 700, maximized = true)
        WindowMemory.write(f, s)
        assertEquals(s, WindowMemory.read(f))
        assertEquals(Rectangle(120, 80, 900, 700), WindowMemory.read(f)!!.bounds)
    }

    @Test fun `a size with no place is still a size`() {
        val f = file()
        WindowMemory.write(f, WindowMemory.Saved(null, null, 640, 480, false))
        val back = WindowMemory.read(f)!!
        assertEquals(640, back.width)
        assertNull(back.bounds)
    }

    @Test fun `a sliver or a broken file is not restored`() {
        val f = file()
        WindowMemory.write(f, WindowMemory.Saved(0, 0, 40, 700, false))
        assertNull(WindowMemory.read(f))
        f.writeText("width=wide\nheight=700\n")
        assertNull(WindowMemory.read(f))
    }

    @Test fun `a place a screen shows is kept as it is`() {
        val screens = listOf(Rectangle(0, 32, 1440, 868))
        assertEquals(Rectangle(200, 100, 800, 600), WindowMemory.fit(Rectangle(200, 100, 800, 600), screens))
        // partly off the side, but there is enough of its top to take hold of
        assertEquals(Rectangle(1300, 100, 800, 600), WindowMemory.fit(Rectangle(1300, 100, 800, 600), screens))
        // across two screens
        val two = screens + Rectangle(1440, 0, 1920, 1080)
        assertEquals(Rectangle(1200, 100, 800, 600), WindowMemory.fit(Rectangle(1200, 100, 800, 600), two))
    }

    @Test fun `a sliver left on the screen is brought into view`() {
        val screens = listOf(Rectangle(0, 32, 1440, 868))
        assertEquals(Rectangle(640, 300, 800, 600), WindowMemory.fit(Rectangle(1430, 880, 800, 600), screens))
        // its top above the screen: nothing to move it by
        assertEquals(Rectangle(100, 32, 800, 600), WindowMemory.fit(Rectangle(100, -300, 800, 600), screens))
    }

    @Test fun `bigger than the screen it is on is made to fit`() {
        assertEquals(Rectangle(0, 32, 1440, 868), WindowMemory.fit(Rectangle(0, 0, 2400, 1600), listOf(Rectangle(0, 32, 1440, 868))))
    }

    @Test fun `a place no screen shows any more is not used`() {
        val screens = listOf(Rectangle(0, 0, 1920, 1080))
        assertNull(WindowMemory.fit(Rectangle(2400, 100, 800, 600), screens))
        assertNull(WindowMemory.fit(Rectangle(100, 100, 800, 600), emptyList()))
    }

    @Test fun `a size with no place left is never more than the screen`() {
        assertEquals(Dimension(800, 600), WindowMemory.sizeFor(800, 600, Rectangle(0, 32, 1440, 868)))
        assertEquals(Dimension(600, 820), WindowMemory.sizeFor(600, 1200, Rectangle(0, 32, 1440, 868)))
        assertEquals(Dimension(600, 1200), WindowMemory.sizeFor(600, 1200, null))
    }
}
