package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Words that come from outside eusafe (an address an app or a page claims, a site's names for itself and an account)
 * as the core takes them in (docs/EUSAFE.md §14.46). Until 2026-12-24 the core's own tests did not notice either
 * rule taken out.
 */
class ForeignWordsTest {
    @Test fun anAddressNamesNoHostWhenItsHostIsTooLongOrHoldsSteeringMarks() {
        assertEquals("bank.example.com", Import.hostOf("https://bank.example.com/login"))
        // the longest a host name can be is 253 characters: that one still, one more not
        val label = "a".repeat(60)
        val longest = listOf(label, label, label, label, "abcdefghi").joinToString(".")
        assertEquals(253, longest.length)
        assertEquals(longest, Import.hostOf("https://$longest/"))
        assertNull("254 characters is no host", Import.hostOf("https://a$longest/"))
        assertNull(Import.hostOf("https://" + "a".repeat(5000) + ".example.com/"))
        // marks that only steer the text, characters with no meaning, halves of one, the separators of lines
        for ((what, mark) in listOf("a right-to-left override" to "\u202E", "a zero-width joiner" to "\u200D", "a zero-width space" to "\u200B",
            "a left-to-right mark" to "\u200E", "a soft hyphen" to "\u00AD", "a private-use character" to "\uE000", "half a character" to "\uD83D",
            "a line separator" to "\u2028", "a paragraph separator" to "\u2029", "a character that means nothing" to "\u0378"))
            for (at in listOf("bank${mark}.example.com", "${mark}bank.example.com", "bank.example.com$mark", "bank.exa${mark}mple.com"))
                assertNull("$what in the host: no host", Import.hostOf("https://$at/login"))
        // and what is shown of a host goes the same way
        assertNull(Shown.host("https://bank\u202E.example.com/"))
        assertEquals("bank.example.com", Shown.host("https://bank.example.com/x"))
    }

    @Test fun aSitesWordsAreKeptWithoutControlsBreaksOrSteeringMarksAndNotEndless() {
        assertEquals("Anna Dyke", Passkeys.clean("Anna Dyke"))
        assertEquals("Anna Dyke", Passkeys.clean("  Anna Dyke\n"))
        // every kind taken out: controls, the two separators of lines, the marks that steer or cannot be seen
        for ((what, c) in listOf("a line break" to "\n", "a return" to "\r", "a tab" to "\t", "a bell" to "\u0007", "a delete" to "\u007F", "a C1 control" to "\u0085",
            "a line separator" to "\u2028", "a paragraph separator" to "\u2029", "a right-to-left override" to "\u202E", "a left-to-right override" to "\u202D",
            "a right-to-left isolate" to "\u2067", "a zero-width space" to "\u200B", "a zero-width joiner" to "\u200D", "a byte-order mark" to "\uFEFF", "a soft hyphen" to "\u00AD")) {
            val got = Passkeys.clean("An${c}na Dy${c}ke$c")
            assertEquals(what, "Anna Dyke", got)
        }
        // what a name is made of stays: letters of any writing, accents, signs, spaces inside
        for (name in listOf("Ünal Çelik", "山田 太郎", "anna+work@example.org", "O'Neil (work)", "أحمد"))
            assertEquals(name, Passkeys.clean(name))
        // not endless, and cut after the cleaning, so that marks cannot push the name out
        assertEquals(Passkeys.MAX_NAME, Passkeys.clean("x".repeat(5000)).length)
        assertEquals("Anna", Passkeys.clean("\u200B".repeat(1000) + "Anna"))
        assertEquals("", Passkeys.clean("\u202E\u200B\n"))
        assertFalse(Passkeys.clean("a\u202Eb").contains('\u202E'))
        assertTrue(Passkeys.clean(" a ").length == 1)
    }
}
