package com.eumeter.eumessages.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.eumeter.eumessages.Notifier
import com.eumeter.eumessages.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * WHATSAPP'S OWN WEB PAGE, INSIDE EUMESSAGES (Jim, 2026-11-20 and -23:
 * "can mobile eumessages achieve better whatsap integration by letting
 * eumessages control WhatsApp or a browser instance somehow?"). The phone's
 * twin of what the desktop does with a page of eubrowser's: linked once, as
 * a computer is (WhatsApp › Linked devices), the page
 *  - sends what is written here when the chat has no notification to answer
 *    (a notification, when there is one, is still the way it goes: that is
 *    WhatsApp itself sending);
 *  - is there to be looked at, fitted to the phone: the whole chat with its
 *    pictures, reactions, ticks and edits, none of which a notification holds.
 *
 * Off until the person links it. Messages still ARRIVE through WhatsApp's
 * notifications. Since 2026-12-17 the page is also READ, one chat at a time,
 * when the person opens that conversation in eumessages ([read]): what they
 * wrote in WhatsApp itself, pictures, reactions, the ticks on their own
 * messages, and whether WhatsApp still has the chat unread (WaPage merges it,
 * never twice). Read only while the page is held, and nothing leaves the
 * phone. What is asked of the page, and how it refuses rather than send
 * wrongly or show a chat as read: assets/waweb.js.
 *
 * ONE page, held only while it is wanted: it goes [IDLE] after the last use
 * (it is a browser's worth of memory), and Android may take it at any time.
 * Everything that touches it runs on the main thread.
 */
@SuppressLint("StaticFieldLeak")   // made with the application's context, and dropped when idle
object WaWeb {
    /** OFF: no page. OPENING: on its way. OUT: the page asks to be linked. IN: signed in. FAILED: it did not open ([why]). */
    enum class State { OFF, OPENING, OUT, IN, FAILED }

    private const val HOME = "https://web.whatsapp.com/"
    private const val HOST = "web.whatsapp.com"
    /** The page serves computers' browsers only; on a phone's it says to get the app. The engine's own version is kept. */
    private fun agent(own: String): String {
        val version = Regex("""Chrome/[\d.]+""").find(own)?.value ?: "Chrome/140.0.0.0"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $version Safari/537.36"
    }
    private const val IDLE = 5 * 60_000L
    /** Opening the page on a slow connection, then finding the chat: what one message is given before it is "not sent". */
    private const val PATIENCE = 75_000L

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = _state
    @Volatile var why = ""; private set
    /** Is a chat in view on the page (its Back goes to the list)? */
    private val _chat = MutableStateFlow(false)
    val chat: StateFlow<Boolean> = _chat

    private var page: WebView? = null
    @Volatile private var showing = false
    private var usedAt = 0L
    /** The page's "pick a file", answered by whoever shows it. */
    var pickFiles: ((WebChromeClient.FileChooserParams, ValueCallback<Array<Uri>>) -> Unit)? = null
    private var dressed = false

    // ── linked or not ───────────────────────────────────────────────────────

    @Volatile private var linkedPkg: String? = null
    private fun prefs(c: Context) = c.getSharedPreferences("waweb", Context.MODE_PRIVATE)
    fun attach(c: Context) { if (linkedPkg == null) linkedPkg = prefs(c).getString("pkg", "").orEmpty() }

    /** The WhatsApp (Calls.WHATSAPP: there are two) whose account the page is linked to; "" = not linked. */
    fun linkedTo(c: Context): String { attach(c); return linkedPkg.orEmpty() }
    private fun remember(c: Context, pkg: String) { linkedPkg = pkg; prefs(c).edit().putString("pkg", pkg).apply(); Store.get(c).bump() }

    /** While linking: which WhatsApp the code is for. Becomes [linkedTo] when the page says it is signed in. */
    private fun linking(c: Context) = prefs(c).getString("linking", "").orEmpty()

    /** Whether a message to this conversation can go through the page: linked to that WhatsApp, and the chat has a name to find it by. */
    fun canSend(pkg: String): Boolean = pkg.isNotEmpty() && pkg == linkedPkg

    /** Opens the page to be linked to [pkg]'s account. */
    fun startLink(c: Context, pkg: String) {
        prefs(c).edit().putString("linking", pkg).apply()
        wake(c.applicationContext)
    }

    /** Forgets the link on this side: everything the page kept here goes. (WhatsApp's own list is the other side's.) */
    fun unlink(c: Context) {
        val app = c.applicationContext
        prefs(app).edit().remove("linking").apply()
        remember(app, "")
        main.post {
            drop()
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().run { removeAllCookies(null); flush() }
        }
    }

    // ── the page ────────────────────────────────────────────────────────────

    /** The page, on its way if it is not here. Main thread. */
    fun wake(c: Context) {
        val app = c.applicationContext
        main.post { open(app) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(app: Context): WebView? {
        usedAt = now()
        page?.let { if (_state.value != State.FAILED) return it; drop() }
        val w = try { WebView(app) } catch (e: Throwable) {     // no web engine on this phone, or one being updated
            fail("This phone's web engine (Android System WebView) didn't start."); return null
        }
        _state.value = State.OPENING; why = ""; dressed = false
        w.setBackgroundColor(Color.rgb(0x0D, 0x0A, 0x08))
        w.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            userAgentString = agent(userAgentString)
            useWideViewPort = true; loadWithOverviewMode = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
            allowFileAccess = false; allowContentAccess = true   // content: only for what the person picks to send
            mediaPlaybackRequiresUserGesture = true
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "https" && u.host == HOST) return false
                // a link in a chat opens where the person's links open; nothing else is followed from here
                if (request.isForMainFrame && request.hasGesture() && (u.scheme == "https" || u.scheme == "http"))
                    runCatching { app.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { dressed = false }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) fail("WhatsApp's page didn't open: ${error.description}")
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { if (view === page) drop(); return true }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                val ask = pickFiles ?: return false
                ask(params, callback); return true
            }
            // the microphone and the camera: eumessages has neither permission, and asks for neither
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        page = w
        roomFor(w)
        w.loadUrl(HOME)
        main.removeCallbacks(watch); main.postDelayed(watch, 500)
        return w
    }

    /** Not on the screen it still needs a size: a page with no room draws no chats to find. */
    private fun roomFor(w: WebView) {
        if (w.parent != null) return
        val m = w.resources.displayMetrics
        w.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, m.widthPixels, m.heightPixels)
    }

    private fun fail(words: String) { why = words; _state.value = State.FAILED; _chat.value = false }

    /** Looks at how the page stands, twice a second while it is here; puts our script in; lets the page go when it is idle. */
    private val watch = object : Runnable {
        override fun run() {
            val w = page ?: return
            if (!showing && asks.isEmpty() && now() - usedAt > IDLE) { drop(); return }
            main.postDelayed(this, if (showing || asks.isNotEmpty() || _state.value == State.OPENING) 500 else 5_000)
            if (_state.value == State.FAILED) return
            if (!dressed) {
                if (Uri.parse(w.url ?: "").host != HOST) return
                val script = script(w.context) ?: return
                w.evaluateJavascript("if (document.documentElement && document.head) { $script\n; 'on' }") { if (it == "\"on\"") dressed = true }
                return
            }
            w.evaluateJavascript("window.__eu ? __eu.state() : 'gone'") { said(w, it) }
            for ((id, ask) in asks) if (ask.begun) w.evaluateJavascript("window.__eu ? __eu.told(${JSONObject.quote(id)}) : ''") { r -> word(r).takeIf { it.isNotEmpty() }?.let { ask.answer(id, it) } }
            else if (_state.value == State.IN || now() - ask.since > 30_000) {
                ask.begun = true
                w.evaluateJavascript("window.__eu && __eu.${ask.op}(${JSONObject.quote(id)}, ${ask.job})", null)
            }
        }
    }

    private fun said(w: WebView, raw: String?) {
        if (w !== page) return
        val s = word(raw)
        if (s == "gone") { dressed = false; return }
        val signedIn = s.startsWith("in")
        _chat.value = s.endsWith(" chat")
        _state.value = if (signedIn) State.IN else State.OUT
        val c = w.context
        val was = linking(c)
        if (signedIn && was.isNotEmpty()) {
            prefs(c).edit().remove("linking").apply()
            remember(c, was)
            CookieManager.getInstance().flush()
        }
    }

    private fun word(raw: String?): String = runCatching { JSONTokener(raw ?: "").nextValue() as? String }.getOrNull().orEmpty()
    private var scriptText: String? = null
    private fun script(c: Context): String? = scriptText ?: runCatching { c.assets.open("waweb.js").use { it.readBytes().decodeToString() } }.getOrNull()?.also { scriptText = it }

    private fun drop() {
        main.removeCallbacks(watch)
        page?.let { w -> (w.parent as? ViewGroup)?.removeView(w); runCatching { w.stopLoading(); w.destroy() } }
        page = null; dressed = false; _chat.value = false; _state.value = State.OFF
    }

    /** The page, to be drawn on the screen. Null when this phone has no web engine. Main thread. */
    fun show(c: Context): View? {
        showing = true
        val w = open(c.applicationContext) ?: return null
        (w.parent as? ViewGroup)?.removeView(w)
        w.onResume()
        return w
    }

    /** Off the screen again; it stays for a little while, for what is being sent or looked at next. */
    fun hide() {
        showing = false; usedAt = now(); pickFiles = null
        page?.let { w -> (w.parent as? ViewGroup)?.removeView(w); roomFor(w) }
    }

    fun again(c: Context) { main.post { drop(); open(c.applicationContext) } }
    fun back() { page?.evaluateJavascript("window.__eu && __eu.back()", null); _chat.value = false }

    // ── asking the page for one thing ───────────────────────────────────────

    private class Ask(val op: String, val job: JSONObject, val since: Long, val answer: (String, String) -> Unit) { @Volatile var begun = false }
    private val asks = ConcurrentHashMap<String, Ask>()
    private var n = 0L

    private fun ask(app: Context, op: String, job: JSONObject, patience: Long, then: (String) -> Unit) = main.post {
        val id = "a${++n}"
        val done: (String, String) -> Unit = { i, r -> if (asks.remove(i) != null) { usedAt = now(); then(r) } }
        val ask = Ask(op, job, now(), done)
        asks[id] = ask
        if (open(app) == null) { done(id, "no-page"); return@post }
        main.removeCallbacks(watch); main.post(watch)
        // begun and never answered is not known to have stayed; never begun is known not to have gone
        main.postDelayed({ done(id, if (ask.begun) "not-confirmed" else "no-page") }, patience)
    }

    // ── reading one chat (WaPage, WaReading) ────────────────────────────────

    private val _unreadThere = MutableStateFlow<Map<Long, Int>>(emptyMap())
    /** What the page last said of each conversation's unread count in WhatsApp (conversation id → count); absent = not known. */
    val unreadThere: StateFlow<Map<Long, Int>> = _unreadThere
    private val readAt = ConcurrentHashMap<Long, Long>()
    private val reader = java.util.concurrent.Executors.newSingleThreadExecutor()

    /**
     * Reads [conv] on the page, at most every 20 seconds, and lands what it shows (Store.mergePage). [mayOpen] = the
     * person chose "also mark read in other apps": a chat still unread in WhatsApp may then be opened there, which
     * shows the other side it was read. Without it such a chat is not opened; only its count is learnt.
     */
    fun read(c: Context, conv: com.eumeter.eumessages.Conv, mayOpen: Boolean) {
        // the page on the screen is the person's: nothing is opened or closed under their hand
        if (!canSend(conv.pkg) || conv.title.isBlank() || showing) return
        val t = now()
        if ((readAt[conv.id] ?: Long.MIN_VALUE / 2) > t - 20_000) return
        readAt[conv.id] = t
        val app = c.applicationContext
        ask(app, "read", JSONObject().put("title", conv.title).put("phone", conv.addr).put("open", mayOpen), PATIENCE) { r ->
            if (r.startsWith("{")) reader.execute { runCatching { land(app, conv.id, r) } }
        }
    }

    private fun land(app: Context, conv: Long, json: String) {
        val r = WaReading.parse(json, dayFirst(), java.time.ZoneId.systemDefault()) ?: return
        if (r.unread >= 0) _unreadThere.value = _unreadThere.value + (conv to r.unread)
        val store = Store.get(app)
        if (r.opened && r.seen.isNotEmpty()) store.mergePage(conv, r.seen, r.pictures)
        // read in WhatsApp: read here too (the rule "reading at the source comes back here")
        if (r.unread == 0 && (store.conv(conv)?.unread ?: 0) > 0) store.markRead(conv)
        if (r.unread >= 0) store.bump()
    }

    /** The phone's own order of day and month, which the page (in the phone's language) writes its dates in. */
    private fun dayFirst(): Boolean = runCatching {
        val p = (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT) as java.text.SimpleDateFormat).toPattern()
        p.indexOf('d') < p.indexOf('M')
    }.getOrDefault(true)

    /** The chat called [title] on the page in view. */
    fun openChat(c: Context, title: String, phone: String, failed: (String) -> Unit) =
        ask(c.applicationContext, "open", JSONObject().put("title", title).put("phone", phone), PATIENCE) { if (it != "ok") failed(words(it)) }

    /**
     * Sends [row]'s words in its conversation. The work is the system's to keep alive ([SendWork]), so leaving
     * eumessages, or a message whose time comes while it is closed, does not stop it half way.
     */
    fun send(c: Context, row: Long): Boolean = runCatching {
        WorkManager.getInstance(c).enqueueUniqueWork(
            "waweb-$row", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SendWork>()
                .setInputData(androidx.work.workDataOf("row" to row))
                // before Android 12 "at once" would need a standing notification; there it goes as ordinary work
                .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
        wake(c)
    }.isSuccess

    class SendWork(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val row = inputData.getLong("row", -1)
            val c = applicationContext
            val store = Store.get(c)
            // a run the system started over after cutting one short: the first may have sent it, so it is not sent again
            if (runAttemptCount > 0) { store.sendResult(row, false); return Result.success() }
            val (conv, text) = store.outgoing(row) ?: return Result.success()      // taken back meanwhile
            val done = CountDownLatch(1)
            var r = "no-page"
            ask(c, "send", JSONObject().put("title", conv.title).put("phone", conv.addr).put("text", text), PATIENCE) { r = it; done.countDown() }
            done.await(PATIENCE + 5_000, TimeUnit.MILLISECONDS)
            store.sendResult(row, r == "ok")
            if (r != "ok") Notifier.note(c, store, conv.id, words(r))
            return Result.success()
        }
    }

    private fun now() = android.os.SystemClock.elapsedRealtime()

    /** The step that failed, said plainly (the desktop's Web.why, in the phone's words). */
    internal fun words(code: String): String = when (code.substringBefore(':')) {
        "no-page" -> "WhatsApp's page didn't open, so this wasn't sent."
        "signed-out" -> "WhatsApp's page is no longer linked, so this wasn't sent. Link it again in Settings."
        "no-chat" -> "WhatsApp's page has no chat by this name, so this wasn't sent."
        "two-chats" -> "WhatsApp's page has more than one chat by this name, so this wasn't sent: it could have gone to the wrong one."
        "wrong-chat" -> "WhatsApp's page didn't open this chat, so this wasn't sent."
        "no-box" -> "WhatsApp's page has no box to write in for this chat, so this wasn't sent."
        "half-written" -> "WhatsApp's page already holds words you hadn't sent in this chat, so this wasn't sent."
        "not-written" -> "WhatsApp's page didn't take the words, so this wasn't sent."
        "not-confirmed" -> "WhatsApp's page took the words but didn't show them going. Look there before sending again."
        else -> "WhatsApp's page couldn't send this."
    }
}
