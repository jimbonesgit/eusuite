package com.eumeter.app.data.time

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.eumeter.app.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Countdown completions: normal high-importance channel with the default sound. */
const val TIME_CHANNEL_ID = "time-signals"

/**
 * Metric alarm rings: the channel itself is SILENT — the ring sound is played
 * by [AlarmSoundPlayer] on the ALARM audio stream (USAGE_ALARM), which is what
 * makes it audible on silent/vibrate, at alarm volume, like a real alarm clock.
 */
const val ALARM_CHANNEL_ID = "alarm-rings"

/**
 * Reminder nudges: DEFAULT importance on purpose — a reminder is the thing
 * that obeys the device's sound rules instead of overriding them. Silent
 * phone = silent reminder; DND decides; nothing here escalates.
 */
const val REMINDER_CHANNEL_ID = "reminders"

fun ensureTimeChannel(context: Context) {
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (mgr.getNotificationChannel(TIME_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                TIME_CHANNEL_ID,
                "Timers",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Countdown completions" }
        )
    }
    if (mgr.getNotificationChannel(REMINDER_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                REMINDER_CHANNEL_ID,
                "Reminders",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Reminder nudges" }
        )
    }
    if (mgr.getNotificationChannel(ALARM_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                ALARM_CHANNEL_ID,
                "Alarms",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Metric alarm rings"
                setSound(null, null)   // sound comes from AlarmSoundPlayer on the alarm stream
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }
}

/**
 * Plays the ring sound on the ALARM stream. One ring at a time per process;
 * respond/snooze/dismiss stop it. Non-looping — system alarm tones end on
 * their own, so an ignored ring can't blare forever.
 */
object AlarmSoundPlayer {
    private var current: android.media.Ringtone? = null

    fun play(context: Context, soundUri: String?) {
        stop()
        val uri = soundUri?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: return
        runCatching {
            android.media.RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                current = this
                play()
            }
        }
    }

    fun stop() {
        runCatching { current?.stop() }
        current = null
    }
}

/**
 * Thin wrapper over AlarmManager for the two kinds of time signal eumeter
 * schedules: a countdown reaching zero, and a metric alarm ringing. Exact when
 * the OS allows it, best-effort otherwise — the receiving side always
 * re-checks wall-clock time, so a late delivery still records honestly.
 */
