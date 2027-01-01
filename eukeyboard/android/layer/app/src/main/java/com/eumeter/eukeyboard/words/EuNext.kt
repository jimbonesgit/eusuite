// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import com.eumeter.common.SafeFile
import com.eumeter.eukeyboard.typing.EuAddress
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.InputTypeUtils
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * THE NEXT WORD FROM WHAT THE PERSON TYPES, AND THE ADDRESSES THEY TYPED BEFORE ([Counted] is what is counted).
 *
 * LEARNT only where HeliBoard itself learns a word ([followed], inside DictionaryFacilitatorImpl.addWordToUserHistory;
 * [address], beside it in InputLogic): not reached for a password, a private field, a field without suggestions or one
 * that asks not to be learnt from, nor with personalised suggestions off. An address is kept here and nowhere else:
 * HeliBoard's own history never gets it. OFFERED on the strip: the next word once it has followed twice ([offer]); an
 * address from its first letters ([addresses]).
 *
 * THE FILES are `files/here/next.csv` and `files/here/addresses.csv`, lines a person can read. They stay on this phone:
 * the family door lets nothing under `here/` through, and they are in no backup.
 */
object EuNext {
    private const val TAG = "EuNext"
    const val WHERE = "files/here/next.csv, files/here/addresses.csv"
    private const val WRITE_AFTER = 10
    private val io by lazy { Executors.newSingleThreadExecutor { Thread(it, "eunext").apply { priority = Thread.NORM_PRIORITY - 1 } } }

    private class Store(val name: String, val width: Int, val most: Int) {
        @Volatile var counted: Counted? = null
        var unwritten = 0                                                   // only on the io thread
        fun file(c: Context) = File(File(c.filesDir, "here"), name)
        fun of(c: Context): Counted = counted ?: Counted.read(file(c).takeIf { it.isFile && it.length() < 2_000_000 }?.readText().orEmpty(), width, most).also { counted = it }
        fun write(c: Context) { unwritten = 0; val t = counted?.text() ?: return; file(c).let { f -> if (t.isEmpty()) f.delete() else { f.parentFile?.mkdirs(); SafeFile.writeText(f, t) } } }
    }
    private val next = Store("next.csv", 3, 6000)
    private val mail = Store("addresses.csv", 1, 200)
    @Volatile private var last: List<String>? = null

    private fun does(c: Context, what: String, block: () -> Unit) = io.execute { try { next.of(c); mail.of(c); block() } catch (e: Throwable) { Log.e(TAG, "$what failed: ${e.javaClass.simpleName}") } }
    private fun app(context: Context) = context.applicationContext
    private fun learns(): Boolean = runCatching { Settings.getValues().let { it.mUsePersonalizedDicts && !it.mIncognitoModeEnabled } }.getOrDefault(false)

    /** Each time the keyboard shows: read once, and what is not yet written is. */
    @JvmStatic fun start(context: Context?) { val c = app(context ?: return); does(c, "start") { if (next.unwritten > 0) next.write(c); if (mail.unwritten > 0) mail.write(c) } }

    private fun before(n: NgramContext, i: Int): String = n.getNthPrevWord(i)?.toString()?.lowercase(Locale.ROOT).orEmpty().let { if (n.isNthPrevWordBeginningOfSentence(i)) "" else it }
    /** The words before, or null: not known, or no words. */
    private fun context(n: NgramContext): Pair<String, String>? {
        val one = before(n, 1)
        if (n.isBeginningOfSentenceContext) return "" to ""
        if (WordStore.countable(one) == null) return null
        return before(n, 2).let { if (WordStore.countable(it) == null) "" else it } to one
    }

    /** HeliBoard learnt [word] after [n]. */
    @JvmStatic fun followed(context: Context?, n: NgramContext, word: String) {
        last = null
        val c = app(context ?: return)
        if (!learns() || WordStore.countable(word) == null) return
        val (earlier, one) = context(n) ?: return
        val words = listOf(earlier, one, word)
        last = words
        does(c, "followed") { next.of(c).add(words, WordStore.day(System.currentTimeMillis())); if (++next.unwritten >= WRITE_AFTER) next.write(c) }
    }

    /** The word just typed was taken back. */
    @JvmStatic fun undone(context: Context?, word: String?) {
        val was = last?.takeIf { it.last().equals(word, ignoreCase = true) } ?: return
        last = null
        val c = app(context ?: return)
        does(c, "undone") { next.of(c).less(was); next.unwritten++ }
    }

