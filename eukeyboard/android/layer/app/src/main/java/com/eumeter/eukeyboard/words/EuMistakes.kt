// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import android.os.SystemClock
import com.eumeter.common.CarryJournal
import com.eumeter.common.SafeFile
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * THE KEYBOARD'S SIDE OF THE MISTAKES A PERSON OFTEN CORRECTS ([MistakeStore] is the rules and the files).
 *
 * A pair is counted in two steps, both told by HeliBoard's own code (edits_mistakes.py), never by watching keys:
 *
 *  1. SOMETHING TYPED WAS TAKEN BACK. Held in memory only, for [WINDOW_MS] at most, one at a time:
 *     - [picked]: a word on the strip was chosen over what was typed (the typed form, and the word chosen);
 *     - [takenBack]: backspace went into a word, one being typed or one already in the text (the word as it stood
 *       when the deleting began).
 *  2. THE NEXT WORD WAS COMMITTED AND LEARNT FROM ([committed]). This is called from the one place where HeliBoard
 *     itself learns a word, DictionaryFacilitatorImpl.addToUserHistory, which is not reached for a password field,
 *     an incognito field, a field that asks for no suggestions or no learning, or over a slow connection to the
 *     app; and it is given no context (so counts nothing) when personalised suggestions are off. Only there does a
 *     pair come to be, and only if [MistakeStore.pair] takes it and the word meant is one a dictionary or the
 *     person's own words know. Whatever is committed next, the word held from step 1 is let go.
 *
 * Step 1 looks at the incognito flag itself too (it covers password fields and fields that ask not to be learnt
 * from), so nothing typed there is held even for a moment.
 *
 * [reverted]: the keyboard corrected a word and the person took the correction back with backspace. One against the
 * pair, if there is such a pair.
 *
 * OFFERING what was meant, and correcting to it, is NOT wired yet: [meant] answers at once from memory and nothing
 * in HeliBoard asks it. See docs/EUKEYBOARD.md.
 *
 * The files: `files/here/mistakes/<device>.jsonl`, on this phone only for now ([CARRIED]). The family door lets
 * eusync write `words/` and `japanese/` and nothing else, and it is not loosened without a test; when it is, set
 * [CARRIED] and the folder moves under `files/carry/` by itself.
 */
object EuMistakes {
    private const val TAG = "EuMistakes"
    private const val PREFS = "eu-mistakes"
    /** False: the pairs stay on this phone. True (with `mistakes/` let through the family door): beside the words, carried. */
    const val CARRIED = false
    /** How long a word taken back waits for the word that replaces it. */
    const val WINDOW_MS = 60_000L

    private val io by lazy { Executors.newSingleThreadExecutor { Thread(it, "eumistakes").apply { priority = Thread.NORM_PRIORITY - 1 } } }
    @Volatile private var store: MistakeStore? = null
    /** "lang|typed" → meant, for every learnt pair: read while typing, made again off the main thread. */
    @Volatile private var learntNow: Map<String, String> = emptyMap()

    private class Held(val typed: String, val expect: String?, val at: Long)
    @Volatile private var held: Held? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun lang(locale: Locale): String = locale.language.lowercase(Locale.ROOT)
    private fun here(context: Context): File = File(context.applicationContext.filesDir, "here")
    fun root(context: Context): File = if (CARRIED) EuWords.carryRoot(context) else here(context)
    /** The file this phone writes, as the page names it. */
    fun where(context: Context): String = (if (CARRIED) "files/carry/" else "files/here/") + MistakeStore.KIND + "/" + EuWords.device(context) + ".jsonl"

    fun learnAfter(context: Context): Int = prefs(context).getInt("learnAfter", MistakeStore.LEARN_AFTER).coerceIn(1, 10)
    fun setLearnAfter(context: Context, n: Int) {
        prefs(context).edit().putInt("learnAfter", n.coerceIn(1, 10)).apply()
        store?.learnAfter = n.coerceIn(1, 10)
        io.execute { guarded("look") { look() } }
    }

    fun store(context: Context): MistakeStore = store ?: synchronized(this) {
        store ?: run {
            val c = context.applicationContext
            if (CARRIED) guarded("move") { fold(File(here(c), MistakeStore.KIND), File(root(c), MistakeStore.KIND)); File(here(c), MistakeStore.KIND).deleteRecursively() }
            MistakeStore(root(c), EuWords.device(c)).also { it.learnAfter = learnAfter(c); store = it }
        }
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$what failed: ${e.javaClass.simpleName}") }
    }

    private fun look() { learntNow = store?.learntNow().orEmpty() }

    /** A password field, an incognito field, a field that asks not to be learnt from. Not knowing counts as yes. */
    private fun secret(): Boolean = runCatching { Settings.getValues().mIncognitoModeEnabled }.getOrDefault(true)

    /** Reads the files in the background, so [meant] can answer. Not called by anything yet. */
    @JvmStatic fun start(context: Context?) {
        val c = context?.applicationContext ?: return
        io.execute { guarded("start") { store(c); look() } }
    }

