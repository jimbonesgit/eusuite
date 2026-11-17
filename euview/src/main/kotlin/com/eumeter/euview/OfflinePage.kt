package com.eumeter.euview

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/**
 * V10 IN EUVIEW: A PAGE (OR AN SVG PICTURE) DRAWN OFFLINE — the system's own
 * WebView, shut:
 *
 *  - scripts off; no storage, no file or content access, no location;
 *  - every load from the network blocked twice over (the setting, and a
 *    client that answers any request that isn't inline data with nothing) —
 *    and euview has no INTERNET permission in the first place;
 *  - a tapped link goes nowhere: this shows one file, it does not browse.
 *
 * So a saved page shows its text, layout and any pictures embedded in it;
 * pictures, fonts and styles it would fetch from the web are simply absent.
 * No library: the WebView is part of Android.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OfflinePage(content: String, mime: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = false
                    blockNetworkLoads = true
                    blockNetworkImage = true
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    databaseEnabled = false
                    setGeolocationEnabled(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    // a page wider than the phone starts fitted; pinch to look closer
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase()
                        // inline data and the page itself pass; anything that would leave the file is answered with nothing
                        return if (scheme == "data" || scheme == "about") null
                        else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }
                tag = ""
            }
        },
        update = { view ->
            val key = mime + "\u0000" + content.hashCode() + ":" + content.length
            if (view.tag != key) {
                view.tag = key
                view.loadDataWithBaseURL(null, content, mime, "utf-8", null)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}
