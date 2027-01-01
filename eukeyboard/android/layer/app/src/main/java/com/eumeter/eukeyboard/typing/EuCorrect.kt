// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

/**
 * FOUR PLAIN RULES OF CORRECTING (Jim, 2026-12-28, from typing on his phone; docs/TESTING_2026-12-28.md T5, T8, T13,
 * T16). Only the rules live here, with no Android in them (EuCorrectTest). Who asks them: [EuTyping], edits_typing.py.
 *
 *  - [contraction]: "dont" is "don't". A word typed without its apostrophe, which is no word of the language without
 *    it, is given it. HeliBoard left it alone as soon as the letters were a word of ANOTHER language switched on
 *    ("dont" is French) or had been typed a few times and so were in the person's own history.
 *  - [guess]: "thisbis" is "this is": a letter beside the space bar, typed where the space belonged. And a word
 *    further from any real one is still put right, as the best guess (T66, T71).
 *  - [endsWord]: every sign that is no letter ends the word as a space does, so the word before it is corrected.
 *  - [Back]: after a correction, coming back to the word offers what was really typed.
 */
object EuCorrect {
    private fun bare(s: String) = s.replace("'", "").replace("’", "")

    /** [word] is [typed] with one or more apostrophes put in and nothing else changed, capitals aside. */
    @JvmStatic fun contraction(typed: String, word: String): Boolean =
        typed.isNotEmpty() && bare(typed) == typed && word.length > typed.length && bare(word).equals(typed, ignoreCase = true)

    /**
     * The contraction [typed] is ("dont": "don't"; "im": "I'm"), or null: [known] has the letters as a word already, or
     * no word with one apostrophe among them. [known]: the dictionary of the language being typed, that one alone (not
     * the typing history, which holds whatever was typed twice). The first of [offered] that is one is taken, so its
     * capitals are the keyboard's; without one, the apostrophe is put in here.
     */
    @JvmStatic fun apostrophe(typed: String, offered: List<String>, known: (String) -> Boolean): String? {
        if (typed.length < 2 || !typed.all { it.isLetter() }) return null
        fun word(w: String) = known(w) || known(w.lowercase())
        fun name(w: String) = w.replaceFirstChar { it.uppercaseChar() }
        if (word(typed)) return null
        offered.firstOrNull { contraction(typed, it) && (word(it) || known(name(it.lowercase()))) }?.let { return it }
        for (i in typed.length - 1 downTo 1) {
            val w = typed.substring(0, i) + "'" + typed.substring(i)
            if (word(w)) return w
            if (known(name(w))) return name(w)
        }
        return null
    }

    /**
     * THE BEST GUESS (Jim, 2027-01-01, T66 and T71), asked when what was typed is no word. [own]: HeliBoard would
     * correct to its first word by itself. [offered]: the typing engine's words, best first. [sure]: how sure
     * the engine is of one of them, as HeliBoard counts it against [usual], its limit. [often]: how common a word is in
     * the dictionaries in use (0 to 255, below 0 unknown). [read]: how readable the letters are ([Letters]), null: not
     * known, or a word with a capital of its own (a name), and then nothing is guessed beyond the plain split.
     * In this order, the place in [offered] or -1:
     *  0. HeliBoard's own, when it is the surer the better [typed] reads; less sure, a split goes before it, and an
     *     uncommon word is not corrected to: a name in small letters is left alone.
     *  1. ONE letter of [near] (those beside the space bar) was the space: "thisbis" is "this is".
     *  2. The same with one slip in one of the two words: "thisbhouze" is "this house".
     *  3. The first word, a common one, on less certainty the less [typed] reads like a word: "wjrds" is no name, "zorbeth" may be.
     */
    @JvmStatic fun guess(typed: String, offered: List<String>, near: Set<Char>, usual: Float, read: Double?, own: Boolean, often: (String) -> Int, sure: (Int) -> Float): Int {
        if (own && (read == null || sure(0) >= minOf(usual + MORE, usual + (RISE * (read - PLAIN)).toFloat()))) return 0
        if (!typed.all { it.isLetter() || it == '\'' || it == '\u2019' }) return -1
        val t = plain(typed)
        if (t.length != typed.length) return -1
        var second = -1
        for ((n, c) in offered.withIndex()) {
            val gap = c.indexOf(' ')
            if (gap <= 0 || gap == c.length - 1 || c.indexOf(' ', gap + 1) >= 0) continue
            val a = plain(c.substring(0, gap)); val b = plain(c.substring(gap + 1))
            var slips = 9
            for (i in 1 until t.length - 1) if (t[i] in near) {
                if (kotlin.math.abs(i - a.length) > 1 || kotlin.math.abs(t.length - 1 - i - b.length) > 1) continue
                val x = slips(t.substring(0, i), a); val y = slips(t.substring(i + 1), b)
                if (x + y == 1 && (if (x == 1) a else b).length < 4) continue       // a short word with a slip in it is any word
                slips = minOf(slips, x + y)
            }
            if (slips > 1 || slips == 1 && (second >= 0 || read == null || read >= WORDLIKE || a.length < 2 || b.length < 2)) continue
            val common = if (slips == 1) COMMON else KNOWN
            if (!c.split(' ').all { often(it) >= if (it.length == 1) LETTER else common }) continue
            if (slips == 0) return n
            second = n
        }
        if (second >= 0) return second
        if (read == null || t.length < 4 || offered.isEmpty() || ' ' in offered[0] || often(offered[0]) < COMMON) return -1
        return if (sure(0) >= minOf(usual, maxOf(LEAST, usual + (SLOPE * (read - READS)).toFloat()))) 0 else -1
    }

