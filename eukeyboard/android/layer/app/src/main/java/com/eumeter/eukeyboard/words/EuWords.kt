// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import android.util.Log
import com.eumeter.eukeyboard.swipe.EuSwipe
import helium314.keyboard.latin.R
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
 *  - the bin on the strip, or Forget on the page ([forget]): gone, and not relearnt from another device's file;
 *  - each of those can be taken back where it was pressed ([press], [EuUndo]).
 * A word that is known (kept or learnt) is given to the typing engine through a dictionary inside the app
 * ([EuWordsDictionary]) and to the swipe engine: offered and never corrected away from the next key on. The plain
 * files stay the record; both engines' copies are made from them. Nothing is written to Android's shared user
 * dictionary, which other keyboards on the phone can read.
 *
 * Nothing is counted for a password field, an incognito field or a field that asks not to be learnt from: [used]
 * is called from where HeliBoard itself learns, which is not reached then, and [undone] and the strip's button
 * check the same flag themselves (apply.py, [EuStrip]). With personalised suggestions off nothing is counted
 * either; Keep, a deliberate press, still works.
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
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)
    /** The words the strip should not offer to keep (they are kept or learnt already). Read on the main thread. */
    @Volatile private var knownNow: Set<String> = emptySet()
    @Volatile private var forgottenNow: Set<String> = emptySet()
    /** The words the person kept by their own press: never corrected, whatever a rule says. */
    @Volatile private var keptNow: Set<String> = emptySet()
    /** Words seen before and not yet learnt: for these the strip's + is amber (it is news: "you typed this before"). */
    @Volatile private var seenNow: Set<String> = emptySet()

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
        if (!started.compareAndSet(false, true)) return
        io.execute { guarded("start") { store(c); changed() }; if (store == null) started.set(false) }
    }

    private fun look() {
        val all = store?.all().orEmpty()
        knownNow = all.filter { it.known }.mapTo(HashSet()) { it.word }
        keptNow = all.filter { it.how == WordStore.How.KEPT }.mapTo(HashSet()) { it.word }
        forgottenNow = all.filter { it.how == WordStore.How.FORGOTTEN }.mapTo(HashSet()) { it.word }
        seenNow = all.filter { it.how == WordStore.How.CANDIDATE }.mapTo(HashSet()) { it.word }
    }

    /** The words stand differently: both engines are told. */
    private fun changed() { look(); EuWordsDictionary.changed(); EuSwipe.wordsChanged() }

    /**
     * Set by the typing engine (apply.py): takes a word out of its own learnt history; and its block list (a
     * dictionary's word binned from the strip): is it on it, take it off, put it back.
     */
    class Engine(val forget: (String) -> Unit, val blocked: (String) -> Boolean, val unblock: (String) -> Unit, val block: (String) -> Unit,
                 /** For a word of the typing history: how it is given back to it; null: it is not there. */
                 val history: (String) -> (() -> Unit)?)
    /** Held weakly: a typing engine (the keyboard's, a spell checker's) that goes away is not kept alive from here. */
    private val engines = java.util.concurrent.CopyOnWriteArrayList<java.lang.ref.WeakReference<Engine>>()
    @JvmStatic fun engine(e: Engine) { engines.removeAll { it.get() == null }; engines.add(java.lang.ref.WeakReference(e)) }
    private fun engineForget(word: String) = engines.forEach { r -> runCatching { r.get()?.forget?.invoke(word) } }
    private fun engineUnblock(word: String) = engines.forEach { r -> runCatching { r.get()?.unblock?.invoke(word) } }
    private fun engineBlock(word: String) = engines.forEach { r -> runCatching { r.get()?.block?.invoke(word) } }
    private fun engineBlocked(word: String) = engines.any { r -> runCatching { r.get()?.blocked?.invoke(word) }.getOrNull() == true }
    private fun engineHistory(word: String): (() -> Unit)? = engines.mapNotNull { r -> runCatching { r.get()?.history?.invoke(word) }.getOrNull() }
        .takeIf { it.isNotEmpty() }?.let { l -> { l.forEach { runCatching { it() } } } }

    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$what failed", e) }
    }

    /** Whether the strip should offer to keep [word]: a word nobody knows yet. */
    @JvmStatic fun canKeep(word: String?): Boolean {
        val w = WordStore.clean(word) ?: return false
        return w.length > 1 && w !in knownNow
    }

    @JvmStatic fun isForgotten(word: String?): Boolean = word != null && word in forgottenNow
    @JvmStatic fun isKept(word: String?): Boolean = word != null && word in keptNow
    @JvmStatic fun seenBefore(word: String?): Boolean = word != null && word in seenNow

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
                if (s.used(word2, l, false) == WordStore.Seen.NOW_LEARNED) changed() else look()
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
                if (was && s.find(w, l)?.known != true) changed() else look()
            }
        }
    }

    /** Kept for good, now, from the page. [then] is told once it is written, and again if it is taken back. */
    fun keep(context: Context, word: String?, then: (() -> Unit)? = null) = press(context, word, true, EuUndo.Place.PAGE, then)

    /** Forgotten, from the page: not offered, not learnt again from another device's file. */
    fun forget(context: Context, word: String, then: (() -> Unit)? = null) = press(context, word, false, EuUndo.Place.PAGE, then)

    /** True while the strip's + puts its word in the text ([keepFromStrip]). */
    @Volatile private var keeping = false
    @JvmStatic fun isKeeping(): Boolean = keeping

    /**
     * The strip's +: kept for good, and [commit] puts the word in the text as typed. That typing is not learnt from
     * a second time (HeliBoard's history, the count of typings, the mistakes: [isKeeping]): the keeping counts it,
     * and so there is one thing to take back, and nothing left behind when it is.
     */
    fun keepFromStrip(context: Context?, word: String?, commit: () -> Unit) {
        keeping = true
        try { press(context, word, true, EuUndo.Place.STRIP); commit() } finally { keeping = false }
    }

    /**
     * The strip's bin: forgotten. [heliboard] is HeliBoard's own forgetting (its history, its block list); what it
     * does is noted around it ([ForgetBack]), so that Undo puts back exactly that.
     */
    @JvmStatic fun forgetFromStrip(context: Context?, word: String?, heliboard: Runnable) {
        val back = word?.trim()?.takeIf { it.isNotEmpty() }?.let { w -> runCatching { ForgetBack(w, ::engineBlocked, ::engineUnblock, ::engineHistory) }.getOrNull() }
        heliboard.run()
        val next = if (context != null && word != null) EuNext.binned(context, word.trim()) else null   // no next word any more either
        press(context, word, false, EuUndo.Place.STRIP, engineBack = if (back == null && next == null) null else ({
            if (back != null) back.undo() else word?.let { engineUnblock(it.trim()) }
            next?.invoke()
        }))
    }

    /**
     * One press that keeps ([keep]) or forgets a word, and how it is taken back ([EuUndo]): the files say again what
     * they said before ([WordStore.back]), and a word that was on the engine's block list is on it again.
     */
    private fun press(context: Context?, word: String?, keep: Boolean, place: EuUndo.Place, then: (() -> Unit)? = null, engineBack: (() -> Unit)? = null) {
        val c = context?.applicationContext ?: return
        val shown = word?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val w = WordStore.clean(shown)
        if (keep && w == null) return
        val known = knownNow; val forgotten = forgottenNow
        if (w != null) knownNow = if (keep) knownNow + w else knownNow - w        // the strip follows at once
        if (keep && w != null) forgottenNow = forgottenNow - w
        val blocked = keep && engineBlocked(shown)
        if (blocked) engineUnblock(shown)
        var before: WordStore.Before? = null                                      // written and read on the io thread only
        EuUndo.did(place, EuUndo.Act({ it.getString(if (keep) R.string.eu_words_kept_toast else R.string.eu_words_forgot_note, shown) }) {
            if (blocked) engineBlock(shown) else if (!keep) { if (engineBack != null) engineBack() else engineUnblock(shown) }
            if (w != null) {
                knownNow = if (w in known) knownNow + w else knownNow - w
                if (w in forgotten) forgottenNow = forgottenNow + w
            }
            io.execute {
                guarded("undo") { before?.let { store(c).back(it); changed() } }
                then?.invoke()
            }
        })
        io.execute {
            guarded(if (keep) "keep" else "forget") {
                val s = store(c)
                val b = w?.let { s.before(it) } ?: return@guarded
                // forgetting: only a word of the person's own gets a line, a dictionary's word is the engine's affair
                if (!keep && b.lines.isEmpty()) return@guarded
                before = b
                if (keep) s.keep(w, typed = place == EuUndo.Place.STRIP) else s.forget(w)
                changed()
            }
            then?.invoke()
        }
    }

    /**
     * Other devices' files arrived (eusync wrote into the folder, or a copy was brought in): what now stands is
     * given to the engines, and a word that now stands forgotten is taken out of the typing engine's own history.
     */
    @JvmStatic fun reconcile(context: Context?) {
        val c = context?.applicationContext ?: return
        io.execute {
            guarded("reconcile") {
                val s = store(c)
                val before = forgottenNow
                s.refresh()
                changed()
                (forgottenNow - before).take(200).forEach { w -> engineForget(w) }
            }
        }
    }

    /**
     * HeliBoard's own Restore has just replaced the files folder with what its backup held ([oldFiles] is the folder
     * as it was, about to be deleted). Words are never lost that way: what stood here is folded into what came back,
     * line by line, the newer of two lines for one word standing (the files' own rule).
     */
    @JvmStatic fun afterRestore(context: Context?, oldFiles: File?) {
        val c = context?.applicationContext ?: return
        guarded("restore") {
            val old = File(File(oldFiles ?: return, "carry"), WordStore.KIND)
            val dir = File(carryRoot(c), WordStore.KIND).apply { mkdirs() }
            for (f in old.listFiles().orEmpty()) {
                if (!EuKeyboardFamilyProvider.ours("${WordStore.KIND}/${f.name}") || f.length() > WordStore.MAX_FILE_BYTES) continue
                val to = File(dir, f.name)
                val both = (if (to.isFile && to.length() <= WordStore.MAX_FILE_BYTES) to.readText() + "\n" else "") + f.readText()
                com.eumeter.common.SafeFile.writeText(to, com.eumeter.common.CarryJournal.compact(both))
            }
        }
        EuMistakes.afterRestore(c, oldFiles)   // the pairs are not in HeliBoard's backup at all: what stood here is put back
        reconcile(c)
    }

    /** Every device's file as one text, for "Save a copy": lines exactly as they stand on disk. */
    fun copyOut(context: Context): String {
        val dir = File(carryRoot(context), WordStore.KIND)
        return dir.listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && it.length() <= WordStore.MAX_FILE_BYTES }.sortedBy { it.name }
            .joinToString("") { f -> runCatching { com.eumeter.common.CarryJournal.compact(f.readText()) }.getOrDefault("").let { if (it.isEmpty() || it.endsWith("\n")) it else it + "\n" } }
    }

    /**
     * "Bring in a copy": [text] is what [copyOut] wrote, on this or another device. Each device's lines go to that
     * device's file here (never to this device's own: its lines are already here or newer), under the same checks
     * as a carried file. Returns how many lines were taken, or -1 when the text is not a copy of words at all.
     * [undo] is given the way back: each file it wrote is again what it was, unless something else (eusync) has
     * written to it since, which is then left as it is.
     */
    fun copyIn(context: Context, text: String, undo: ((() -> Unit) -> Unit)? = null): Int {
        if (text.length > WordStore.MAX_FILES * WordStore.MAX_FILE_BYTES) return -1
        val lines = com.eumeter.common.CarryJournal.parse(text).filter { l ->
            // only lines the store would believe are taken (a line dated ahead of this phone's clock is not: WordStore.fold),
            // so "brought in" is never said of a file that changes nothing
            EuKeyboardFamilyProvider.ours("${WordStore.KIND}/${l.by}.jsonl") && (l.gone || l.data?.has("how") == true) &&
                l.at <= System.currentTimeMillis() + WordStore.AHEAD_MS
        }
        if (lines.isEmpty()) return -1
        val mine = device(context)
        val dir = File(carryRoot(context), WordStore.KIND).apply { mkdirs() }
        var taken = 0
        val were = ArrayList<Triple<File, String?, String>>()      // a file, what it held (null: it was not there), what it holds now
        for ((by, theirs) in lines.groupBy { it.by }) {
            // this device's own lines in a copy are an older self: they come in beside, under a name that is still this device's
            val f = File(dir, if (by == mine) "$by.conflict-copy.jsonl" else "$by.jsonl")
            if (!f.exists() && dir.listFiles().orEmpty().size >= WordStore.MAX_FILES) continue
            val merged = com.eumeter.common.CarryJournal.compact((if (f.isFile) f.readText() + "\n" else "") + theirs.joinToString("") { it.text() + "\n" })
            if (merged.length > WordStore.MAX_FILE_BYTES) continue
            were += Triple(f, if (f.isFile) f.readText() else null, merged)
            com.eumeter.common.SafeFile.writeText(f, merged); taken += theirs.size
        }
        undo?.invoke {
            io.execute {
                guarded("undo copy") {
                    for ((f, was, now) in were) if (f.isFile && f.readText() == now) { if (was == null) f.delete() else com.eumeter.common.SafeFile.writeText(f, was) }
                }
            }
            reconcile(context)
        }
        reconcile(context)
        return taken
    }

    /** Words brought in from Gboard taken back ([GboardImport.undo]); [then] is told what that did, null when it could not be written. */
    fun undoImport(context: Context, applied: GboardImport.Applied, then: (GboardImport.Undone?) -> Unit) {
        val c = context.applicationContext
        io.execute {
            val u = runCatching { GboardImport.undo(applied, store(c)) }.getOrNull()
            guarded("undo import") { changed() }
            then(u)
        }
    }

    /** Every word, for the page (off the main thread). */
    fun all(context: Context): List<WordStore.Word> = store(context).all()

}
