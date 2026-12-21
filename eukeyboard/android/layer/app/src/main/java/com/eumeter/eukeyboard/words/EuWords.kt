// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import android.provider.UserDictionary
import android.util.Log
import com.eumeter.eukeyboard.swipe.EuSwipe
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * THE KEYBOARD'S SIDE OF THE PERSON'S WORDS ([WordStore] is the rules and the files).
 *
 * What the keyboard is told, and what it does with it:
 *  - a word was typed and left standing ([used]): counted; at the third time (the setting) it is learnt;
 *  - a word was taken back ([undone]): counted against it;
 *  - "keep" was pressed on the strip or the page ([keep]): for good, at once;
 *  - the bin on the strip, or Forget on the page ([forget]): gone, and not relearnt from another device's file.
 * A word that is known (kept or learnt) is also written into Android's own user dictionary, which is what this
 * keyboard's typing engine reads its personal words from: so it is offered and never corrected away from the next
 * key on. The plain files stay the record; the user dictionary is the engine's copy of them ([reconcile]).
 *
 * Nothing here runs for a password field, an incognito field or with personalised suggestions off: the callers are
 * the places where the keyboard already learns, and they are not reached then.
 *
 * The files are in the keyboard's own private storage, `files/carry/words/`, the folder eusync is let into over the
 * family door ([EuKeyboardFamilyProvider]) once "Carry with eusync" is on. The keyboard itself has no internet
 * permission and never will.
 */
object EuWords {
    private const val TAG = "EuWords"
    private const val PREFS = "eu-words"
    private val io by lazy { Executors.newSingleThreadExecutor { Thread(it, "euwords").apply { priority = Thread.NORM_PRIORITY - 1 } } }

    @Volatile private var store: WordStore? = null
    /** The words the strip should not offer to keep (they are kept or learnt already). Read on the main thread. */
    @Volatile private var knownNow: Set<String> = emptySet()
    @Volatile private var forgottenNow: Set<String> = emptySet()

    fun carryRoot(context: Context): File = File(context.applicationContext.filesDir, "carry")

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** This device's name in the files: eight random hex figures, made once. It says nothing about the device. */
    fun device(context: Context): String {
        val p = prefs(context)
        p.getString("device", null)?.let { return it }
        val made = java.security.SecureRandom().let { r -> ByteArray(4).also(r::nextBytes).joinToString("") { "%02x".format(it) } }
        p.edit().putString("device", made).apply()
        return made
    }

    fun learnAfter(context: Context): Int = prefs(context).getInt("learnAfter", WordStore.LEARN_AFTER).coerceIn(1, 10)
    fun setLearnAfter(context: Context, n: Int) {
        prefs(context).edit().putInt("learnAfter", n.coerceIn(1, 10)).apply()
        store?.learnAfter = n.coerceIn(1, 10)
    }

    fun carryOn(context: Context): Boolean = prefs(context).getBoolean("carry", false)
    fun setCarry(context: Context, on: Boolean) = prefs(context).edit().putBoolean("carry", on).apply()

    fun store(context: Context): WordStore = store ?: synchronized(this) {
        store ?: WordStore(carryRoot(context), device(context)).also {
            it.learnAfter = learnAfter(context)
            store = it
            EuSwipe.personal = { locales -> it.known(locales.map(::lang)) }
        }
    }

    private fun lang(locale: Locale): String = locale.language.lowercase(Locale.ROOT)

    /** Called once when the keyboard starts: reads the files in the background. */
    @JvmStatic fun start(context: Context?) {
        val c = context?.applicationContext ?: return
        io.execute { guarded("start") { store(c); look() } }
    }

    private fun look() {
        val all = store?.all().orEmpty()
        knownNow = all.filter { it.known }.mapTo(HashSet()) { it.word }
        forgottenNow = all.filter { it.how == WordStore.How.FORGOTTEN }.mapTo(HashSet()) { it.word }
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$what failed", e) }
    }

    /** Whether the strip should offer to keep [word]: a word nobody knows yet. */
    @JvmStatic fun canKeep(word: String?): Boolean {
        val w = WordStore.clean(word) ?: return false
        return w.length > 1 && w !in knownNow
    }

    @JvmStatic fun isForgotten(word: String?): Boolean = word != null && word in forgottenNow

