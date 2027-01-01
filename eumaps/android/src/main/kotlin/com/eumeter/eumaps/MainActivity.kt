package com.eumeter.eumaps

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * eumaps on Android: the one eumaps engine (eumaps/web, bundled as this APK's
 * assets) in a WebView, plus the parts a phone app owns. See build.gradle.kts.
 *
 * The page is served from a private https origin (appassets.androidplatform.net,
 * the host Android reserves for exactly this), so IndexedDB, fetch and the
 * secure-context APIs (geolocation, clipboard) behave as on the web. Nothing
 * reads files off the device: file and content access stay off.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null
    /** The page's identification for Transitous (route.js TRANSIT_CLIENT), handed over at start. */
    @Volatile private var transitClient: String? = null
    /**
     * The live feeds (GTFS-Realtime) of the cities kept on this phone, as the page handed them over: the only
     * addresses [realtimeFeed] fetches, each with the headers its operator asks for (from [FEED_HEADERS] only).
     */
    @Volatile private var realtimeUrls: Map<String, Map<String, String>> = emptyMap()
    private val ground = Color.parseColor("#14110E")
    /** "eumaps/0.1.0 (+https://jimbonesgit.github.io/eumaps-layer/)": the app and its page, nothing about the person. */
    private val feedUserAgent: String by lazy {
        val v = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "0"
        "eumaps/$v (+$FEED_CONTACT)"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Debug builds only: lets Chrome's DevTools (chrome://inspect, over USB) open the
        // page, so the one engine can be tested on the phone itself. Never in release.
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        // Edge to edge (forced from Android 15): the bars and the keyboard are
        // padding around the page, so nothing hides under them.
        root = FrameLayout(this).apply {
            setBackgroundColor(ground)
            setOnApplyWindowInsetsListener { v, insets -> padFor(v, insets); insets }
        }
        setContentView(root)
        // "Record where I go", if the person turned it on: its requests are set up again (an update or a force stop drops them).
        LocationRecorder.start(applicationContext)
        web = newWebView()
        // Opened from a geo: link (the family's map tiles, an address tapped in another app):
        // start there. Otherwise see [startUrl]: a fresh start opens clean, a return resumes.
        web.loadUrl(geoUrl(intent) ?: navUrl(intent) ?: openNowUrl(intent) ?: shortcutUrl(intent) ?: startUrl(savedInstanceState))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (geoUrl(intent) ?: navUrl(intent) ?: openNowUrl(intent) ?: shortcutUrl(intent))?.let { web.loadUrl(it) } // the same page with a new #state: the page follows it without a reload
    }

    /**
     * The home-screen widget's door (Widget.kt): the page where the map last
     * was, with its own Open now filter on and the nearest first — set
     * through the URL as any link would (state.js: f=open, s=nearest).
     * Whatever was searched or open before is not carried in.
     */
    private fun openNowUrl(intent: Intent?): String? {
        if (intent?.action != ACTION_OPEN_NOW) return null
        val parts = mutableListOf("f=open", "s=nearest")
        lastUrl().substringAfter('#', "").split('&').firstOrNull { it.startsWith("v=") }?.let { parts += it }
        if (locationReady()) parts += "here=1" // "open now" is open now near YOU, when location is allowed and on
        return "$ORIGIN/index.html#" + parts.joinToString("&")
    }

    /**
     * "Navigate to …" from another app — google.navigation:q=51.34,12.37&mode=w, or q=an address.
     * The link goes to the page whole (`nav=`): the page reads it (plain.js parseNavLink — one
     * engine) and opens the destination's card with Getting there on show. The map view the
     * page last had rides along, so a first start has somewhere to stand.
     */
    private fun navUrl(intent: Intent?): String? {
        val uri = intent?.data ?: return null
        if (intent.action != Intent.ACTION_VIEW || uri.scheme != "google.navigation") return null
        val parts = mutableListOf("nav=" + Uri.encode(uri.toString()))
        lastUrl().substringAfter('#', "").split('&').firstOrNull { it.startsWith("v=") }?.let { parts += it }
        return "$ORIGIN/index.html#" + parts.joinToString("&")
    }

    /**
     * The launcher's long-press shortcuts (res/xml/shortcuts.xml): "Search here" — the map where
     * it last was (around you, when location is allowed and on), the search box ready; "Saved" —
     * the list of saved places. Doors only: the page acts on `find=1` / `saved=1` once.
     */
    private fun shortcutUrl(intent: Intent?): String? {
        val door = when (intent?.action) { ACTION_SEARCH_HERE -> "find=1"; ACTION_SAVED -> "saved=1"; else -> return null }
        val parts = mutableListOf(door)
        lastUrl().substringAfter('#', "").split('&').firstOrNull { it.startsWith("v=") }?.let { parts += it }
        return "$ORIGIN/index.html#" + parts.joinToString("&")
    }

    /**
     * A geo: link as the page's own URL: geo:51.34,12.37?z=15 shows that spot,
     * geo:0,0?q=pizza (or ?q=51.34,12.37(Name)) searches or shows what q names.
     * geo:0,0 with nothing else is just "open the map": null, so the last view returns.
     */
    private fun geoUrl(intent: Intent?): String? {
        val uri = intent?.data ?: return null
        if (intent.action != Intent.ACTION_VIEW || uri.scheme != "geo") return null
        val ssp = uri.schemeSpecificPart ?: return null
        val coords = ssp.substringBefore('?').substringBefore(';').split(',')
        var lat = coords.getOrNull(0)?.toDoubleOrNull()
        var lon = coords.getOrNull(1)?.toDoubleOrNull()
        val params = ssp.substringAfter('?', "").split('&').mapNotNull { val i = it.indexOf('='); if (i > 0) it.substring(0, i) to Uri.decode(it.substring(i + 1)) else null }.toMap()
        var query = params["q"]?.trim().orEmpty()
        // q=lat,lon(Label): a pin, not a search.
        Regex("^(-?\\d+(?:\\.\\d+)?),\\s*(-?\\d+(?:\\.\\d+)?)(?:\\s*\\((.*)\\))?$").find(query)?.let { m ->
            lat = m.groupValues[1].toDoubleOrNull(); lon = m.groupValues[2].toDoubleOrNull(); query = ""
        }
        val here = lat != null && lon != null && !(lat == 0.0 && lon == 0.0) && lat!! in -90.0..90.0 && lon!! in -180.0..180.0
        if (!here && query.isEmpty()) return null
        val zoom = params["z"]?.toDoubleOrNull()?.coerceIn(3.0, 19.0) ?: 15.0
        val parts = mutableListOf<String>()
        if (query.isNotEmpty()) parts += "q=" + Uri.encode(query)
        if (here) parts += "v=%.5f,%.5f,%.2f".format(java.util.Locale.ROOT, lat, lon, zoom)
        else lastUrl().substringAfter('#', "").split('&').firstOrNull { it.startsWith("v=") }?.let { parts += it } // search where the map already was
        return "$ORIGIN/index.html#" + parts.joinToString("&")
    }

    /**
     * What a start opens with. The page keeps everything (query, chips, map view, the open
     * place) in its URL, and that URL is remembered — but a search is something a person
     * makes, never something the app opens with (Jim, 2026-11-17: "always opens with a
     * search for Nepali" — the last query, restored on every launch).
     *
     *  - A RETURN — Android rebuilt the activity it had put away (savedInstanceState is
     *    there) and the app was in use within the last half hour, e.g. coming back from the
     *    Google Maps hand-off: exactly where it was.
     *  - A FRESH START — anything else: the map where it last was, and nothing more. The URL
     *    is marked `start=cold`; the page (state.js) keeps only the view from it.
     */
    private fun startUrl(saved: Bundle?): String {
        val last = lastUrl()
        val recent = System.currentTimeMillis() - getPreferences(MODE_PRIVATE).getLong(KEY_URL_AT, 0L) < RESUME_WINDOW_MS
        if (saved != null && recent) return last
        // A fresh start with location allowed and on: the map opens where the person IS (Jim, 2026-11-20:
        // "opening the app after a while should centre on where you actually are"). Never a prompt:
        // only a permission given earlier, on a tap of ◎, is used.
        val here = if (locationReady()) "&here=1" else ""
        val base = last.replace(Regex("[&]?here=1"), "")
        return when {
            '#' in base && "start=cold" !in base -> "$base&start=cold$here"
            '#' in base -> "$base$here"
            here.isNotEmpty() -> "$base#start=cold$here"
            else -> base
        }
    }

    /** Location already allowed (on an earlier tap of ◎) AND switched on in the phone: the map may go to you by itself. */
    private fun locationReady(): Boolean {
        if (!hasLocation()) return false
        val lm = getSystemService(LOCATION_SERVICE) as? android.location.LocationManager ?: return false
        return runCatching { lm.isLocationEnabled }.getOrDefault(false)
    }

    private fun lastUrl(): String =
        getPreferences(MODE_PRIVATE).getString(KEY_URL, null)?.takeIf { it.startsWith(ORIGIN) } ?: "$ORIGIN/index.html"

    private fun rememberUrl() {
        web.url?.takeIf { it.startsWith(ORIGIN) }?.let { getPreferences(MODE_PRIVATE).edit().putString(KEY_URL, it).putLong(KEY_URL_AT, System.currentTimeMillis()).apply() }
    }

    private fun newWebView(): WebView {
        val view = WebView(this).apply {
            setBackgroundColor(ground)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true          // IndexedDB: the tile cache and settings
                setGeolocationEnabled(true)       // the page still asks; Android still prompts
                setSupportMultipleWindows(false)  // the page opens outside links through the bridge (open)
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = true
                // The page reads this to know it runs in the app (no service worker,
                // native copy). Appended, so the WebView's own version stays visible.
                userAgentString = "$userAgentString eumaps-android/${BuildInfo.VERSION}"
            }
            webViewClient = Client()
            webChromeClient = Chrome()
            addJavascriptInterface(Bridge(), "EumapsAndroid")
        }
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return view
    }

    private fun padFor(v: View, insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
    }

    /** When the app was last put away: back after [RESUME_WINDOW_MS], the map comes back to where the person is. */
    private var pausedAt = 0L

    override fun onPause() {
        rememberUrl()
        here?.cancel(); here = null // nothing is asked of the phone's location while eumaps is put away
        pausedAt = System.currentTimeMillis()
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        askHere() // where the person is, asked at once, before the page is even read; the dot is right again after a while away
        if (pausedAt > 0 && System.currentTimeMillis() - pausedAt > RESUME_WINDOW_MS && locationReady()) {
            web.evaluateJavascript("window.__eumapsHere && window.__eumapsHere()", null)
        }
        pausedAt = 0L
        tellRecord() // back from Android's settings ("Allow all the time"): the page learns what changed
        // whether eusync's Nearby opens things on the computer: asked off the main thread, read by the page's card
        Thread { nearbyOpen = runCatching { com.eumeter.seam.EuNearby.offers(applicationContext, com.eumeter.common.LinkFrames.OPEN) }.getOrDefault(false) }.start()
    }

    /** eusync's Nearby has "Open on the other device" on (docs/DEVICE_LINK.md L1); asked at every return. */
    @Volatile private var nearbyOpen = false

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** Back closes what is open on the page first (a place, settings, filters), then steps back through searches. */
    @Deprecated("Activity back handling; fine through targetSdk 35 without enableOnBackInvokedCallback")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.__eumapsBack && window.__eumapsBack()) ? 'closed' : ''") { r ->
            when {
                r == "\"closed\"" -> Unit
                web.canGoBack() -> web.goBack()
                else -> finish()
            }
        }
    }

    // ── serving the bundled app ────────────────────────────────────────────
    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url
            return when {
                u.host == HOST -> asset((u.path ?: "/").trimStart('/').ifEmpty { "index.html" }, cors = false)
                // The pinned MapLibre the page names (same bytes its integrity hashes check).
                u.host == "unpkg.com" && (u.path ?: "").startsWith("/maplibre-gl@5.6.0/dist/") -> asset("vendor" + u.path, cors = true)
                // Live delays from Transitous (only ever asked by the page, on a tap, with its switch on):
                // sent with the app's identification as User-Agent, which Transitous asks for and a page cannot set.
                u.host == TRANSITOUS_HOST && request.method == "GET" -> transitClient?.let { transitous(request, it) }
                // A city's own live feed (asked by the page only while a journey or a stop's board is open):
                // fetched here because an operator's address seldom lets a web page read it (CORS).
                request.method == "GET" && u.scheme == "https" && u.toString() in realtimeUrls -> realtimeFeed(request, realtimeUrls[u.toString()].orEmpty())
                else -> null
            }
        }

        /**
         * Android may end the page's renderer to free memory (a map is heavy). Unhandled,
         * that takes the whole app down; instead build a fresh page and reopen it exactly
         * where it was — the URL holds the state.
         */
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            if (view !== web) return true
            val url = view.url?.takeIf { it.startsWith(ORIGIN) } ?: lastUrl()
            root.removeView(view)
            view.destroy()
            web = newWebView()
            web.loadUrl(url)
            return true
        }

        /** The app's own pages stay in; everything else (Google Maps, OpenStreetMap, websites) opens in its own app. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host == HOST) return false
            openOutside(request.url)
            return true
        }
    }

    /** The same GET the page made, with User-Agent = the page's identification line; any failure answers 502 (the page sets the server aside). */
    private fun transitous(request: WebResourceRequest, client: String): WebResourceResponse {
        val headers = mutableMapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        return try {
            val c = URL(request.url.toString()).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", client)
            c.setRequestProperty("Accept", request.requestHeaders["Accept"] ?: "application/json")
            val code = c.responseCode
            if (code in 300..399 || code < 100) { c.disconnect(); return WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", headers, "".byteInputStream()) }
            val type = c.contentType ?: "application/json"
            val mime = type.substringBefore(';').trim()
            val charset = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1)?.trim() ?: "utf-8"
            val body = (if (code >= 400) c.errorStream else c.inputStream) ?: "".byteInputStream()
            WebResourceResponse(mime, charset, code, c.responseMessage?.takeIf { it.isNotBlank() } ?: "Status", headers, body)
        } catch (_: IOException) {
            WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", headers, "".byteInputStream())
        }
    }

    /**
     * One live feed, as plain bytes; any failure answers 502 (the page keeps the timetable's times). Sent with what
     * operators ask clients for: a User-Agent naming the app and its page ([feedUserAgent] — never the person), and
     * the city's own headers from the catalogue (Entur's ET-Client-Name). gzip is asked for and undone by
     * HttpURLConnection itself.
     */
    private fun realtimeFeed(request: WebResourceRequest, extra: Map<String, String>): WebResourceResponse {
        val headers = mutableMapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        return try {
            val c = URL(request.url.toString()).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", feedUserAgent)
            c.setRequestProperty("Accept", "application/x-protobuf, application/octet-stream")
            for ((k, v) in extra) c.setRequestProperty(k, v)
            val code = c.responseCode
            if (code in 300..399 || code < 100) { c.disconnect(); return WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", headers, "".byteInputStream()) }
            val body = (if (code >= 400) c.errorStream else c.inputStream) ?: "".byteInputStream()
            WebResourceResponse("application/octet-stream", null, code, c.responseMessage?.takeIf { it.isNotBlank() } ?: "Status", headers, body)
        } catch (_: IOException) {
            WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", headers, "".byteInputStream())
        }
    }

    private fun asset(path: String, cors: Boolean): WebResourceResponse {
        val headers = mutableMapOf("Cache-Control" to "no-cache")
        if (cors) headers["Access-Control-Allow-Origin"] = "*"
        return try {
            WebResourceResponse(mimeFor(path), "utf-8", 200, "OK", headers, assets.open(path))
        } catch (_: IOException) {
            WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, "".byteInputStream())
        }
    }

    private fun mimeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "webmanifest" -> "application/manifest+json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "ico" -> "image/x-icon"
        else -> "application/octet-stream"
    }

    private fun openOutside(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // A geo: link is "this spot, in any map app": the phone's chooser, without eumaps
        // itself (it answers geo: links too, and would only open the place it came from).
        if (uri.scheme == "geo") {
            val chooser = Intent.createChooser(view, null)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java)))
            try { startActivity(chooser) } catch (_: ActivityNotFoundException) { }
            return
        }
        // A Google Maps link goes to the Google Maps app when it is installed (the place card,
        // its reviews and hours), never to whichever browser the system picks for google.com.
        val host = uri.host ?: ""
        if ((host.endsWith("google.com") && (uri.path ?: "").startsWith("/maps")) || host == "maps.app.goo.gl") {
            try { startActivity(Intent(view).setPackage(GOOGLE_MAPS)); return } catch (_: ActivityNotFoundException) { }
        }
        try {
            startActivity(view)
        } catch (_: ActivityNotFoundException) {
            // Nothing on the phone opens it; the page stays as it is.
        }
    }

    // ── location: asked on the tap of ◎, never before ──────────────────────
    private inner class Chrome : WebChromeClient() {
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            if (hasLocation()) { callback.invoke(origin, true, false); return }
            pendingGeo = origin to callback
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
        }
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_FG || requestCode == REQ_RECORD_BG) { tellRecord(); return }
        if (requestCode != REQ_LOCATION) return
        val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        pendingGeo?.let { (origin, cb) -> cb.invoke(origin, granted, false) }
        pendingGeo = null
        if (granted) askHere() // allowed on this tap of ◎: what the phone knows, at once (HereNow)
    }

    /** The round of location questions the page asked for (HereNow.ask); ended when the app is put away. */
    private var here: HereNow.Asking? = null

    /** The best answer of the round under way: the page may not be there yet when it comes. */
    @Volatile private var hereNow: HereNow.Known? = null
    private var hereAskedAt = 0L

    /**
     * Only where location is already allowed and on: one fresh answer from every provider, each going to the page
     * as it comes. Asked the moment the app comes to the front, not when the page is ready to ask: the page then
     * finds the answer waiting ([Bridge.lastPlace]). A round just begun is not begun again.
     */
    private fun askHere() {
        if (!locationReady()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (here != null && now - hereAskedAt < 15_000) { placeNow()?.let(::tellHere); return }
        here?.cancel()
        hereAskedAt = now
        placeNow()?.let(::tellHere)
        here = HereNow.ask(applicationContext) { k ->
            hereNow = HereNow.best(listOfNotNull(hereNow, k), System.currentTimeMillis())
            tellHere(k)
        }
    }

    private fun tellHere(k: HereNow.Known) { if (::web.isInitialized) web.evaluateJavascript("window.__eumapsFix && window.__eumapsFix(${k.json()})", null) }

    /** Where the phone most likely is, from everything known by now. */
    private fun placeNow(): HereNow.Known? = HereNow.best(listOfNotNull(hereNow, HereNow.lastKnown(applicationContext)), System.currentTimeMillis())

    // ── "Record where I go" (LocationRecorder): asked by the page, step by step ─────
    // 1. the ordinary location permission (Android's own prompt);
    // 2. "Allow all the time" — on Android 11+ only in Android's settings, so the page explains that
    //    step (in the phone's own words for the choice) BEFORE the button that sends the person there.
    // The page hears every change through window.__eumapsRecord(state).

    private fun allTheTimeLabel(): String? =
        if (Build.VERSION.SDK_INT >= 30) runCatching { packageManager.backgroundPermissionOptionLabel.toString() }.getOrNull() else null

    private fun recordState(): String = LocationRecorder.state(applicationContext, allTheTimeLabel()).toString()

    private fun tellRecord() {
        if (!::web.isInitialized) return
        LocationRecorder.start(applicationContext) // granted just now: recording begins
        web.evaluateJavascript("window.__eumapsRecord && window.__eumapsRecord(${recordState()})", null)
    }

    private fun askRecordForeground() {
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_RECORD_FG)
    }

    private fun askRecordBackground() {
        if (Build.VERSION.SDK_INT >= 29) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_RECORD_BG) else tellRecord()
    }

    // ── what the page asks of the phone ─────────────────────────────────────
    private inner class Bridge {
        /** The page's whole state is its URL; it hands it over on every change. */
        @JavascriptInterface
        fun remember(url: String) {
            if (url.startsWith(ORIGIN)) getPreferences(MODE_PRIVATE).edit().putString(KEY_URL, url).putLong(KEY_URL_AT, System.currentTimeMillis()).apply()
        }

        /** An outside link (Google Maps, a website, a phone number): the phone's apps open it. */
        @JavascriptInterface
        fun open(url: String) {
            val uri = Uri.parse(url)
            if (uri.scheme == "https" || uri.scheme == "http" || uri.scheme == "tel" || uri.scheme == "geo") runOnUiThread { openOutside(uri) }
        }

        /**
         * Read by the page before it draws anything (index.html): where the phone most likely is, so the first picture
         * shows it. "" = location is not allowed or off; "{}" = allowed, but no place is known.
         */
        @JavascriptInterface
        fun lastPlace(): String = if (!locationReady()) "" else placeNow()?.json() ?: "{}"

        /** The page is finding you (opening, or ◎): what the phone last knew, then every way it has, at once. Never a prompt. */
        @JavascriptInterface
        fun locateNow() { runOnUiThread { askHere() } }

        /** Whether the card offers "Open on computer" (eusync's Nearby carries `open`). */
        @JavascriptInterface
        fun nearbyOpen(): Boolean = nearbyOpen

        /** "Open on computer": a place's map address opened there by the person's own browser (eusync carries it). */
        @JavascriptInterface
        fun openOnComputer(url: String, title: String) {
            val uri = Uri.parse(url)
            if (uri.scheme != "https" && uri.scheme != "http") return
            Thread {
                val why = com.eumeter.seam.EuNearby.openOnComputer(applicationContext, url, title.take(200))
                runOnUiThread { android.widget.Toast.makeText(this@MainActivity, why ?: "Opened on your computer", android.widget.Toast.LENGTH_SHORT).show() }
            }.start()
        }

        /** Share a place as plain text: the phone's share sheet (a message, a note, any app that takes text). */
        @JavascriptInterface
        fun share(text: String) {
            runOnUiThread {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                } catch (_: ActivityNotFoundException) { }
            }
        }

        /** The identification line Transitous asks clients for (route.js TRANSIT_CLIENT: app, version, contact — never the person's). */
        @JavascriptInterface
        fun transitClient(line: String) {
            if (line.length in 1..300 && line.all { it in ' '..'~' }) transitClient = line
        }

        /**
         * The live feed addresses of the kept cities (https only, at most 64): the page's whole list, replacing the last.
         * Each entry is { url, headers } (or, from an older page, a plain address); headers off [FEED_HEADERS] are dropped.
         */
        @JavascriptInterface
        fun realtimeFeeds(json: String) {
            realtimeUrls = runCatching {
                val a = org.json.JSONArray(json)
                (0 until minOf(a.length(), 64)).mapNotNull { i ->
                    val o = a.optJSONObject(i)
                    val url = o?.optString("url") ?: a.optString(i)
                    if (!url.startsWith("https://") || url.length >= 2000) return@mapNotNull null
                    val h = o?.optJSONObject("headers")
                    val allowed = buildMap {
                        if (h != null) for (k in h.keys()) {
                            val name = FEED_HEADERS.firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
                            val v = h.optString(k)
                            if (v.length in 1..200 && v.all { it in ' '..'~' }) put(name, v)
                        }
                    }
                    url to allowed
                }.toMap()
            }.getOrDefault(emptyMap())
        }

        /**
         * eumeter's routines (FamilyOffers.kt, PlaceTriggers): the saved places and the
         * Settings switch, handed over whenever either changes. The places' coordinates stay
         * in eumaps; only ids and names are ever told to eumeter, and only while [on].
         */
        @JavascriptInterface
        fun familyPlaces(json: String, on: Boolean) {
            runCatching { PlaceTriggers.handOver(applicationContext, json, on) }
        }

        /** The routines switch as eumeter turned it, not yet taken by the page: "on", "off" or "" (MapsSwitches). */
        @JavascriptInterface
        fun familyPlacesPending(): String = when (runCatching { PlaceTriggers.pending(applicationContext) }.getOrNull()) { true -> "on"; false -> "off"; null -> "" }

        /** A fix the map's location dot received (only while ◎ follows, the app in front): arrivals and departures. */
        @JavascriptInterface
        fun position(lat: Double, lon: Double, accuracy: Double) {
            runCatching { PlaceTriggers.position(applicationContext, lat, lon, accuracy, System.currentTimeMillis()) }
        }

        /** "Record where I go": what is on, what Android allows (LocationRecorder.state). */
        @JavascriptInterface
        fun recordState(): String = this@MainActivity.recordState()

        /** The person said yes: step 1 (Android's location prompt) when needed, else recording starts or waits for step 2. */
        @JavascriptInterface
        fun recordOn() {
            runOnUiThread {
                LocationRecorder.setWanted(applicationContext, true)
                if (!LocationRecorder.hasForeground(applicationContext)) askRecordForeground() else tellRecord()
            }
        }

        /** Step 2, after the page has explained it: Android's "Allow all the time". */
        @JavascriptInterface
        fun recordAllTheTime() { runOnUiThread { askRecordBackground() } }

        /** When Android no longer shows its prompt (declined before): eumaps' page in Android's settings. */
        @JavascriptInterface
        fun recordOpenSettings() {
            runOnUiThread {
                try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } catch (_: ActivityNotFoundException) { }
            }
        }

        /** Off: recording stops at once. */
        @JavascriptInterface
        fun recordOff() { runOnUiThread { LocationRecorder.setWanted(applicationContext, false); tellRecord() } }

        /** "Start again after the phone restarts?": the person's answer (the ask, or the Settings switch). */
        @JavascriptInterface
        fun recordBoot(on: Boolean) { runOnUiThread { LocationRecorder.setStartAtBoot(applicationContext, on); tellRecord() } }

        /** The recorded days, newest first: [{date, count}]. */
        @JavascriptInterface
        fun recordDays(): String = LocationLog.days(applicationContext).toString()

        /** One day's fixes: [[at, lat, lon, accuracy, provider], …]. */
        @JavascriptInterface
        fun recordDay(date: String): String = LocationLog.day(applicationContext, date).toString()

        @JavascriptInterface
        fun recordDeleteDay(date: String) { LocationLog.deleteDay(applicationContext, date) }

        @JavascriptInterface
        fun recordDeleteAll() { LocationLog.deleteAll(applicationContext) }

        /** Copy, the phone's way (the web clipboard needs focus a WebView may not have). */
        @JavascriptInterface
        fun copy(text: String) {
            runOnUiThread {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("eumaps", text))
            }
        }
    }

    private object BuildInfo { const val VERSION = "1" }

    companion object {
        /** "Food open now": what the home-screen widget opens (see [openNowUrl]). */
        const val ACTION_OPEN_NOW = "com.eumeter.eumaps.action.OPEN_NOW"
        /** The launcher shortcuts (res/xml/shortcuts.xml; see [shortcutUrl]). */
        const val ACTION_SEARCH_HERE = "com.eumeter.eumaps.action.SEARCH_HERE"
        const val ACTION_SAVED = "com.eumeter.eumaps.action.SAVED"
        private const val GOOGLE_MAPS = "com.google.android.apps.maps"
        private const val HOST = "appassets.androidplatform.net"
        private const val ORIGIN = "https://$HOST"
        private const val TRANSITOUS_HOST = "api.transitous.org"
        /** Headers a city's catalogue may ask to be sent with its feeds: the same closed list as realtime.js FEED_HEADERS. Never a key. */
        private val FEED_HEADERS = listOf("ET-Client-Name")
        /** Where to read about the app, in the User-Agent of feed requests (realtime.js FEED_USER_AGENT). */
        private const val FEED_CONTACT = "https://jimbonesgit.github.io/eumaps-layer/"
        private const val KEY_URL = "last_url"
        private const val KEY_URL_AT = "last_url_at"
        /** How long after its last use a rebuilt activity still counts as a return (see [startUrl]). */
        private const val RESUME_WINDOW_MS = 30 * 60 * 1000L
        private const val REQ_LOCATION = 7
        private const val REQ_RECORD_FG = 8
        private const val REQ_RECORD_BG = 9
    }
}
