// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

/**
 * A reading in hiragana as the letters that type it on Mozc's phone table for QWERTY
 * (src/data/preedit/qwerty_mobile-hiragana.tsv at the pinned commit): one kana at a time, never a pair, so that no
 * two kana can run together into something else (きゃ is "ki" and "xya"). Used to give Mozc a choice made on
 * another device as if it were typed here ([JapaneseCarry]). Pure Kotlin, tested on the JVM, and the same string
 * is typed into Mozc itself by tests/mozc_desk.sh (tests/mozc/kana_by_letters.txt).
 */
object KanaLetters {
    private val ROWS = listOf(
        "あいうえお" to listOf("a", "i", "u", "e", "o"),
        "かきくけこ" to listOf("ka", "ki", "ku", "ke", "ko"),
        "がぎぐげご" to listOf("ga", "gi", "gu", "ge", "go"),
        "さしすせそ" to listOf("sa", "si", "su", "se", "so"),
        "ざじずぜぞ" to listOf("za", "zi", "zu", "ze", "zo"),
        "たちつてと" to listOf("ta", "ti", "tu", "te", "to"),
        "だぢづでど" to listOf("da", "di", "du", "de", "do"),
        "なにぬねの" to listOf("na", "ni", "nu", "ne", "no"),
        "はひふへほ" to listOf("ha", "hi", "hu", "he", "ho"),
        "ばびぶべぼ" to listOf("ba", "bi", "bu", "be", "bo"),
        "ぱぴぷぺぽ" to listOf("pa", "pi", "pu", "pe", "po"),
        "まみむめも" to listOf("ma", "mi", "mu", "me", "mo"),
        "やゆよ" to listOf("ya", "yu", "yo"),
        "らりるれろ" to listOf("ra", "ri", "ru", "re", "ro"),
        "わをん" to listOf("wa", "wo", "nn"),
        "ぁぃぅぇぉ" to listOf("xa", "xi", "xu", "xe", "xo"),
        "ゃゅょっゎ" to listOf("xya", "xyu", "xyo", "xtu", "xwa"),
        "ゔー" to listOf("vu", "-"),
    )
    private val LETTERS: Map<Char, String> = HashMap<Char, String>().apply {
        for ((kana, letters) in ROWS) kana.forEachIndexed { i, c -> put(c, letters[i]) }
    }

    /** The letters that type [reading], or null when it holds anything this table has no letters for. */
    fun of(reading: String): String? {
        if (reading.isEmpty()) return null
        val out = StringBuilder()
        for (c in reading) out.append(LETTERS[c] ?: return null)
        return out.toString()
    }

    /** Every kana this can type, in the table's order: for the tests. */
    val ALL: String = ROWS.joinToString("") { it.first }
}
