// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.swipe

import android.content.Context
import android.os.Build
import android.os.UserManager
import com.android.inputmethod.latin.BinaryDictionary
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.App
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.common.LocaleUtils
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.DictionaryFactory
import helium314.keyboard.latin.utils.DictionaryInfoUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.SuggestionResults
import helium314.keyboard.latin.utils.getSecondaryLocales
import helium314.keyboard.latin.utils.locale
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Swipe typing in eukeyboard (docs/EUKEYBOARD.md §6): a finished or passing swipe goes to the open engine in
 * libeuswipe.so, never to a closed library. HeliBoard's own code asks here first for every swipe
 * (DictionaryFacilitatorImpl.getSuggestionResults, laid by apply.py).
 *
 * What the engine is given: the letter keys of the keyboard on screen, as rectangles; the words of the main
 * dictionaries of every language typed on this keyboard (so English and French swipe together when both are on one
 * layout); the person's own kept and learnt words ([personal]); and, for the languages it was trained on, the model.
 * Without the model, or for any other language, it matches by the shape of the path.
 *
 * Reading a main dictionary word by word takes seconds, so each language's list is kept in a file the system does
 * not back up, and read again only when a dictionary is another one. The first swipe after a fresh
 * install can therefore find the engine still being made: it then gives nothing, and the next ones work.
 */
object EuSwipe {
    private const val TAG = "EuSwipe"
    private const val MODEL_ASSET = "euswipe/swipe-model.bin"
    /** The languages the model was trained on (its card, docs/models/swipe-typing in OpenSwipe). */
    private val TRAINED = setOf("en", "fr", "de", "es")

    @JvmStatic fun available(): Boolean = EuSwipeJni.loaded

    /** The person's own words, "word" to a 0..255 weight, asked at every build of the engine (set by the words store). */
    @Volatile @JvmStatic var personal: ((List<Locale>) -> List<Pair<String, Int>>)? = null

    /** The letter keys on screen and the rectangle around them: the engine counts 0..1 across that rectangle. */
    private class Board(keyboard: Keyboard) {
        val keys = keyboard.sortedKeys.filter { it.code > 0 && Character.isLetter(it.code) }
        val left = keys.minOfOrNull { it.x } ?: 0
        val top = keys.minOfOrNull { it.y } ?: 0
        val width = (keys.maxOfOrNull { it.x + it.width } ?: 0) - left
        val height = (keys.maxOfOrNull { it.y + it.height } ?: 0) - top
        val ok = keys.size >= 10 && width > 0 && height > 0
        val labels = IntArray(keys.size) { Character.toLowerCase(keys[it].code) }
        val boxes = FloatArray(keys.size * 4) {
            val key = keys[it / 4]
            when (it % 4) {
                0 -> (key.x + key.width / 2f - left) / width
                1 -> (key.y + key.height / 2f - top) / height
                2 -> key.width / 2f / width
                else -> key.height / 2f / height
            }
        }
        val locales: List<Locale> = (listOf(keyboard.mId.locale) + com.eumeter.eukeyboard.fit.EuBase.also(keyboard.mId.locale) +
            runCatching { getSecondaryLocales(keyboard.mId.subtype.rawSubtype.extraValue) }.getOrDefault(emptyList())).distinct()
        val id = "$locales ${labels.contentToString()} ${boxes.contentToString()}"
    }

    private class Engine(val id: String, val handle: Long, val withModel: Boolean, val words: Int)

    private val lock = Any()
    private var engine: Engine? = null          // guarded by lock
    private var wanted: String? = null          // guarded by lock: the keyboard last asked for
    private var making: String? = null          // guarded by lock
    private var failed: String? = null          // guarded by lock: not tried again on every swipe
    private var dirty = false                   // guarded by lock: the words changed while an engine was being made
    // at the ordinary priority: below it Android gives a thread the slow cores only, and somebody waits for this
    private val maker by lazy { Executors.newSingleThreadExecutor { Thread(it, "euswipe-make").apply { priority = Thread.NORM_PRIORITY } } }

    /** What the settings page says of the engine: null when none is made yet. */
    @JvmStatic fun state(): String? = synchronized(lock) {
        engine?.let { "${it.words} words, " + if (it.withModel) "with the model" else "by shape alone" }
    }
    @JvmStatic fun hasModel(context: Context): Boolean =
        runCatching { context.assets.open(MODEL_ASSET).use { true } }.getOrDefault(false)

