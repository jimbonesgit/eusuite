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
 *   - when a mail is shown, its language is told from its words by the phone itself (Android's on-device
 *     TextClassifier; Android 10 and later, older phones are offered nothing);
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
 * Two hooks in MessageContainerView (apply.py): [consider] where a mail's text is shown, [shown] where the view
 * redraws what it shows (so "Show pictures" keeps a translation on screen).
 */
internal object EumailTranslateLine {
    private const val PREFS = "eumail_translate"
    private const val KEY_MODE = "mode"
    private const val KEY_NEVER = "never"

    private val main = Handler(Looper.getMainLooper())
    private val quick: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-translate").apply { isDaemon = true } }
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

    @Volatile
    private var source: EumailTranslateCore.Source? = null

    internal fun source(context: Context): EumailTranslateCore.Source =
        source ?: synchronized(this) {
            source ?: EumailTranslateCore.Source(
                File(context.applicationContext.filesDir, "eumail-translate"),
                File(context.applicationContext.cacheDir, "eumail-translate"),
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

    // ── one mail's line ──────────────────────────────────────────────────────────────────────────────
    private class State(val html: String, val resolver: AttachmentResolver?, val from: String, var to: String) {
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
        private var job = -1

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
                    override fun onViewAttachedToWindow(v: View) = Unit
                    override fun onViewDetachedFromWindow(v: View) { // the mail's screen is gone: its job too (files being fetched are still kept)
                        turn++
                        EumailTranslateEngine.cancel(job)
                    }
                },
            )
        }

        // (the quote at its end closed, as in the mail it stands for: EumailQuoteFold)
        fun shownNow(): String? = state?.takeIf { it.shown == "translated" }?.translated?.let { EumailQuoteFold.fold(context, it) }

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
            EumailTranslateEngine.cancel(job)
            state = null
            box.visibility = View.GONE
            val mode = mode(context)
            if (html.isNullOrEmpty() || mode == EumailTranslateCore.OFF) return
            kept[html]?.let { kept ->
                if (kept.original == html && EumailTranslateCore.decide(kept.from, own(), never(context)) != null) {
                    val s = State(html, resolver, kept.from, kept.to).also { it.translated = kept.translated }
                    state = s
                    if (mode == EumailTranslateCore.AUTO) showTranslation(s) else offer(s)
                    return
                }
            }
            val app = context.applicationContext
            quick.execute {
                try {
                    val sample = EumailTranslateCore.sample(html) ?: return@execute
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@execute
                    val own = own()
                    val language = EumailTranslateCore.decide(EumailTranslateCore.told(guesses(app, sample)), own, never(app)) ?: return@execute
                    val src = source(app)
                    // "offer": no server is asked just because a mail was opened; the kept lists serve if there are any
                    val mayFetch = mode == EumailTranslateCore.AUTO
                    val models = src.records(EumailTranslateCore.MODELS, mayFetch)
                    val wasm = src.records(EumailTranslateCore.WASM, mayFetch)
                    val s: State
                    if (models != null && wasm != null) {
                        val plan = EumailTranslateCore.plan(models, wasm, language, own) ?: return@execute
                        s = State(html, resolver, plan.from, plan.to)
                        s.plan = plan
                        s.toFetch = src.toFetch(plan.records)
                    } else {
                        s = State(html, resolver, language, EumailTranslateCore.firstOther(language, own) ?: return@execute)
                    }
                    val onMetered = metered(app)
                    main.post {
                        if (mine != turn) return@post
                        state = s
                        if (mode == EumailTranslateCore.AUTO && !(s.toFetch > 0 && onMetered)) translate(s, told = true) else offer(s)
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
            show(html, s)
            say(context.getString(R.string.eumail_translate_done, nameOf(s.from)), context.getString(R.string.eumail_translate_show_original), s.from)
        }

        private fun failed(s: State, why: String) {
            s.shown = "failed"
            say(context.getString(R.string.eumail_translate_failed, nameOf(s.from), why.take(140)), context.getString(R.string.eumail_translate_again), s.from)
        }

        /**
         * Translate the mail. [told]: the person has seen what would be fetched (or nothing is to be fetched);
         * when false and it turns out files must come over a metered connection, the line says so and waits.
         */
        private fun translate(s: State, told: Boolean) {
            // already translated (kept from before): shown at once
            if (s.translated != null) { showTranslation(s); return }
            val mine = turn
            s.shown = "busy"
            say(context.getString(R.string.eumail_translate_busy, nameOf(s.from)), null, null)
            val app = context.applicationContext
            fetching.execute {
                try {
                    val src = source(app)
                    val plan = s.plan ?: run {
                        val models = src.records(EumailTranslateCore.MODELS)!!
                        val wasm = src.records(EumailTranslateCore.WASM)!!
                        EumailTranslateCore.plan(models, wasm, s.from, own())
                    }
                    if (plan == null) {
                        main.post {
                            if (mine != turn) return@post
                            s.shown = "none"
                            say(context.getString(R.string.eumail_translate_cannot, nameOf(s.from)), null, s.from)
                        }
                        return@execute
                    }
                    s.plan = plan
                    s.to = plan.to
                    val total = src.toFetch(plan.records)
                    s.toFetch = total
                    if (total > 0 && !told && metered(app)) {
                        main.post { if (mine == turn) offer(s) }
                        return@execute
                    }
                    val files = HashMap<String, File>()
                    var before = 0L
                    var saidAt = 0L
                    for (record in plan.records) {
                        val had = src.has(record)
                        files[record.id] = src.ready(record) { got ->
                            val now = System.currentTimeMillis()
                            if (!had && now - saidAt > 400) {
                                saidAt = now
                                val sofar = before + got
                                main.post {
                                    if (mine == turn && s.shown == "busy") {
                                        say(
                                            context.getString(
                                                R.string.eumail_translate_fetching,
                                                nameOf(s.from),
                                                EumailTranslateCore.megabytes(sofar),
                                                EumailTranslateCore.megabytes(total),
                                            ),
                                            null,
                                            null,
                                        )
                                    }
                                }
                            }
                        }
                        if (!had) before += record.size
                    }
                    main.post {
                        if (mine != turn) return@post
                        s.toFetch = 0
                        say(context.getString(R.string.eumail_translate_busy, nameOf(s.from)), null, null)
                        job = EumailTranslateEngine.translate(
                            app,
                            plan,
                            files,
                            s.html,
                            object : EumailTranslateEngine.Listener {
                                override fun progress(done: Int, total: Int) = Unit
                                override fun done(html: String) {
                                    if (mine != turn) return
                                    s.translated = html
                                    kept[s.html] = Kept(s.html, html, s.from, s.to)
                                    showTranslation(s)
                                }
                                override fun failed(message: String) {
                                    if (mine == turn) failed(s, message)
                                }
                            },
                        )
                    }
                } catch (e: Throwable) {
                    Log.e(e, "eumail translate")
                    val why = if (e is OutOfMemoryError) "the phone ran out of memory unpacking the language's files" else (e.message ?: e.toString())
                    main.post { if (mine == turn) failed(s, why) }
                }
            }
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
            EumailTranslateEngine.cancel(job)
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
                                EumailTranslateEngine.stop()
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
    }
}
