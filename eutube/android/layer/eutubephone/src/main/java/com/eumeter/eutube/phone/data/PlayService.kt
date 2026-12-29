package com.eumeter.eutube.phone.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.ui.PhonePlayerActivity

/**
 * Sound that goes on with the screen off or the app left: a foreground service with one quiet
 * notification that shows the phone player's own media session (data/PlayerSession): what plays;
 * previous, play or pause, next, close. It runs only when the person turned "Keep playing in the
 * background" on, from the first moment something plays until the player is closed.
 *
 * It plays nothing itself. Sound that plays keeps the phone awake; only between two videos, when
 * nothing sounds yet, it holds the phone awake, a minute at most ([stayAwake]). The player and its engine stay the screen's (ui/PhonePlayerActivity), and this is
 * the app's process kept while that screen is away. When the player goes, so does this.
 */
class PlayService : Service() {
    private var shown: List<Any?>? = null
    private val awake by lazy {
        (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eutube:next").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel(this)
        // Android 14 and later want the kind of foreground work named, here as well as in the manifest.
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID, notification())
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = PhonePlayerActivity.showing
        if (player == null) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            ACT_TOGGLE -> player.remotePlay(!player.remoteUi().offersPause)
            ACT_NEXT -> player.remoteNext()
            ACT_PREVIOUS -> player.remotePrevious()
            ACT_CLOSE -> { player.finish(); stopSelf(); return START_NOT_STICKY }
        }
        show()
        return START_NOT_STICKY
    }

    /** The app's screens were swiped away: the player went with them, and nothing is left to play. */
    override fun onTaskRemoved(rootIntent: Intent?) { stopSelf() }

    /** The notification is posted again only when what it says changed (the place runs on by itself). */
    private fun show() {
        val player = PhonePlayerActivity.showing ?: return stopSelf()
        val says = listOf(player.remoteCard().videoId, player.remoteCard().title, player.remoteCard().subtitle, player.remoteUi().offersPause, player.remoteHasNext())
        if (says == shown) return
        shown = says
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, notification())
    }

    private fun act(action: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, PlayService::class.java).setAction(action), flags())

    @Suppress("DEPRECATION")
    private fun notification(): Notification {
        val player = PhonePlayerActivity.showing
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.eutubephone_play)
            .setContentTitle(player?.remoteCard()?.title.orEmpty())
            .setContentText(player?.remoteCard()?.subtitle.orEmpty())
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
        // A tap brings eutube back as it was left, the player on top: the same as its own icon does.
        packageManager.getLaunchIntentForPackage(packageName)?.let { builder.setContentIntent(PendingIntent.getActivity(this, 0, it, flags())) }
        val pauses = player?.remoteUi()?.offersPause == true
        builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_previous, getString(R.string.eutubephone_previous), act(ACT_PREVIOUS, 1)).build())
        builder.addAction(Notification.Action.Builder(if (pauses) R.drawable.eutubephone_pause else R.drawable.eutubephone_play, getString(if (pauses) R.string.eutubephone_pause else R.string.eutubephone_play), act(ACT_TOGGLE, 2)).build())
        builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_next, getString(R.string.eutubephone_next), act(ACT_NEXT, 3)).build())
        builder.addAction(Notification.Action.Builder(R.drawable.eutubephone_clear, getString(R.string.eutubephone_close), act(ACT_CLOSE, 4)).build())
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        player?.sessionToken()?.let { style.setMediaSession(it) }
        builder.setStyle(style)
        return builder.build()
    }

    override fun onDestroy() {
        if (running === this) running = null
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        private const val ID = 4721
        private const val CHANNEL = "eutube_playback"
        private const val ACT_TOGGLE = "eutube.play.toggle"
        private const val ACT_NEXT = "eutube.play.next"
        private const val ACT_PREVIOUS = "eutube.play.previous"
        private const val ACT_CLOSE = "eutube.play.close"

        private var running: PlayService? = null

        private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

        private fun channel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.eutubephone_channel_playback), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }

        /** Asked while the player is on screen (something began to play), so the system lets it start. */
        fun start(context: Context) {
            if (running != null) { running?.show(); return }
            val intent = Intent(context, PlayService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent) } catch (e: Exception) {
                // The system would not let it start (the app is not in front): the sound lasts as long as the system leaves the app alone.
            }
        }

        /** The next video is being opened with the screen off: without this the phone may fall asleep before it sounds. */
        fun stayAwake() { running?.awake?.acquire(60_000) }

        /** What plays, or whether it plays, changed. */
        fun refresh() { running?.show() }

        fun stop(context: Context) {
            try { context.stopService(Intent(context, PlayService::class.java)) } catch (e: Exception) { }
        }
    }
}
