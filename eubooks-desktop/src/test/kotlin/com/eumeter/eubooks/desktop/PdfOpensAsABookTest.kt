package com.eumeter.eubooks.desktop

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A PDF OPENS AS THE BOOK MADE OF IT, in the one reader (Jim, 2026-12-28: "the whole point was being able to process a
 * pdf to be usable as an epub"), and its own pages are one action away, in the person's PDF reader: eubrowser's where
 * eubrowser is on the computer, else whatever the desktop opens a PDF with. Nothing is started by this test: what
 * would be started is caught.
 */
class PdfOpensAsABookTest {
    private val title = "On the Keeping of Lights"

    private fun Stage.openTheBook(): File {
        store.chooseHinted(); until("the shelf", 3000) { has(title) && store.shelf().single().read != null }
        val pdf = store.shelf().single(); press(title); until("open") { store.myPlace(pdf.id) != null }
        pump(30); move(540f, 420f); move(560f, 400f); until("any book's bar") { has("View") && has("Contents") && has("Highlights") }
        return pdf.pdf!!.canonicalFile
    }
    /** The bar, by a click in the middle of the page when it is not there. */
    private fun Stage.bar() { var tries = 0; while (!has("View") && tries++ < 4) { click(w / 2f, h / 2f); pump(20) }; until("the bar") { has("View") } }
    private fun Stage.theOriginalPages() { press("More"); until("the menu") { has("The original pages") }; shot("pdf-book-menu"); press("The original pages"); pump(30) }

    @Test fun theBookHasItsContentsAndTheOriginalPagesGoToThePdfReader() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        val started = mutableListOf<List<String>>(); host.eubrowser = { null }; host.start = { started += it }
        val file = openTheBook(); shot("pdf-book-open")
        press("Contents"); until("the outline's entries") { has("Preface") && has("2. A chapter about the lamps, part 2") && has("The second page of part 2") }; shot("pdf-book-contents")
        key(androidx.compose.ui.input.key.Key.Escape); pump(20); repeat(3) { key(androidx.compose.ui.input.key.Key.DirectionRight); pump(40) }; shot("pdf-book-text"); bar()
        theOriginalPages(); until("handed over") { started.isNotEmpty() }
        assertEquals("no eubrowser here: the desktop's own way to open a PDF, with the file", listOf(listOf("xdg-open", file.path)), started)
    }

    @Test fun withEubrowserItsReaderIsAskedAndStartedOnlyWhenItIsNotRunning() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        val started = mutableListOf<List<String>>(); val asked = mutableListOf<JSONObject>(); var answer: JSONObject? = JSONObject().put("ok", true)
        host.eubrowser = { File("/made/up/eubrowser") }; host.door = { asked += it; answer }; host.start = { started += it }
        val file = openTheBook()
        theOriginalPages(); until("its door is asked") { asked.isNotEmpty() }; pump(10)
        assertEquals("pdf", asked.single().getString("op")); assertEquals(file.path, asked.single().getString("path")); assertTrue("it is running and took the file: nothing is started", started.isEmpty())
        answer = null; bar()
        theOriginalPages(); until("not running: its program is started with the file") { started.isNotEmpty() }
        assertEquals(listOf(listOf("/made/up/eubrowser", file.path)), started)
    }
}