    /** Makes the engine for this keyboard in the background, unless it is made or being made. Cheap to call often. */
    @JvmStatic fun prepare(context: Context?, keyboard: Keyboard?) {
        if (!available() || context == null || keyboard == null) return
        val board = Board(keyboard)
        if (!board.ok) return
        start(context.applicationContext, board, false)
        ahead(context.applicationContext, board)
    }

    /** The person kept, learnt or forgot a word: the engine is made again with the words as they now stand. */
    @JvmStatic fun wordsChanged(context: Context?, keyboard: Keyboard?) {
        if (!available() || context == null || keyboard == null) return
        val board = Board(keyboard)
        if (board.ok) start(context.applicationContext, board, true)
    }

    /** The same, for whoever does not hold the keyboard (the words store): the keyboard last shown is made again. */
    @JvmStatic fun wordsChanged() {
        val (context, board) = synchronized(lock) { last } ?: return
        start(context, board, true)
    }
    private var last: Pair<Context, Board>? = null   // guarded by lock: the application's context, never a view's

    private fun start(context: Context, board: Board, again: Boolean) {
        synchronized(lock) {
            last = context to board
            wanted = board.id
            // a change of words while this very board is being made: it is made once more when that ends
            if (making == board.id) { if (again) dirty = true; return }
            if (!again && (engine?.id == board.id || failed == board.id)) return
            making = board.id
        }
        maker.execute {
            try {
                make(context, board)
            } catch (e: Throwable) {
                Log.e(TAG, "the swipe engine could not be made", e)
                synchronized(lock) { failed = board.id }
            } finally {
                val more = synchronized(lock) { if (making == board.id) making = null; dirty.also { dirty = false } }
                if (more) start(context, board, true)
            }
        }
    }

    /** The lists of the other languages switched on, read before they are first wanted: the first swipe in French finds its words there. */
    private fun ahead(context: Context, board: Board) {
        for (locale in SubtypeSettings.getEnabledSubtypes(true).map { it.locale() }.distinct()) {
            if (locale in board.locales || locale.language == "ja" || !listed.add(locale)) continue
            maker.execute { runCatching { mainWords(context, locale) }.onFailure { Log.e(TAG, "the words of $locale could not be read", it) } }
        }
    }
    private val listed = java.util.concurrent.ConcurrentHashMap.newKeySet<Locale>()   // once in the life of the app

    private fun make(context: Context, board: Board) {
        val unlocked = Build.VERSION.SDK_INT < Build.VERSION_CODES.N ||
            (context.getSystemService(Context.USER_SERVICE) as? UserManager)?.isUserUnlocked == true
        val words = ByteArrayOutputStream()
        var count = 0
        for (locale in board.locales) {
            val list = EuSwipeOrder.mostUsed(mainWords(context, locale))   // the engine gets the words people use
            words.write(list); count += list.count { it == '\n'.code.toByte() }
        }
        // the person's own words are few, asked every time, and never copied into the kept lists
        if (unlocked) personal?.invoke(board.locales)?.forEach { (word, weight) ->
            if (word.isNotBlank() && '\t' !in word && '\n' !in word) {
                words.write("$word\t${weight.coerceIn(1, 255)}\n".toByteArray()); count++
            }
        }
        if (count == 0) { synchronized(lock) { failed = board.id }; return }
        val model = if (board.locales.first().language in TRAINED) modelFile(context)?.absolutePath.orEmpty() else ""
        val out = IntArray(1)
        val started = System.currentTimeMillis()
        val handle = EuSwipeJni.nativeCreate(model.toByteArray(), board.labels, board.boxes, words.toByteArray(), out)
        Log.i(TAG, "engine for ${board.locales}: $count words, model ${out[0] == 1}, ${System.currentTimeMillis() - started} ms, ok ${handle != 0L}")
        synchronized(lock) {
            if (handle == 0L) { failed = board.id; return }
            if (wanted != board.id) { EuSwipeJni.nativeDestroy(handle); return }   // another keyboard meanwhile
            val old = engine
            engine = Engine(board.id, handle, out[0] == 1, count)
            failed = null
            old?.let { EuSwipeJni.nativeDestroy(it.handle) }   // under the lock: no swipe is inside it
        }
    }

