package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.Pieces
import com.eumeter.keys.ui.PIECES_WHERE
import com.eumeter.keys.ui.PiecesRebuild
import com.eumeter.keys.ui.piecesNeeded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TRUSTED PEOPLE, THE REBUILD (docs/EUSAFE.md §14.28, §14.29; Jim, 2026-12-22): the page says how many people it
 * takes, from the pieces' own figures, and on whose device to do it. The words of the lines, and the page composed
 * off screen with no piece, with too few and with enough. Nothing here shows how it LOOKS to a person; no window.
 * A made-up secret throughout.
 */
class PiecesPageTest {
    private fun secret() = ByteArray(32) { (it * 13 + 5).toByte() }

    @Test fun theLineSaysHowManyPeopleAreNeededAndHowManyAreStillToCome() {
        assertEquals("3 of the 5 people who hold a piece are needed, each with their own. 1 piece is here: 2 more people to go.", piecesNeeded(3, 5, 1))
        assertEquals("3 of the 5 people who hold a piece are needed, each with their own. 2 pieces are here: 1 more person to go.", piecesNeeded(3, 5, 2))
        assertEquals("All 2 people who hold a piece are needed, each with their own. 1 piece is here: 1 more person to go.", piecesNeeded(2, 2, 1))
        // the line is shown exactly while the core says more are needed, and its figures are the pieces' own
        for ((k, n) in listOf(2 to 2, 2 to 3, 3 to 5, 15 to 15)) {
            val pieces = Pieces.split(secret(), k, n)
            for (here in 1 until k) {
                val no = Pieces.join(pieces.shuffled(java.util.Random(here.toLong())).take(here)) as Pieces.Joined.No
                assertTrue(no.why, "are needed" in no.why)
                val line = piecesNeeded(pieces[0].k, pieces[0].n, here)
                assertTrue(line, line.contains("$n people") && line.contains(" ${k - here} more "))
            }
            assertTrue(Pieces.join(pieces.take(k)) is Pieces.Joined.Ok)
        }
        // the family's ways: no em dash in what is shown; and the advice names the risk, not a brand of device
        for (s in listOf(piecesNeeded(3, 5, 1), PIECES_WHERE)) assertFalse(s, '\u2014' in s)
        assertTrue(PIECES_WHERE.contains("sees every piece typed here") && PIECES_WHERE.contains("not on one holder's own"))
    }

    /** The fold open, [start] pieces already typed: rendered a few times so its effects run. What it handed on, or null. */
    private fun rebuilt(start: List<Pieces.Piece>): String? {
        var words: String? = null
        val scene = ImageComposeScene(720, 1600, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    androidx.compose.foundation.layout.Column { PiecesRebuild(open = true, start = start) { words = it } }
                }
            }
        }
        try { var t = 0L; repeat(6) { scene.render(t); t += 100_000_000; Thread.sleep(20) } } finally { scene.close() }
        return words
    }

    /** The × that takes a piece away again stands at the row's end, not right after the words (2026-12-27: selectable words had lost their weight). */
    @Test fun whatTakesAPieceAwayStandsAtTheEndOfItsRow() {
        val scene = ImageComposeScene(720, 1600, Density(2f)) { com.eumeter.keys.ui.EuLockTheme { androidx.compose.foundation.layout.Column { PiecesRebuild(open = true, start = Pieces.split(secret(), 3, 5).take(1)) {} } } }
        try {
            var t = 0L; repeat(6) { scene.render(t); t += 100_000_000 }
            // (Compose 1.7 gives a scene's tree to no one outside its own test kit, so it is looked up by name)
            fun Any.field(n: String): Any? = javaClass.getDeclaredField(n).apply { isAccessible = true }.get(this)
            val nodes = (scene.field("scene")!!.field("mainOwner")!!.field("semanticsOwner") as SemanticsOwner).getAllSemanticsNodes(mergingEnabled = false)
            val x = nodes.first { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { "Take piece" in it } }.boundsInRoot
            val words = nodes.first { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { "is here" in it.text && it.text.startsWith("Piece ") } }.boundsInRoot
            assertTrue("$words, then $x", x.width > 20f && x.left > 500f && x.right <= 720f && words.right <= x.left)
        } finally { scene.close() }
    }

    @Test fun theRebuildComposesAndHandsOnTheWordsOnlyWhenEnoughPeopleAreHere() {
        val want = Phrase(secret()).words().joinToString(" ")
        assertNull("no piece: nothing", rebuilt(emptyList()))
        assertNull("one of three needed: nothing", rebuilt(Pieces.split(secret(), 3, 5).take(1)))
        assertNull("two of three needed: nothing", rebuilt(Pieces.split(secret(), 3, 5).drop(2).take(2)))
        assertEquals("three of five: the same 24 words", want, rebuilt(Pieces.split(secret(), 3, 5).shuffled(java.util.Random(7)).take(3)))
        // pieces of two sets made for the same words do not fit, and hand on nothing
        assertNull(rebuilt(Pieces.split(secret(), 2, 3).take(1) + Pieces.split(secret(), 2, 3).drop(1).take(1)))
    }
}
