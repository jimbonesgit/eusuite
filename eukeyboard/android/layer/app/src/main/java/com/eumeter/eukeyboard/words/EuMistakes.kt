// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import android.os.SystemClock
import com.eumeter.common.CarryJournal
import com.eumeter.common.SafeFile
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.getSecondaryLocales
import helium314.keyboard.latin.utils.locale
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
 * OFFERING AND CORRECTING ([place], asked by HeliBoard's Suggest for every word being typed; it answers from memory
 * and never waits). A pair corrected once puts what was meant on the strip the next time the form is typed. The
 * keyboard puts it in by itself only when [MistakeStore.learnt] says so AND:
 *  - HeliBoard would let a correction happen at all here (auto-correction on, a word being typed and not one gone
 *    back into, no digit in it, not mostly capitals): [place] is told, it does not decide;
 *  - what was typed is not a word the dictionaries in use, the person's words or their typing history know;
 *  - what was typed is not a word of ANY language switched on for this keyboard ([cleared]): looked up in the
 *    background in each language's own list, and until that has answered for a form, the form is only offered.
 * A correction made here is taken back with backspace as any of HeliBoard's is, and that ([reverted]), or pressing
 * what was typed on the strip instead ([picked]), counts against the pair. The keyboard's own correction is never
 * counted as one of the person's ([corrected]).
 *
 * Suggestions are not asked for at all in a password field or a field without suggestions, so nothing is offered or
 * made there; [place] looks at the password flag itself as well.
 *
 * The files: `mistakes/<device>.jsonl` beside the words, under `files/carry/`, where eusync may carry them through
 * the family door while "Carry with eusync" is on ([CARRIED]). What was written under `files/here/` before that
 * moves over by itself.
 */
object EuMistakes {
    private const val TAG = "EuMistakes"
    private const val PREFS = "eu-mistakes"
    /** True: the pairs sit beside the words under `files/carry/`, and `mistakes/` is let through the family door. */
    const val CARRIED = true
    /** How long a word taken back waits for the word that replaces it. */
    const val WINDOW_MS = 60_000L

