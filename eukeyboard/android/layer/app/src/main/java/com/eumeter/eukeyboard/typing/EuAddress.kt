// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

/**
 * AN EMAIL ADDRESS IS NO WORD (Jim, 2027-01-01, T67): from its @ on, and back to the start of its name, nothing in it is
 * corrected, split, capitalised or given a space, in any field. Only the rules live here, with no Android in them
 * (EuAddressTest); who asks them: InputLogic and Suggest (edits_address.py). Addresses typed before: words/EuNext.kt.
 *
 * The keyboard cannot know that "jamea.bones" is a name before the @ comes; by then the full stop has made "jim" of
 * it. So at the @ the name is put back to what was typed ([name]), the whole is one word being typed from there on, and
 * the signs an address has in it go on with that word ([goesOn]).
 */
object EuAddress {
    private val NAME = Regex("[\\p{L}\\p{N}._%+'\\-]*[\\p{L}\\p{N}_%+\\-]")
    private val WHOLE = Regex("[\\p{L}\\p{N}._%+'\\-]+@[\\p{L}\\p{N}\\-]+(\\.[\\p{L}\\p{N}\\-]+)*\\.\\p{L}{2,}")

    /** [word], being typed, is an address with its @ in it. */
    @JvmStatic fun typing(word: String?): Boolean = word != null && word.indexOf('@') > 0

    /** The whole of an address, without the full stop or comma that ends the sentence; null: [word] is none. */
    @JvmStatic fun whole(word: String?): String? = word?.trim()?.trimEnd('.', ',', ';', ':', '!', '?', ')', '-', '_')?.takeIf { it.length <= 120 && WHOLE.matches(it) }

    /** [codePoint] goes on with the address [word] although it ends any other word. */
    @JvmStatic fun goesOn(word: String?, codePoint: Int): Boolean = typing(word) && (codePoint == '.'.code || codePoint == '_'.code || codePoint == '+'.code)

    /**
     * An @ is typed straight after [before], the text up to the caret back to the last space: the name as it was
     * typed, [typed] saying what the keyboard had corrected a word from, and without the capital a sentence gave it.
     * Null: what stands there is no name.
     */
    @JvmStatic fun name(before: String, typed: (String) -> String?): String? {
        if (before.length > 64 || !NAME.matches(before)) return null
        val out = StringBuilder(); var i = 0
        while (i < before.length) {
            var j = i
            while (j < before.length && (before[j].isLetterOrDigit() || before[j] == '\'') == (before[i].isLetterOrDigit() || before[i] == '\'')) j++
            before.substring(i, j).let { out.append(typed(it) ?: it) }
            i = j
        }
        return out.toString().let { s -> if (s.drop(1).none { it.isUpperCase() }) s.replaceFirstChar { it.lowercaseChar() } else s }
    }
}