    /** The model, copied out of the APK once per installed build (the engine reads a file). Null when this build has none. */
    private fun modelFile(context: Context): File? {
        val out = File(context.noBackupFilesDir, "euswipe-model.bin")
        return try {
            val updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            if (!out.isFile || out.lastModified() < updated) {
                val part = File(out.parentFile, out.name + ".part")
                context.assets.open(MODEL_ASSET).use { src -> part.outputStream().use { src.copyTo(it) } }
                if (!part.renameTo(out)) { part.delete(); return null }
            }
            out
        } catch (e: java.io.IOException) {
            null   // no model in this build: shape matching
        }
    }

    /**
     * Which of [forms] (in small letters) are words of the main dictionaries of one of [locales], told to [then] on
     * the maker's thread: the one thread that reads those lists, so nothing is read twice at once. For whoever must
     * know that a form is a real word in a language the keyboard is not showing (the mistakes, before the keyboard
     * corrects one by itself). Null to [then] when it could not be found out.
     */
    @JvmStatic fun wordsAmong(context: Context, locales: List<Locale>, forms: Set<String>, then: (Set<String>?) -> Unit) {
        maker.execute {
            val found = try {
                val out = HashSet<String>()
                if (forms.isNotEmpty()) for (locale in locales.distinct()) {
                    for (line in String(mainWords(context, locale)).lineSequence()) {
                        val w = line.substringBefore('\t')
                        if (w.isEmpty()) continue
                        if (w in forms) out += w else w.lowercase(locale).let { if (it in forms) out += it }
                    }
                }
                out
            } catch (e: Throwable) {
                Log.e(TAG, "the words could not be looked through: ${e.javaClass.simpleName}")
                null
            }
            then(found)
        }
    }

    /**
     * The words of the main dictionaries of [locales] as sorted numbers (the hash of each in small letters), told to
     * [then] on the maker's thread: for whoever asks of every word typed whether it is a word somewhere (EuHabits), and
     * must not hold the lists themselves. Null when they could not be read.
     */
    @JvmStatic fun wordNumbers(context: Context, locales: List<Locale>, then: (IntArray?) -> Unit) {
        maker.execute {
            then(try {
                var out = IntArray(1 shl 16); var n = 0
                for (locale in locales.distinct()) for (line in String(mainWords(context, locale)).lineSequence()) {
                    val end = line.indexOf('\t').let { if (it < 0) line.length else it }
                    if (end == 0) continue
                    if (n == out.size) out = out.copyOf(2 * n)
                    out[n++] = line.substring(0, end).lowercase(Locale.ROOT).hashCode()
                }
                out.copyOf(n).also { it.sort() }.takeIf { n > 0 }
            } catch (e: Throwable) {
                Log.e(TAG, "the words could not be read: ${e.javaClass.simpleName}")
                null
            })
        }
    }

