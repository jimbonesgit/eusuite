package com.eumeter.euview

import com.eumeter.ui.files.PlayerLogic
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata as PlatformMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * PLAYING ON IN THE BACKGROUND (Jim, 2026-11-21): sound — and a video's
 * sound — goes on when euview is left or the phone is locked, with play,
 * pause and ±10 s on the lock screen and in the notification shade.
 *
 * Only when the person said yes ([BackgroundPlay.ON]): asked ONCE, the first
 * time something was playing when euview was left (the question waits for
 * their return), or switched in Settings › "Keep playing in the background".
 * A no is never asked again, and then everything is as it always was: a
 * video pauses when euview is left (unless it went on in a small window),
 * a sound goes on for as long as Android lets a background app play.
 *
 * What it costs: a foreground service of the media-playback kind — Android's
 * only way to keep playing after the app is gone from the screen — hence
 * FOREGROUND_SERVICE and FOREGROUND_SERVICE_MEDIA_PLAYBACK in the manifest,
 * both granted at install, never asked for. The notification is a media
 * session's (Android 13+ shows those without the notification permission),
 * so euview asks for nothing at all at run time.
 *
 * Built on Android's own MediaSession, not Media3's MediaSessionService:
 * Media3's session module could not be taken at euview's player version
 * (1.5.1) without a download, and the only release on this machine (1.11.1)
 * is built with Kotlin 2.2, which this build (2.0.21) cannot link — the
 * same wall PdfiumAndroidKt hit. The player stays ExoPlayer; only its
 * remote control is the platform's.
 *
 * The player itself stays where it lives (the open file's composable, Media.kt);
 * [NowPlaying] only points at it while it exists, and the service ends with it.
 */
enum class BackgroundPlay { UNASKED, ON, OFF }

object NowPlaying {
    /** The player of the open file, while there is one (main thread only). */
    var player: ExoPlayer? = null
        private set
    var title: String = ""
        private set
    var artist: String? = null
        private set
    var artwork: Bitmap? = null
        private set
    /** The service, while it runs: told when what plays changes. */
    internal var service: PlaybackService? = null

    fun attach(player: ExoPlayer, title: String) {
        this.player = player; this.title = title; artist = null; artwork = null
        service?.follow()
    }

    fun describe(player: ExoPlayer, title: String?, artist: String?, artwork: Bitmap?) {
        if (this.player !== player) return
        title?.let { this.title = it }
        this.artist = artist; this.artwork = artwork
        service?.refresh()
    }

    /** The player is going away (the file was closed): so does the service. */
    fun detach(ctx: Context, player: ExoPlayer) {
        if (this.player !== player) return
        this.player = null
        stop(ctx)
    }

    /** Starts the service (from the screen: Android lets a foreground service start only while the app is seen). */
    fun start(ctx: Context) {
        if (player == null || service != null) return
        runCatching { ctx.startForegroundService(Intent(ctx, PlaybackService::class.java)) }
    }

    fun stop(ctx: Context) {
        val s = service ?: return
        s.end()
        runCatching { ctx.stopService(Intent(ctx, PlaybackService::class.java)) }
    }
}

class PlaybackService : Service() {
    private var session: MediaSession? = null
    private var following: ExoPlayer? = null
    private var foreground = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { refresh() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NowPlaying.service = this
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL, "Playing", NotificationManager.IMPORTANCE_LOW).apply {
            description = "What euview is playing, with its controls (also on the lock screen)."
            setShowBadge(false)
        })
        session = MediaSession(this, "euview").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { act(ACTION_PLAY) }
                override fun onPause() { act(ACTION_PAUSE) }
                override fun onStop() { act(ACTION_STOP) }
                override fun onSeekTo(pos: Long) { NowPlaying.player?.let { runCatching { it.seekTo(pos) } } }
                override fun onFastForward() { act(ACTION_FORWARD) }
                override fun onRewind() { act(ACTION_BACK) }
                override fun onCustomAction(action: String, extras: android.os.Bundle?) { act(action) }
            })
            setSessionActivity(openApp())
            isActive = true
        }
        follow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android asks for the notification within seconds of startForegroundService, whatever else happens
        goForeground()
        intent?.action?.let { act(it) }
        if (NowPlaying.player == null) end()
        return START_NOT_STICKY
    }

    /** What the buttons on the notification and the lock screen do. */
    private fun act(action: String) {
        val p = NowPlaying.player ?: return
        runCatching {
            when (action) {
                ACTION_PLAY -> { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() }
                ACTION_PAUSE -> p.pause()
                ACTION_BACK -> p.seekTo((p.currentPosition - PlayerLogic.SKIP_MS).coerceAtLeast(0))
                ACTION_FORWARD -> p.seekTo(PlayerLogic.seekTarget(p.currentPosition, PlayerLogic.SKIP_MS, p.duration.takeIf { it != C.TIME_UNSET } ?: 0L))
                ACTION_STOP -> { p.pause(); NowPlaying.stop(this) }
            }
        }
    }

    /** Listens to the player now in [NowPlaying] (another file may have opened since). */
    fun follow() {
        val p = NowPlaying.player
        if (following === p) { refresh(); return }
        following?.removeListener(listener)
        following = p
        p?.addListener(listener)
        refresh()
    }

    fun refresh() {
        val s = session ?: return
        val p = NowPlaying.player ?: return
        val playing = runCatching { p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING) }.getOrDefault(false)
        val duration = runCatching { p.duration }.getOrNull()?.takeIf { it != C.TIME_UNSET && it > 0 } ?: -1L
        s.setMetadata(PlatformMetadata.Builder()
            .putString(PlatformMetadata.METADATA_KEY_TITLE, NowPlaying.title)
            .apply { NowPlaying.artist?.let { putString(PlatformMetadata.METADATA_KEY_ARTIST, it) } }
            .apply { NowPlaying.artwork?.let { putBitmap(PlatformMetadata.METADATA_KEY_ART, it) } }
            .putLong(PlatformMetadata.METADATA_KEY_DURATION, duration)
            .build())
        s.setPlaybackState(PlaybackState.Builder()
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                runCatching { p.currentPosition }.getOrDefault(0L), if (playing) runCatching { p.playbackParameters.speed }.getOrDefault(1f) else 0f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND)
            // Android 13+ draws the lock screen's buttons from the session: ±10 s sit either side of play
            .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_BACK, "Back 10 seconds", R.drawable.ic_play_back10).build())
            .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_FORWARD, "Forward 10 seconds", R.drawable.ic_play_forward10).build())
            .build())
        if (foreground) getSystemService(NotificationManager::class.java)?.notify(NOTE_ID, notification(playing))
    }

    private fun goForeground() {
        val playing = NowPlaying.player?.isPlaying == true
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, notification(playing), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTE_ID, notification(playing))
            foreground = true
        }
    }

    private fun notification(playing: Boolean): Notification {
        val s = session
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play_note)
            .setContentTitle(NowPlaying.title.ifBlank { "euview" })
            .setContentText(NowPlaying.artist ?: "euview")
            .setLargeIcon(NowPlaying.artwork)
            .setContentIntent(openApp())
            .setDeleteIntent(command(ACTION_STOP))
            .setOngoing(playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(action(R.drawable.ic_play_back10, "Back 10 seconds", ACTION_BACK))
            .addAction(if (playing) action(R.drawable.ic_play_pause, "Pause", ACTION_PAUSE) else action(R.drawable.ic_play_play, "Play", ACTION_PLAY))
            .addAction(action(R.drawable.ic_play_forward10, "Forward 10 seconds", ACTION_FORWARD))
            .addAction(action(R.drawable.ic_play_stop, "Stop", ACTION_STOP))
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        if (s != null) style.setMediaSession(s.sessionToken)
        return b.setStyle(style).build()
    }

    private fun action(icon: Int, label: String, what: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), label, command(what)).build()

    private fun command(what: String): PendingIntent =
        PendingIntent.getService(this, what.hashCode(), Intent(this, PlaybackService::class.java).setAction(what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Back to euview where it was (its task brought forward, nothing opened anew). */
    private fun openApp(): PendingIntent {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: Intent(this, ViewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The notification and the lock screen's controls go; the player is left as it is. */
    fun end() {
        following?.removeListener(listener); following = null
        session?.run { isActive = false; release() }; session = null
        if (foreground) runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        foreground = false
        if (NowPlaying.service === this) NowPlaying.service = null
        stopSelf()
    }

    override fun onDestroy() {
        if (session != null) end()
        super.onDestroy()
    }

    // Swiped away from recents with nothing playing: nothing is left behind.
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (NowPlaying.player?.isPlaying != true) end()
        super.onTaskRemoved(rootIntent)
    }

    private companion object {
        const val CHANNEL = "playing"
        const val NOTE_ID = 7
        const val ACTION_PLAY = "com.eumeter.euview.PLAY"
        const val ACTION_PAUSE = "com.eumeter.euview.PAUSE"
        const val ACTION_BACK = "com.eumeter.euview.BACK10"
        const val ACTION_FORWARD = "com.eumeter.euview.FORWARD10"
        const val ACTION_STOP = "com.eumeter.euview.STOP"
    }
}
