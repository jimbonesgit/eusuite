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

    // ---- the fifth read's findings 2 and 6 (2026-12-25, docs/EUSAFE.md §14.47): another's words as they are KEPT are
    // cleaned by code point, by one rule for every keeper ([Shown.kept]); and a host is never cut from its end.

    // (the block of the tag characters whole: U+E0002 to U+E001F are given no meaning yet and are as invisible)
    private val tags = (0xE0000..0xE007F).joinToString("") { String(Character.toChars(it)) }
    private val face = String(Character.toChars(0x1F600))

    @Test fun whatIsKeptIsReadByCodePointSoInvisibleTagsAndLoneHalvesGo() {
        assertEquals("the tag characters, each a pair of halves: of the format class, or of none yet", "Anna", Shown.kept("An${tags}na", 100))
        assertEquals("and what draws nothing while being a letter or a mark by class", "Anna", Shown.kept("An\u3164\u115F\u034F\uFFA0na\u180B", 100))
        assertEquals("shown, the same", "Anna", Shown.name("An${tags}\u3164\u115Fna"))
        assertEquals("an emoji keeps its colour form", "\u2764\uFE0F", Shown.kept("\u2764\uFE0F", 10))
        assertEquals("a half without its other half", "Anna", Shown.kept("An\uD83Dna\uDE00", 100))
        assertEquals("a real pair stays", "An${face}na", Shown.kept("An${face}na", 100))
        assertEquals("line and paragraph separators", "Anna", Shown.kept("An\u2028n\u2029a", 100))
        assertEquals("Anna", Shown.kept("\u0000An\u007Fn\u009Fa\u202E\u200B\uFEFF", 100))
        assertEquals("", Shown.kept(null, 10)); assertEquals("", Shown.kept(tags, 10))
        // what a name is: quotes, inner spaces, letters of every script, a character with no meaning yet
        for (name in listOf("Anna \"the\" Dyke", "Zoë  O'Neil", "山田 太郎", "عبد الله", "x\uE000y", "a${String(Character.toChars(0x1FFFD))}b"))
            assertEquals(name, Shown.kept(name, 100))
    }

    @Test fun theCutCountsCharactersAndNeverLeavesHalfOfOne() {
        val faces = face.repeat(300)
        val cut = Shown.kept(faces, Passkeys.MAX_NAME)
        assertEquals("the length is the stored one, and whole characters", Passkeys.MAX_NAME / 2, cut.codePointCount(0, cut.length))
        assertTrue(cut.length <= Passkeys.MAX_NAME)
        assertFalse("no lone half at the cut", Character.isHighSurrogate(cut.last()))
        assertEquals("an odd room leaves the last pair out whole", 2, Shown.kept(faces, 3).length)
        assertEquals(cut, Passkeys.clean(faces))
        assertEquals("marks cannot push the name out of the count", "Anna", Shown.kept(tags.repeat(50) + "Anna", 4))
        assertEquals(3, Shown.kept("abcdef", 3).length)
    }

    @Test fun linesStayOnlyWhereTheyAreAskedFor() {
        assertEquals("1 Made-up Road Tideford", Shown.kept("1 Made-up Road\r\n Tideford", 100))
        assertEquals("1 Made-up Road\nTideford", Shown.kept("1 Made-up Road\r\nTideford\n", 100, lines = true))
        assertFalse('\r' in Shown.kept("a\r\nb", 10, lines = true))
    }

    @Test fun everyKeeperOfForeignWordsUsesTheOneRule() {
        // a form's values (Forms), an authenticator file's names (Authenticators), a passkey's names (Passkeys)
        assertEquals("Anna", Passkeys.clean("An${tags}na"))
        val src = java.io.File(generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "eusafe-core/src/main").isDirectory },
            "eusafe-core/src/main/kotlin/com/eumeter/keys/core")
        for (f in listOf("Forms.kt", "Authenticators.kt", "Passkey.kt")) {
            val text = java.io.File(src, f).readText()
            assertTrue("$f keeps another's words through Shown.kept", "Shown.kept(" in text)
            assertFalse("$f cuts another's words by halves: take(MAX_", Regex("""\.take\(\s*MAX_(VALUE|NAME)\s*\)""").containsMatchIn(text))
        }
    }

    private val phish = "accounts.tidebank.example.sign-in.secure." + "a".repeat(40) + "." + "b".repeat(39) + ".evil.example"

    @Test fun aHostIsNeverCutFromItsEnd() {
        assertTrue(phish.length > 130)
        assertEquals("evil.example", Shown.site(phish))
        for (max in listOf(Shown.HOST, 60, 40, 28, 12, 5)) {
            val shown = Shown.hostShown(phish, max)
            assertTrue("$max: $shown", shown.endsWith("….evil.example"))
            assertTrue("$max: ${shown.length}", shown.length <= maxOf(max, "….evil.example".length))
        }
        assertEquals("a host that fits is shown as it is", "accounts.tidebank.example", Shown.hostShown("accounts.tidebank.example"))
        assertTrue(Shown.host("https://$phish/login")!!.endsWith("….evil.example"))
        // a site that is itself long is whole, with nothing before it
        val longSite = "b".repeat(63) + ".example"
        assertEquals("….$longSite", Shown.hostShown("a".repeat(60) + "." + longSite, 40))
        assertEquals(longSite, Shown.hostShown(longSite, 40))
    }

    @Test fun theSiteOfAHostIsWhatItsOwnerRegistered() {
        assertEquals("tidebank.example", Shown.site("accounts.tidebank.example"))
        assertEquals("tidebank.example", Shown.site("TideBank.Example."))
        assertEquals("tidebank.co.uk", Shown.site("login.tidebank.co.uk"))
        assertEquals("a number address is itself", "192.168.1.20", Shown.site("192.168.1.20"))
        assertEquals("localhost", Shown.site("localhost"))
        assertEquals("", Shown.site(" "))
    }
}
