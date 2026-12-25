package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A file given as a book that is none is said to be what it is, in a word a person knows, and never "not something
 * from Kindle" (second hostile walk, 14: a holiday picture in Add books). Known by how the file begins first, by its
 * name second.
 */
class NotABookTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun aFileIsKnownByHowItBeginsThenByItsName() {
        assertEquals("a picture", KindleIntake.kindOf("holiday.jpg", bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals("a wrongly named picture is still one", "a picture", KindleIntake.kindOf("book.dat", bytes(0x89, 'P'.code, 'N'.code, 'G'.code, 13, 10)))
        assertEquals("a picture", KindleIntake.kindOf("drawing.SVG", "<svg/>".toByteArray()))
        assertEquals("a sound file", KindleIntake.kindOf("song.mp3", "ID3".toByteArray()))
        assertEquals("a video", KindleIntake.kindOf("film.mkv", ByteArray(4)))
        assertEquals("a table of figures", KindleIntake.kindOf("sums.xlsx", ByteArray(4)))
        assertEquals("a set of slides", KindleIntake.kindOf("talk.pptx", ByteArray(4)))
        assertEquals("a program", KindleIntake.kindOf("setup.exe", bytes('M'.code, 'Z'.code)))
        assertEquals("what eubooks cannot tell, it does not guess", "", KindleIntake.kindOf("thing.xyz", "who knows".toByteArray()))
    }

    @Test fun theSentenceIsAboutBooksAndSaysWhatIsOpened() {
        val picture = KindleIntake.notABook("holiday.jpg", bytes(0xFF, 0xD8, 0xFF))
        assertEquals("holiday.jpg is a picture, not a book. Nothing was added. eubooks opens ${BookFiles.WORDS}.", picture)
        val other = KindleIntake.notABook("thing.xyz", "who knows".toByteArray())
        assertTrue(other, other.startsWith("thing.xyz isn't a kind of book eubooks knows. Nothing was added."))
        for (s in listOf(picture, other)) assertTrue(s, !s.contains("Kindle that eubooks knows"))
    }
}
