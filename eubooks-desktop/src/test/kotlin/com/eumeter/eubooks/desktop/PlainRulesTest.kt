package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.FileFolder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Jim, 2026-12-28: "just do the simple, logical thing". The reader's bar is turned by a click in the middle of the page
 * and by nothing that counts time; Escape leaves the book, after a jump too; a folder of books is walked to its foot.
 */
class PlainRulesTest {
    private fun Stage.ready() { val s = store.shelf(); s.forEach { store.ready(it) }; store.chooseHinted() }
    private fun Stage.open() { until("the shelf", frames = 3000) { has("A Sample") }; press("A Sample"); until("open") { !has("Search your books") }; pump(40) }

    @Test fun aClickInTheMiddleShowsTheBarAndAnotherPutsItAway() = Stage(w = 1100, h = 800) { Made.epub(File(it, "sample.epub")) }.use {
        ready(); open()
        assertFalse("a book opens on its page: ${words().map { it.first }}", has("Contents"))
        click(w / 2f, h / 2f); assertTrue("the bar: ${words().map { it.first }}", has("Contents"))
        pump(700)
        assertTrue("it stays, however long", has("Contents"))
        key(Key.DirectionRight); pump(700); assertTrue("a key does not bring or take it", has("Contents"))
        click(w / 2f, h / 2f); assertFalse("put away", has("Contents"))
        pump(400); move(w / 2f + 60f, h / 2f + 40f); pump(30)
        assertFalse("the pointer moving over the page does not bring it", has("Contents"))
        // the pointer where the bar is shows it, away from there it goes
        move(w / 2f, 30f); move(w / 2f + 20f, 20f); pump(30); assertTrue("at the top: ${words().map { it.first }}", has("Contents"))
        move(w / 2f, h / 2f); pump(30); assertFalse("away from it: ${words().map { it.first }}", has("Contents"))
    }

    @Test fun escapeLeavesTheBookAfterAJumpToo() = Stage(w = 1100, h = 800) { Made.epub(File(it, "sample.epub")) }.use {
        ready(); open()
        repeat(5) { key(Key.DirectionRight) }
        key(Key.MoveHome); pump(30)
        assertTrue("the way back is offered: ${words().map { it.first }}", words().any { it.first.startsWith("Back to ") && it.first != "Back to your books" })
        pump(700)
        assertTrue("and stays until a page is turned", words().any { it.first.startsWith("Back to ") && it.first != "Back to your books" })
        key(Key.Escape); until("the shelf: Escape left the book") { has("Search your books") }
    }

    @Test fun aFolderOfBooksIsWalkedToItsFoot() = Stage(w = 1100, h = 800) { }.use {
        val from = java.nio.file.Files.createTempDirectory("eubooks-deep").toFile()
        try {
            var d = from; repeat(12) { d = File(d, "in$it") }; d.mkdirs(); Made.epub(File(d, "deep.epub"), title = "Deep Down")
            val said = store.addFolder(FileFolder(from)); store.look()
            until("the book twelve folders down is on the shelf: $said", frames = 3000) { store.shelf().any { it.title == "Deep Down" } }
        } finally { from.deleteRecursively() }
    }
}
