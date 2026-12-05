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

    @Test fun `what the frame added at the last opening is kept beside the place, per kind of bar`() {
        val f = file()
        val s = WindowMemory.Saved(300, 200, 600, 700, false, titled = Rectangle(0, -19, 0, 19), bare = Rectangle(0, 0, 0, 0), awtInsets = java.awt.Insets(0, 0, 0, 0))
        WindowMemory.write(f, s)
        assertEquals(s, WindowMemory.read(f))
    }

    @Test fun `a difference bigger than a frame is not kept`() {
        val f = file()
        f.parentFile.mkdirs()
        f.writeText("x=1\ny=2\nwidth=600\nheight=700\nmaximized=false\nasked.titled.x=0\nasked.titled.y=-300\nasked.titled.width=0\nasked.titled.height=19\n")
        assertNull(WindowMemory.read(f)!!.titled)
    }

    @Test fun `the window is asked for where it was left, less what its frame adds`() {
        val screens = listOf(Rectangle(0, 32, 1440, 868))
        val s = WindowMemory.Saved(300, 200, 600, 700, true, titled = Rectangle(0, -19, 0, 19))
        assertEquals(WindowMemory.Opening(300, 219, 600, 681, true), WindowMemory.openingFor(s, decorated = true, screens = screens))
        assertEquals(WindowMemory.Opening(300, 200, 600, 700, true), WindowMemory.openingFor(s, decorated = false, screens = screens))
        // no place kept: the window manager places it, the size still kept
        assertEquals(WindowMemory.Opening(null, null, 600, 681, false), WindowMemory.openingFor(WindowMemory.Saved(null, null, 600, 700, false, titled = Rectangle(0, -19, 0, 19)), true, screens))
    }

    @Test fun `an app that has learnt nothing yet takes what a sibling learnt, never over its own`() {
        val dir = Files.createTempDirectory("eu-window").toFile()
        val mine = File(dir, "a/window.properties"); val sib = File(dir, "b/window.properties")
        WindowMemory.write(sib, WindowMemory.Saved(1, 2, 600, 700, false, titled = Rectangle(0, -19, 0, 19), awtInsets = java.awt.Insets(0, 0, 0, 0)))
        val s = WindowMemory.Saved(300, 200, 800, 600, false)
        val got = WindowMemory.withSiblings(s, decorated = true, file = mine, apps = listOf(mine, sib))
        assertEquals(s.copy(titled = Rectangle(0, -19, 0, 19), awtInsets = java.awt.Insets(0, 0, 0, 0)), got)
        val own = s.copy(titled = Rectangle(0, -5, 0, 5), awtInsets = java.awt.Insets(1, 0, 0, 0))
        assertEquals(own, WindowMemory.withSiblings(own, decorated = true, file = mine, apps = listOf(mine, sib)))
        // nothing learnt for a window that draws its own bar: unchanged
        assertEquals(s, WindowMemory.withSiblings(s, decorated = false, file = mine, apps = listOf(mine, sib)))
    }

    // the screens a place is kept under (Jim, 2026-12-01): the same give it back exactly, others the same share
    private val laptop = Rectangle(0, 0, 1920, 1200)
    private val laptopWork = Rectangle(0, 32, 1920, 1168)
    private val monitor = Rectangle(1920, 0, 2560, 1440)
    private val monitorWork = Rectangle(1920, 32, 2560, 1408)

    @Test fun `the screens are kept with the place and read back`() {
        val f = file()
        val s = WindowMemory.Saved(2000, 100, 2000, 1200, false, setup = listOf(laptop, monitor), work = listOf(laptopWork, monitorWork))
        WindowMemory.write(f, s)
        assertEquals(s, WindowMemory.read(f))
    }

    @Test fun `the same screens give the place back exactly`() {
        val s = WindowMemory.Saved(2000, 100, 2000, 1200, false, setup = listOf(laptop, monitor), work = listOf(laptopWork, monitorWork))
        assertEquals(Rectangle(2000, 100, 2000, 1200), WindowMemory.placeFor(s, listOf(laptopWork, monitorWork), listOf(laptop, monitor)))
    }

    @Test fun `left big on a monitor that is gone, it opens as the same share of the screen there is`() {
        val s = WindowMemory.Saved(2048, 32 + 352, 1280, 704, false, setup = listOf(laptop, monitor), work = listOf(laptopWork, monitorWork))
        // half the monitor's width and height, a twentieth in and a quarter down: the same on the laptop
        assertEquals(Rectangle(96, 32 + 292, 960, 584), WindowMemory.placeFor(s, listOf(laptopWork), listOf(laptop)))
        // the whole monitor: the whole laptop screen, never past it
        val big = s.copy(x = 1920, y = 32, width = 2560, height = 1408)
        assertEquals(laptopWork, WindowMemory.placeFor(big, listOf(laptopWork), listOf(laptop)))
    }

    @Test fun `left on the laptop screen, a monitor plugged in changes nothing`() {
        val s = WindowMemory.Saved(100, 100, 800, 600, false, setup = listOf(laptop), work = listOf(laptopWork))
        assertEquals(Rectangle(100, 100, 800, 600), WindowMemory.placeFor(s, listOf(laptopWork, monitorWork), listOf(laptop, monitor)))
    }

    @Test fun `left on the laptop, now beside a monitor placed first, it follows the laptop screen`() {
        val s = WindowMemory.Saved(100, 100, 800, 600, false, setup = listOf(laptop), work = listOf(laptopWork))
        val moved = Rectangle(2560, 0, 1920, 1200)
        val movedWork = Rectangle(2560, 32, 1920, 1168)
        val big = Rectangle(0, 0, 2560, 1440)
        assertEquals(Rectangle(2660, 100, 800, 600), WindowMemory.placeFor(s, listOf(Rectangle(0, 32, 2560, 1408), movedWork), listOf(big, moved)))
    }

    @Test fun `a place kept before the screens were is taken as it was`() {
        val s = WindowMemory.Saved(100, 100, 800, 600, false)
        assertEquals(Rectangle(100, 100, 800, 600), WindowMemory.placeFor(s, listOf(laptopWork), listOf(laptop)))
    }

    @Test fun `the same screens give back a window left across two of them`() {
        val s = WindowMemory.Saved(1380, 100, 1700, 900, false, setup = listOf(laptop, monitor), work = listOf(laptopWork, monitorWork))
        assertEquals(Rectangle(1380, 100, 1700, 900), WindowMemory.placeFor(s, listOf(laptopWork, monitorWork), listOf(laptop, monitor)))
    }

    @Test fun `the same monitor whose top bar went to another screen keeps the place exactly`() {
        val s = WindowMemory.Saved(100, 100, 800, 600, false, setup = listOf(Rectangle(0, 0, 1280, 800)), work = listOf(Rectangle(0, 32, 1280, 768)))
        val now = listOf(Rectangle(0, 0, 1920, 1080), Rectangle(1920, 0, 1280, 800))
        assertEquals(Rectangle(2020, 100, 800, 600), WindowMemory.placeFor(s, listOf(Rectangle(0, 32, 1920, 1048), Rectangle(1920, 0, 1280, 800)), now))
    }
}
