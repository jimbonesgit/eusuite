package com.eumeter.eucalendar

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.eumeter.common.FamilyCalendar
import com.eumeter.common.HiddenClock
import com.eumeter.eucalendar.core.ReminderPlan
import com.eumeter.eucalendar.core.Shelf
import java.io.File
import java.time.ZoneId

/**
 * AN OWN EVENT'S REMINDER ON THE PHONE (docs/EUCALENDAR.md §4): a plain
 * notification, shown by eucalendar itself, with or without eumeter.
 *
 * It is NOT an alarm. The moment is handed to Android's INEXACT alarm
 * (setAndAllowWhileIdle), which needs no permission and no approval, and
 * which Android may deliver some minutes late while the phone sleeps. Exact
 * alarms need a permission a calendar has to justify; eucalendar does not
 * take it. Someone who must be rung on the minute hands the event to eumeter
 * ("Also remind me in eumeter" on the event's page), whose engine rings.
 *
 * One alarm is armed at a time, for the next reminder to come; when it lands,
 * every reminder since the last one shown is shown (so one that fell while
 * the phone was off is not lost, unless its event is already over), and the
 * next is armed. Only OWN calendars that are switched on remind.
 */
object Reminders {
    private const val CHANNEL = "events"
    private const val PREFS = "reminders"
    private const val LAST = "last"
    /** How far ahead the next reminder is looked for; the app plans again whenever it is opened or an event changes. */
    private const val AHEAD_MS = 62L * 86_400_000L

    fun dir(ctx: Context): File = File(ctx.filesDir, "shelf")

    const val ABOUT = "A plain notification from eucalendar, for your own events. It is not an alarm: Android chooses the moment and " +
        "may deliver it some minutes late while the phone sleeps. With eumeter installed, an event's page can hand eumeter a reminder that its own engine rings on time."

    fun allowed(ctx: Context): Boolean = ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    private fun due(ctx: Context, afterMs: Long, untilMs: Long): List<ReminderPlan.Due> {
        val shelf = Shelf(dir(ctx))
        val zone = ZoneId.systemDefault()
        return shelf.load().calendars.filter { it.kind == Shelf.Kind.OWN && it.on }
            .flatMap { ReminderPlan.between(it.id, shelf.read(it.id).events, afterMs, untilMs, zone) }.sortedBy { it.at }
    }

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Shows what has come due since the last time, then arms the next. Blocking (reads the calendar files): off the main thread. */
    @Synchronized
    fun run(ctx: Context) {
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // a clock set back must not hold every reminder until the old time comes round again
        val last = prefs.getLong(LAST, now).coerceAtMost(now)
        runCatching {
            // one whose event is already over is not shown late (a short grace for an event with no length)
            for (d in due(app, last, now)) if (ReminderPlan.stillWorthShowing(d, now)) show(app, d, now)
        }
        prefs.edit().putLong(LAST, now).apply()
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        // the next reminder, or (none within the stretch looked at, but some exist) a look again before it ends
        val next = runCatching {
            val shelf = Shelf(dir(app))
            val own = shelf.load().calendars.filter { it.kind == Shelf.Kind.OWN && it.on }.map { it.id to shelf.read(it.id).events }
            ReminderPlan.nextWake(own, now, AHEAD_MS, ZoneId.systemDefault())
        }.getOrNull()
        if (next == null) alarms.cancel(pending(app))
        else runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending(app)) }
    }

    private fun show(ctx: Context, d: ReminderPlan.Due, now: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Event reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A reminder before one of your own events."
        })
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(FamilyCalendar.eventLink(d.calendarId, d.uid, d.title).format()))
            .setClass(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val id = (d.uid + "|" + d.startMs).hashCode()
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_calendar)
            .setContentTitle(d.title)
            // while eumeter hides the clock, no time of day is told here either
            .setContentText(ReminderPlan.words(d, now, ZoneId.systemDefault(), clock = !HiddenClock.hidden))
            .setCategory(Notification.CATEGORY_EVENT)
            .setShowWhen(!HiddenClock.hidden)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        runCatching { nm.notify(id, n) }
    }
}

private fun off(r: BroadcastReceiver, ctx: Context) {
    val result = r.goAsync()
    Thread({ try { Reminders.run(ctx) } finally { result.finish() } }, "eucalendar-reminders").start()
}

/** The armed moment came. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = off(this, context)
}

/** A restart, an update, or the clock or zone changed: Android dropped or misplaced the armed moment. */
class ReplanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> off(this, context)
        }
    }
}
