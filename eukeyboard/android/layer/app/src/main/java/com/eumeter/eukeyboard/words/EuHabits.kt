// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.content.Context
import android.content.res.Configuration
import com.eumeter.common.SafeFile
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.getSecondaryLocales
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * THE KEYBOARD'S SIDE OF A HAND'S OWN KEY MISTAKES ([Habits] and [Lean] are the rules and what is counted).
 *
 * BEFORE HeliBoard's engine is asked about the word being typed ([touches], one line of Suggest.kt), each touch is moved
 * back by what this hand is off the middle of its keys. AFTER it has answered ([weigh], the line after), the candidates
 * that this hand's habits explain are given more weight and the list is put in order again; HeliBoard's own rules then
 * decide, as ever, whether the first is good enough to correct to, a little more strictly where touches were moved
 * ([Habits.Rule.stricter]). Neither is done for a word that is one ([isWord]: in a
 * dictionary in use, among the person's words, or in any other language switched on), so a habit never changes a real
 * word; and with nothing learnt both hand back the very thing they were given.
 *
 * WHAT IS LEARNT is told by [EuMistakes.committed] and nobody else: the one place where HeliBoard itself learns, not
 * reached for a password, an incognito field, a field without suggestions or one that asks not to be learnt from, and
 * given no context when personalised suggestions are off. A word swiped teaches nothing (its keys were not hit); nor does
 * a word finished from the strip. What the keyboard corrected is counted only when the next word comes and the
 * correction still stands. Until a word is committed its touches are in memory only, and one word at a time.
 *
 * THE FILES are `files/here/habits/<place>.csv`, one for each keyboard and way of holding the phone ([place]): counts of
 * letters against letters that a person can read. They are this phone's and this hand's: NOT carried by eusync (the family
 * door lets nothing under `here/` through), not in HeliBoard's backup, not in a saved copy.
 */
object EuHabits {
    private const val TAG = "EuHabits"
    const val KIND = "habits"
    /** Learnt words between two writings of the file, while the keyboard stays up. */
    private const val WRITE_AFTER = 20
    private const val MOST_PLACES = 24

    private val io by lazy { Executors.newSingleThreadExecutor { Thread(it, "euhabits").apply { priority = Thread.NORM_PRIORITY - 1 } } }
    @Volatile private var app: Context? = null

    /** What is known of one place, by the typing thread's side: never changed, replaced as a whole. */
    private class Now(val active: Map<Habits.Slip, Double>, val off: Pair<Double, Double>, val away: Double)
    @Volatile private var now: Map<String, Now> = emptyMap()
    @Volatile private var on = false

    // only on the io thread
    private val places = HashMap<String, Habits>()
    private val unwritten = HashMap<String, Int>()
    private var read = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("eu-habits", Context.MODE_PRIVATE)
    private fun dir(context: Context) = File(File(context.applicationContext.filesDir, "here"), KIND)
    private inline fun guarded(what: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.e(TAG, "$what failed: ${e.javaClass.simpleName}") }
    }

    /** The one switch: on to start, as the pairs are. Off: nothing is counted and nothing is weighed; what was counted stays until forgotten. */
    fun isOn(context: Context): Boolean = prefs(context).getBoolean("on", true)
    fun setOn(context: Context, v: Boolean) { prefs(context).edit().putBoolean("on", v).apply(); on = v }

    /** Called with the mistakes' own start, each time the keyboard shows: reads the files once, writes what is not yet written. */
    fun start(context: Context) {
        val c = context.applicationContext
        app = c; on = isOn(c)
        io.execute { guarded("start") { load(c); for (p in unwritten.keys.toList()) write(c, p) } }
    }

    private fun load(c: Context) {
        if (read) return
        for (f in dir(c).listFiles().orEmpty().filter { NAME.matches(it.name) && it.length() <= Habits.MOST_BYTES }.sortedBy { it.name }.take(MOST_PLACES))
            runCatching { places[f.name.removeSuffix(".csv")] = Habits.read(f.readText()) }
        read = true
        look()
    }
    private fun write(c: Context, place: String) {
        unwritten.remove(place)
        val h = places[place]; val f = File(dir(c), "$place.csv")
        if (h == null) f.delete() else { f.parentFile?.mkdirs(); SafeFile.writeText(f, h.text()) }
    }
    private fun look() { now = places.mapValues { (_, h) -> now(h) } }
    private fun now(h: Habits) = Now(h.active(), h.lean.off, h.lean.away)

    /** The keyboard and the way the phone is held: "qwerty-upright", "azerty-lying". A finger's habits belong to both. */
    private fun place(k: Keyboard): String? {
        if (!k.mId.element.isAlphabet) return null
        val s = Settings.getValues() ?: return null
        val held = when {
            s.mIsFloatingKeyboard -> "floating"
            k.mId.oneHandedModeEnabled -> "onehand"
            k.mId.isSplitLayout -> "split"
            s.mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE -> "lying"
            else -> "upright"
        }
        val layout = (k.mId.subtype.mainLayoutName ?: "qwerty").lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(40).ifEmpty { "own" }
        return "$layout-$held"
    }
    private val NAME = Regex("[a-z0-9_]{1,40}-(upright|lying|onehand|split|floating)\\.csv")

    /** The word being typed as the engine was last asked about it: its letters and where the finger came down. Memory only, one word. */
    private class Asked(val place: String, val typed: String, val across: FloatArray, val down: FloatArray)
    @Volatile private var asked: Asked? = null

    private fun secret(): Boolean = runCatching { Settings.getValues().mIncognitoModeEnabled }.getOrDefault(true)

    /** Asked by Suggest just before the engine is: the word being typed, its touches moved back by what this hand is off. */
    @JvmStatic fun touches(typed: ComposedData, keyboard: Keyboard, known: (String) -> Boolean): ComposedData {
        asked = null; away = 0.0
        if (!on || typed.mTypedWord.isEmpty()) return typed
        try {
            val place = place(keyboard) ?: return typed
            val w = typed.mTypedWord
            val n = w.length
            val plain = w.lowercase(Locale.ROOT)
            if (n > Habits.MOST_LENGTH || plain.length != n || typed.mInputPointers.pointerSize < n) return typed
            val xs = typed.mInputPointers.xCoordinates; val ys = typed.mInputPointers.yCoordinates
            val across = FloatArray(n) { Float.NaN }; val down = FloatArray(n) { Float.NaN }
            val learnt = now[place]
            // a word that is one is asked about exactly as it was typed
            val move = learnt != null && learnt.away > 0.0 && !isWord(w, keyboard, known)
            var moved: InputPointers? = null
            for (i in 0 until n) {
                val key = keyboard.getKey(plain[i].code) ?: keyboard.getKey(w[i].code) ?: continue
                if (xs[i] < 0 || ys[i] < 0 || key.width <= 0 || key.height <= 0) continue
                val step = maxOf(1, keyboard.mMostCommonKeyHeight)            // a row, with its gap
                val row = (key.hitBox.top / step).coerceIn(0, 2)
                val x = (xs[i] - key.x - key.width / 2f) / keyboard.mMostCommonKeyWidth
                val y = (ys[i] - key.hitBox.exactCenterY()) / step - ENGINE_DOWN[row]
                // exactly on the middle is no finger: HeliBoard puts a word gone back into there (getCoordinatesForCurrentKeyboard)
                if (xs[i] == key.x + key.width / 2 && ys[i] == key.y + key.height / 2) continue
                across[i] = x; down[i] = y
                if (!move || !plain[i].isLetter()) continue
                val o = learnt!!.off
                val p = moved ?: InputPointers(maxOf(n, typed.mInputPointers.pointerSize)).also { it.copy(typed.mInputPointers); moved = it }
                p.addPointerAt(i, (xs[i] - o.first * keyboard.mMostCommonKeyWidth).toInt().coerceIn(0, keyboard.mOccupiedWidth - 1),
                    (ys[i] - o.second * step).toInt().coerceIn(0, keyboard.mOccupiedHeight - 1), typed.mInputPointers.pointerIds[i], typed.mInputPointers.times[i])
            }
            if (!secret()) asked = Asked(place, w, across, down)
            if (moved != null) away = learnt!!.away
            return moved?.let { ComposedData(it, typed.mIsBatchMode, w) } ?: typed
        } catch (e: Throwable) {
            Log.e(TAG, "touches failed: ${e.javaClass.simpleName}")
            return typed
        }
    }
    /** How far the touches of the word last asked about were moved, in parts of a key; 0: they were not. */
    @Volatile private var away = 0.0

    /** Whether [typed] is a word: one [known] in the dictionaries in use or among the person's words, or of another language switched on. */
    private fun isWord(typed: String, keyboard: Keyboard, known: (String) -> Boolean) =
        known(typed) || known(typed.lowercase(Locale.ROOT)) || Elsewhere.mayHave(app, keyboard, typed)

    /** How far under the middle of a key HeliBoard's engine itself expects a finger, row by row (res/values/touch-position-correction.xml): that is no habit. */
    private val ENGINE_DOWN = floatArrayOf(-0.0005677f, 0.0381731f, 0.0880847f)

    /**
     * Asked by Suggest with the engine's answer for [typed], best first: in order again by this hand's habits, and the
     * first of them with the score HeliBoard is to decide by. The same list back when there is no habit, or [typed] is a word: [known] asks the
     * dictionaries in use, and is asked only when a habit would change something.
     */
    @JvmStatic fun weigh(list: ArrayList<SuggestedWordInfo>, typed: String, keyboard: Keyboard, known: (String) -> Boolean): ArrayList<SuggestedWordInfo> {
        if (!on || typed.length < 2 || list.isEmpty()) return list
        try {
            val moved = away
            val active = now[place(keyboard) ?: return list]?.active.orEmpty()
            fun more(s: SuggestedWordInfo, near: ((Char, Char) -> Boolean)?) = (RULE.weight * Habits.points(active, typed, s.mWord, near)).toLong()
            val add = if (active.isEmpty()) LongArray(0) else LongArray(list.size) { more(list[it], null) }
            val weighed = add.any { it != 0L } && !isWord(typed, keyboard, known)
            if (!weighed && moved == 0.0) return list
            // the order: by the engine's score and what the habits add; stable, what is equal stays as HeliBoard had it
            val out = if (!weighed) list else list.indices.sortedByDescending { list[it].mScore + add[it] }.mapTo(ArrayList(list.size)) { list[it] }
            // and the score HeliBoard decides by, of the first word that is not the typed one: see Habits.points and Rule.stricter
            val i = out.indexOfFirst { it.mWord != typed }
            val s = out.getOrNull(i) ?: return out
            if (s.isKindOf(SuggestedWordInfo.KIND_WHITELIST)) return out
            var score = s.mScore + if (weighed) more(s) { a, b -> neighbours(keyboard, a, b) } else 0L
            if (moved > 0.0) {
                val share = BinaryDictionaryUtils.calcNormalizedScore(typed, s.mWord, 1_000_000)      // what is left of a score for the letters changed
                if (share > 0f) score -= (RULE.stricter * moved / share * 1_000_000).toLong()
            }
            if (score != s.mScore.toLong()) out[i] = SuggestedWordInfo(s.mWord, s.mPrevWordsContext, minOf(SuggestedWordInfo.MAX_SCORE.toLong(), score).toInt(),
                s.mKindAndFlags, s.mSourceDict, s.mIndexOfTouchPointOfSecondWord, s.mAutoCommitFirstWordConfidence)
            return out
        } catch (e: Throwable) {
            Log.e(TAG, "weigh failed: ${e.javaClass.simpleName}")
            return list
        }
    }
    private val RULE = Habits.Rule()
    private fun neighbours(k: Keyboard, a: Char, b: Char): Boolean {
        val p = k.getKey(a.code)?.hitBox ?: return false; val q = k.getKey(b.code)?.hitBox ?: return false
        return kotlin.math.abs(p.exactCenterX() - q.exactCenterX()) <= 1.3 * k.mMostCommonKeyWidth && kotlin.math.abs(p.exactCenterY() - q.exactCenterY()) <= 1.3 * k.mMostCommonKeyHeight
    }

    // ── learning ──

    private class Made(val place: String, val typed: String, val word: String)
    /** What the keyboard is about to correct ([corrected]), and what it corrected last and nobody has taken back yet ([standing]). */
    @Volatile private var making: Pair<String, String>? = null
    @Volatile private var standing: Made? = null

    /** The keyboard itself makes [typed] into [word]. */
    fun corrected(typed: String, word: String) { making = typed to word }
    /** The person took back the keyboard's last correction: it taught nothing, and what was typed was meant. */
    fun reverted(context: Context, typed: String) {
        val s = standing ?: return
        standing = null
        if (s.typed == typed) learn(context, s.place, null) { it.learn(typed, typed) }
    }

    /**
     * [word] was committed where HeliBoard learns ([EuMistakes.committed]; [context] null: nothing is to be learnt).
     * [before]: what the person had typed and took back for it, [whole] when that was a finished word and not one left
     * in the middle. [known]: whether [word] is a word (asked only when there is a slip to learn).
     */
    fun committed(context: Context?, word: String, before: String?, whole: Boolean, known: () -> Boolean) {
        val a = asked; asked = null
        val m = making; making = null
        val s = standing; standing = null
        if (context == null || !on) return
        // the last correction stood, unless this word is what became of it: then what was hit there is what this was
        val redone = s != null && before == s.word
        if (s != null && !redone) learn(context, s.place, null) { it.learn(s.typed, s.word, Habits.HALF) }
        if (a == null) return                                       // swiped, or never asked about
        if (m != null) { if (m.first == a.typed) standing = Made(a.place, a.typed, word); return }
        val hit = if (redone) s!!.typed else before
        when {
            hit != null -> if (known()) learn(context, a.place, null) { it.learn(hit, word, 1.0, partial = !whole && !redone) }
            Habits.plain(a.typed) == Habits.plain(word) -> learn(context, a.place, a) { it.learn(word, word) }
        }
    }

    private fun learn(context: Context, place: String, touched: Asked?, what: (Habits) -> Boolean) {
        val c = context.applicationContext
        io.execute {
            guarded("learn") {
                load(c)
                val h = places[place] ?: if (places.size < MOST_PLACES) Habits().also { places[place] = it } else return@guarded
                if (!what(h)) return@guarded
                if (touched != null) for ((i, ch) in touched.typed.lowercase(Locale.ROOT).withIndex())
                    if (ch.isLetter() && !touched.across[i].isNaN()) h.lean.touched(touched.across[i].toDouble(), touched.down[i].toDouble())
                now = now + (place to now(h))
                val n = (unwritten[place] ?: 0) + 1
                unwritten[place] = n
                if (n >= WRITE_AFTER) write(c, place)
            }
        }
    }

    // ── the page ──

    /** One place as the page shows it. */
    data class Shown(val place: String, val habits: List<Habits.Said>, val across: Double, val down: Double, val letters: Int)
    /** Off the main thread's back: [then] is told on the io thread. */
    fun shown(context: Context, then: (List<Shown>) -> Unit) {
        val c = context.applicationContext
        io.execute {
            var out = emptyList<Shown>()
            guarded("shown") { load(c); out = places.map { (p, h) -> Shown(p, h.said(), h.lean.off.first, h.lean.off.second, h.meant().toInt()) }.filter { it.letters > 0 }.sortedByDescending { it.letters } }
            then(out)
        }
    }

    private fun change(context: Context, then: () -> Unit, what: (Context) -> Unit) {
        val c = context.applicationContext
        io.execute { guarded("change") { load(c); what(c); look() }; then() }
    }
    fun switch(context: Context, place: String, s: Habits.Slip, v: Boolean, then: () -> Unit) = change(context, then) { c -> places[place]?.switch(s, v); write(c, place) }

    /** Forgotten, with Undo ([EuUndo]). [said]: what the line at the foot of the page says. */
    fun forget(context: Context, place: String, s: Habits.Slip, said: String, then: () -> Unit) = change(context, then) { c ->
        val was = places[place]?.text() ?: return@change
        places[place]?.forget(s); write(c, place)
        undo(context, said, mapOf(place to was), then)
    }
    /** Everything counted, on every keyboard and way of holding, and the files with it; with Undo. */
    fun forgetAll(context: Context, then: () -> Unit) = change(context, then) { c ->
        val was = places.mapValues { it.value.text() }
        places.clear(); unwritten.clear(); standing = null
        dir(c).listFiles().orEmpty().forEach { it.delete() }
        undo(context, c.getString(R.string.eu_habits_forgot_all), was, then)
    }
    private fun undo(context: Context, said: String, was: Map<String, String>, then: () -> Unit) =
        EuUndo.did(EuUndo.Place.PAGE, EuUndo.Act({ it.getString(R.string.eu_words_forgot_note, said) }) {
            change(context, then) { c -> for ((p, t) in was) { places[p] = Habits.read(t); write(c, p) } }
        })

    /** Where the files are, as the page names it. */
    const val WHERE = "files/here/$KIND/"

    /** HeliBoard's own Restore replaced the files folder; these counts are in no backup, so what stood here is put back. */
    fun afterRestore(context: Context, oldFiles: File?) {
        guarded("restore") {
            val old = File(File(oldFiles ?: return, "here"), KIND)
            for (f in old.listFiles().orEmpty()) if (NAME.matches(f.name) && f.length() <= Habits.MOST_BYTES) { val to = File(dir(context), f.name); to.parentFile?.mkdirs(); SafeFile.writeText(to, f.readText()) }
        }
        io.execute { places.clear(); read = false; guarded("read again") { load(context.applicationContext) } }
    }

    /**
     * The words of the languages that are switched on but not in the keyboard being shown (a French keyboard beside an
     * English one): a word of one of them is a real word too, and no habit changes it. As numbers made from the words, sorted:
     * a few megabytes at the most, made in the background the first time a habit asks. Until they are there, and when they
     * cannot be made, the answer is "it may be one": then nothing is weighed.
     */
    private object Elsewhere {
        private class Lists(val of: List<Locale>, val words: IntArray)
        @Volatile private var lists: Lists? = null
        @Volatile private var making: List<Locale>? = null

        fun mayHave(context: Context?, keyboard: Keyboard, word: String): Boolean {
            val c = context ?: return true
            val here = listOf(keyboard.mId.locale) + runCatching { getSecondaryLocales(keyboard.mId.subtype.rawSubtype.extraValue) }.getOrDefault(emptyList())
            // Japanese is not typed in these letters by a word list: Mozc has its own
            val others = (EuMistakes.languagesNow ?: return true).filter { it !in here && it.language != "ja" }
            if (others.isEmpty()) return false
            val l = lists
            if (l != null && l.of == others) return l.words.binarySearch(word.lowercase(Locale.ROOT).hashCode()) >= 0
            if (making != others) {
                making = others
                com.eumeter.eukeyboard.swipe.EuSwipe.wordNumbers(c, others) { n -> if (n != null) lists = Lists(others, n) else making = null }
            }
            return true
        }
    }
}
