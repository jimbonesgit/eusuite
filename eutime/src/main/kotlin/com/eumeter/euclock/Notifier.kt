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
import com.eumeter.euclock.core.TimeText
import com.eumeter.euclock.core.Watch
import com.eumeter.euclock.core.WatchBook
import java.text.DateFormat
import java.util.Date

/**
 * A RUNNING STOPWATCH IN THE NOTIFICATIONS, one each, quietly: a silent
 * channel, the system's own chronometer doing the ticking (eutime posts
 * once per change, never per second), and its buttons — the stopwatch's own
 * acts (shared WatchActs, the list its tile and its page show): running,
 * Pause · Record · Reset (Lap in place of Record on one with no link);
 * paused, Resume · Record · Reset. RESET IS ALWAYS THERE: until 2026-11-22
 * a linked stopwatch's notification had Resume and Record and no way to let
 * the run go without opening eutime. Android shows three buttons at most,
 * so on a linked running stopwatch Lap is on the tile and the page.
 * Several running are one group, so they fold together in the shade.
 *
 * Not a foreground service: nothing needs to stay alive for a stopwatch to be
 * right, so the notification only shows it. On recent Android a person can
 * swipe an ongoing notification away; the stopwatch runs on, and its
 * notification comes back with its next change or when eutime is opened.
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
            description = "Each running stopwatch, with its buttons"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        })
    }

    private fun idOf(w: Watch) = 1000 + (w.id.hashCode() and 0x3FFFFFFF)

    /** Shows what [book] has running and paused, and takes away what it no longer has. */
    fun sync(ctx: Context, book: WatchBook) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val live = if (allowed(ctx)) book.live else emptyList()
        val keep = live.map { idOf(it) }.toSet()
        runCatching {
            // only this channel's: the ring and the own timers' notifications are not the stopwatches'
            for (n in nm.activeNotifications) if (n.notification.channelId == CHANNEL && n.id != SUMMARY_ID && n.id !in keep) nm.cancel(n.id)
        }
        if (live.isEmpty()) { nm.cancel(SUMMARY_ID); return }
        channel(nm)
        val store = ClockStore.get(ctx)
        val now = store.now()
        live.forEach { w -> runCatching { nm.notify(idOf(w), build(ctx, w, now)) } }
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

    private fun build(ctx: Context, w: Watch, now: com.eumeter.euclock.core.Mark): Notification {
        val sw = w.run!!
        val elapsed = sw.elapsed(now)
        val started = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sw.started.wall))
        val laps = sw.laps().size
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_stopwatch)
            .setContentTitle(w.title)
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
                    // the clock hidden (eu-common HiddenClock): no "started 14:05"
                    append(if (com.eumeter.common.HiddenClock.hidden) "Running" else "Started $started")
                    if (laps > 0) append(" · lap ${laps + 1}")
                    w.tie?.let { append(" · into ${it.metricName}") }
                })
        } else {
            b.setShowWhen(false)
                .setContentText("Paused at ${TimeText.watch(elapsed)}" + com.eumeter.common.HiddenClock.phrase(" · started $started") + (w.tie?.let { " · into ${it.metricName}" } ?: ""))
        }
        // three buttons at most: the ones kept first on a narrow tile (WatchActs.keep), in the tile's order
        val linked = w.tie != null
        val acts = WatchActs.of(w, records = linked).filter { it.kind != WatchActs.LINK }
        val shown = acts.sortedBy { it.keep }.take(3).toSet()
        for (a in acts) if (a in shown) b.addAction(action(ctx, w.id, when (a.kind) {
            WatchActs.TOGGLE -> if (w.running) ActionReceiver.PAUSE else ActionReceiver.RESUME
            WatchActs.LAP -> ActionReceiver.LAP
            WatchActs.RECORD -> ActionReceiver.RECORD
            else -> ActionReceiver.RESET
        }, a.word))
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
