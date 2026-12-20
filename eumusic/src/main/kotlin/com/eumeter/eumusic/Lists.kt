package com.eumeter.eumusic

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A PLAYER'S OWN LISTS (its playlists, albums, downloads), asked of the app through the same door cars and watches
 * use (Android's media browser). The app decides who may look: some answer anyone, others only what they have approved,
 * and an app that says no is taken at its word and said so. Begun only when the person opens it.
 */
class Lists(private val ctx: Context, val app: String) {
    sealed interface State { data object Asking : State; data object Refused : State; class Open(val items: List<MediaBrowser.MediaItem>?) : State }
    var state by mutableStateOf<State>(State.Asking); private set
    /** Where one stands: the folders opened, innermost last. */
    val path = mutableStateListOf<Pair<String, String>>()
    private var browser: MediaBrowser? = null

    fun start() {
        val service = service(ctx, app)
        if (service == null) { state = State.Refused; return }
        val b = MediaBrowser(ctx, service, object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() { browser?.let { b -> path.add(b.root to ""); read() } }
            override fun onConnectionFailed() { state = State.Refused }
            override fun onConnectionSuspended() { state = State.Refused }
        }, null)
        browser = b
        runCatching { b.connect() }.onFailure { state = State.Refused }
    }

    fun stop() { runCatching { browser?.disconnect() }; browser = null }

    private fun read() {
        val b = browser ?: return; val at = path.lastOrNull()?.first ?: return
        state = State.Open(null)
        runCatching {
            b.unsubscribe(at)
            b.subscribe(at, object : MediaBrowser.SubscriptionCallback() {
                override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) { if (path.lastOrNull()?.first == parentId) state = State.Open(children.toList()) }
                override fun onError(parentId: String) { if (path.lastOrNull()?.first == parentId) state = State.Open(emptyList()) }
            })
        }.onFailure { state = State.Refused }
    }

    fun into(i: MediaBrowser.MediaItem) { path.add((i.mediaId ?: return) to i.description.title?.toString().orEmpty()); read() }
    /** One folder up; false at the top. */
    fun up(): Boolean { if (path.size <= 1) return false; path.removeAt(path.lastIndex); read(); return true }

    fun play(i: MediaBrowser.MediaItem) {
        val token = browser?.takeIf { it.isConnected }?.sessionToken ?: return
        Players.get(ctx).quietFor(app)
        MediaController(ctx, token).transportControls.playFromMediaId(i.mediaId, null)
    }

    companion object {
        fun service(ctx: Context, app: String): ComponentName? = ctx.packageManager
            .queryIntentServices(Intent("android.media.browse.MediaBrowserService").setPackage(app), 0).firstOrNull()?.serviceInfo?.let { ComponentName(it.packageName, it.name) }
    }
}