    /** What was typed turns out to be the beginning of the address [name]: its last word was no word ("jo" of jo.smith@…). */
    @JvmStatic fun partOfAddress(context: Context?, name: String) {
        last?.last()?.let { w -> if (name.split('.', '-', '_', '+').any { it.equals(w, ignoreCase = true) }) undone(context, w) }
    }

    /** Asked with nothing typed yet: the person's own next words go first in [list]. */
    @JvmStatic fun offer(list: ArrayList<SuggestedWordInfo>, n: NgramContext) {
        try {
            if (!learns()) return
            val (earlier, one) = context(n) ?: return
            val own = next.counted?.next(earlier, one, 3)?.filterNot { EuWords.isForgotten(it) } ?: return
            put(list, own, 0)
        } catch (e: Throwable) { Log.e(TAG, "offer failed: ${e.javaClass.simpleName}") }
    }

    private fun put(list: ArrayList<SuggestedWordInfo>, words: List<String>, at: Int) {
        list.removeAll { i -> words.any { it.equals(i.mWord, ignoreCase = true) } }
        list.addAll(minOf(at, list.size), words.mapIndexed { i, w -> SuggestedWordInfo(w, "", SuggestedWordInfo.MAX_SCORE - 1 - i, SuggestedWordInfo.KIND_PREDICTION,
            Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE) })
    }

    // ── addresses ──
    private fun mailField(): Boolean = runCatching { InputTypeUtils.isEmailVariation(Settings.getValues().mInputAttributes.mInputType and android.text.InputType.TYPE_MASK_VARIATION) }.getOrDefault(false)

    /** [text], back to the last space, is part of an address: nothing in it is corrected. */
    @JvmStatic fun isAddress(text: String): Boolean = EuAddress.typing(text) || mailField()

    /**
     * [word] was typed whole, or the field was left with it. True: it is an address (or the start of one), which
     * HeliBoard's own history does not get.
     */
    @JvmStatic fun address(context: Context?, word: String?): Boolean {
        if (!EuAddress.typing(word)) return false
        val whole = EuAddress.whole(word) ?: return true
        val c = app(context ?: return true)
        if (learns()) does(c, "address") { mail.of(c).add(listOf(whole.lowercase(Locale.ROOT)), WordStore.day(System.currentTimeMillis())); mail.write(c) }
        return true
    }

    /**
     * The addresses that begin with [typed]. In a field for an address, and once the @ is there, they are all the strip
     * offers; elsewhere the likeliest stands beside the first word, from the third letter on.
     */
    @JvmStatic fun addresses(list: ArrayList<SuggestedWordInfo>, typed: String) {
        try {
            val only = mailField() || EuAddress.typing(typed)
            if (only) list.clear() else if (typed.length < 3) return
            if (!learns()) return
            val own = mail.counted?.all().orEmpty().map { it.words[0] }.filter { it.startsWith(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }
            put(list, own.take(if (only) 3 else 1), 1)
        } catch (e: Throwable) { Log.e(TAG, "addresses failed: ${e.javaClass.simpleName}") }
    }

    // ── the page, and the bin on the strip ──
    class Shown(val next: List<Counted.After>, val addresses: List<Counted.Line>)
    fun shown(context: Context, then: (Shown) -> Unit) { val c = app(context); does(c, "shown") { then(Shown(next.of(c).pairs(), mail.of(c).all())) } }

    /** Forgotten, with Undo on the page; [said] is what is named there. */
    fun forget(context: Context, lines: List<Counted.Line>?, said: String, then: () -> Unit) {
        val c = app(context)
        does(c, "forget") {
            val a = next.of(c).forget { lines == null || it in lines }; val b = mail.of(c).forget { lines == null || it in lines }
            next.write(c); mail.write(c); last = null
            EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act({ it.getString(R.string.eu_words_forgot_note, said) }) { does(c, "undo") { next.of(c).back(a); mail.of(c).back(b); next.write(c); mail.write(c); then() } })
            then()
        }
    }

    /** A word binned on the strip is no next word any more either; what is returned takes that back. */
    fun binned(context: Context, word: String): () -> Unit {
        val c = app(context); var a = emptyList<Counted.Line>(); var b = emptyList<Counted.Line>()
        does(c, "binned") { a = next.of(c).forget { it.words.last().equals(word, ignoreCase = true) }; b = mail.of(c).forget { it.words[0].equals(word, ignoreCase = true) }; next.write(c); mail.write(c) }
        return { does(c, "unbinned") { next.of(c).back(a); mail.of(c).back(b); next.write(c); mail.write(c) } }
    }
}
