package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * What eusync is to carry never looks, by size and time, like the file it replaced ([CarriedFile]): eusync does not
 * open a file whose size and time are the ones it agreed on. Made-up throughout.
 */
class CarriedFileTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun everyWriteIsLaterThanTheFileItReplaces() {
        val f = File(tmp.newFolder(), "handover/new.json")
        CarriedFile.write(f, "first"); assertEquals("first", f.readText())
        // as fast as they can be written, all of one length: many fall in one millisecond
        var last = f.lastModified()
        repeat(3_000) { i ->
            val text = "%05d".format(i)
            CarriedFile.write(f, text)
            assertEquals(text, f.readText())
            assertTrue("write $i has the size and time of the one before", f.lastModified() > last)
            last = f.lastModified()
        }
    }

    @Test fun laterEvenWhenTheFileItReplacesIsAheadOfTheClock() {
        // what eusync brought carries the time eusync gave it, which may be ahead of this device's clock
        val f = File(tmp.newFolder(), "new.json")
        CarriedFile.write(f, "theirs")
        val ahead = (System.currentTimeMillis() / 1000 + 3_600) * 1000
        assertTrue(f.setLastModified(ahead))
        CarriedFile.write(f, "mine!!")
        assertEquals("mine!!", f.readText())
        assertTrue(f.lastModified() > ahead)
    }
}