    /** "word<TAB>frequency" lines of the main dictionaries of [locale], from the kept list when it is still true. */
    private fun mainWords(context: Context, locale: Locale): ByteArray {
        // HeliBoard copies a bundled dictionary out of the APK to files/dicts/<locale>/main.dict the first time it
        // is wanted, writing straight into that file. This thread used to ask for the same copy at the same moment:
        // one of the two then read a file the other was still writing, the process died in HeliBoard's reader, the
        // file stayed cut short, and every later start died on it (seen on the emulator, 2026-12-23, a new
        // install). So: that file is HeliBoard's alone to write. What is still in the APK is read from a copy of
        // our own, and a main.dict that is the bundled one cut short is not read (and removed once it is plainly
        // not being written any more, so that HeliBoard copies it out again).
        val (extracted, inApk) = DictionaryFactory.getAvailableDictsForLocale(locale, context, false)
        val bundled = bundled(context, locale)
        val own = File(context.noBackupFilesDir, "euswipe-dict-${locale.toLanguageTag()}.dict")
        val files = mutableListOf<File>()
        var ownWanted = inApk.any { it.substringBefore("_") == Dictionary.TYPE_MAIN }
        for (file in extracted) {
            if (file.name == Dictionary.TYPE_MAIN + ".dict" && bundled != null && cutShort(context, file, bundled)) {
                if (System.currentTimeMillis() - file.lastModified() > STALE_MS) runCatching { file.delete() }
                ownWanted = true
            } else files.add(file)
        }
        // The kept list is named after the dictionaries it was read from, not after their dates: an update of the app
        // brings the same dictionary again, and reading French word by word once more left it without swipe typing
        // for a good while after every update (Jim, 2026-12-28).
        val stamps = files.mapNotNull { f -> runCatching { f.inputStream().use(::stamp) }.getOrNull() } +
            listOfNotNull(if (ownWanted && bundled != null) runCatching { asset(context, bundled).use(::stamp) }.getOrNull() else null)
        val before = "euswipe-words-${locale.toLanguageTag()}"
        val cache = File(context.noBackupFilesDir, "$before-%08x.tsv".format(stamps.sorted().hashCode()))
        if (cache.isFile) return cache.readBytes()
        if (ownWanted && bundled != null && copyOut(context, bundled, own)) files.add(own)
        val started = System.currentTimeMillis()
        val out = ByteArrayOutputStream()
        for (file in files) {
            val header = DictionaryInfoUtils.getDictionaryFileHeaderOrNull(file) ?: continue
            if (header.mIdString.split(":").first() != Dictionary.TYPE_MAIN) continue
            val dict = BinaryDictionary(file.absolutePath, 0, file.length(), false, locale, Dictionary.TYPE_MAIN, false)
            try {
                if (!dict.isValidDictionary) continue
                var token = 0
                do {
                    val next = dict.getNextWordProperty(token)
                    token = next.mNextToken
                    val p = next.mWordProperty ?: continue
                    val f = p.mProbabilityInfo?.mProbability ?: 0
                    // 0 marks what a dictionary must not offer (the offensive words among them); not-a-word entries are shortcuts
                    if (f <= 0 || p.mIsNotAWord || p.mIsPossiblyOffensive || p.mWord.isNullOrEmpty() || '\t' in p.mWord || '\n' in p.mWord) continue
                    out.write("${p.mWord}\t$f\n".toByteArray())
                } while (token != 0)
            } finally {
                dict.close()
            }
        }
        own.delete()
        val bytes = out.toByteArray()
        Log.i(TAG, "read the words of $locale: ${bytes.size / 1024} KB in ${System.currentTimeMillis() - started} ms")
        if (bytes.isNotEmpty()) runCatching {
            val part = File(cache.parentFile, cache.name + ".part")
            part.writeBytes(bytes)
            if (!part.renameTo(cache)) part.delete()
            val old = Regex(Regex.escape(before) + "(-[0-9a-f]{8})?\\.tsv")
            cache.parentFile?.listFiles().orEmpty().forEach { if (it != cache && old.matches(it.name)) it.delete() }
        }
        return bytes
    }

    /** What tells one dictionary file from another: its first part, where its name and date stand, and its length. */
    private fun stamp(input: java.io.InputStream): String {
        val head = ByteArray(4096)
        var had = 0
        while (had < head.size) { val n = input.read(head, had, head.size - had); if (n < 0) break; had += n }
        var whole = had.toLong()
        val rest = ByteArray(64 * 1024)
        while (true) { val n = input.read(rest); if (n < 0) break; whole += n }
        return "$whole ${head.contentHashCode()}"
    }

    private const val STALE_MS = 60_000L

    /** The bundled main dictionary for [locale], by its name in the APK. */
    private fun bundled(context: Context, locale: Locale): String? = runCatching {
        val mains = DictionaryInfoUtils.getAssetsDictionaryList(context)
            ?.filter { it.substringBefore("_") == Dictionary.TYPE_MAIN }.orEmpty()
        LocaleUtils.getBestMatch(locale, mains) { DictionaryInfoUtils.extractLocaleFromAssetsDictionaryFile(it) }
    }.getOrNull()

    private fun asset(context: Context, name: String) =
        context.assets.open(DictionaryInfoUtils.ASSETS_DICTIONARY_FOLDER + File.separator + name)

    /** Whether [file] is the bundled dictionary [name] cut short: the same beginning, and shorter. */
    private fun cutShort(context: Context, file: File, name: String): Boolean = runCatching {
        val head = ByteArray(4096)
        var whole = 0L
        var had = 0
        asset(context, name).use { input ->
            while (had < head.size) { val n = input.read(head, had, head.size - had); if (n < 0) break; had += n }
            whole = had.toLong()
            val skip = ByteArray(64 * 1024)
            while (true) { val n = input.read(skip); if (n < 0) break; whole += n }
        }
        val length = file.length()
        if (length >= whole) return@runCatching false
        val mine = ByteArray(minOf(had.toLong(), length).toInt())
        file.inputStream().use { input ->
            var at = 0
            while (at < mine.size) { val n = input.read(mine, at, mine.size - at); if (n < 0) break; at += n }
        }
        mine.indices.all { mine[it] == head[it] }
    }.getOrDefault(false)

