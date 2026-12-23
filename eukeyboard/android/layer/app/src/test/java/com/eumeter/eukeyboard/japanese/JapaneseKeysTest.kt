// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which characters are Mozc's to compose, on each of the two Japanese keyboards. Made-up words only. */
class JapaneseKeysTest {
    private fun letters(code: Char, composing: Boolean = false) = JapaneseKeys.sent(code.code, twelve = false, composing = composing)?.toChar()
    private fun twelve(code: Char, composing: Boolean = false) = JapaneseKeys.sent(code.code, twelve = true, composing = composing)?.toChar()

    @Test fun `on the letters, letters and the five marks are Mozc's`() {
        for (c in "abcxyzABCXYZ") assertEquals(c, letters(c))
        for (c in "-,.!?") assertEquals(c, letters(c))
        for (c in " \n@/:;()\"'#%&*+=<>[]{}~^_|\\`$") assertNull("$c", letters(c))
        for (c in "éàçあ日・「") assertNull("$c", letters(c))
    }

    @Test fun `the signs the romaji keyboard shows are sent as the marks Mozc expects`() {
        assertEquals('-', letters('ー')); assertEquals(',', letters('、')); assertEquals('.', letters('。'))
        assertEquals('?', letters('？')); assertEquals('!', letters('！'))
        assertEquals('-', letters('ー', composing = true))
        // any other sign is not Mozc's
        assertNull(letters('・')); assertNull(letters('「'))
    }

    @Test fun `a digit joins what is being composed and is plain by itself`() {
        for (c in "0123456789") { assertNull(letters(c)); assertEquals(c, letters(c, composing = true)) }
        // and nothing else changes with composing
        assertNull(letters('@', composing = true)); assertEquals('k', letters('k', composing = true))
    }

    @Test fun `on the 12 keys, only what the keys show is Mozc's, as the character its table expects`() {
        assertEquals('1', twelve('あ')); assertEquals('_', twelve('い')); assertEquals('@', twelve('お'))
        assertEquals('|', twelve('こ')); assertEquals('/', twelve('ん')); assertEquals('*', twelve('゛'))
        assertEquals('#', twelve('、')); assertEquals(',', twelve('。'))
        // a digit or a sign from the symbols page is not: in that table 1 means あ
        for (c in "1234567890#*,?!abc-@") { assertNull("$c", twelve(c)); assertNull("$c", twelve(c, composing = true)) }
    }

    @Test fun `the caret is counted in whole characters`() {
        assertEquals(0, JapaneseKeys.caret("にほんご", 0)); assertEquals(2, JapaneseKeys.caret("にほんご", 2))
        assertEquals(4, JapaneseKeys.caret("にほんご", 4)); assertEquals(4, JapaneseKeys.caret("にほんご", 9))
        assertEquals(0, JapaneseKeys.caret("にほんご", -1)); assertEquals(0, JapaneseKeys.caret("", 3))
        // 𠮷 is one character to Mozc and two units to the editor
        assertEquals(2, JapaneseKeys.caret("𠮷野家", 1)); assertEquals(3, JapaneseKeys.caret("𠮷野家", 2)); assertEquals(4, JapaneseKeys.caret("𠮷野家", 3))
    }
}
