// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

import com.eumeter.eukeyboard.words.EuWords
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.utils.Log
import java.util.Locale

/**
 * The keyboard's side of [EuCorrect]: asked by HeliBoard's Suggest and InputLogic where edits_typing.py says. Whatever
 * goes wrong in here, HeliBoard's own answer stands.
 */
object EuTyping {
    private const val TAG = "EuTyping"
    @JvmField val back = EuCorrect.Back()

    /**
     * Asked for the word being typed, after HeliBoard decided about its own correction ([ownAuto]) and before the
     * person's own pairs are asked. [list]: the suggestions without the typed word, its first what HeliBoard would
     * correct to. [may]: a correction may happen here at all. [typedKnown]: some dictionary, the person's words or
     * their history know what was typed. [locale]: the language being typed. [known]: a dictionary has this word.
     * [correct]: what the keyboard would correct this word to by itself, or null. Returns whether the keyboard corrects,
     * to the first of [list].
     */
    @JvmStatic fun place(list: ArrayList<SuggestedWordInfo>, typed: String?, ownAuto: Boolean, may: Boolean, typedKnown: Boolean,
                         keyboard: Keyboard?, locale: Locale?, known: (String) -> Boolean, correct: (String) -> String?): Boolean {
        try {
            if (!may || typed.isNullOrEmpty() || typed.length < 2) return ownAuto
            // "dont" → "don't": a word of the language being typed, whose dictionary does not have the letters alone
            if (!EuWords.isKept(typed)) {
                val at = list.indexOfFirst { c ->
                    EuCorrect.contraction(typed, c.mWord) && c.mSourceDict.mDictType == Dictionary.TYPE_MAIN &&
                        (locale == null || c.mSourceDict.mLocale?.language == locale.language) &&
                        !c.mSourceDict.isValidWord(typed) && !c.mSourceDict.isValidWord(typed.lowercase(c.mSourceDict.mLocale ?: Locale.ROOT))
                }
                if (at >= 0) { if (at > 0) list.add(0, list.removeAt(at)); return true }
            }
            // "thisbis" → "this is": only where HeliBoard has no correction of its own and the whole is no word
            if (!ownAuto && !typedKnown && keyboard != null) {
                val two = EuCorrect.spaceSlip(typed, list.map { it.mWord }, nearSpace(keyboard))
                if (two != null) { val at = list.indexOfFirst { it.mWord == two }; if (at > 0) list.add(0, list.removeAt(at)); return true }
            }
            // "wrod-other" → "word-other": the whole is no word and has no correction, so each part is put right
            if (!ownAuto && !typedKnown && '-' in typed) {
                val whole = EuCorrect.hyphenated(typed, known, correct)
                if (whole != null) {
                    list.removeAll { it.mWord == whole }
                    list.add(0, SuggestedWordInfo(whole, "", SuggestedWordInfo.MAX_SCORE - 1, SuggestedWordInfo.KIND_CORRECTION,
                        Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE))
                    return true
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "place failed: ${e.javaClass.simpleName}")
        }
        return ownAuto
    }

    private var nearOf: Keyboard? = null
    private var near: Set<Char> = emptySet()

    /** The letters beside the space bar on [keyboard]: those of the row above it that stand over it, or half a key to either side. */
    @JvmStatic fun nearSpace(keyboard: Keyboard): Set<Char> {
        if (nearOf === keyboard) return near
        val space = keyboard.getKey(Constants.CODE_SPACE)
        val letters = keyboard.sortedKeys.filter { it.code > 0 && Character.isLetter(it.code) }
        val row = letters.filter { space != null && it.y < space.y }.maxOfOrNull { it.y }
        near = if (space == null || row == null) emptySet() else letters.filter { k ->
            k.y == row && k.x + k.width / 2 > space.x - k.width && k.x + k.width / 2 < space.x + space.width + k.width
        }.mapTo(HashSet()) { Character.toLowerCase(it.code).toChar() }
        nearOf = keyboard
        return near
    }

    /** The word under the caret is one the keyboard wrote by itself: what was really typed there, or null. */
    @JvmStatic fun really(composer: WordComposer): String? =
        if (composer.isResumed) back.typed(composer.typedWord) else null

    /** [really] as the typing engine is asked about it: its letters where their keys are on [keyboard]. */
    @JvmStatic fun data(really: String?, keyboard: Keyboard, composer: WordComposer): ComposedData {
        if (really == null) return composer.composedDataSnapshot
        return try {
            val code = StringUtils.toCodePointArray(really)
            WordComposer().apply { setComposingWord(code, keyboard.getCoordinates(code)) }.composedDataSnapshot
        } catch (e: Throwable) { composer.composedDataSnapshot }
    }

    /** What was really typed stands first among the suggestions, word for word. */
    @JvmStatic fun first(list: ArrayList<SuggestedWordInfo>, really: String?) {
        if (really == null) return
        list.removeAll { it.mWord == really }
        list.add(0, SuggestedWordInfo(really, "", SuggestedWordInfo.MAX_SCORE - 1, SuggestedWordInfo.KIND_CORRECTION,
            Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE))
    }
}
