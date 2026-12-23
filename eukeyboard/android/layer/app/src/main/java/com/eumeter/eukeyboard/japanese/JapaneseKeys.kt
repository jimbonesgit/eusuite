// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

/**
 * Which characters typed on a Japanese keyboard are Mozc's to compose, and which go into the text as they are.
 * Pure Kotlin, tested on the JVM.
 *
 *  - On the 12 keys, only what the 12 keys show (their kana, their marks, the ゛゜小 key): Mozc is sent the
 *    character its own table expects ([EuFlick.sent]). A digit or a sign from the symbols page is not Mozc's
 *    there: in that table "1" means あ.
 *  - On a letters layout (QWERTY, AZERTY, any other), the letters, and the five marks Japanese writes its own way:
 *    - , . ! ? come out as ー 、 。 ！ ？. A digit joins what is being composed (so だい2かい can become 第2回);
 *    typed by itself it is a plain digit. The romaji keyboard as Gboard has it shows ー 、 。 on its keys: they
 *    are sent as the same marks.
 */
object JapaneseKeys {
    private const val MARKS = "-,.!?"

    /** What Mozc is sent for the character [code], or null when the character is not Mozc's. */
    fun sent(code: Int, twelve: Boolean, composing: Boolean): Int? {
        if (twelve) return EuFlick.sent(code)?.code
        return when {
            // the keys the romaji keyboard shows in Japanese's own signs are the same five marks
            code == 'ー'.code -> '-'.code
            code == '、'.code -> ','.code
            code == '。'.code -> '.'.code
            code == '？'.code -> '?'.code
            code == '！'.code -> '!'.code
            code in 'a'.code..'z'.code || code in 'A'.code..'Z'.code -> code
            code < 0x80 && MARKS.indexOf(code.toChar()) >= 0 -> code
            composing && code in '0'.code..'9'.code -> code
            else -> null
        }
    }

    /**
     * Where the caret stands in [text], in the editor's own units, when Mozc says it stands after [characters]
     * whole characters (Mozc counts characters; a few kanji and every emoji are two units to the editor).
     */
    fun caret(text: String, characters: Int): Int {
        val all = text.codePointCount(0, text.length)
        return if (characters <= 0) 0 else if (characters >= all) text.length else text.offsetByCodePoints(0, characters)
    }
}