    private val io by lazy { Executors.newSingleThreadExecutor { Thread(it, "eumistakes").apply { priority = Thread.NORM_PRIORITY - 1 } } }
    @Volatile private var store: MistakeStore? = null
    /** "lang|typed" → what the strip is given: read while typing, made again off the main thread. */
    @Volatile private var offers: Map<String, MistakeStore.Offer> = emptyMap()
    /** The typed forms ("lang|typed") found to be a word of no language switched on: only these are ever corrected. */
    @Volatile private var cleared: Set<String> = emptySet()
    /** "lang|typed" → the words the keyboard is not to make of it, HeliBoard's own correction included (MistakeStore.refusedNow). */
    @Volatile private var refused: Map<String, Set<String>> = emptyMap()
    /** What [cleared] was asked for: the forms and the languages. Asked again only when either changes. */
    private var asked: Pair<Set<String>, List<Locale>>? = null    // only on the io thread
    @Volatile private var app: Context? = null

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
            MistakeStore(root(c), EuWords.device(c)).also { it.learnAfter = learnAfter(c); store = it; if (app == null) app = c }
        }
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$what failed: ${e.javaClass.simpleName}") }
    }

    /**
     * What stands is read into memory, and the forms the keyboard might correct are looked up in every language
     * switched on: in each one's dictionary, and among the person's own words. Until that has answered, and whenever
     * it could not be found out (the languages not known, a list not readable), nothing is cleared.
     */
    private fun look() {
        val c = app
        // a word the person has since forgotten is not offered back to them by this road
        val words = c?.let { runCatching { EuWords.store(it) }.getOrNull() }
        val now = store?.offersNow().orEmpty().filterValues { o -> words == null || !(words.forgotten(o.meant) || words.forgotten(o.meant.lowercase(Locale.ROOT))) }
        offers = now
        refused = store?.refusedNow().orEmpty()
        if (c == null) return
        val forms = now.filterValues { it.correct }.keys
        val locales = languages()
        languagesNow = locales
        if (locales == null) { cleared = emptySet(); asked = null; return }
        val ask = forms to locales
        if (asked == ask) return
        asked = ask
        cleared = cleared intersect forms
        if (forms.isEmpty()) return
        val typed = forms.mapTo(HashSet()) { it.substringAfter('|') }
        com.eumeter.eukeyboard.swipe.EuSwipe.wordsAmong(c, locales, typed) { real ->
            io.execute {
                guarded("cleared") {
                    if (asked != ask) return@guarded                       // asked again meanwhile: that answer will come
                    if (real == null) { cleared = emptySet(); asked = null; return@guarded }
                    val words = EuWords.store(c)
                    val langs = locales.map(::lang).distinct()
                    cleared = forms.filterTo(HashSet()) { f ->
                        val t = f.substringAfter('|')
                        t !in real && langs.none { words.find(t, it)?.known == true }
                    }
                }
            }
        }
    }

    /** The languages switched on, as last looked at: when the keyboard was shown, or they changed. Null: not known. */
    @Volatile var languagesNow: List<Locale>? = null
        private set

    /** Every language switched on for this keyboard, the second languages of a layout too. Null when it cannot be known. */
    private fun languages(): List<Locale>? = runCatching {
        SubtypeSettings.getEnabledSubtypes(true).flatMap { listOf(it.locale()) + getSecondaryLocales(it.extraValue) }.distinct()
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** The languages changed (one switched on or off): what was cleared is asked again. */
    @JvmStatic fun languagesChanged() { io.execute { guarded("languages") { look() } } }

    /** A password field, an incognito field, a field that asks not to be learnt from. Not knowing counts as yes. */
    private fun secret(): Boolean = runCatching { Settings.getValues().mIncognitoModeEnabled }.getOrDefault(true)

    /** Reads the files in the background, so [place] can answer. Cheap to call often: the files are read again only when one changed. */
    @JvmStatic fun start(context: Context?) {
        val c = context?.applicationContext ?: return
        app = c
        EuHabits.start(c)
        EuNext.start(c)
        io.execute { guarded("start") { store(c).refresh(); look() } }
    }

    /** A field where nothing is to be shown of what was learnt: a password. Not knowing counts as yes. */
    private fun password(): Boolean = runCatching { Settings.getValues().mInputAttributes.mIsPasswordField }.getOrDefault(true)

    /**
     * Asked by Suggest for the word being typed, with the suggestions as they stand ([list], without the typed
     * word; its first is what HeliBoard would correct to when [ownAuto]). Puts what the person means by [typed]
     * into [list] and says whether the keyboard is to correct: see the class comment. [shape] is the typed word
     * with the capital the keyboard would give it. [mayCorrect]: HeliBoard would let a correction happen here.
     * [typedKnown]: a dictionary in use, the person's words or their history know what was typed. [meantKnown]:
     * whether they know a word (asked only before correcting: a pair that came from another device is not taken on
     * its word alone).
     */
    @JvmStatic fun place(list: ArrayList<SuggestedWordInfo>, typed: String?, shape: String?, locale: Locale?,
                         ownAuto: Boolean, mayCorrect: Boolean, typedKnown: Boolean, meantKnown: (String) -> Boolean): Boolean {
        try {
            if (typed.isNullOrEmpty() || locale == null || password()) return ownAuto
            val key = lang(locale) + "|" + typed.lowercase(Locale.ROOT)
            // a correction the person took back, or switched off on the page, is not made again by HeliBoard's own hand
            val no = refused[key]
            val ownAuto = ownAuto && !(no != null && list.firstOrNull()?.mWord?.lowercase(Locale.ROOT)?.let { it in no } == true)
            val offer = offers[key] ?: return ownAuto
            val word = MistakeStore.shaped(offer.meant, shape?.takeIf { it.isNotEmpty() } ?: typed)
            val at = list.indexOfFirst { it.mWord == word }
            val p = MistakeStore.placing(offer, at, list.size, ownAuto, mayCorrect, typedKnown, key in cleared) { meantKnown(word) }
            if (p.at < 0) return p.correct
            val info = if (at >= 0) list.removeAt(at) else SuggestedWordInfo(word, "", SuggestedWordInfo.MAX_SCORE - 1,
                SuggestedWordInfo.KIND_CORRECTION, Dictionary.DICTIONARY_USER_TYPED, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
            list.add(p.at, info)
            return p.correct
        } catch (e: Throwable) {
            Log.e(TAG, "place failed: ${e.javaClass.simpleName}")
            return ownAuto
        }
    }

    /** The keyboard itself makes [typed] into [word] (an auto-correction): not a correction of the person's, so nothing is held. */
    @JvmStatic fun corrected(typed: String, word: String) {
        held = null; EuHabits.corrected(typed, word)
        com.eumeter.eukeyboard.typing.EuTyping.back.corrected(typed, word)   // coming back to it offers what was typed
    }

    /** A word on the strip was chosen while [typed] was being typed. */
    @JvmStatic fun picked(typed: String?, chosen: String?) {
        guarded("picked") {
            held = null
            // what was really typed, chosen where the keyboard had corrected it: the correction is undone, nothing is learnt from it
            com.eumeter.eukeyboard.typing.EuTyping.back.let { b -> if (chosen != null && b.typed(typed) == chosen) { b.settled(typed); return } }
            if (typed.isNullOrEmpty() || chosen.isNullOrEmpty() || secret() || EuWords.isKeeping()) return   // the +: a kept word is a word, no pair touches it
            // what was typed was pressed on the strip where the keyboard was about to correct it: one against that pair
            if (typed == chosen) { against(typed); return }
            if (MistakeStore.pair(typed, chosen) == null) return
            held = Held(typed, chosen, SystemClock.elapsedRealtime())
        }
    }

    /** [typed] was kept as it is where a pair of ours would have corrected it: counted against the pair, in the language being typed. */
    private fun against(typed: String) {
        val c = app ?: return
        val l = runCatching { lang(helium314.keyboard.latin.RichInputMethodManager.getInstance().currentSubtypeLocale) }.getOrNull() ?: return
        val key = l + "|" + typed.lowercase(Locale.ROOT)
        val o = offers[key]?.takeIf { it.correct && key in cleared } ?: return
        io.execute { guarded("against") { if (store(c).reverted(typed, o.meant, l)) look() } }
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
        // the pattern behind the pairs learns from every word typed, this one too, under the same gates
        guarded("habits") {
            val c = context?.applicationContext.takeIf { !secret() }
            val before = h?.takeIf { SystemClock.elapsedRealtime() - it.at <= WINDOW_MS && (it.expect == null || it.expect == word) }
            if (word.isNullOrEmpty() || locale == null) EuHabits.committed(null, "", null, false) { false }
            else EuHabits.committed(c, word, before?.typed, before?.expect != null) {
                isWord(word) == true || c != null && EuWords.store(c).let { w -> w.find(word, lang(locale))?.known == true }
            }
        }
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
                    if (r != MistakeStore.Counted.NOT_A_PAIR && r != MistakeStore.Counted.FULL) look()
                }
            }
        }
    }

    /** The keyboard made [typed] into [corrected], and the person took that back. */
    @JvmStatic fun reverted(context: Context?, typed: String?, corrected: String?) {
        held = null
        com.eumeter.eukeyboard.typing.EuTyping.back.settled(corrected)
        guarded("reverted") {
            val c = context?.applicationContext ?: return
            if (typed.isNullOrEmpty() || corrected.isNullOrEmpty() || secret()) return
            EuHabits.reverted(c, typed)
            if (MistakeStore.pair(typed, corrected) == null) return
            io.execute { guarded("revert") { if (store(c).reverted(typed, corrected)) look() } }
        }
    }

    /** Switched off or on again, from the page. [then] is told once it is written. */
    fun switch(context: Context, m: MistakeStore.Mistake, off: Boolean, then: (() -> Unit)? = null) {
        val c = context.applicationContext
        io.execute {
            guarded("switch") { store(c).switch(m, off); look() }
            then?.invoke()
        }
    }

    /**
     * "Always correct [typed] to [meant]", pressed on the strip, in the language being typed. The strip then says so,
     * with Undo ([said] is told once it is written).
     */
    fun always(context: Context?, typed: String, meant: String, said: () -> Unit) {
        val c = context?.applicationContext ?: return
        if (secret()) return
        val l = runCatching { lang(helium314.keyboard.latin.RichInputMethodManager.getInstance().currentSubtypeLocale) }.getOrNull() ?: return
        io.execute {
            guarded("always") {
                val m = store(c).always(typed, meant, l) ?: return@guarded
                look()
                EuUndo.did(EuUndo.Place.STRIP, EuUndo.Act({ it.getString(R.string.eu_always_note, m.typed, m.meant) }) {
                    io.execute { guarded("undo") { store(c).notAlways(m); look() } }
                })
                said()
            }
        }
    }

    /** What the page says of a pair: whether the keyboard makes the correction by itself as things stand. */
    fun makes(context: Context, m: MistakeStore.Mistake): Boolean = if (m.always) !m.off else
        store(context).learnt(m) && offers[m.lang + "|" + m.typed]?.let { it.correct && it.meant == m.meant } == true && (m.lang + "|" + m.typed) in cleared

    /** Every pair, for the page (off the main thread). */
    fun all(context: Context): List<MistakeStore.Mistake> = store(context).all()

    /** Forgotten, from the page, with Undo ([EuUndo]). [then] is told once it is written, and again if it is taken back. */
    fun forget(context: Context, m: MistakeStore.Mistake, then: (() -> Unit)? = null) {
        val c = context.applicationContext
        io.execute {
            guarded("forget") {
                val was = store(c).all().firstOrNull { it.uid == m.uid } ?: return@guarded
                store(c).forget(was); look()
                EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act({ it.getString(R.string.eu_words_forgot_note, it.getString(R.string.eu_mistakes_pair, m.typed, m.meant)) }) {
                    io.execute { guarded("undo") { store(c).back(was); look() }; then?.invoke() }
                })
            }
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
            EuHabits.afterRestore(c, oldFiles)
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