    /**
     * A word was typed and left standing. [inMain]: the language's dictionary has it. [autoCapitalized]: the keyboard
     * put the capital there, so its spelling is not known for sure: it counts for a word already seen, never starts one.
     */
    @JvmStatic fun used(context: Context?, word: String?, locale: Locale?, inMain: Boolean, autoCapitalized: Boolean) {
        val c = context?.applicationContext ?: return
        val w = WordStore.clean(word) ?: return
        if (inMain || w.length <= 1) return
        val l = lang(locale ?: return)
        io.execute {
            guarded("used") {
                val s = store(c)
                val word2 = if (!autoCapitalized) w else
                    (listOf(w, w.replaceFirstChar { it.lowercase(locale) }).firstOrNull { s.find(it, l) != null } ?: return@guarded)
                if (s.used(word2, l, false) == WordStore.Seen.NOW_LEARNED) {
                    teach(c, word2, locale)
                    look(); EuSwipe.wordsChanged()
                }
            }
        }
    }

    /** A word was typed and then deleted or corrected. */
    @JvmStatic fun undone(context: Context?, word: String?, locale: Locale?) {
        val c = context?.applicationContext ?: return
        val w = WordStore.clean(word) ?: return
        val l = lang(locale ?: return)
        io.execute {
            guarded("undone") {
                val s = store(c)
                val was = s.find(w, l)?.known == true
                s.undone(w, l)
                if (was && s.find(w, l)?.known != true) { unteach(c, w); look(); EuSwipe.wordsChanged() }
            }
        }
    }

    /** Kept for good, now. [then] is told on the caller's side once it is written (the page lists again). */
    @JvmStatic @JvmOverloads fun keep(context: Context?, word: String?, then: (() -> Unit)? = null) {
        val c = context?.applicationContext ?: return
        val w = WordStore.clean(word) ?: return
        knownNow = knownNow + w            // the strip stops offering it at once
        forgottenNow = forgottenNow - w
        io.execute {
            guarded("keep") {
                if (store(c).keep(w) != null) { teach(c, w, null); look(); EuSwipe.wordsChanged() }
            }
            then?.invoke()
        }
    }

    /** Forgotten: not offered, not learnt again from another device's file. */
    @JvmStatic @JvmOverloads fun forget(context: Context?, word: String?, locale: Locale? = null, then: (() -> Unit)? = null) {
        val c = context?.applicationContext ?: return
        val w = WordStore.clean(word) ?: return
        knownNow = knownNow - w
        io.execute {
            guarded("forget") {
                val s = store(c)
                // only a word of the person's own gets a line: forgetting a dictionary's word is the engine's affair
                if (s.all().any { it.word == w } ) { s.forget(w, locale?.let(::lang) ?: ""); unteach(c, w); look(); EuSwipe.wordsChanged() }
            }
            then?.invoke()
        }
    }

    /**
     * Other devices' files arrived (eusync wrote into the folder): what now stands is given to the engine. Known
     * words it lacks are added; words that stand forgotten are taken out. Only words that have a line are touched,
     * so what the person put into Android's user dictionary by another road is left alone.
     */
    @JvmStatic fun reconcile(context: Context?) {
        val c = context?.applicationContext ?: return
        io.execute {
            guarded("reconcile") {
                val s = store(c)
                s.refresh()
                val all = s.all()
                val have = userDictionary(c)
                for (w in all) when {
                    w.known && w.word !in have -> teach(c, w.word, w.lang.takeIf { it.isNotEmpty() }?.let { Locale.forLanguageTag(it) })
                    w.how == WordStore.How.FORGOTTEN && w.word in have && all.none { it.word == w.word && it.known } -> unteach(c, w.word)
                }
                look(); EuSwipe.wordsChanged()
            }
        }
    }

    /** Every word, for the page (off the main thread). */
    fun all(context: Context): List<WordStore.Word> = store(context).all()

    // Android's user dictionary: the engine's copy. It answers only to the keyboard in use (and the spell checker),
    // so each call is guarded: before eukeyboard is chosen as the keyboard these do nothing, and [reconcile] makes
    // it right at the next start.
    private fun teach(c: Context, word: String, locale: Locale?) {
        runCatching {
            // not twice: the provider would hold two rows
            c.contentResolver.delete(UserDictionary.Words.CONTENT_URI, "${UserDictionary.Words.WORD}=?", arrayOf(word))
            UserDictionary.Words.addWord(c, word, 250, null, locale)
        }.onFailure { Log.w(TAG, "the user dictionary did not take a word: ${it.javaClass.simpleName}") }
    }

    private fun unteach(c: Context, word: String) {
        runCatching { c.contentResolver.delete(UserDictionary.Words.CONTENT_URI, "${UserDictionary.Words.WORD}=?", arrayOf(word)) }
    }

    private fun userDictionary(c: Context): Set<String> = runCatching {
        val out = HashSet<String>()
        c.contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null, null)?.use { q ->
            while (q.moveToNext()) q.getString(0)?.let(out::add)
        }
        out
    }.getOrDefault(emptySet())
}
