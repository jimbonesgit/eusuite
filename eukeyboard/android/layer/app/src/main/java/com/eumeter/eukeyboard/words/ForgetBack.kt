// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

/**
 * WHAT ONE "FORGET" ON THE STRIP DID TO THE TYPING ENGINE, so that Undo puts exactly that back (Jim, 2026-12-28:
 * Undo did not bring "respect" back). HeliBoard forgets a word in two places of its own: it takes it out of the
 * typing history, and a dictionary's word it puts on its block list, where a word shown with a capital ("Respect",
 * at the start of a sentence) is blocked in small letters ("respect"). Our Undo took only the word as shown off the
 * list, so the dictionary's word stayed blocked for good.
 *
 * Made BEFORE HeliBoard forgets: it notes which of the two spellings were blocked already and which were in the
 * history. [undo] then unblocks only what this press blocked, and gives the history its word again.
 * No Android here (ForgetBackTest).
 */
class ForgetBack(word: String, private val blocked: (String) -> Boolean, private val unblock: (String) -> Unit, history: (String) -> (() -> Unit)?) {
    private val forms = listOf(word, word.lowercase()).distinct()
    private val were = forms.filter(blocked)
    private val relearn = forms.mapNotNull(history)

    fun undo() {
        forms.filter { it !in were && blocked(it) }.forEach(unblock)
        relearn.forEach { it() }
    }
}