    /** A copy of the bundled dictionary [name] of our own, whole or not there at all. */
    private fun copyOut(context: Context, name: String, to: File): Boolean = runCatching {
        val part = File(to.parentFile, to.name + ".part")
        asset(context, name).use { input -> part.outputStream().use { input.copyTo(it) } }
        if (!part.renameTo(to)) { part.delete(); false } else true
    }.getOrDefault(false)

    /**
     * The words for a swipe, best first, as HeliBoard's suggestion code expects them. Null when there is no engine
     * for this keyboard yet (it is then being made); an empty answer when the engine found nothing.
     */
    @JvmStatic fun results(
        composed: ComposedData, ngram: NgramContext, keyboard: Keyboard, source: Dictionary?, blocked: (String) -> Boolean,
        likely: () -> List<String>
    ): SuggestionResults? = try {
        found(composed, ngram, keyboard, source, blocked, likely)
    } catch (e: Throwable) {
        // nothing of ours may take the keyboard down: HeliBoard then answers the swipe as it would without us (nothing)
        Log.e(TAG, "swipe failed", e); null
    }

    /** What the words before lead one to expect, kept for the length of one swipe (asked at every passing update). */
    @Volatile private var expected: Pair<String, List<String>>? = null
    private fun expected(ngram: NgramContext, likely: () -> List<String>): List<String> {
        if (!ngram.isValid) return emptyList()
        val key = ngram.extractPrevWordsContext()
        expected?.let { if (it.first == key) return it.second }
        val words = runCatching(likely).getOrDefault(emptyList())
        expected = key to words
        return words
    }

    private fun found(
        composed: ComposedData, ngram: NgramContext, keyboard: Keyboard, source: Dictionary?, blocked: (String) -> Boolean,
        likely: () -> List<String>
    ): SuggestionResults? {
        if (!available()) return null
        val board = Board(keyboard)
        if (!board.ok) return null
        val pointers = composed.mInputPointers
        val n = pointers.pointerSize
        val x = pointers.xCoordinates; val y = pointers.yCoordinates; val t = pointers.times
        val points = FloatArray(n * 3) {
            val i = it / 3
            when (it % 3) {
                0 -> (x[i] - board.left).toFloat() / board.width
                1 -> (y[i] - board.top).toFloat() / board.height
                else -> (t[i] - t[0]).toFloat()
            }
        }
        val answer: String
        synchronized(lock) {
            val e = engine?.takeIf { it.id == board.id }
            if (e == null) {
                App.getApp()?.let { prepare(it, keyboard) }
                return null
            }
            answer = if (n < 2) "" else EuSwipeJni.nativeDecode(e.handle, points, board.height.toFloat() / board.width, SuggestedWords.MAX_SUGGESTIONS)?.let { String(it) } ?: ""
        }
        val results = SuggestionResults(SuggestedWords.MAX_SUGGESTIONS, ngram.isBeginningOfSentenceContext, false)
        val from = source ?: Dictionary.DICTIONARY_HARDCODED
        val heard = answer.split('\n').mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@mapNotNull null
            val word = line.substring(0, tab)
            if (blocked(word)) return@mapNotNull null
            word to (line.substring(tab + 1).toFloatOrNull() ?: return@mapNotNull null)
        }
        // the sentence has a say between words whose paths are nearly the same (EuSwipeOrder)
        for ((word, nats) in if (heard.size < 2) heard else EuSwipeOrder.order(heard, expected(ngram, likely))) {
            // the engine's scores are relative to its best word, in nats, 0 or less: kept in that order, well above
            // the mark below which HeliBoard drops a suggestion
            val score = (1_000_000 + (nats.coerceIn(-90f, 0f) * 10_000f).toInt()).coerceAtLeast(1)
            val info = SuggestedWordInfo(word, "", score, SuggestedWordInfo.KIND_CORRECTION, from,
                SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
            results.add(info)
            results.mRawSuggestions?.add(info)
        }
        return results
    }
}
