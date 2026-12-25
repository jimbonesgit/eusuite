package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fifth read's findings 2 and 6 (2026-12-25, docs/EUSAFE.md §14.47): another's words as they are KEPT are
 * cleaned by code point, by one rule for every keeper; and a host is never cut from its end, where its site is.
 * ([Passkeys.clean]'s ordinary cases are ForeignWordsTest's; here is what that rule let through.)
 */
class ShownKeptTest {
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
