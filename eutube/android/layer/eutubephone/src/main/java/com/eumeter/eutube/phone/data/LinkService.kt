package com.eumeter.eutube.phone.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Link
import com.eumeter.eutube.phone.core.RemoteModel
import com.eumeter.eutube.phone.core.RemoteUi
import com.eumeter.eutube.phone.core.TvPhase
import com.eumeter.eutube.phone.ui.PhoneRemoteActivity

/**
 * The link to a TV, kept while the app's screens are away: a foreground service with one quiet
 * notification (what the TV plays; play or pause, next, stop, disconnect) and a media session
 * that stands for the linked TV, so the phone's own media controls and a headset's keys reach it.
 * It starts when a TV is being reached and ends when the person disconnects or the TV goes; when
 * the link ends without the person's asking, a plain notification says so and stays until read.
 *
 * It plays nothing and holds no wake lock: it is the app's process kept, and its remote with it.
 */
class LinkService : Service() {
    private lateinit var model: RemoteModel
    private var session: MediaSession? = null
    private val clock = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { model.tick(); clock.postDelayed(this, 1000) } }
    private val listener: (RemoteUi) -> Unit = { show(it) }
    private var shown: List<Any?>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        model = RemoteHub.model(this)
        channels(this)
        session = MediaSession(this, "eutube TV").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (!model.ui.offersPause) model.playPause() }
                override fun onPause() { if (model.ui.offersPause) model.playPause() }
                override fun onSkipToNext() = model.next()
                override fun onSkipToPrevious() = model.previous()
                override fun onStop() = model.stop()
                override fun onSeekTo(pos: Long) = model.seekTo(pos)
            })
            isActive = true
        }
        // Android 14 and later want the kind of foreground work named, here as well as in the manifest.
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification(model.ui), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, notification(model.ui))
        RemoteHub.listen(listener)
        clock.postDelayed(tick, 1000)
        show(model.ui)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_TOGGLE -> model.playPause()
            ACT_NEXT -> model.next()
            ACT_STOP -> model.stop()
            ACT_DISCONNECT -> model.disconnect()
        }
        shown = null                                  // started again (notifications were just allowed): posted afresh
        show(model.ui)
        return START_NOT_STICKY
    }

    private fun show(ui: RemoteUi) {
        if (ui.link != Link.ON && ui.link != Link.CONNECTING) { stopSelf(); return }
        // The position runs on every second: the notification is redrawn only when what it says changes.
        val says = listOf(ui.link, ui.device, ui.phase, ui.videoId, ui.title, ui.durationMs)
        val moved = says != shown
        shown = says
        session?.let { s ->
            if (moved) s.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title(ui))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, ui.device?.name.orEmpty())
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (ui.durationMs > 0) ui.durationMs else -1L).build())
            val state = when {
                !ui.connected -> PlaybackState.STATE_CONNECTING
                ui.videoId == null -> PlaybackState.STATE_STOPPED
                ui.phase == TvPhase.PLAYING -> PlaybackState.STATE_PLAYING
                ui.phase == TvPhase.BUFFERING -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_PAUSED
            }
            s.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP or (if (ui.canSeek) PlaybackState.ACTION_SEEK_TO else 0L))
                .setState(state, ui.positionMs, if (state == PlaybackState.STATE_PLAYING) 1f else 0f, SystemClock.elapsedRealtime()).build())
        }
        if (moved) (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, notification(ui))
    }

    private fun title(ui: RemoteUi): String = when {
        !ui.connected -> getString(R.string.eutubephone_connecting_to, ui.device?.name.orEmpty())
        ui.videoId == null -> getString(R.string.eutubephone_nothing_playing)
        else -> ui.title ?: getString(R.string.eutubephone_playing_unknown, ui.videoId)
    }

    private fun act(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, LinkService::class.java).setAction(action), flags())

    @Suppress("DEPRECATION")
    private fun notification(ui: RemoteUi): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.eutubephone_tv)
            .setContentTitle(title(ui))
            .setContentText(if (ui.connected) getString(R.string.eutubephone_connected_to, ui.device?.name.orEmpty()) else "")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, PhoneRemoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags()))
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
        if (ui.connected) {
            builder.addAction(Notification.Action.Builder(if (ui.offersPause) R.drawable.eutubephone_pause else R.drawable.eutubephone_play, getString(if (ui.offersPause) R.string.eutubephone_pause else R.string.eutubephone_play), act(ACT_TOGGLE, 1)).build())
            builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_play, getString(R.string.eutubephone_next), act(ACT_NEXT, 2)).build())
            builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_clear, getString(R.string.eutubephone_stop), act(ACT_STOP, 3)).build())
        }
        builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_clear, getString(R.string.eutubephone_disconnect), act(ACT_DISCONNECT, 4)).build())
        session?.let { builder.setStyle(Notification.MediaStyle().setMediaSession(it.sessionToken).also { style -> if (ui.connected) style.setShowActionsInCompactView(0, 1, 3) }) }
        return builder.build()
    }

    override fun onDestroy() {
        clock.removeCallbacks(tick)
        RemoteHub.unlisten(listener)
        session?.let { it.isActive = false; it.release() }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val ID = 4711
        private const val ID_ENDED = 4712
        private const val CHANNEL = "eutube_tv_link"
        private const val CHANNEL_ENDED = "eutube_tv_link_ended"
        private const val ACT_TOGGLE = "eutube.link.toggle"
        private const val ACT_NEXT = "eutube.link.next"
        private const val ACT_STOP = "eutube.link.stop"
        private const val ACT_DISCONNECT = "eutube.link.disconnect"

        private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

        private fun channels(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.eutubephone_channel_link), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ENDED, context.getString(R.string.eutubephone_channel_ended), NotificationManager.IMPORTANCE_DEFAULT))
        }

        fun start(context: Context) {
            val intent = Intent(context, LinkService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent) } catch (e: Exception) {
                // The system would not let it start (the app is not in front): the link lives as long as the app does, as before.
            }
        }

        /** The link ended and the person did not ask it to: said once, plainly, where they will see it. */
        @Suppress("DEPRECATION")
        fun ended(context: Context, ui: RemoteUi) {
            channels(context)
            val name = ui.device?.name.orEmpty()
            val text = if (ui.screenGone) context.getString(R.string.eutubephone_tv_closed, name) else context.getString(R.string.eutubephone_link_failed, name, ui.error.orEmpty())
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL_ENDED) else Notification.Builder(context)
            builder.setSmallIcon(R.drawable.eutubephone_tv).setContentTitle(context.getString(R.string.eutubephone_link_over)).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 5, Intent(context, PhoneRemoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags()))
            try { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID_ENDED, builder.build()) } catch (e: Exception) { }
        }
    }
}