    // settled on half of the sentences of tests/correct_bench, measured on the other half (docs/EUKEYBOARD.md §27.2)
    private const val KNOWN = 70; private const val COMMON = 100; private const val LETTER = 165
    private const val LEAST = 0.05f; private const val SLOPE = 0.08; private const val READS = -2.9
    private const val RISE = 0.1; private const val PLAIN = -3.1; private const val MORE = 0.3f; private const val WORDLIKE = -2.5

    /** Small letters without accents. */
    internal fun plain(s: String): String = if (s.all { it in 'a'..'z' }) s else
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).filter { it.isLetter() }.lowercase()

    /** Letters put in, left out, hit for another or swapped with the next, between [a] and [b]; 2 stands for more than one. */
    internal fun slips(a: String, b: String): Int {
        if (a == b) return 0
        var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++
        var x = a.length; var y = b.length; while (x > i && y > i && a[x - 1] == b[y - 1]) { x--; y-- }
        val p = x - i; val q = y - i
        return if (p <= 1 && q <= 1 || p == 2 && q == 2 && a[i] == b[i + 1] && a[i + 1] == b[i]) 1 else 2
    }

    /**
     * How readable a run of letters is in one language, from [table]: for every three letters that follow each other,
     * how usual the third is after the two (assets/euletters, made from the app's dictionaries by
     * tests/correct_bench.sh -Dletters). 0 is the best; words lie around -2.5, a slipped hand around -3.5.
     */
    class Letters(private val table: String) {
        init { require(table.length == 27 * 27 * 27) }
        fun read(word: String): Double? {
            val w = plain(word)
            if (w.isEmpty() || w.any { it !in 'a'..'z' }) return null
            var x = 0; var y = 0; var sum = 0
            for (i in 0..w.length) { val z = if (i < w.length) w[i] - 'a' + 1 else 0; sum += table[(x * 27 + y) * 27 + z] - '!'; x = y; y = z }
            return -sum / 8.0 / (w.length + 1)
        }
    }

    /**
     * A word with hyphens that is no word as a whole ("wrod-other"): each part that is no word either ([known]) is
     * put right by itself ([correct]: what the keyboard would correct that part to, or null). The whole as it then
     * reads, or null when no part changed.
     */
    @JvmStatic fun hyphenated(typed: String, known: (String) -> Boolean, correct: (String) -> String?): String? {
        val parts = typed.split('-')
        if (parts.size < 2 || parts.any { it.isEmpty() }) return null
        var changed = false
        val out = parts.map { p ->
            if (p.length < 2 || !p.all { it.isLetter() || it == '\'' || it == '\u2019' } || known(p)) p
            else correct(p)?.takeIf { it != p && '-' !in it && ' ' !in it }?.also { changed = true } ?: p
        }
        return if (changed) out.joinToString("-") else null
    }

    /**
     * Whether [codePoint], typed right after a word, ends that word as a space does. [separator]: HeliBoard already
     * takes it for one (. , ; : ! ? and the like: nothing changes for those). [inWord]: it belongs inside words (a
     * letter, an apostrophe, a hyphen). A digit goes on with the word (a code, a size). An @ does too: what stands
     * before it is the name of an address.
     */
    @JvmStatic fun endsWord(codePoint: Int, separator: Boolean, inWord: Boolean): Boolean =
        !separator && !inWord && !Character.isLetterOrDigit(codePoint) && codePoint != '@'.code &&
            Character.getType(codePoint).toByte() != Character.NON_SPACING_MARK && Character.getType(codePoint).toByte() != Character.ENCLOSING_MARK

    /**
     * WHAT WAS REALLY TYPED, for the last few words the keyboard corrected by itself, in memory only and only until
     * another field is entered. (HeliBoard itself remembers one, and forgets it at the next key.)
     */
    class Back(private val most: Int = 8) {
        private val made = LinkedHashMap<String, String>()   // what the keyboard wrote → what was typed

        @Synchronized fun corrected(typed: String, written: String) {
            if (typed.isEmpty() || written.isEmpty() || typed == written) return
            made.remove(written); made[written] = typed
            while (made.size > most) made.remove(made.keys.first())
        }

        /** What was typed where [written] now stands, or null: the keyboard did not write it. */
        @Synchronized fun typed(written: String?): String? = made[written]

        /** [written] is no longer the keyboard's doing: it was taken back, or what was typed was chosen after all. */
        @Synchronized fun settled(written: String?) { made.remove(written) }

        @Synchronized fun clear() = made.clear()
    }
}