@Singleton
class TimeSignalScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /** Android 12+: exact alarms are a special access the user grants. */
    fun exactGrantMissing(): Boolean =
        Build.VERSION.SDK_INT >= 31 && !alarmManager.canScheduleExactAlarms()

    fun scheduleCountdown(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_COUNTDOWN_DUE, metricId, atMs)

    fun cancelCountdown(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_COUNTDOWN_DUE, metricId)

    fun scheduleAlarm(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_ALARM_FIRE, metricId, atMs)

    fun cancelAlarm(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_ALARM_FIRE, metricId)

    fun scheduleSnoozeRing(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE, metricId, atMs)

    fun cancelSnoozeRing(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE, metricId)

    fun scheduleReminder(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_REMINDER_FIRE, metricId, atMs)

    fun cancelReminder(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_REMINDER_FIRE, metricId)

    private fun schedule(action: String, metricId: Long, atMs: Long) {
        val pi = pendingIntent(action, metricId)
        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } else {
            // No exact-alarm permission: a window keeps it close enough while
            // the receiver's wall-clock math keeps the recorded data exact.
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, atMs, 60_000L, pi)
        }
    }

    private fun cancel(action: String, metricId: Long) {
        alarmManager.cancel(pendingIntent(action, metricId))
    }

    private fun pendingIntent(action: String, metricId: Long): PendingIntent {
        val intent = Intent(context, TimeSignalReceiver::class.java)
            .setAction(action)
            .putExtra(TimeSignalReceiver.EXTRA_METRIC_ID, metricId)
        // Request code folds the action in so the signal kinds for the same
        // metric never collide.
        val kind = when (action) {
            TimeSignalReceiver.ACTION_ALARM_FIRE        -> 1
            TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE -> 2
            TimeSignalReceiver.ACTION_REMINDER_FIRE     -> 3
            else                                        -> 0
        }
        val code = (metricId.toInt() shl 2) or kind
        return PendingIntent.getBroadcast(
            context, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Notification ids: distinct per metric, distinct per signal kind. */
private fun notificationId(metricId: Long, alarm: Boolean): Int =
    ((metricId.toInt() and 0x3FFFFFFF) shl 1) or (if (alarm) 1 else 0)

fun postCountdownDoneNotification(context: Context, metricId: Long, metricName: String, loggedSecs: Long) {
    ensureTimeChannel(context)
    val open = PendingIntent.getActivity(
        context, notificationId(metricId, false),
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, TIME_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(metricName)
        .setContentText("Timer done — ${formatDurationSecs(loggedSecs)} logged")
        .setContentIntent(open)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(notificationId(metricId, false), notification) }
}

fun postAlarmNotification(
    context: Context,
    metricId: Long,
    metricName: String,
    timeLabel: String,
    message: String? = null,
    snoozeMinutes: List<Int> = emptyList(),
) {
    ensureTimeChannel(context)
    // Body tap = respond (an explicit act). The full-screen intent only OPENS
    // the app over the lock screen — it must never auto-respond.
    val respond = PendingIntent.getActivity(
        context, notificationId(metricId, true),
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_RESPOND_ALARM_METRIC_ID, metricId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val fullScreen = PendingIntent.getActivity(
        context, notificationId(metricId, true) or 0x10000000,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ALARM_RINGING, true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val builder = NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle(metricName)
        .setContentText(message?.takeIf { it.isNotBlank() } ?: "Alarm $timeLabel — tap to log your response")
        .setContentIntent(respond)
        .setFullScreenIntent(fullScreen, true)
        .setAutoCancel(true)
        .setOngoing(false)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    message?.takeIf { it.isNotBlank() }?.let {
        builder.setStyle(NotificationCompat.BigTextStyle().bigText("$it\n\nRang $timeLabel — tap to log your response"))
    }
    snoozeMinutes.take(3).forEach { mins ->
        val snoozePi = PendingIntent.getBroadcast(
            context, (metricId * 1000L + mins).toInt() or 0x20000000,
            Intent(context, TimeSignalReceiver::class.java)
                .setAction(TimeSignalReceiver.ACTION_ALARM_SNOOZE_REQUEST)
                .putExtra(TimeSignalReceiver.EXTRA_METRIC_ID, metricId)
                .putExtra(TimeSignalReceiver.EXTRA_SNOOZE_MINUTES, mins),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(0, "Snooze ${mins}m", snoozePi)
    }
    runCatching { NotificationManagerCompat.from(context).notify(notificationId(metricId, true), builder.build()) }
}

fun cancelAlarmNotification(context: Context, metricId: Long) {
    NotificationManagerCompat.from(context).cancel(notificationId(metricId, true))
}

/** One notification per FIRING, id derived from the firing's uid so a
 *  duplicate delivery replaces rather than stacks. */
private fun reminderNotificationId(fireUid: String): Int =
    fireUid.hashCode() or 0x40000000

fun postReminderNotification(
    context: Context,
    metricName: String,
    itemText: String,
    fireUid: String,
    timeLabel: String,
) {
    ensureTimeChannel(context)
    val id = reminderNotificationId(fireUid)
    // Body tap opens the app AND acknowledges (the response is the data);
    // the Done action acknowledges without opening anything.
    val open = PendingIntent.getActivity(
        context, id,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_RESPOND_REMINDER_UID, fireUid),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val done = PendingIntent.getBroadcast(
        context, id xor 1,
        Intent(context, TimeSignalReceiver::class.java)
            .setAction(TimeSignalReceiver.ACTION_REMINDER_DONE)
            .putExtra(TimeSignalReceiver.EXTRA_REMINDER_UID, fireUid),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle(itemText)
        .setContentText("$metricName · $timeLabel")
        .setContentIntent(open)
        .addAction(0, "Done", done)
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
}

fun cancelReminderNotification(context: Context, fireUid: String) {
    NotificationManagerCompat.from(context).cancel(reminderNotificationId(fireUid))
}

/** "02:03", "1:02:03" — the one duration format used across panels and data views. */
fun formatDurationSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
