package com.eumeter.euview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.webkit.WebViewAssetLoader
import com.eumeter.ui.files.FileSource
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * THE WEB ENGINES' HOST (docs/EUVIEW.md, "Engines"; EUVIEW_BASE.md route C).
 *
 * pdf.js and foliate-js are upstream engines fetched at pinned releases by
 * `euview/fetch.sh` (outside the repo) and shipped as assets. Each runs in a
 * WebView that can reach exactly two things, both answered from inside the
 * app by [WebViewAssetLoader] in `shouldInterceptRequest`:
 *
 *  - `https://appassets.androidplatform.net/assets/…` — euview's own host
 *    pages (assets/host) and the engines' files (assets/engines);
 *  - `…/doc/<token>` — the one file being shown, streamed from its
 *    content:// grant (or its bytes, for a file inside an archive).
 *
 * Every other request is answered with an empty 404 before it could leave:
 * no socket, no network (and euview has no INTERNET permission at all), no
 * file:// or content:// access from the page. Links out of a document come
 * to euview as a message, and go to the person's own choice of app.
 *
 * The page talks back through ONE method, [EngineBridge.post]: a message
 * type and a JSON object. euview talks to it with `window.euHost.…` calls.
 */
object Engines {
    const val ORIGIN = "https://appassets.androidplatform.net"

    /** Whether `fetch.sh`'s files for [engine] ("pdfjs", "foliate") were built into this APK. */
    fun present(ctx: Context, engine: String): Boolean = present.getOrPut(engine) {
        runCatching { ctx.assets.list("engines/$engine")?.isNotEmpty() == true }.getOrDefault(false)
    }
    private val present = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** A Compose colour as CSS `#rrggbb`. */
    fun css(c: Color): String = String.format("#%06X", c.toArgb() and 0xFFFFFF)

    /** [s] as a JavaScript string literal. */
    fun js(s: String): String = JSONObject.quote(s)

    /**
     * A WebView shut down to one engine page: scripts on (the engine is
     * JavaScript), and nothing else — no file or content access, no storage,
     * no location, no windows, no zoom of its own (the engines zoom their
     * pages), and every request answered from inside the app.
     */
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    fun webView(
        ctx: Context,
        source: FileSource,
        docMime: String,
        ground: Color,
        bridge: EngineBridge,
        onGone: () -> Unit,
        /** More of the app's own answers by path prefix (the office engine's pages: "/office/"). */
        extra: Map<String, WebViewAssetLoader.PathHandler> = emptyMap(),
        /** Told when a page has loaded (the office pages are the engine's: euview hooks into them then). */
        onPage: (WebView) -> Unit = {},
    ): WebView {
        val token = java.util.UUID.randomUUID().toString()
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", AssetHandler(ctx.applicationContext))
            .addPathHandler("/doc/", DocHandler(ctx.applicationContext, source, docMime, token))
            .apply { extra.forEach { (prefix, h) -> addPathHandler(prefix, h) } }
            .build()
        return WebView(ctx).apply {
            // said outright: a web view with no size of its own (Compose gives none) lays its PAGE out 0 high
            // ("wrap content"), so a host that fills its window has no height and pdf.js draws no page: every PDF
            // stood blank (found 2026-12-20 taking the store's pictures)
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                blockNetworkImage = false // images come from inside the app, through the loader
                domStorageEnabled = false
                @Suppress("DEPRECATION")
                databaseEnabled = false
                setGeolocationEnabled(false)
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = true
                if (android.os.Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = false
            }
            setBackgroundColor(ground.toArgb().let { if (it == 0) AColor.BLACK else it })
            addJavascriptInterface(bridge, "euview")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                    (if (request.url.toString().startsWith("$ORIGIN/")) loader.shouldInterceptRequest(request.url) else null)
                        ?: notFound()

                // the page never navigates: links are handled by the engine page and euview
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                override fun onPageFinished(view: WebView, url: String?) { onPage(view) }

                // A huge scanned PDF can make the system kill the page's renderer (Zotero Android met it,
                // 2026-11-18). Say so and let the viewer offer to reload, instead of taking euview down.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    onGone()
                    return true
                }
            }
            tag = token
        }
    }

    /** The address of the open document inside the page ([webView] serves it). */
    fun docUrl(view: WebView): String = "$ORIGIN/doc/${view.tag}"

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not here", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    /** The app's assets, with types the engines need (module scripts must be text/javascript, wasm application/wasm). */
    private class AssetHandler(private val ctx: Context) : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse? {
            if (path.contains("..")) return null
            val stream = runCatching { ctx.assets.open(path) }.getOrNull() ?: return null
            return WebResourceResponse(mimeOf(path), if (isText(path)) "utf-8" else null, 200, "OK",
                mapOf("Cache-Control" to "no-cache"), stream)
        }
    }

    /** The one document, by its token. */
    private class DocHandler(
        private val ctx: Context,
        private val source: FileSource,
        private val mime: String,
        private val token: String,
    ) : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse? {
            if (path != token) return null
            val src = source
            val stream: InputStream = when (src) {
                is UriSource -> runCatching { ctx.contentResolver.openInputStream(src.uri) }.getOrNull()
                else -> runCatching { ByteArrayInputStream(src.read(Int.MAX_VALUE)) }.getOrNull()
            } ?: return null
            val headers = buildMap {
                put("Cache-Control", "no-store")
                source.size?.let { put("Content-Length", it.toString()) }
            }
            return WebResourceResponse(mime, null, 200, "OK", headers, stream)
        }
    }

    fun mimeOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "wasm" -> "application/wasm"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "jpg", "jpeg" -> "image/jpeg"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "woff2" -> "font/woff2"
        else -> "application/octet-stream" // pdf.js's cmaps (.bcmap), fonts (.pfb), colour profiles (.icc)
    }

    private fun isText(path: String) = mimeOf(path).let { it.startsWith("text/") || it == "application/json" || it == "image/svg+xml" }
}

/**
 * The page's one way back to euview: [post] (type, JSON object), handed to
 * [onMessage] on the main thread. Only euview's own pages are ever loaded
 * into an engine WebView, and they cannot navigate away.
 */
class EngineBridge(private val onMessage: (type: String, data: JSONObject) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun post(type: String, json: String) {
        val data = runCatching { JSONObject(json) }.getOrElse { JSONObject() }
        main.post { onMessage(type, data) }
    }
}

/** A link out of a document: to the person's own choice of app (never forced to a family app). */
fun openLinkElsewhere(ctx: Context, url: String) {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
    if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto", "tel")) return
    val view = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
    runCatching { ctx.startActivity(android.content.Intent.createChooser(view, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