    /** A word on the strip was chosen while [typed] was being typed. */
    @JvmStatic fun picked(typed: String?, chosen: String?) {
        guarded("picked") {
            held = null
            if (typed.isNullOrEmpty() || chosen.isNullOrEmpty() || secret()) return
            if (MistakeStore.pair(typed, chosen) == null) return
            held = Held(typed, chosen, SystemClock.elapsedRealtime())
        }
    }

    /** Backspace went into [word] (as it stood before this press). */
    @JvmStatic fun takenBack(word: String?) {
        guarded("takenBack") {
            val w = word?.trim().orEmpty()
            if (w.isEmpty() || secret()) { held = null; return }
            val h = held
            // the same deleting going on: the word is the one that stood when it began, not what is left of it
            if (h != null && h.expect == null && SystemClock.elapsedRealtime() - h.at < WINDOW_MS && h.typed.startsWith(w)) return
            held = if (WordStore.countable(w) != null) Held(w, null, SystemClock.elapsedRealtime()) else null
        }
    }

    /**
     * [word] was committed and HeliBoard is learning from it (see the class comment: this is the only place a pair
     * is made). [context] is null when personalised suggestions are off. [isWord]: whether the language's
     * dictionary has a word, null when there is no dictionary to ask.
     */
    @JvmStatic fun committed(context: Context?, word: String?, locale: Locale?, autoCapitalized: Boolean, isWord: (String) -> Boolean?) {
        val h = held
        held = null
        guarded("committed") {
            if (h == null || word.isNullOrEmpty() || locale == null) return
            val c = context?.applicationContext ?: return
            if (secret() || SystemClock.elapsedRealtime() - h.at > WINDOW_MS) return
            if (h.expect != null && h.expect != word) return
            if (MistakeStore.pair(h.typed, word, autoCapitalized) == null) return
            val meantInMain = isWord(word) ?: return
            val typedInMain = isWord(h.typed) ?: return
            val l = lang(locale)
            io.execute {
                guarded("count") {
                    val words = EuWords.store(c)
                    fun own(w: String) = words.find(w, l)?.known == true || words.find(w.lowercase(locale), l)?.known == true
                    val r = store(c).count(h.typed, word, l, typedIsWord = typedInMain || own(h.typed), meantIsWord = meantInMain || own(word), autoCapitalized = autoCapitalized)
                    if (r == MistakeStore.Counted.NOW_LEARNT) look()
                }
            }
        }
    }

    /** The keyboard made [typed] into [corrected], and the person took that back. */
    @JvmStatic fun reverted(context: Context?, typed: String?, corrected: String?) {
        held = null
        guarded("reverted") {
            val c = context?.applicationContext ?: return
            if (typed.isNullOrEmpty() || corrected.isNullOrEmpty() || secret()) return
            if (MistakeStore.pair(typed, corrected) == null) return
            io.execute { guarded("revert") { if (store(c).reverted(typed, corrected)) look() } }
        }
    }

    /**
     * What the person means by [typed] in [locale], if a learnt pair says so; else null. Answers from memory, at
     * once (empty until [start] or the first count has read the files). NOT asked by HeliBoard yet.
     */
    @JvmStatic fun meant(typed: String?, locale: Locale?): String? {
        val t = typed?.takeIf { it.isNotEmpty() } ?: return null
        val m = learntNow[lang(locale ?: return null) + "|" + t.lowercase(Locale.ROOT)] ?: return null
        return runCatching { MistakeStore.shaped(m, t) }.getOrNull()
    }

    /** Every pair, for the page (off the main thread). */
    fun all(context: Context): List<MistakeStore.Mistake> = store(context).all()

    /** Forgotten, from the page. [then] is told once it is written. */
    fun forget(context: Context, m: MistakeStore.Mistake, then: (() -> Unit)? = null) {
        val c = context.applicationContext
        io.execute {
            guarded("forget") { store(c).forget(m); look() }
            then?.invoke()
        }
    }

    /** Other devices' files arrived: what now stands is read again. */
    @JvmStatic fun reconcile(context: Context?) {
        val c = context?.applicationContext ?: return
        io.execute { guarded("reconcile") { store(c).refresh(); look() } }
    }

    /**
     * HeliBoard's own Restore has just replaced the files folder ([oldFiles] is the folder as it was, about to be
     * deleted). Its backup does not hold the pairs, so what stood here is put back, folded line by line into
     * anything that did come.
     */
    @JvmStatic fun afterRestore(context: Context?, oldFiles: File?) {
        val c = context?.applicationContext ?: return
        guarded("restore") {
            val sub = if (CARRIED) "carry" else "here"
            fold(File(File(oldFiles ?: return, sub), MistakeStore.KIND), File(root(c), MistakeStore.KIND))
        }
        reconcile(c)
    }

    /** Every device's file in [from] folded into the file of the same name in [to]: the newer of two lines for one pair stands. */
    private fun fold(from: File, to: File) {
        val files = from.listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && it.length() <= MistakeStore.MAX_FILE_BYTES }
        if (files.isEmpty()) return
        to.mkdirs()
        for (f in files.sortedBy { it.name }.take(MistakeStore.MAX_FILES)) {
            val t = File(to, f.name)
            val both = (if (t.isFile && t.length() <= MistakeStore.MAX_FILE_BYTES) t.readText() + "\n" else "") + f.readText()
            SafeFile.writeText(t, CarryJournal.compact(both))
        }
    }
}
