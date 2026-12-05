package com.eumeter.eutube.phone.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.ui.Look.show

/**
 * A page of one of the person's sources, inside eutube: a plain page view in the family's tones.
 * It is the system's WebView, kept as closed as a page view can be: no bridge from the page into
 * the app, no access to files or to other apps' content, no third-party cookies, only http and
 * https, no new windows; its cookies are this app's own and no other browser's. A video on the
 * page can go full screen. Back goes back in the page, then out. "Open in browser" is always in
 * the bar: the person's own browser, whichever that is.
 *
 * It reads nothing out of a page: no scraping, no looking for media addresses. Only when the
 * person follows a link that IS a media file (the page view is handed it as a download of a video
 * or sound kind, or the address shown ends as one) are "Play" and "Play on TV" offered for that
 * address: the address the person chose, nothing found behind their back.
 */
class PhonePageActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var address: TextView
    private lateinit var progress: ProgressBar
    private lateinit var bar: View
    private lateinit var frame: FrameLayout
    private lateinit var mediaRow: LinearLayout
    private var media: String? = null
    private var fullView: View? = null
    private var fullDone: WebChromeClient.CustomViewCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val start = intent.getStringExtra(EXTRA_ADDRESS)
        if (start == null || !isWeb(start)) { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Look.dp(context, 4), 0, Look.dp(context, 8), 0) }
        top.addView(Look.icon(this, R.drawable.eutubephone_clear, R.string.eutubephone_close) { finish() })
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(Look.text(this, 15f, lines = 1).apply { text = intent.getStringExtra(EXTRA_NAME) })
        address = Look.text(this, 12f, R.color.eutubephone_text_muted, lines = 1).apply { setTextIsSelectable(true) }
        words.addView(address)
        top.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Look.icon(this, R.drawable.eutubephone_refresh, R.string.eutubephone_refresh) { web.reload() })
        top.addView(Look.button(this, getString(R.string.eutubephone_open_in_browser)) { Look.openOutside(this, web.url ?: start) })
        bar = top
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 56)))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Look.dp(this, 3)))
        mediaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Look.dp(context, 12), Look.dp(context, 4), Look.dp(context, 12), Look.dp(context, 4)) }
        mediaRow.addView(Look.button(this, getString(R.string.eutubephone_play)) { media?.let { PhonePlayerActivity.open(this, mediaCard(it)) } }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Look.dp(this@PhonePageActivity, 8) })
        mediaRow.addView(Look.button(this, getString(R.string.eutubephone_play_on_tv)) { media?.let { PhoneRemoteActivity.playOn(this, mediaCard(it), false) } })
        mediaRow.show(false)
        root.addView(mediaRow)
        frame = FrameLayout(this)
        web = WebView(this)
        frame.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        web.setBackgroundColor(Look.color(this, R.color.eutubephone_ground))
        web.settings.apply {
            javaScriptEnabled = true                 // pages need it; nothing of ours is reachable from it (no addJavascriptInterface anywhere)
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setGeolocationEnabled(false)
            @Suppress("DEPRECATION") saveFormData = false
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = true; displayZoomControls = false
            useWideViewPort = true; loadWithOverviewMode = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !isWeb(request.url.toString())   // anything that is not a web address goes nowhere
            @Suppress("OVERRIDE_DEPRECATION") override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = !isWeb(url)
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { address.text = url; named(url.takeIf { endsAsMedia(it) }) }
            override fun onPageFinished(view: WebView, url: String) { address.text = url }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, percent: Int) { progress.progress = percent; progress.show(percent < 100) }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view; fullDone = callback
                frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                view.setBackgroundColor(Color.BLACK)
                web.show(false); bar.show(false)
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            override fun onHideCustomView() = leaveFull()
            // A page asking for the camera, the microphone or where the phone is gets no answer but no.
            override fun onPermissionRequest(request: android.webkit.PermissionRequest) = request.deny()
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: android.webkit.GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        }
        // A page's download is the person's browser's business, not this view's.
        web.setDownloadListener { url, _, _, mime, _ ->
            if (!isWeb(url)) return@setDownloadListener
            val kind = mime.orEmpty().lowercase()
            if (kind.startsWith("video/") || kind.startsWith("audio/") || kind.contains("mpegurl") || kind.contains("dash+xml") || endsAsMedia(url)) named(url) else Look.openOutside(this, url)
        }
        if (saved == null || web.restoreState(saved) == null) web.loadUrl(start)
    }

    /** The person followed a link that is a media file: playing it is offered, here and on a TV that takes addresses. */
    private fun named(address: String?) {
        media = address?.takeIf { it.length <= 2048 }
        mediaRow.show(media != null)
    }

    private fun mediaCard(address: String) = com.eumeter.eutube.phone.core.Card(videoId = address, title = intent.getStringExtra(EXTRA_NAME).orEmpty(), mediaUrl = address, link = address, fromSource = true)

    private fun leaveFull() {
        val view = fullView ?: return
        frame.removeView(view)
        fullView = null
        fullDone?.onCustomViewHidden(); fullDone = null
        web.show(true); bar.show(true)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        when {
            fullView != null -> leaveFull()
            web.canGoBack() -> web.goBack()
            else -> finish()
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); if (::web.isInitialized) web.saveState(out) }
    override fun onPause() { if (::web.isInitialized) web.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }
    override fun onDestroy() { if (::web.isInitialized) { frame.removeView(web); web.destroy() }; super.onDestroy() }

    companion object {
        private const val EXTRA_ADDRESS = "eutube.address"
        private const val EXTRA_NAME = "eutube.name"
        private val MEDIA_ENDS = listOf(".mp4", ".m4v", ".webm", ".mkv", ".mov", ".mp3", ".m4a", ".ogg", ".oga", ".opus", ".flac", ".wav", ".m3u8", ".mpd")
        fun endsAsMedia(address: String): Boolean = address.substringBefore('#').substringBefore('?').lowercase().let { path -> MEDIA_ENDS.any { path.endsWith(it) } }
        fun isWeb(address: String): Boolean = address.startsWith("https://", ignoreCase = true) || address.startsWith("http://", ignoreCase = true)
        fun open(context: Context, address: String, name: String) =
            context.startActivity(Intent(context, PhonePageActivity::class.java).putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_NAME, name))
    }
}
