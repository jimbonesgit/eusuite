package com.eumeter.eumaps

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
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
    private val ground = Color.parseColor("#14110E")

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
        web = newWebView()
        // Back where you were: the page keeps everything (query, chips, map view,
        // the open place) in its URL, so the URL is the whole state to restore.
        // Opened from a geo: link (the family's map tiles, an address tapped in another app):
        // start there. Otherwise, back where you were.
        web.loadUrl(geoUrl(intent) ?: lastUrl())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        geoUrl(intent)?.let { web.loadUrl(it) } // the same page with a new #state: the page follows it without a reload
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

    private fun lastUrl(): String =
        getPreferences(MODE_PRIVATE).getString(KEY_URL, null)?.takeIf { it.startsWith(ORIGIN) } ?: "$ORIGIN/index.html"

    private fun rememberUrl() {
        web.url?.takeIf { it.startsWith(ORIGIN) }?.let { getPreferences(MODE_PRIVATE).edit().putString(KEY_URL, it).apply() }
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

    override fun onPause() {
        rememberUrl()
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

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
        if (requestCode != REQ_LOCATION) return
        val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        pendingGeo?.let { (origin, cb) -> cb.invoke(origin, granted, false) }
        pendingGeo = null
    }

    // ── what the page asks of the phone ─────────────────────────────────────
    private inner class Bridge {
        /** The page's whole state is its URL; it hands it over on every change. */
        @JavascriptInterface
        fun remember(url: String) {
            if (url.startsWith(ORIGIN)) getPreferences(MODE_PRIVATE).edit().putString(KEY_URL, url).apply()
        }

        /** An outside link (Google Maps, a website, a phone number): the phone's apps open it. */
        @JavascriptInterface
        fun open(url: String) {
            val uri = Uri.parse(url)
            if (uri.scheme == "https" || uri.scheme == "http" || uri.scheme == "tel" || uri.scheme == "geo") runOnUiThread { openOutside(uri) }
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
        private const val GOOGLE_MAPS = "com.google.android.apps.maps"
        private const val HOST = "appassets.androidplatform.net"
        private const val ORIGIN = "https://$HOST"
        private const val KEY_URL = "last_url"
        private const val REQ_LOCATION = 7
    }
}
