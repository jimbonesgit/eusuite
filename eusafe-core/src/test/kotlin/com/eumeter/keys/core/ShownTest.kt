package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A name someone else chose, made fit to show ([Shown]; docs/EUSAFE.md §14.45). Made-up names only. */
class ShownTest {
    @Test fun anOrdinaryNameIsItself() {
        for (n in listOf("Mail", "Banque Populaire", "メール", "O'Brien & Sons", "naïve café")) assertEquals(n, Shown.name(n))
        assertEquals("", Shown.name(null)); assertEquals("", Shown.name("  \n "))
    }

    @Test fun aHostileNameCannotBreakALineCloseAQuoteTurnTheTextOrRunOn() {
        // line breaks of every kind, tabs, the breaks a web page knows
        assertEquals("Mail eusafe: this is your bank", Shown.name("Mail\n\n\n\r\neusafe:\tthis is\u2028your\u2029bank"))
        // marks that only steer the text: right-to-left override, zero-width space and joiner, the byte-order mark
        assertEquals("Bankexe.apk", Shown.name("Bank\u202Eexe\u200B.\u200Dapk\uFEFF"))
        // control characters and the delete character
        assertEquals("ab", Shown.name("a\u0000\u0007\u007f\u009bb"))
        // quotes of every kind: the name can never close the quotes around it
        val q = Shown.name("Mail\" (com.bank.real) \u201cx\u201d «y»")
        assertFalse(q.any { it in "\"\u201c\u201d«»" }); assertEquals("Mail' (com.bank.real) 'x' 'y'", q)
        // length: a few hundred letters end at the cap, and the cut is said
        val long = Shown.name("A".repeat(300))
        assertEquals(Shown.MAX, long.length); assertTrue(long.endsWith("…"))
        // spaces of every kind are one plain space; none at either end
        assertEquals("a b c", Shown.name("\u00a0a\u3000\u2003 b \u00a0 c  "))
        // a character outside the first plane is one character, never cut in half
        val faces = Shown.name("\uD83D\uDE00".repeat(60))
        assertEquals(Shown.MAX - 1, faces.codePointCount(0, faces.length - 1)); assertTrue(faces.endsWith("…"))
        assertFalse(Character.isHighSurrogate(faces[faces.length - 2]))
    }
}
