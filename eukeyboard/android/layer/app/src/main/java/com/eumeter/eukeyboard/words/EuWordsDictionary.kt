// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.latin.dictionary.ExpandableBinaryDictionary
import java.io.File
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * THE TYPING ENGINE'S COPY OF THE PERSON'S WORDS, INSIDE THE APP. A dictionary of HeliBoard's own kind, one per
 * language typed, filled from the plain files ([WordStore]) and made again whenever they change. It is what makes a
 * kept or learnt word offered, completed, forgiven a slipped letter, and never corrected away.
 *
 * It replaces what the first version did (writing the words into Android's shared user dictionary): that list is
 * readable by every other keyboard and spell checker enabled on the phone, is backed up by the system, and stays
 * after an uninstall. Nothing of ours is written there now. HeliBoard still READS that list, as it always did, for
 * words the person put there through Android's own settings.
 */
class EuWordsDictionary private constructor(context: Context, locale: Locale, dictFile: File?, name: String) :
    ExpandableBinaryDictionary(context, getDictName(name, locale, dictFile), locale, TYPE, dictFile) {

    init {
        synchronized(live) { live.removeAll { it.get() == null }; live.add(WeakReference(this)) }
        reloadDictionaryIfRequired()
    }

    override fun loadInitialContentsLocked() {
        val lang = mLocale.language.lowercase(Locale.ROOT)
        val words = runCatching { EuWords.store(mContext).known(listOf(lang)) }.getOrDefault(emptyList())
        for ((word, weight) in words) {
            if (word.length < 2 || word.codePointCount(0, word.length) > MAX_WORD_LENGTH) continue
            runGCIfRequiredLocked(true)
            // HeliBoard's own personal words stand at 250; a kept word the same, a learnt one a little under
            addUnigramLocked(word, if (weight >= WordStore.KEPT_WEIGHT) 250 else 200, null, 0, false, false, BinaryDictionary.NOT_A_VALID_TIMESTAMP)
        }
    }

    private fun again() { setNeedsToRecreate() }

    companion object {
        const val TYPE = "eu_words"
        private val live = ArrayList<WeakReference<EuWordsDictionary>>()

        @JvmStatic fun getDictionary(context: Context, locale: Locale, dictFile: File?, dictNamePrefix: String): EuWordsDictionary =
            EuWordsDictionary(context, locale, dictFile, dictNamePrefix + TYPE)

        /** The words changed: every dictionary in use reads them again before it is next asked. */
        @JvmStatic fun changed() {
            synchronized(live) { live.mapNotNull { it.get() } }.forEach { it.again() }
        }
    }
}
