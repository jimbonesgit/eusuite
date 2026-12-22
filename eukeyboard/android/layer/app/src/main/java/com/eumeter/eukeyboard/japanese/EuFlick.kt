// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import kotlin.math.abs

/**
 * The 12 keys: what each key and each flick of it stands for, and the character Mozc's own table
 * (src/data/preedit/toggle_flick-hiragana.tsv at the pinned commit) expects for it. The keyboard's layout
 * (assets/layouts/main/japanese_12.json) shows the kana; Mozc is sent the table's character and composes: a key
 * pressed again turns あ into い, the ゛゜小 key voices or shrinks the kana before it. Pure Kotlin, tested on the JVM.
 */
object EuFlick {
    enum class Way { CENTRE, LEFT, UP, RIGHT, DOWN }

    /** One key: what it shows in the middle, left, up, right and down, and what Mozc is sent for each. */
    class Key(val shown: String, val sent: String) {
        init { require(shown.codePointCount(0, shown.length) == 5 && sent.length == 5) }
        fun shown(way: Way): Int = shown.codePointAt(shown.offsetByCodePoints(0, way.ordinal))
    }

    /** In the order of the layout: three keys to a row. A space is a way that key does not have. */
    val KEYS: List<Key> = listOf(
        Key("あいうえお", "1_;:@"), Key("かきくけこ", "2abc|"), Key("さしすせそ", "3def~"),
        Key("たちつてと", "4ghi$"), Key("なにぬねの", "5jkl%"), Key("はひふへほ", "6mno&"),
        Key("まみむめも", "7pqrs"), Key("や（ゆ）よ", "8tuv^"), Key("らりるれろ", "9wxyz"),
        Key("わをんー〜", "0+/-<"), Key("、。？！…", "#,?!>")
    )
    /** The ゛゜小 key: voiced, half-voiced or small, in turn, for the kana before it. */
    const val MODIFIER = 0x309B       // ゛, the layout's code for that key
    private const val MODIFIER_SENT = '*'

    private val sentFor: Map<Int, Char> = HashMap<Int, Char>().apply {
        for (key in KEYS) for (way in Way.values()) put(key.shown(way), key.sent[way.ordinal])
        put(MODIFIER, MODIFIER_SENT)
    }
    private val centres: Map<Int, Key> = KEYS.associateBy { it.shown(Way.CENTRE) }

    /** The character Mozc's table expects for what a key of the 12 shows, or null when [shown] is not of the 12. */
    fun sent(shown: Int): Char? = sentFor[shown]

    /** True for the eleven keys that can be flicked (the middle character of each). */
    fun flicks(shown: Int): Boolean = shown in centres

    /** A press that Mozc turns over when repeated (あ, あ gives い): the middle of a key, or the ゛゜小 key. */
    fun toggles(shown: Int): Boolean = shown in centres || shown == MODIFIER

    /**
     * Which way a finger went that came down at ([downX], [downY]) and was lifted at ([upX], [upY]): the middle
     * unless it moved more than [slop] (a part of the key's smaller side), then whichever of across or up-and-down
     * it moved more.
     */
    fun way(downX: Int, downY: Int, upX: Int, upY: Int, slop: Int): Way {
        val dx = upX - downX; val dy = upY - downY
        if (abs(dx) <= slop && abs(dy) <= slop) return Way.CENTRE
        return if (abs(dx) >= abs(dy)) (if (dx < 0) Way.LEFT else Way.RIGHT) else (if (dy < 0) Way.UP else Way.DOWN)
    }

    /** What the key whose middle is [centre] gives when flicked [way]; the middle itself for a key that cannot be. */
    fun flick(centre: Int, way: Way): Int = centres[centre]?.shown(way) ?: centre
}
