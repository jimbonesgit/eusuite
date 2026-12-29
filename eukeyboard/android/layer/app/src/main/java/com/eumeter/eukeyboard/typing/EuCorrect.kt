// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

/**
 * FOUR PLAIN RULES OF CORRECTING (Jim, 2026-12-28, from typing on his phone; docs/TESTING_2026-12-28.md T5, T8, T13,
 * T16). Only the rules live here, with no Android in them (EuCorrectTest). Who asks them: [EuTyping], edits_typing.py.
 *
 *  - [contraction]: "dont" is "don't". A word typed without its apostrophe, which is no word of the language without
 *    it, is given it. HeliBoard left it alone as soon as the letters were a word of ANOTHER language switched on
 *    ("dont" is French) or had been typed a few times and so were in the person's own history.
 *  - [spaceSlip]: "thisbis" is "this is". A letter beside the space bar, typed where the space belonged.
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
     * The first of [candidates] that is [typed] with ONE letter read as a space, that letter being one of [near] (the
     * letters beside the space bar), with a word on each side of it. Null: none. The candidates are the typing
     * engine's, which only ever puts dictionary words on either side of a space.
     */
    @JvmStatic fun spaceSlip(typed: String, candidates: List<String>, near: Set<Char>): String? = candidates.firstOrNull { c ->
        val i = c.indexOf(' ')
        i > 0 && i < c.length - 1 && c.indexOf(' ', i + 1) < 0 && c.length == typed.length &&
            typed[i].lowercaseChar() in near &&
            c.regionMatches(0, typed, 0, i, ignoreCase = true) && c.regionMatches(i + 1, typed, i + 1, c.length - i - 1, ignoreCase = true)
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
