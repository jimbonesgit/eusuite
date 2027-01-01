package com.fsck.k9.ui.messageview

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.os.LocaleListCompat
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import com.fsck.k9.activity.EumailFound
import com.fsck.k9.mail.EumailTimes
import com.fsck.k9.mailstore.AttachmentResolver
import com.fsck.k9.ui.R
import com.fsck.k9.view.MessageWebView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): a mail in another language is read
 * in the person's own, on the phone as on the desktop (docs/EUMAIL.md §14; Jim, 2026-12-07: "phone should also
 * have translation in eumail").
 *
 *   - when a mail is shown, its language is told from its words by the phone itself: Android's own TextClassifier
 *     where that is sure, else the program Firefox tells a page's language by ([EumailTranslateEngine.tell]), which
 *     also tells it of one short line (2027-01-01: Android's alone often said nothing);
 *   - "Translate" is in every mail's menu ([choose]): from any language the translator knows, recognised or not;
 *   - if that is none of the person's languages (the app's language, then the system's list) and not one they
 *     said never to translate, a quiet line sits above the mail: "This mail is in German." · Translate to English;
 *   - translated, the line says so and gives the way back: Show original / Show translation · Never translate German.
 *
 * The mail's text never leaves the phone ([EumailTranslateEngine]). What IS fetched, once per language, is that
 * language's files (about 20–60 MB) from Mozilla, as on the desktop; the line says so, with the size, before and
 * while it happens, and says when the phone is on a metered connection.
 *
 * Three choices (Settings › Display › "Mails in another language"): translate | offer | leave. On the phone the
 * default is OFFER: nothing is fetched until the person asks (the desktop's default is translate).
 * In "offer", opening a mail asks no server anything: the lists are read from Mozilla only when the person taps
 * (after that, the kept lists let the line say the size beforehand).
 *
 * A translation is the mail's, not the screen's (2026-12-28, Jim: minutes, and "when I went back before it finished
 * and reopen it's like nothing"): it goes on when the screen goes, a reopened mail joins it and says how far it is,
 * and what was translated is kept on the phone beside the mail store (filesDir/eumail-translated), so it is shown
 * at once the next time. A foreign mail is translated when it ARRIVES ([arrived], from EumailTranslateArrival)
 * where the view would do it without asking: "translate" is chosen, or the language's files are already here.
 *
 * Two hooks in MessageContainerView (apply.py): [consider] where a mail's text is shown, [shown] where the view
 * redraws what it shows (so "Show pictures" keeps a translation on screen).
 */
internal object EumailTranslateLine {
    private const val PREFS = "eumail_translate"
    private const val KEY_MODE = "mode"
    private const val KEY_NEVER = "never"

    private val main = Handler(Looper.getMainLooper())
    private val quick: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate").apply { isDaemon = true } }
    /** What only came in has threads of its own: telling a language can take ten seconds and a language's files minutes, and the mail on screen stood behind both. */
    private val arriving: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate-came").apply { isDaemon = true } }
    private val arrivedFiles: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate-came-files").apply { isDaemon = true } }
    private val fetching: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate-files").apply { isDaemon = true } }
    private val lines = WeakHashMap<MessageContainerView, Line>()

    /**
     * The mails translated lately: shown again at once when one comes back (turned phone, back from another screen,
     * opened again from the list). Was only the last one (2026-12-21, Jim: "insanely slow and inconsistent"):
     * going back to the list and into the mail again translated it from the start.
     */
    private class Kept(val original: String, val translated: String, val from: String, val to: String)
    private const val KEEP = 16
    private val kept = object : LinkedHashMap<String, Kept>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>?) = size > KEEP
    }

    // kept on the phone too: one small file per mail, named by the mail's text, the newest KEEP_FILES of them
    private const val KEEP_FILES = 300
    private fun keptFile(app: Context, html: String): File {
        val sum = java.security.MessageDigest.getInstance("SHA-256").digest(html.toByteArray(Charsets.UTF_8))
        return File(File(app.filesDir, "eumail-translated"), sum.joinToString("") { "%02x".format(it) })
    }

    /** On the [quick] thread. */
    private fun readKept(app: Context, html: String): Kept? = try {
        val file = keptFile(app, html)
        if (!file.isFile) null else {
            val parts = file.readText(Charsets.UTF_8).split("\n", limit = 3)
            if (parts.size == 3 && parts[2].isNotEmpty()) Kept(html, parts[2], parts[0], parts[1]) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun writeKept(app: Context, k: Kept) = quick.execute {
        try {
            val file = keptFile(app, k.original)
            val folder = file.parentFile!!
            folder.mkdirs()
            val part = File(folder, file.name + ".part")
            part.writeText(k.from + "\n" + k.to + "\n" + k.translated, Charsets.UTF_8)
            part.renameTo(file)
            val all = folder.listFiles().orEmpty()
            if (all.size > KEEP_FILES) all.sortedBy { it.lastModified() }.take(all.size - KEEP_FILES).forEach { it.delete() }
        } catch (e: Exception) {
            Log.e(e, "eumail translate: keeping a translation")
        }
    }

    /** One mail being translated. It belongs to the mail, not to a screen: it goes on when the screen goes. Main thread. */
    private class Work(val html: String, val from: String, var to: String, val keep: Boolean = true) {
        var plan: EumailTranslateCore.Plan? = null
        var toFetch = 0L
        var fetched = -1L // files being fetched: so many bytes of [toFetch] so far
        var done = 0 // pieces translated, of [of]
        var of = 0
        var end: String? = null // null while working; then done | failed | none | metered
        var translated: String? = null
        var part: String? = null // as far as it is translated, its own words first
        var why = ""
        var job = -1
        var stopped = false
        var asked = false // a person waits for it: it goes before the mails that only came in
        var watch: (() -> Unit)? = null // the line showing this mail just now, if any
    }
    private val working = HashMap<String, Work>()

    private fun ended(w: Work, end: String) {
        if (w.stopped) return
        working.remove(w.html)
        w.end = end
        w.watch?.invoke()
    }

    private fun stopWork(w: Work) {
        w.stopped = true
        working.remove(w.html)
        EumailTranslateEngine.cancel(w.job)
    }

    /**
     * Translate the mail [html], or join the work already going on for it. [told]: the person has seen what would
     * be fetched (or nothing is to be fetched); when false and files must come over a metered connection, it ends "metered".
     */
    private fun work(app: Context, html: String, from: String, to: String, known: EumailTranslateCore.Plan?, told: Boolean, keep: Boolean = true, came: Boolean = false): Work {
        working[html]?.let { return it }
        val w = Work(html, from, to, keep)
        w.asked = told && !keep // pressed in another family app (ask); a press here says so in [follow]
        working[html] = w
        EumailTimesPage.ready(app)
        val t = EumailTimes.begin("Translation: ${html.length / 1024} KB of mail, " + (if (told) "its language's files seen to" else "not asked yet"))
        howTold?.takeIf { it.first == html }?.let { t.say(it.second) }
        (if (came) arrivedFiles else fetching).execute {
            try {
                t.say("its turn for the files")
                val src = source(app)
                val plan = known ?: run {
                    val models = src.records(EumailTranslateCore.MODELS)!!
                    val wasm = src.records(EumailTranslateCore.WASM)!!
                    EumailTranslateCore.plan(models, wasm, from, own())
                }
                t.say("the lists of languages are read" + (if (plan == null) ": none for it" else ", ${plan.steps.size} language model(s)"))
                if (plan == null) {
                    main.post { ended(w, "none") }
                    return@execute
                }
                val total = src.toFetch(plan.records)
                if (total > 0 && !told && metered(app)) {
                    main.post {
                        w.plan = plan
                        w.to = plan.to
                        w.toFetch = total
                        ended(w, "metered")
                    }
                    return@execute
                }
                val files = HashMap<String, File>()
                var before = 0L
                var saidAt = 0L
                for (record in plan.records) {
                    val had = src.has(record)
                    val from0 = System.currentTimeMillis()
                    files[record.id] = src.ready(record) { got ->
                        val now = System.currentTimeMillis()
                        if (!had && now - saidAt > 400) {
                            saidAt = now
                            val sofar = before + got
                            main.post {
                                w.toFetch = total
                                w.fetched = sofar
                                w.watch?.invoke()
                            }
                        }
                    }
                    if (!had) before += record.size
                    t.say((if (had) "a file checked and unpacked" else "a file fetched, checked and unpacked") + ", ${record.size / 1024} KB", System.currentTimeMillis() - from0)
                }
                main.post {
                    if (w.stopped) return@post
                    w.plan = plan
                    w.to = plan.to
                    w.toFetch = 0
                    w.fetched = -1
                    w.watch?.invoke()
                    w.job = EumailTranslateEngine.translate(
                        app,
                        plan,
                        files,
                        html,
                        w.asked,
                        !came && keep,
                        t,
                        object : EumailTranslateEngine.Listener {
                            override fun progress(done: Int, total: Int) {
                                w.done = done
                                w.of = total
                                w.watch?.invoke()
                            }
                            override fun part(html: String) {
                                w.part = html
                                w.watch?.invoke()
                            }
                            override fun done(html: String) {
                                w.translated = html
                                val k = Kept(w.html, html, w.from, w.to)
                                if (w.keep) {
                                    kept[w.html] = k
                                    writeKept(app, k)
                                }
                                ended(w, "done")
                                t.say("done")
                            }
                            override fun failed(message: String) {
                                w.why = message
                                ended(w, "failed")
                                t.say("FAILED")
                            }
                        },
                    )
                }
            } catch (e: Throwable) {
                Log.e(e, "eumail translate")
                t.say("FAILED (${e.javaClass.simpleName})")
                val why = if (e is OutOfMemoryError) "the phone ran out of memory unpacking the language's files" else (e.message ?: e.toString())
                main.post {
                    w.why = why
                    ended(w, "failed")
                }
            }
        }
        return w
    }

    /** What a mail's language is and how it would be translated; null: it is left alone. On the [quick] thread. */
    private class Found(val from: String, val to: String, val plan: EumailTranslateCore.Plan?, val toFetch: Long)
    private fun find(app: Context, html: String, mode: String): Found? {
        val own = own()
        val language = EumailTranslateCore.decide(tell(app, html), own, never(app)) ?: return null
        val src = source(app)
        // "offer": no server is asked just because a mail was opened or came in; the kept lists serve if there are any
        val mayFetch = mode == EumailTranslateCore.AUTO
        val models = src.records(EumailTranslateCore.MODELS, mayFetch)
        val wasm = src.records(EumailTranslateCore.WASM, mayFetch)
        if (models == null || wasm == null) return Found(language, EumailTranslateCore.firstOther(language, own) ?: return null, null, 0)
        val plan = EumailTranslateCore.plan(models, wasm, language, own) ?: return null
        return Found(plan.from, plan.to, plan, src.toFetch(plan.records))
    }

    @Volatile private var howTold: Pair<String, String>? = null

    /** The language of a mail; null: it cannot be told. On the [quick] thread. */
    private fun tell(app: Context, html: String): String? {
        val sample = EumailTranslateCore.sample(html) ?: return null
        val t = System.currentTimeMillis()
        // (how it was told, or that it was not: counts and how sure, for the page of times)
        fun how(by: String) { howTold = html to "language $by, from ${sample.length} letters, after ${System.currentTimeMillis() - t} ms" }
        var best = 0f
        if (sample.length >= EumailTranslateCore.SHORT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (try { EumailTranslateCore.told(guesses(app, sample).also { g -> best = g.maxOfOrNull { it.second } ?: 0f }) } catch (e: Exception) { null })?.let { how("told by Android"); return it }
        }
        val over = java.util.concurrent.ArrayBlockingQueue<String>(1)
        main.post { EumailTranslateEngine.tell(app, sample) { over.offer(it.orEmpty()) } }
        val said = over.poll(10, java.util.concurrent.TimeUnit.SECONDS)
        how((if (said == null) "NOT told, no answer" else if (said.isEmpty()) "NOT told" else "told by CLD2") + " (Android was ${(best * 100).toInt()} in 100 sure)")
        if (said.isNullOrEmpty()) { EumailTimesPage.ready(app); EumailTimes.begin("A mail's language").say(howTold!!.second) }
        return said?.takeIf { it.isNotEmpty() }
    }

    /**
     * A new mail has come in ([html]: its text as its view will show it). Translated now, so that it is ready when
     * opened, where opening it would translate without asking anything new: the language's files are here, or
     * "translate" is chosen and the connection is not metered. Any thread.
     */
    fun arrived(context: Context, html: String?) {
        val app = context.applicationContext
        val mode = mode(app)
        if (html.isNullOrEmpty() || mode == EumailTranslateCore.OFF) return
        arriving.execute {
            try {
                if (readKept(app, html) != null) return@execute
                val found = find(app, html, mode) ?: return@execute
                val plan = found.plan ?: return@execute
                if (found.toFetch > 0 && (mode != EumailTranslateCore.AUTO || metered(app))) return@execute
                main.post { if (kept[html] == null) work(app, html, found.from, found.to, plan, told = true, came = true) }
            } catch (e: Throwable) {
                Log.e(e, "eumail translate: a mail that came in")
            }
        }
    }

    // ── asked by the family (EumailFamilyProvider "translate": eumessages' messages) ──
    /** [state]: none (left alone) | offer | busy | done | failed; [toFetch]: bytes that would come from Mozilla first. */
    internal class Answer(val state: String, val from: String = "", val to: String = "", val text: String = "", val toFetch: Long = 0, val why: String = "")

    // what the family asked for lately, so that a caller who was told "busy" finds it when it asks again. Main thread.
    private val answers = object : LinkedHashMap<String, Work>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Work>?) = size > KEEP
    }

    /**
     * [text], a message in another family app, by the rules a mail here goes by: the same choice (translate, offer,
     * leave), the same languages, the same files. Its language is told from [sample] (it and its sender's others: one
     * message is often too short). [asked]: the person pressed Translate. Waits a few seconds at most; "busy" = ask
     * again, the work goes on. Nothing of it is kept here: the app that asked keeps it with its message. Not the main thread.
     */
    internal fun ask(context: Context, text: String, sample: String, asked: Boolean): Answer {
        val app = context.applicationContext
        val mode = mode(app)
        if (mode == EumailTranslateCore.OFF || text.isBlank()) return Answer("none")
        val found = find(app, EumailTranslateCore.asHtml(sample.ifBlank { text }), mode) ?: return Answer("none")
        val ready = found.plan != null && mode == EumailTranslateCore.AUTO && (found.toFetch == 0L || !metered(app))
        if (!asked && !ready) return Answer("offer", found.from, found.to, toFetch = found.toFetch)
        val html = EumailTranslateCore.asHtml(text)
        val over = java.util.concurrent.CountDownLatch(1)
        var mine: Work? = null
        main.post {
            val w = answers[html] ?: work(app, html, found.from, found.to, found.plan, told = asked, keep = false).also { answers[html] = it }
            mine = w
            if (w.end != null) over.countDown() else w.watch = { if (w.end != null) over.countDown() }
        }
        val ended = over.await(4500, java.util.concurrent.TimeUnit.MILLISECONDS)
        val w = mine
        if (!ended || w == null) return Answer("busy", found.from, w?.to ?: found.to, toFetch = w?.toFetch ?: found.toFetch)
        if (w.end != "done") main.post { answers.remove(html) } // asked again, it is tried again
        return when (w.end) {
            "done" -> Answer("done", w.from, w.to, EumailTranslateCore.asText(text, w.translated.orEmpty()))
            "metered" -> Answer("offer", w.from, w.to, toFetch = w.toFetch)
            "none" -> Answer("none")
            else -> Answer("failed", w.from, w.to, why = w.why)
        }
    }

    /** "Never translate German", said in another family app: the one list, eumail's. */
    internal fun neverFrom(context: Context, language: String) {
        if (language.isNotBlank()) setNever(context, never(context) + language)
    }

    @Volatile
    private var source: EumailTranslateCore.Source? = null

    internal fun source(context: Context): EumailTranslateCore.Source =
        source ?: synchronized(this) {
            source ?: EumailTranslateCore.Source(
                File(context.applicationContext.filesDir, "eumail-translate"),
                File(context.applicationContext.cacheDir, "eumail-translate"),
                behind = arrivedFiles,
            ).also { source = it }
        }

    // ── the person's choices ─────────────────────────────────────────────────────────────────────────
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal fun mode(context: Context): String = EumailTranslateCore.mode(prefs(context).getString(KEY_MODE, null))
    internal fun setMode(context: Context, mode: String) = prefs(context).edit().putString(KEY_MODE, EumailTranslateCore.mode(mode)).apply()
    internal fun never(context: Context): List<String> =
        prefs(context).getString(KEY_NEVER, "").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
    internal fun setNever(context: Context, list: Collection<String>) =
        prefs(context).edit().putString(KEY_NEVER, list.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")).apply()

    /** The person's languages, most wanted first: the app's own language if one is set, then the system's list. */
    private fun own(): List<String> {
        val list = LocaleListCompat.getAdjustedDefault()
        return (0 until list.size()).mapNotNull { list.get(it)?.toLanguageTag() }.filter { it.isNotEmpty() && it != "und" }
    }

    internal fun nameOf(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        val name = if (locale.script.isNotEmpty()) locale.getDisplayName(Locale.getDefault()) else locale.getDisplayLanguage(Locale.getDefault())
        return name.ifEmpty { tag }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun guesses(context: Context, text: String): List<Pair<String, Float>> {
        val classifier = context.getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return emptyList()
        val found = classifier.detectLanguage(TextLanguage.Request.Builder(text).build())
        return (0 until found.localeHypothesisCount).map { i ->
            val locale = found.getLocale(i)
            locale.toLanguageTag() to found.getConfidenceScore(locale)
        }
    }

    private fun metered(context: Context): Boolean = try {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered ?: false
    } catch (e: Exception) {
        false
    }

    // ── the two hooks ────────────────────────────────────────────────────────────────────────────────
    /** A mail's text has just been put on screen ([html]; null when the mail has none). */
    @JvmStatic
    fun consider(container: MessageContainerView, html: String?, resolver: AttachmentResolver?) {
        EumailFound.textShown()
        try {
            val line = lines.getOrPut(container) { Line(container) }
            line.consider(html, resolver)
        } catch (e: Throwable) { // the mail is shown whatever happens here
            Log.e(e, "eumail translate")
        }
    }

    /** What the mail's view shows instead of the mail as it came: the translation while that is on screen, else null. */
    @JvmStatic
    fun shown(container: MessageContainerView): String? = lines[container]?.shownNow()

    /** "Translate" in the mail's menu: from which language, the recognised one first. */
    @JvmStatic
    fun choose(mail: View?) {
        fun first(v: View?): MessageContainerView? = when (v) {
            is MessageContainerView -> v
            is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { first(v.getChildAt(it)) }
            else -> null
        }
        lines[first(mail) ?: return]?.choose()
    }

    // ── one mail's line ──────────────────────────────────────────────────────────────────────────────
    private class State(val html: String, val resolver: AttachmentResolver?, val from: String, var to: String) {
        var part: String? = null // what is on screen while the rest is still being translated
        var plan: EumailTranslateCore.Plan? = null
        var translated: String? = null
        var shown = "original" // original | busy | translated | failed | never | none (the translator cannot)
        var toFetch = 0L
    }

    private class Line(private val container: MessageContainerView) {
        private val context: Context = container.context
        private val box = LinearLayout(context)
        private val words = TextView(context)
        private val act = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle)
        private val stop = MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle)
        private var turn = 0 // a newer mail (or a newer ask) makes every older step stop
        private var state: State? = null
        private var mail: Pair<String, AttachmentResolver?>? = null // what is on screen, recognised or not

        init {
            val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt() }
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(16), dp(2), dp(8), dp(2))
            box.visibility = View.GONE
            words.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            words.setTextIsSelectable(true) // everything shown can be copied
            val secondary = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.textColorSecondary, secondary, true)) {
                if (secondary.resourceId != 0) words.setTextColor(androidx.core.content.ContextCompat.getColorStateList(context, secondary.resourceId)) else words.setTextColor(secondary.data)
            }
            box.addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val buttons = LinearLayout(context)
            buttons.orientation = LinearLayout.HORIZONTAL
            buttons.gravity = Gravity.START
            for (b in listOf(act, stop)) {
                b.isAllCaps = false
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                b.minWidth = 0
                b.minimumWidth = 0
                b.minHeight = dp(40)
                b.minimumHeight = dp(40)
                b.setPadding(dp(8), 0, dp(8), 0)
                buttons.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val row = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            row.marginStart = -dp(8) // the first button's words start under the line's words
            box.addView(buttons, row)
            container.addView(box, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            act.setOnClickListener { onAct() }
            stop.setOnClickListener { onNever() }
            container.addOnAttachStateChangeListener(
                object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) { if (mail != null) EumailTranslateEngine.near(v) }
                    override fun onViewDetachedFromWindow(v: View) { // the mail's screen is gone; the translating goes on ([Work])
                        turn++
                        EumailTranslateEngine.away(v)
                    }
                },
            )
        }

        // (the quote at its end closed, as in the mail it stands for: EumailQuoteFold)
        fun shownNow(): String? = state?.let { if (it.shown == "translated") it.translated else it.part }?.let { EumailQuoteFold.fold(context, it) }

        private fun say(text: String, button: String?, neverFor: String?) {
            words.text = text
            act.text = button.orEmpty()
            act.visibility = if (button == null) View.GONE else View.VISIBLE
            stop.text = if (neverFor == null) "" else context.getString(R.string.eumail_translate_never, nameOf(neverFor))
            stop.visibility = if (neverFor == null) View.GONE else View.VISIBLE
            box.visibility = View.VISIBLE
        }

        private fun show(html: String, s: State) {
            container.findViewById<MessageWebView>(R.id.message_content)?.displayHtmlContentWithInlineAttachments(EumailQuoteFold.fold(context, html), s.resolver, null)
        }

        fun consider(html: String?, resolver: AttachmentResolver?) {
            val mine = ++turn
            state = null
            mail = html?.takeIf { it.isNotEmpty() }?.let { it to resolver }
            box.visibility = View.GONE
            val mode = mode(context)
            if (html.isNullOrEmpty() || mode == EumailTranslateCore.OFF) return
            EumailTranslateEngine.near(container)
            val have = { k: Kept ->
                val s = State(html, resolver, k.from, k.to).also { it.translated = k.translated }
                state = s
                if (mode == EumailTranslateCore.AUTO) showTranslation(s) else offer(s)
            }
            kept[html]?.let { k ->
                if (EumailTranslateCore.decide(k.from, emptyList(), never(context)) != null) { // (it may be one the person chose)
                    have(k)
                    return
                }
            }
            working[html]?.let { w -> // being translated already (it came in just now, or its screen was left): joined
                val s = State(html, resolver, w.from, w.to)
                state = s
                follow(s, w)
                return
            }
            val app = context.applicationContext
            quick.execute {
                try {
                    val k = readKept(app, html)
                    if (k != null && EumailTranslateCore.decide(k.from, emptyList(), never(app)) != null) {
                        main.post {
                            if (mine != turn) return@post
                            kept[html] = k
                            have(k)
                        }
                        return@execute
                    }
                    val found = find(app, html, mode) ?: return@execute
                    val s = State(html, resolver, found.from, found.to)
                    s.plan = found.plan
                    s.toFetch = found.toFetch
                    val onMetered = metered(app)
                    main.post {
                        if (mine != turn) return@post
                        state = s
                        if (mode == EumailTranslateCore.AUTO && !(s.toFetch > 0 && onMetered)) translate(s, told = true) else {
                            offer(s)
                            // the language's files are here: it is done while the offer is read, and there when it is pressed
                            s.plan?.takeIf { s.toFetch == 0L }?.let { work(app, html, s.from, s.to, it, told = true) }
                        }
                    }
                } catch (e: Throwable) { // telling the language failed: the mail is simply shown as it came
                    Log.e(e, "eumail translate: telling the language")
                }
            }
        }

        /** "This mail is in German." (+ what translating would fetch, when that is known) · Translate to English. */
        private fun offer(s: State) {
            s.shown = "original"
            val from = nameOf(s.from)
            val text = when {
                s.translated != null || s.toFetch <= 0 -> context.getString(R.string.eumail_translate_in, from)
                metered(context) -> context.getString(R.string.eumail_translate_in_fetch_metered, from, EumailTranslateCore.megabytes(s.toFetch))
                else -> context.getString(R.string.eumail_translate_in_fetch, from, EumailTranslateCore.megabytes(s.toFetch))
            }
            val button = if (s.translated != null) context.getString(R.string.eumail_translate_show_translation)
            else context.getString(R.string.eumail_translate_to, nameOf(s.to))
            say(text, button, s.from)
        }

        private fun showTranslation(s: State) {
            val html = s.translated ?: return
            s.shown = "translated"
            s.part = null
            show(html, s)
            say(context.getString(R.string.eumail_translate_done, nameOf(s.from)), context.getString(R.string.eumail_translate_show_original), s.from)
        }

        private fun failed(s: State, why: String) {
            s.shown = "failed"
            if (s.part != null) { s.part = null; show(s.html, s) }
            say(context.getString(R.string.eumail_translate_failed, nameOf(s.from), why.take(140)), context.getString(R.string.eumail_translate_again), s.from)
        }

        /** Translate the mail ([told] as in [work]), or show what was kept. */
        private fun translate(s: State, told: Boolean) {
            if (s.translated == null) kept[s.html]?.takeIf { EumailTranslateCore.same(it.from, s.from) }?.let { s.translated = it.translated; s.to = it.to }
            if (s.translated != null) { showTranslation(s); return }
            follow(s, work(context.applicationContext, s.html, s.from, s.to, s.plan, told))
        }

        /** This line says what [w] is doing, as long as it shows the same mail. */
        private fun follow(s: State, w: Work) {
            val mine = turn
            s.shown = "busy"
            w.asked = true
            EumailTranslateEngine.first(w.job)
            val tell = tell@{
                if (mine != turn || state !== s) return@tell
                w.plan?.let { s.plan = it }
                s.to = w.to
                w.part?.takeIf { w.end == null && it !== s.part }?.let { s.part = it; show(it, s) }
                when (w.end) {
                    null -> say(
                        when {
                            w.fetched >= 0 -> context.getString(
                                R.string.eumail_translate_fetching,
                                nameOf(s.from),
                                EumailTranslateCore.megabytes(w.fetched),
                                EumailTranslateCore.megabytes(w.toFetch),
                            )
                            w.of > 0 -> context.getString(R.string.eumail_translate_busy_part, nameOf(s.from), w.done, w.of)
                            else -> context.getString(R.string.eumail_translate_busy, nameOf(s.from))
                        },
                        null,
                        null,
                    )
                    "done" -> {
                        s.translated = w.translated
                        s.toFetch = 0
                        showTranslation(s)
                    }
                    "none" -> {
                        s.shown = "none"
                        say(context.getString(R.string.eumail_translate_cannot, nameOf(s.from)), null, s.from)
                    }
                    "metered" -> {
                        s.toFetch = w.toFetch
                        offer(s)
                    }
                    else -> failed(s, w.why)
                }
            }
            w.watch = tell
            tell()
        }

        /** The languages to translate from, the recognised one first; the mail is translated from the one picked. */
        fun choose() {
            val (html, resolver) = mail ?: return
            val mine = turn
            val app = context.applicationContext
            quick.execute {
                try {
                    val told = state?.from ?: tell(app, html)
                    val models = source(app).records(EumailTranslateCore.MODELS)!! // (pressed: Mozilla may be asked for its list)
                    val wasm = source(app).records(EumailTranslateCore.WASM)!!
                    val all = EumailTranslateCore.languages(models, own()).sortedBy { nameOf(it).lowercase() }
                    val list = all.filter { EumailTranslateCore.same(it, told) } + all.filter { !EumailTranslateCore.same(it, told) }
                    main.post {
                        if (mine != turn || !container.isAttachedToWindow) return@post
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.eumail_translate_from)
                            .setItems(list.map { nameOf(it) }.toTypedArray()) { _, at -> if (mine == turn) from(list[at], html, resolver, models, wasm) }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                } catch (e: Throwable) {
                    Log.e(e, "eumail translate: the list of languages")
                    main.post { if (mine == turn) android.widget.Toast.makeText(app, R.string.eumail_translate_no_list, android.widget.Toast.LENGTH_LONG).show() }
                }
            }
        }

        private fun from(language: String, html: String, resolver: AttachmentResolver?, models: List<EumailTranslateCore.Record>, wasm: List<EumailTranslateCore.Record>) {
            val plan = EumailTranslateCore.plan(models, wasm, language, own()) ?: return
            turn++
            working[html]?.takeIf { !EumailTranslateCore.same(it.from, language) }?.let { stopWork(it) }
            if (state?.shown == "translated" || state?.part != null) show(html, State(html, resolver, language, plan.to))
            val s = State(html, resolver, plan.from, plan.to)
            s.plan = plan
            state = s
            translate(s, told = true)
        }

        private fun onAct() {
            val s = state ?: return
            when (s.shown) {
                "translated" -> {
                    s.shown = "original"
                    show(s.html, s)
                    say(context.getString(R.string.eumail_translate_in, nameOf(s.from)), context.getString(R.string.eumail_translate_show_translation), s.from)
                }
                "never" -> { // Undo
                    setNever(context, never(context).filter { !EumailTranslateCore.same(it, s.from) })
                    if (s.translated != null && mode(context) == EumailTranslateCore.AUTO) showTranslation(s) else offer(s)
                }
                "busy", "none" -> Unit
                // told: the offer the person tapped said what would be fetched only if the lists were already kept
                else -> if (s.translated != null) showTranslation(s) else translate(s, told = s.plan != null)
            }
        }

        /** "Never translate German": the mail is shown as it came, German mails are left alone from now on. Undo is offered until another mail is shown. */
        private fun onNever() {
            val s = state ?: return
            turn++
            working[s.html]?.let { stopWork(it) }
            if (s.shown == "translated") show(s.html, s)
            setNever(context, never(context) + s.from.substringBefore('-'))
            s.shown = "never"
            say(context.getString(R.string.eumail_translate_never_done, nameOf(s.from)), context.getString(R.string.eumail_undo), null)
        }
    }

    // ── Settings › Display › Message view ────────────────────────────────────────────────────────────
    /**
     * Adds the choice to the settings screen that has the "message view" group (one line in GeneralSettingsFragment):
     * "Mails in another language" (translate | offer | leave) and, only when there is something to show there,
     * "Languages never translated" (untick one to have it translated again) and "Language files kept" (remove them).
     * Kept in eumail's own preferences, not in Thunderbird's store.
     */
    @JvmStatic
    fun settings(fragment: PreferenceFragmentCompat) {
        val group = fragment.findPreference<PreferenceCategory>("messageview_preferences") ?: return
        val context = group.context
        val choices = arrayOf<CharSequence>(EumailTranslateCore.AUTO, EumailTranslateCore.ASK, EumailTranslateCore.OFF)
        group.addPreference(
            ListPreference(context).apply {
                key = "eumail_translate"
                isPersistent = false
                isIconSpaceReserved = false
                setTitle(R.string.eumail_translate_setting)
                setDialogTitle(R.string.eumail_translate_setting)
                entries = arrayOf(
                    context.getString(R.string.eumail_translate_choice_auto),
                    context.getString(R.string.eumail_translate_choice_ask),
                    context.getString(R.string.eumail_translate_choice_off),
                )
                entryValues = choices
                value = mode(context)
                summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
                onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, chosen ->
                    setMode(context, chosen as String)
                    true
                }
            },
        )
        val never = never(context)
        if (never.isNotEmpty()) {
            group.addPreference(
                MultiSelectListPreference(context).apply {
                    key = "eumail_translate_never"
                    isPersistent = false
                    isIconSpaceReserved = false
                    setTitle(R.string.eumail_translate_never_list)
                    setDialogTitle(R.string.eumail_translate_never_list)
                    entries = never.map { nameOf(it) }.toTypedArray()
                    entryValues = never.toTypedArray()
                    values = never.toSet()
                    summary = never.joinToString(", ") { nameOf(it) }
                    onPreferenceChangeListener = Preference.OnPreferenceChangeListener { preference, chosen ->
                        @Suppress("UNCHECKED_CAST")
                        val keep = never.filter { it in (chosen as Set<String>) }
                        setNever(context, keep)
                        preference.summary = keep.joinToString(", ") { nameOf(it) }
                        true
                    }
                },
            )
        }
        val folder = File(context.applicationContext.filesDir, "eumail-translate")
        val bytes = folder.listFiles()?.sumOf { it.length() } ?: 0L
        if (bytes > 0) {
            group.addPreference(
                Preference(context).apply {
                    key = "eumail_translate_files"
                    isPersistent = false
                    isIconSpaceReserved = false
                    setTitle(R.string.eumail_translate_files)
                    summary = context.getString(R.string.eumail_translate_files_size, EumailTranslateCore.megabytes(bytes))
                    onPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
                        MaterialAlertDialogBuilder(context)
                            .setMessage(R.string.eumail_translate_files_remove_ask)
                            .setPositiveButton(R.string.eumail_translate_files_remove) { _, _ ->
                                EumailTranslateEngine.drop()
                                fetching.execute {
                                    source(context).clear()
                                    main.post { preference.isVisible = false }
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                        true
                    }
                },
            )
        }
        EumailTimesPage.settings(group)
    }
}

/** The family door's way in: the line itself is this module's own. The shapes are EumailFamilyProvider's. */
object EumailTranslateAsk {
    fun translate(context: Context, extras: android.os.Bundle?): android.os.Bundle {
        val a = try {
            EumailTranslateLine.ask(context, extras?.getString("text").orEmpty(), extras?.getString("sample").orEmpty(), extras?.getBoolean("asked") == true)
        } catch (e: Throwable) {
            Log.e(e, "eumail translate: asked by the family")
            EumailTranslateLine.Answer("failed", why = e.message ?: e.toString())
        }
        return android.os.Bundle().apply {
            putString("state", a.state)
            putString("from", a.from)
            putString("to", a.to)
            putString("fromName", if (a.from.isEmpty()) "" else EumailTranslateLine.nameOf(a.from))
            putString("toName", if (a.to.isEmpty()) "" else EumailTranslateLine.nameOf(a.to))
            putString("text", a.text)
            putLong("toFetch", a.toFetch)
            putString("why", a.why)
        }
    }

    fun never(context: Context, language: String) = EumailTranslateLine.neverFrom(context, language)
}
