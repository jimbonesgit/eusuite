package com.eumeter.eumusic

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import com.eumeter.eumusic.core.Gate
import com.eumeter.eumusic.core.Kept
import com.eumeter.eumusic.core.Links
import com.eumeter.eumusic.core.Player
import com.eumeter.eumusic.core.Shelf
import com.eumeter.widgetkit.EuWidgets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * THE KEY ANDROID ASKS FOR. An app may see and steer the other apps' players only while it holds notification
 * access; this empty listener is that access. It reads no notification: every kind is filtered out in the manifest
 * (Android 12 and later), and nothing here looks at one.
 */
class AccessService : NotificationListenerService() {
    override fun onListenerConnected() = Players.get(this).start()
    override fun onListenerDisconnected() = Players.get(this).stop()
}

/** Every player on the phone, as the system reports it, and the gate between them. Main thread only. */
class Players private constructor(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = ctx.getSystemService(MediaSessionManager::class.java)
    private val prefs = Prefs(ctx)
    private val access = ComponentName(ctx, AccessService::class.java)

    private class Followed(val controller: MediaController, val callback: MediaController.Callback)
    private var followed: List<Followed> = emptyList()
    private var started = false

    private val _shown = MutableStateFlow<List<Player>>(emptyList())
    val shown: StateFlow<List<Player>> = _shown
    private val _art = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    /** The picture each player reports, by app. */
    val art: StateFlow<Map<String, Bitmap>> = _art
    private val _allowed = MutableStateFlow(false)
    val allowed: StateFlow<Boolean> = _allowed
    /** A start that did not take: said once on the screen. */
    val trouble = MutableStateFlow<String?>(null)

    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }

    init { publish() }

    /** Safe to call at any time; does nothing without access. */
    fun start() {
        if (started) { runCatching { follow(manager.getActiveSessions(access)) }.onFailure { stop() }; return }
        try {
            follow(manager.getActiveSessions(access))
            manager.addOnActiveSessionsChangedListener(changed, access, main)
            started = true; _allowed.value = true
        } catch (_: SecurityException) { _allowed.value = false; publish() }
    }

    fun stop() {
        runCatching { manager.removeOnActiveSessionsChangedListener(changed) }
        started = false; _allowed.value = false
        follow(emptyList())
    }

    private fun follow(sessions: List<MediaController>) {
        followed.forEach { f -> runCatching { f.controller.unregisterCallback(f.callback) } }
        followed = sessions.filter { it.packageName != ctx.packageName }.map { c ->
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = soon()
                override fun onMetadataChanged(metadata: MediaMetadata?) = soon()
                override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = soon()
                override fun onSessionDestroyed() = soon()
            }
            c.registerCallback(cb, main); Followed(c, cb)
        }
        publish()
    }

    /** Players change several things at once; one drawing for the lot. */
    private val publishNow = Runnable { publish() }
    private fun soon() { main.removeCallbacks(publishNow); main.postDelayed(publishNow, 60) }

    private fun publish() {
        // one per app: the one that sounds, else the one the system names first
        val perApp = followed.map { it.controller }.groupBy { it.packageName }.mapValues { (_, l) -> l.firstOrNull { read(it).on } ?: l.first() }
        val heard = perApp.values.map { read(it) }.filter { it.state != Player.State.AWAY }
        val off = prefs.off
        val back = heard.filter { it.on && it.id in off }.map { it.id }.toSet()
        if (back.isNotEmpty()) prefs.off = off - back
        val kept = Shelf.decode(prefs.shelf)
        val shown = Shelf.show(kept, heard, prefs.off)
        val keep = (kept + shown.map { it.id to it.app }).distinctBy { it.first }
        if (keep != kept) prefs.shelf = Shelf.encode(keep)
        _art.value = perApp.mapNotNull { (id, c) -> picture(c)?.let { id to it } }.toMap()
        if (shown != _shown.value) _shown.value = shown
        EuWidgets.refresh(ctx, PlayersWidget::class.java)
    }

    private fun picture(c: MediaController): Bitmap? = c.metadata?.let { m ->
        listOf(MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON).firstNotNullOfOrNull { k -> m.getBitmap(k) }
    }

    private fun read(c: MediaController): Player {
        val m = c.metadata; val s = c.playbackState
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m?.getText(k)?.toString()?.takeIf { it.isNotBlank() } }.orEmpty()
        val acts = s?.actions ?: 0L
        fun may(a: Long) = acts and a != 0L
        return Player(
            id = c.packageName, app = nameOf(c.packageName),
            title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            album = text(MediaMetadata.METADATA_KEY_ALBUM),
            state = when (s?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> Player.State.PLAYING
                PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING, PlaybackState.STATE_SKIPPING_TO_NEXT,
                PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> Player.State.WAITING
                PlaybackState.STATE_PAUSED -> Player.State.PAUSED
                // stopped, with something still named: it can be started again
                else -> if (m != null) Player.State.PAUSED else Player.State.AWAY
            },
            position = s?.position?.coerceAtLeast(0) ?: 0, at = s?.lastPositionUpdateTime ?: 0, speed = s?.playbackSpeed ?: 1f,
            duration = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0,
            can = buildSet {
                val toggle = may(PlaybackState.ACTION_PLAY_PAUSE)
                if (toggle || may(PlaybackState.ACTION_PLAY)) add(Player.Can.PLAY)
                if (toggle || may(PlaybackState.ACTION_PAUSE)) add(Player.Can.PAUSE)
                if (may(PlaybackState.ACTION_SKIP_TO_NEXT)) add(Player.Can.NEXT)
                if (may(PlaybackState.ACTION_SKIP_TO_PREVIOUS)) add(Player.Can.PREVIOUS)
                if (may(PlaybackState.ACTION_SEEK_TO)) add(Player.Can.SEEK)
                if (may(PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)) add(Player.Can.QUEUE)
                if (may(PlaybackState.ACTION_PLAY_FROM_URI)) add(Player.Can.LINK)
            },
            queue = c.queue.orEmpty().map { q -> Player.Queued(q.queueId, q.description.title?.toString().orEmpty(), q.description.subtitle?.toString().orEmpty()) },
            queueAt = s?.activeQueueItemId ?: -1,
            own = s?.customActions.orEmpty().mapNotNull { a -> a.name?.toString()?.takeIf { it.isNotBlank() }?.let { Player.Own(a.action, it, a.icon) } },
        )
    }

    private val names = HashMap<String, String>()
    fun nameOf(pkg: String): String = names.getOrPut(pkg) {
        runCatching { ctx.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg.substringAfterLast('.'))
    }

    private fun controller(id: String): MediaController? = followed.map { it.controller }.filter { it.packageName == id }.let { l -> l.firstOrNull { read(it).on } ?: l.firstOrNull() }

    // ── what the person does ──

    /** Starts [id] where its own app left it; the gate pauses the others first. */
    fun play(id: String) {
        Gate.toPause(_shown.value, id, prefs.oneAtATime).forEach { controller(it)?.transportControls?.pause() }
        val c = controller(id)
        if (c != null) c.transportControls.play() else wake(id)
        check(id, again = c != null)
    }

    /** Was it started? A player whose app Android has put to sleep may not answer: then its button, then its own screen. */
    private fun check(id: String, again: Boolean) { main.postDelayed({
        if (_shown.value.firstOrNull { it.id == id }?.on == true) return@postDelayed
        if (again) { wake(id); check(id, again = false) }
        else trouble.value = id
    }, 2_500) }

    /** The headset's play button, pressed for this one app: what starts a player that has nothing open. */
    private fun wake(id: String) {
        val to = ctx.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(id), 0).firstOrNull()?.activityInfo ?: return
        for (a in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val t = SystemClock.uptimeMillis()
            runCatching {
                ctx.sendOrderedBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(to.packageName, to.name))
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(t, t, a, KeyEvent.KEYCODE_MEDIA_PLAY, 0)), null)
            }
        }
    }

    fun pause(id: String) { controller(id)?.transportControls?.pause() }
    fun toggle(id: String) { if (_shown.value.firstOrNull { it.id == id }?.on == true) pause(id) else play(id) }
    fun next(id: String) { controller(id)?.transportControls?.skipToNext() }
    fun previous(id: String) { controller(id)?.transportControls?.skipToPrevious() }
    fun seek(id: String, to: Long) { controller(id)?.transportControls?.seekTo(to) }
    fun playQueued(id: String, item: Long) {
        Gate.toPause(_shown.value, id, prefs.oneAtATime).forEach { controller(it)?.transportControls?.pause() }
        controller(id)?.transportControls?.skipToQueueItem(item)
    }
    /** One of the app's own buttons pressed. */
    fun press(id: String, own: Player.Own) { controller(id)?.transportControls?.sendCustomAction(own.action, null) }

    private val icons = HashMap<String, Bitmap?>()
    /** The app's icon as the system has it, and the picture of one of its own buttons. */
    fun iconOf(pkg: String): Bitmap? = icons.getOrPut(pkg) { runCatching { drawn(ctx.packageManager.getApplicationIcon(pkg), 96) }.getOrNull() }
    fun iconOf(pkg: String, own: Player.Own): Bitmap? = icons.getOrPut("$pkg/${own.icon}") {
        runCatching { drawn(ctx.packageManager.getResourcesForApplication(pkg).getDrawable(own.icon, null), 72) }.getOrNull()
    }
    private fun drawn(d: android.graphics.drawable.Drawable, px: Int): Bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, px, px); d.draw(android.graphics.Canvas(b)) }

    /** The gate, before [id] is started another way (a kept playlist, one of its own lists). */
    fun quietFor(id: String) { Gate.toPause(_shown.value, id, prefs.oneAtATime).forEach { controller(it)?.transportControls?.pause() } }

    // ── what the person keeps ──

    private val _kept = MutableStateFlow(Kept.decode(prefs.kept))
    val kept: StateFlow<List<Kept>> = _kept
    private fun setKept(l: List<Kept>) { prefs.kept = Kept.encode(l); _kept.value = Kept.decode(prefs.kept) }
    fun keep(k: Kept) = setKept(_kept.value.filter { it.link != k.link } + k)
    fun rename(k: Kept, name: String) = setKept(_kept.value.map { if (it.link == k.link) it.copy(name = name) else it })
    fun letGo(k: Kept) = setKept(_kept.value.filter { it.link != k.link })

    /** Which apps on this phone open [link]: the service's own first, then whatever else Android names for it. */
    fun opensWith(link: String): List<String> {
        val f = Links.of(link) ?: return emptyList()
        val pm = ctx.packageManager
        val own = f.service.apps.filter { pm.getLaunchIntentForPackage(it) != null }
        return (own + pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(f.uri)).addCategory(Intent.CATEGORY_BROWSABLE), 0).map { it.activityInfo.packageName }).distinct()
    }

    enum class Began { PLAYING, OPENED, NOT }

    /**
     * A kept thing started: where its app takes a link from outside, it plays at once, shuffled if asked (the app's own
     * shuffle button, pressed once it shows); else the app opens on it, and its play button is one tap away there.
     */
    fun play(from: Context, k: Kept, shuffled: Boolean = false): Began {
        val f = Links.of(k.link) ?: return Began.NOT
        val uri = android.net.Uri.parse(f.uri)
        quietFor(k.app)
        val c = controller(k.app)
        if (c != null && Player.Can.LINK in read(c).can) {
            c.transportControls.playFromUri(uri, null)
            if (shuffled) main.postDelayed({
                read(c).own.firstOrNull { it.shuffles && !it.name.contains("disable", true) && !it.name.contains("off", true) }?.let { press(k.app, it) }
            }, 1_500)
            return Began.PLAYING
        }
        val open = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (k.app.isNotBlank() && runCatching { from.startActivity(Intent(open).setPackage(k.app)) }.isSuccess) return Began.OPENED
        return if (runCatching { from.startActivity(open) }.isSuccess) Began.OPENED else Began.NOT
    }

    fun pauseAll() { _shown.value.filter { it.on }.forEach { pause(it.id) } }

    /** Takes the tile away; the app is not touched, and its tile comes back when it next plays. */
    fun takeOff(id: String) { prefs.off = prefs.off + id; publish() }
    fun putBack(id: String) {
        prefs.off = prefs.off - id
        val kept = Shelf.decode(prefs.shelf)
        if (kept.none { it.first == id }) prefs.shelf = Shelf.encode(kept + (id to nameOf(id)))
        publish()
    }

    /** The app's own screen: what it says its player opens, else its front. False when there is neither. */
    fun open(from: Context, id: String): Boolean {
        val own: PendingIntent? = controller(id)?.sessionActivity
        if (own != null && runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 34) own.send(from, 0, null, null, null, null,
                    android.app.ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())
                else own.send()
            }.isSuccess) return true
        val front = ctx.packageManager.getLaunchIntentForPackage(id) ?: return false
        return runCatching { from.startActivity(front.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    class Offer(val id: String, val name: String, val kind: Kind)
    enum class Kind(val title: String) { SOUND("Music and sound"), VIDEO("Video"), OTHER("Other apps that play") }

    /** Apps on this phone that can be started by a play button and have no tile yet, the longest here first. Off the main thread. */
    fun offers(): List<Offer> {
        val pm = ctx.packageManager
        val has = _shown.value.map { it.id }.toSet() + ctx.packageName
        val ids = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0).map { it.activityInfo.packageName } +
            listOf("android.media.browse.MediaBrowserService", "androidx.media3.session.MediaSessionService", "androidx.media3.session.MediaLibraryService")
                .flatMap { a -> pm.queryIntentServices(Intent(a), 0).map { it.serviceInfo.packageName } }
        return ids.distinct().filter { it !in has && pm.getLaunchIntentForPackage(it) != null }
            .mapNotNull { id -> runCatching { pm.getPackageInfo(id, 0) }.getOrNull() }.sortedBy { it.firstInstallTime }
            .map { p ->
                Offer(p.packageName, nameOf(p.packageName), when (p.applicationInfo?.category) {
                    ApplicationInfo.CATEGORY_AUDIO -> Kind.SOUND; ApplicationInfo.CATEGORY_VIDEO -> Kind.VIDEO; else -> Kind.OTHER
                })
            }
    }

    companion object {
        @Volatile private var one: Players? = null
        fun get(ctx: Context): Players = one ?: synchronized(this) { one ?: Players(ctx.applicationContext).also { one = it } }
    }
}
