package com.fsck.k9.ui.messageview

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.fsck.k9.mail.EumailTimes
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): the translator itself, on the phone.
 *
 * The same engine the desktop translates with (Mozilla's Bergamot, WebAssembly), run in a web view that
 * nobody sees ([near]). Its page is the layer's own (assets/eumail-translate/: engine.html, engine.js, worker.js,
 * and Mozilla's bergamot-translator.js) at a made-up address; this file answers EVERY request of that view
 * itself: the page's own files from the app, the language files from where [EumailTranslateCore.Source] keeps
 * them (already checked and unpacked), the mail in hand, and "not there" for anything else. So the page has no
 * way to a network, and the mail goes from here to the page and back, nowhere else.
 *
 * One job at a time, the others wait their turn (a mail that arrives while another is translated; 2026-12-28:
 * before, a newer job replaced the one in hand); one a person waits for goes before the mails that only came in
 * (2026-12-30, [first]). The translator stays loaded for the next mail in
 * the same language and is let go after [IDLE_MS] without work (a language's model takes a lot of memory).
 * All calls on the main thread.
 */
internal object EumailTranslateEngine {
    private const val HOST = "eumail-translate.invalid" // made up; ".invalid" is no real address by its own rules (RFC 2606)
    private const val ORIGIN = "https://$HOST/"
    private const val ASSETS = "eumail-translate/"
    private const val IDLE_MS = 10 * 60_000L // kept loaded a while: starting it again costs seconds of loading tens of MB
    private const val SILENT_MS = 120_000L
    private const val TELL_MS = 8_000L
    private val PAGE = mapOf(
        "engine.html" to "text/html",
        "engine.js" to "text/javascript",
        "worker.js" to "text/javascript",
        "gemm.js" to "text/javascript",
        "bergamot-translator.js" to "text/javascript",
        "cld-worker.js" to "text/javascript",
        "cld-worker.js.mem" to "application/octet-stream",
    )

    interface Listener {
        fun progress(done: Int, total: Int)
        /** The mail as far as it is translated: its own words come before what it quotes. */
        fun part(html: String) {}
        fun done(html: String)
        fun failed(message: String)
    }

    private class Job(val id: Int, val listener: Listener, val plan: EumailTranslateCore.Plan, val files: Map<String, File>, val html: String, val times: EumailTimes.Run?, var asked: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private var view: WebView? = null
    private var ready = false
    private var job: Job? = null
    private var sending = ""
    private val waiting = EumailTranslateCore.Turns<Job>()
    private var app: Context? = null
    private var nextId = 1
    private val served = ConcurrentHashMap<String, File>()

    @Volatile
    private var mail: Pair<Int, ByteArray>? = null

    private val letGo = Runnable { if (job == null && asks.isEmpty()) stop() }

    private class Ask(val text: String, val answer: (String?) -> Unit)
    private val asks = HashMap<Int, Ask>()

    /**
     * Which language [text] is in, told by the program Firefox tells a page's by (CLD2, on the engine's page); null:
     * not sure, or no web view. Answers on the main thread. No language file is needed for it.
     */
    fun tell(context: Context, text: String, answer: (String?) -> Unit) {
        val id = nextId++
        asks[id] = Ask(text, answer)
        app = context.applicationContext
        main.removeCallbacks(letGo)
        main.postDelayed({ told(id, null) }, TELL_MS)
        try {
            if (view == null) start(app!!)
        } catch (e: Throwable) {
            told(id, null)
            return
        }
        if (ready) view?.evaluateJavascript("eumail.tell($id, ${JSONObject.quote(text)})", null)
    }

    private fun told(id: Int, language: String?) {
        val ask = asks.remove(id) ?: return
        if (job == null && asks.isEmpty()) rest()
        ask.answer(language)
    }
    private val silent = Runnable { fail(job?.id ?: -1, "the translator did not answer") }

    /**
     * Translates [html] (a mail as its view shows it) by [plan], whose files are [files] (record id to the
     * unpacked file). Answers on the main thread through [listener]. Returns the job's number for [cancel].
     * [asked]: a person waits for it. [open]: it is the mail on screen. Either makes a mail that only came in give way.
     */
    fun translate(context: Context, plan: EumailTranslateCore.Plan, files: Map<String, File>, html: String, asked: Boolean, open: Boolean, times: EumailTimes.Run?, listener: Listener): Int {
        val j = Job(nextId++, listener, plan, files, html, times, asked)
        if (job != null) times?.say("waits for the mail in hand")
        app = context.applicationContext
        if (job == null) begin(j) else {
            if (open && !asked) waiting.ahead(j) else waiting.add(j, asked)
            if (asked || open) giveWay(j)
        }
        return j.id
    }

    /** A person now waits for the job [id]: it goes before those nobody waits for. */
    fun first(id: Int) {
        job?.takeIf { it.id == id }?.let { it.asked = true; return }
        waiting.first { (it.id == id).also { yes -> if (yes) it.asked = true } }
        waiting.peek()?.takeIf { it.id == id }?.let { giveWay(it) }
    }

    /**
     * The mail in hand only came in and [one] is waited for: it stops after the few lines the translator has now, and is done
     * from its start later. A long newsletter took minutes on a phone, and the mail someone had opened stood behind it.
     */
    private fun giveWay(one: Job) {
        val now = job ?: return
        if (now.asked || waiting.peek() !== one) return
        job = null
        mail = null
        main.removeCallbacks(silent)
        now.times?.say("gives way to a mail someone waits for")
        if (ready) view?.evaluateJavascript("eumail.cancel()", null)
        next()
        waiting.ahead(now)
    }

    private fun begin(j: Job) {
        j.times?.say(if (view == null) "the translator is started" else "the translator is there" + (if (ready) "" else ", its page not yet"))
        val address = { record: EumailTranslateCore.Record ->
            val token = EumailTranslateCore.keptName(record)
            served[token] = j.files.getValue(record.id)
            "file/$token"
        }
        val models = org.json.JSONArray()
        for (step in j.plan.steps) {
            val parts = JSONObject()
            for ((type, record) in step.files) parts.put(type, JSONObject().put("url", address(record)).put("name", record.name))
            models.put(JSONObject().put("from", step.from).put("to", step.to).put("files", parts))
        }
        sending = JSONObject()
            .put("id", j.id)
            .put("key", j.plan.records.joinToString(",") { it.id + ":" + it.hash.take(8) })
            .put("wasm", address(j.plan.wasm))
            .put("models", models)
            .put("mail", "mail/${j.id}")
            .put("short", !j.asked)
            .toString()
        mail = j.id to j.html.toByteArray(Charsets.UTF_8)
        job = j
        main.removeCallbacks(letGo)
        try {
            if (view == null) start(app!!)
        } catch (e: Throwable) { // no web view on this phone just now (being updated, or none)
            job = null
            mail = null
            main.post {
                j.listener.failed(e.message ?: "this phone's web view could not be started")
                next()
            }
            return
        }
        if (ready) send()
        watch()
    }

    /** The job in hand has ended: the one that waited longest starts, or the translator rests. */
    private fun next() {
        if (job != null) return
        val j = waiting.next()
        if (j == null) rest() else begin(j)
    }

    /** Stop the job [id], in hand or waiting; its listener hears nothing more. */
    fun cancel(id: Int) {
        if (waiting.remove { it.id == id }) return
        if (job?.id != id) return
        job = null
        mail = null
        main.removeCallbacks(silent)
        if (ready) view?.evaluateJavascript("eumail.cancel()", null)
        next()
    }

    private fun send() {
        if (job == null) return
        view?.evaluateJavascript("eumail.run(" + JSONObject.quote(sending) + ")", null)
    }

    private fun watch() {
        main.removeCallbacks(silent)
        main.postDelayed(silent, SILENT_MS)
    }

    private fun rest() {
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, IDLE_MS)
    }

    private fun fail(id: Int, message: String) {
        val j = job ?: return
        if (j.id != id) return
        job = null
        mail = null
        main.removeCallbacks(silent)
        stop() // whatever state it is in: the next mail starts it afresh
        j.listener.failed(message)
        next()
    }

    /** The language files are being removed: every job, in hand or waiting, fails and says so. */
    fun drop() {
        val all = listOfNotNull(job) + waiting.clear()
        job = null
        mail = null
        stop()
        for (j in all) j.listener.failed("the language's files were removed")
    }

    /** Let the translator and its memory go. */
    private fun stop() {
        main.removeCallbacks(letGo)
        main.removeCallbacks(silent)
        ready = false
        served.clear()
        val v = view ?: return
        view = null
        (v.parent as? ViewGroup)?.removeView(v)
        for (id in asks.keys.toList()) told(id, null)
        try {
            v.stopLoading()
            v.removeJavascriptInterface("eumailHost")
            v.destroy()
        } catch (e: Throwable) {
            // a view whose process is gone may refuse; it is dropped either way
        }
    }

    // ── in the window of the mail someone reads ──
    private val readers = ArrayList<View>()

    /**
     * [reader], a mail, is on screen. While one is, the translator's view stands in the same window, one dot large and without
     * a colour: a page no window holds is a hidden one to the web view, which runs hidden pages last, on the phone's slow
     * cores, and after some minutes may stop them.
     */
    fun near(reader: View) {
        if (reader !in readers && reader.isAttachedToWindow) readers += reader
        place()
    }

    fun away(reader: View) {
        readers -= reader
        place()
    }

    private fun place() {
        val v = view ?: return
        val window = readers.lastOrNull { it.isAttachedToWindow }?.rootView?.findViewById<View>(android.R.id.content) as? ViewGroup
        if (v.parent === window) return
        (v.parent as? ViewGroup)?.removeView(v)
        if (window == null) return
        try {
            window.addView(v, ViewGroup.LayoutParams(1, 1))
            job?.times?.say("the translator is in the window")
        } catch (e: Throwable) { // it works on without one, more slowly
            net.thunderbird.legacy.logging.Log.e(e, "eumail translate: the translator's place")
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun start(context: Context) {
        val v = WebView(context)
        with(v.settings) {
            javaScriptEnabled = true // the page is the layer's own; a mail's markup is only ever read there, never run
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false // nothing is browsed; no address is sent to be checked
        }
        // a view no window holds is "not visible", and Android runs its page at background priority: the translation
        // crawled, sometimes minutes, sometimes not (2026-12-21, "insanely slow and inconsistent"). Asked to run as
        // an important one, visible or not, while eumail uses it; let go after IDLE_MS like the rest.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        v.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        v.isFocusable = false
        v.isFocusableInTouchMode = false
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        v.webViewClient = Client(context)
        v.addJavascriptInterface(Host, "eumailHost")
        ready = false
        view = v
        place()
        // by its address, which Client answers like every other request. Handed over as text (loadDataWithBaseURL) its
        // own "data:" request came to Client too, was refused as not ours, and the page never ran (2026-12-29).
        v.loadUrl(ORIGIN + "engine.html")
    }

    private class Client(private val context: Context) : WebViewClient() {
        private fun gone() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", NO_STORE, ByteArrayInputStream(ByteArray(0)))

        /** Every request of the view is answered here; none is let through to a network. */
        override fun shouldInterceptRequest(webView: WebView, request: WebResourceRequest): WebResourceResponse {
            val uri = request.url
            if (uri.scheme != "https" || uri.host != HOST || request.method != "GET") return gone()
            val path = uri.path.orEmpty().removePrefix("/")
            return try {
                when {
                    PAGE.containsKey(path) ->
                        WebResourceResponse(PAGE[path], "utf-8", 200, "OK", NO_STORE, context.assets.open(ASSETS + path))
                    path.startsWith("file/") -> {
                        val file = served[path.removePrefix("file/")] ?: return gone()
                        WebResourceResponse("application/octet-stream", null, 200, "OK", NO_STORE, FileInputStream(file))
                    }
                    path.startsWith("mail/") -> {
                        val m = mail
                        if (m == null || path != "mail/${m.first}") return gone()
                        WebResourceResponse("text/html", "utf-8", 200, "OK", NO_STORE, ByteArrayInputStream(m.second))
                    }
                    else -> gone()
                }
            } catch (e: Exception) {
                gone()
            }
        }

        /** The page goes nowhere: any navigation is refused. */
        override fun shouldOverrideUrlLoading(webView: WebView, request: WebResourceRequest): Boolean = true

        /**
         * The web view's process was ended (most likely: out of memory under a large language model). Saying
         * "handled" keeps Android from ending the app for THIS view; the job fails with a reason.
         */
        @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
        override fun onRenderProcessGone(webView: WebView, detail: RenderProcessGoneDetail): Boolean {
            main.post {
                val id = job?.id
                if (view === webView) {
                    if (id != null) fail(id, "the phone ran out of memory for the translator") else stop()
                }
            }
            return true
        }
    }

    private val NO_STORE = mapOf("Cache-Control" to "no-store")

    /** What the page may say to the app. Called on the web view's own thread; everything goes to the main thread. */
    private object Host {
        @JavascriptInterface
        fun ready() = main.post {
            ready = true
            job?.times?.say("its page runs")
            for ((id, ask) in asks) view?.evaluateJavascript("eumail.tell($id, ${JSONObject.quote(ask.text)})", null)
            send()
        }.let { }

        /** How long a step of the page took ([what]: the page's own few words). */
        @JavascriptInterface
        fun step(id: Int, what: String, ms: Int) = main.post { job?.takeIf { it.id == id }?.times?.say(what.take(120), ms.toLong()) }.let { }

        @JavascriptInterface
        fun progress(id: Int, done: Int, total: Int) = main.post {
            val j = job
            if (j != null && j.id == id) {
                watch()
                j.listener.progress(done, total)
            }
        }.let { }

        @JavascriptInterface
        fun told(id: Int, language: String, sure: Boolean) = main.post { told(id, language.takeIf { sure && it.isNotEmpty() }) }.let { }

        @JavascriptInterface
        fun part(id: Int, html: String) = main.post { job?.takeIf { it.id == id }?.let { it.times?.say("what is translated so far is shown"); it.listener.part(html) } }.let { }

        @JavascriptInterface
        fun done(id: Int, html: String) = main.post {
            val j = job
            if (j != null && j.id == id) {
                job = null
                mail = null
                main.removeCallbacks(silent)
                j.listener.done(html)
                next()
            }
        }.let { }

        @JavascriptInterface
        fun failed(id: Int, message: String) = main.post { fail(id, message) }.let { }
    }
}
