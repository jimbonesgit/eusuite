// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import com.eumeter.eukeyboard.words.EuWords
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import java.util.Locale
import java.util.Optional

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
     * their history know what was typed; [onlySeen]: only their history does (a slip left standing twice is in it).
     * [name]: it has a capital the person put there. [usual]: how sure HeliBoard must be to correct. [language]: the
     * language being typed, [languages]: all in use. [often]: how common a word is. [main]: the dictionary of the
     * language being typed, that one alone, has this word. [known]: any dictionary, the person's words or their history has it.
     * [correct]: what the keyboard would correct this word to by itself, or null. Returns whether the keyboard corrects,
     * to the first of [list].
     */
    @JvmStatic fun place(list: ArrayList<SuggestedWordInfo>, typed: String?, ownAuto: Boolean, may: Boolean, typedKnown: Boolean,
                         onlySeen: Boolean, name: Boolean, usual: Float, language: Locale, languages: List<Locale>, often: (String) -> Int,
                         keyboard: Keyboard?, main: (String) -> Boolean, known: (String) -> Boolean, correct: (String) -> String?): Boolean {
        try {
            if (!may || typed.isNullOrEmpty() || typed.length < 2) return ownAuto
            // "dont" → "don't": a word of the language being typed, whose dictionary does not have the letters alone
            if (!EuWords.isKept(typed)) {
                val word = EuCorrect.apostrophe(typed, list.map { it.mWord }, main)
                if (word != null) { first(list, word); return true }
            }
            // "thisbis" → "this is", "wjrds" → "words": only where the whole is no word. What was only ever seen before is still read as two words, and never guessed at otherwise
            if ((!typedKnown || onlySeen) && keyboard != null && list.isNotEmpty()) {
                val read = if (name || onlySeen) null else read(typed, language, languages)
                val at = EuCorrect.guess(typed, list.map { it.mWord }, nearSpace(keyboard), usual, read, ownAuto, often) { i ->
                    list[i].let { if (it.isKindOf(SuggestedWordInfo.KIND_WHITELIST)) Float.MAX_VALUE else if (it.isAppropriateForAutoCorrection) BinaryDictionaryUtils.calcNormalizedScore(typed, it.mWord, it.mScore) else -1f } }
                if (at >= 0) { if (at > 0) list.add(0, list.removeAt(at)); return true }
                if (ownAuto) return false                                           // it reads like a name, and what HeliBoard would make of it is a rare word
            }
            // "wrod-other" → "word-other": the whole is no word and has no correction, so each part is put right
            if (!ownAuto && !typedKnown && '-' in typed) {
                val whole = EuCorrect.hyphenated(typed, known, correct)
                if (whole != null) { first(list, whole); return true }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "place failed: ${e.javaClass.simpleName}")
        }
        return ownAuto
    }

    private val tables = java.util.concurrent.ConcurrentHashMap<String, Optional<EuCorrect.Letters>>()
    private fun letters(l: Locale): EuCorrect.Letters? = tables.getOrPut(l.language) {
        Optional.ofNullable(runCatching { Settings.getCurrentContext().assets.open("euletters/${l.language}.txt").use { EuCorrect.Letters(it.readBytes().toString(Charsets.US_ASCII)) } }.getOrNull())
    }.orElse(null)

    /** How readable [typed] is in the language that reads it best; null: nothing is known of the letters of the one being typed. */
    private fun read(typed: String, language: Locale, languages: List<Locale>): Double? {
        val own = letters(language) ?: return null
        return (languages.mapNotNull { letters(it) } + own).distinct().mapNotNull { it.read(typed) }.maxOrNull()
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

    /** [word] stands first among the suggestions, word for word (what was really typed, or a word put right here). */
    @JvmStatic fun first(list: ArrayList<SuggestedWordInfo>, word: String?) {
        if (word == null) return
        list.removeAll { it.mWord == word }
        list.add(0, SuggestedWordInfo(word, "", SuggestedWordInfo.MAX_SCORE - 1, SuggestedWordInfo.KIND_CORRECTION,
            Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE))
    }
}
