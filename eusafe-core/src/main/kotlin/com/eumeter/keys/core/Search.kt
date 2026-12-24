package com.eumeter.keys.core

/**
 * LOOKING FOR AN ENTRY (2026-12-23, Jim: "search doesnt really work"). One rule for every list that is searched:
 *
 *  - what is typed is taken as WORDS, and every word must be somewhere in the entry: "git jim" finds the GitHub
 *    login whose username holds "jim", whichever was typed first;
 *  - upper and lower case are the same, and so are letters with and without their accents ("cafe" finds "Café");
 *  - where it looks: the name, the kind's name ("wifi", "card"), the tags, the username, the websites, the notes
 *    of a kind whose notes are not the secret, and every field's NAME and SHOWN value. NEVER a password, a
 *    one-time-code key, a passkey or a hidden field's value: a row appearing as a secret is typed would say what
 *    the secret is;
 *  - the best first ([rank]): the name starts with what was typed, then the name holds a word of it, then the rest.
 *
 * Nothing here is kept: the folded words live for the length of one call.
 */
object Search {
    /** Lower case, without accents. Plain ASCII, which is nearly everything, takes the short way. */
    fun fold(s: String): String {
        if (s.all { it.code < 128 }) return s.lowercase()
        val out = StringBuilder(s.length)
        for (c in java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)) {
            val t = Character.getType(c)
            if (t == Character.NON_SPACING_MARK.toInt() || t == Character.ENCLOSING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()) continue
            out.append(c)
        }
        // (lower case BEFORE the marks go as well as after: "İ" is "i̇", an i and a mark, only once it is lower case)
        return fold2(out.toString().lowercase())
    }

    private fun fold2(s: String): String = if (s.all { it.code < 128 }) s else buildString(s.length) {
        for (c in java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)) {
            val t = Character.getType(c)
            if (t != Character.NON_SPACING_MARK.toInt() && t != Character.ENCLOSING_MARK.toInt() && t != Character.COMBINING_SPACING_MARK.toInt()) append(c)
        }
    }

    /** What was typed, as the words to find. */
    fun words(typed: String): List<String> = fold(typed).split(Regex("\\s+")).filter { it.isNotEmpty() }

    const val NAME_STARTS = 0
    const val NAME_HOLDS = 1
    const val ELSEWHERE = 2
    /** Every word is there, but nowhere do they stand together as typed. */
    const val SCATTERED = 3

    /** How well [v] answers [words] ([NAME_STARTS] is best); null: it does not. No words: everything, all the same. */
    fun rank(v: EntryVersion, words: List<String>): Int? {
        if (words.isEmpty()) return ELSEWHERE
        val k = Kinds.of(v.kind)
        val notesHidden = k?.fields?.any { it.slot == Kinds.Slot.NOTES && it.hidden } == true
        val title = fold(v.title)
        val hay = ArrayList<String>(8 + v.urls.size + v.tags.size + 2 * v.fields.size)
        hay += title; hay += fold(v.user)
        v.urls.mapTo(hay, ::fold); v.tags.mapTo(hay, ::fold)
        if (!notesHidden) hay += fold(v.notes)
        if (k != null) { hay += fold(k.one); hay += fold(k.many) }
        for (f in v.fields) {
            // hidden by the entry's own mark, or by the table whatever the line says (an older eusafe may have unticked it)
            val hidden = f.hidden || k?.field(f.name)?.hidden == true
            hay += fold(f.name); if (!hidden) hay += fold(f.value)
        }
        for (w in words) if (hay.none { it.contains(w) } && k?.id != w) return null
        return when {
            title.startsWith(words.joinToString(" ")) || title.startsWith(words[0]) -> NAME_STARTS
            words.any { title.contains(it) } -> NAME_HOLDS
            words.size == 1 || words.joinToString(" ").let { p -> hay.any { it.contains(p) } } -> ELSEWHERE
            else -> SCATTERED
        }
    }

    /** [entries] that answer [typed], the best first; among equals the order they came in stays (the caller's: by use). */
    fun <T> ranked(entries: List<T>, typed: String, of: (T) -> EntryVersion): List<T> {
        val w = words(typed)
        if (w.isEmpty()) return entries
        return entries.mapNotNull { e -> rank(of(e), w)?.let { it to e } }.sortedBy { it.first }.map { it.second }
    }
}
