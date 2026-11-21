package com.eumeter.euclock

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.Stopwatch
import com.eumeter.euclock.core.TimeText
import java.text.DateFormat
import java.util.Date

/**
 * A RUNNING STOPWATCH IN THE NOTIFICATIONS, one each, quietly: a silent
 * channel, the system's own chronometer doing the ticking (euclock posts
 * once per change, never per second), and two buttons — Lap and Stop (a
 * paused one: Resume and Stop). Several running are one group, so they fold
 * together in the shade.
 *
 * Not a foreground service: nothing needs to stay alive for a stopwatch to be
 * right, so the notification only shows it. On recent Android a person can
 * swipe an ongoing notification away; the stopwatch runs on, and its
 * notification comes back with its next change or when euclock is opened.
 */
object Notifier {
    private const val CHANNEL = "stopwatches"
    private const val GROUP = "com.eumeter.euclock.STOPWATCHES"
    private const val SUMMARY_ID = 1

    fun allowed(ctx: Context): Boolean =
        Prefs(ctx).notifications &&
            (Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun channel(nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Running stopwatches", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Each running stopwatch, with Lap and Stop"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        })
    }

    private fun idOf(sw: Stopwatch) = 1000 + (sw.id.hashCode() and 0x3FFFFFFF)

    /** Shows what [book] has running and paused, and takes away what it no longer has. */
    fun sync(ctx: Context, book: Book) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val live = if (allowed(ctx)) book.live.filter { !it.ended } else emptyList()
        val keep = live.map { idOf(it) }.toSet()
        runCatching {
            // only this channel's: the ring and the own timers' notifications are not the stopwatches'
            for (n in nm.activeNotifications) if (n.notification.channelId == CHANNEL && n.id != SUMMARY_ID && n.id !in keep) nm.cancel(n.id)
        }
        if (live.isEmpty()) { nm.cancel(SUMMARY_ID); return }
        channel(nm)
        val store = ClockStore.get(ctx)
        val now = store.now()
        // number them as the screen does: in the order they were started
        live.forEachIndexed { i, sw -> runCatching { nm.notify(idOf(sw), build(ctx, sw, i + 1, now)) } }
        if (live.size > 1) runCatching {
            nm.notify(SUMMARY_ID, Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_stopwatch)
                .setContentTitle("${live.size} stopwatches")
                .setGroup(GROUP).setGroupSummary(true)
                .setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(openApp(ctx))
                .build())
        } else nm.cancel(SUMMARY_ID)
    }

    /** What a stopwatch is called where a name is needed: its name, or "Stopwatch N". */
    fun title(sw: Stopwatch, number: Int) = sw.name.ifBlank { "Stopwatch $number" }

    private fun build(ctx: Context, sw: Stopwatch, number: Int, now: com.eumeter.euclock.core.Mark): Notification {
        val elapsed = sw.elapsed(now)
        val started = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sw.started.wall))
        val laps = sw.laps().size
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_stopwatch)
            .setContentTitle(title(sw, number))
            .setGroup(GROUP)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setContentIntent(openApp(ctx))
            .setSortKey(String.format(java.util.Locale.ROOT, "%013d", sw.started.wall))
        if (sw.running) {
            // the system ticks it from here: "when" is the moment the watch would have read zero
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - elapsed)
                .setContentText(buildString {
                    append("Started $started")
                    if (laps > 0) append(" · lap ${laps + 1}")
                })
                .addAction(action(ctx, sw.id, ActionReceiver.LAP, "Lap"))
                .addAction(action(ctx, sw.id, ActionReceiver.PAUSE, "Pause"))
                .addAction(action(ctx, sw.id, ActionReceiver.STOP, "Stop"))
        } else {
            b.setShowWhen(false)
                .setContentText("Paused at ${TimeText.watch(elapsed)} · started $started")
                .addAction(action(ctx, sw.id, ActionReceiver.RESUME, "Resume"))
                .addAction(action(ctx, sw.id, ActionReceiver.STOP, "Stop"))
        }
        return b.build()
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(ctx: Context, id: String, what: String, label: String): Notification.Action {
        val intent = Intent(ctx, ActionReceiver::class.java).setAction(what).putExtra(ActionReceiver.EXTRA_ID, id)
        val pi = PendingIntent.getBroadcast(ctx, (id + what).hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null, label, pi).build()
    }
}
