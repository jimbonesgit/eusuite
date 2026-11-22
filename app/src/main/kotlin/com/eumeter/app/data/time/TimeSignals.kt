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

/** The removed countdown's channel ("Timers"). Deleted from the device at
 *  start: a channel that nothing posts to is clutter in the system's
 *  notification settings. */
private const val RETIRED_TIMER_CHANNEL_ID = "time-signals"

/** A timer IN FLIGHT: quiet, there to be seen and to carry Pause / Stop.
 *  The ring at zero is the alarm channel's, not this one's. */
const val TIMER_RUNNING_CHANNEL_ID = "timers-running"

/**
 * Metric alarm rings: the channel itself is SILENT — the ring sound is played
 * by [AlarmSoundPlayer] on the ALARM audio stream (USAGE_ALARM), which is what
 * makes it audible on silent/vibrate, at alarm volume, like a real alarm clock.
 */
const val ALARM_CHANNEL_ID = "alarm-rings-v2"

/**
 * A snoozed alarm waiting to ring again: QUIET on purpose. It is there to be
 * seen — on the lock screen too — never heard; the ring that follows it is
 * the one that makes noise.
 */
const val ALARM_SNOOZED_CHANNEL_ID = "alarm-snoozed"

/**
 * AN ALARM THAT DID NOT RING SAYS SO, OUT LOUD (James, 2026-11-17: a snooze
 * never came back and the only sign was the silence). Its own channel,
 * high importance WITH sound and vibration — unlike the ring's channel,
 * which is silent because the ring service makes the sound.
 */
const val ALARM_FAILED_CHANNEL_ID = "alarm-did-not-ring"

/** The first alarm channel. Replaced, not edited: a channel's importance
 *  can never be raised after creation, so one that was lowered (by the
 *  person or the maker's defaults) kept alarms out of the heads-up slot. */
private const val OLD_ALARM_CHANNEL_ID = "alarm-rings"

/**
 * Reminder nudges: HIGH importance — a banner that drops down over whatever
 * is on screen (James, 2026-10-02: "reminders should have banners"; at
 * DEFAULT one could fire with nobody noticing). Still a notification, not
 * a ring: the device's own sound and Do-Not-Disturb rules decide the rest.
 */
const val REMINDER_CHANNEL_ID = "reminders-v2"

/** The DEFAULT-importance channel reminders had. Replaced, not edited: a
 *  channel's importance can never be raised once it exists. */
private const val OLD_REMINDER_CHANNEL_ID = "reminders"

fun ensureTimeChannel(context: Context) {
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (mgr.getNotificationChannel(RETIRED_TIMER_CHANNEL_ID) != null) {
        runCatching { mgr.deleteNotificationChannel(RETIRED_TIMER_CHANNEL_ID) }
    }
    if (mgr.getNotificationChannel(TIMER_RUNNING_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                TIMER_RUNNING_CHANNEL_ID,
                "Running timers",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "A timer or stopwatch in progress"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }
    if (mgr.getNotificationChannel(OLD_REMINDER_CHANNEL_ID) != null) {
        runCatching { mgr.deleteNotificationChannel(OLD_REMINDER_CHANNEL_ID) }
    }
    if (mgr.getNotificationChannel(REMINDER_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                REMINDER_CHANNEL_ID,
                "Reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Reminder nudges"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }
    if (mgr.getNotificationChannel(OLD_ALARM_CHANNEL_ID) != null) {
        runCatching { mgr.deleteNotificationChannel(OLD_ALARM_CHANNEL_ID) }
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
    if (mgr.getNotificationChannel(ALARM_FAILED_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                ALARM_FAILED_CHANNEL_ID,
                "Alarms that did not ring",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Says so when an alarm was due and never rang"
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }
    if (mgr.getNotificationChannel(ALARM_SNOOZED_CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
            NotificationChannel(
                ALARM_SNOOZED_CHANNEL_ID,
                "Snoozed alarms",
                // LOW, not MIN: MIN is kept off the lock screen altogether.
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Alarms waiting to ring again"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }
}

/**
 * Plays the ring sound on the ALARM stream. One ring at a time per process;
 * respond/snooze/dismiss stop it. The sound-setting previews play once;
 * the engine's fallback ring (when Android refused the ring service) LOOPS
 * — a single short tone in a process about to end was a silent alarm
 * (James, 2026-10-27).
 */
object AlarmSoundPlayer {
    private var player: android.media.MediaPlayer? = null
    private var tone: android.media.ToneGenerator? = null
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val toneLoop = object : Runnable {
        override fun run() {
            runCatching { tone?.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700) }
            handler.postDelayed(this, 1_200L)
        }
    }

    /**
     * True when a sound was started. Down eumeter's ring chain (ui-core
     * RingChain): the chosen sound, the phone's default alarm, ringtone,
     * notification sound, then — for a ring ([loop]) — a generated tone.
     * A MediaPlayer in THIS process, never a Ringtone: a Ringtone may hand
     * playback to the system, which cannot read eumeter's private copy of a
     * custom sound (files/sounds), and "played" would be silence. An own
     * file is opened here and handed over as a descriptor.
     */
    fun play(context: Context, soundUri: String?, loop: Boolean = false): Boolean {
        stop()
        val chosen = soundUri?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        val chain = com.eumeter.ui.time.RingChain.candidates(
            chosen,
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM),
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
            android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
        )
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_ALARM)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val r = com.eumeter.ui.time.RingChain.play(chain, { uri ->
            val mp = android.media.MediaPlayer()
            try {
                mp.setAudioAttributes(attrs)
                if (uri.scheme == "file") java.io.FileInputStream(uri.path!!).use { mp.setDataSource(it.fd) }
                else mp.setDataSource(context, uri)
                mp.isLooping = loop
                mp.prepare()
                mp.start()
                player = mp
                true
            } catch (e: Exception) {
                if (loop) AlarmLog.append(context, "fallback player: $uri failed: $e")
                runCatching { mp.release() }
                false
            }
        }) {
            if (!loop) return@play false   // a preview never beeps a tone
            tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 100)
            handler.post(toneLoop)
            true
        }
        if (loop) when {
            !r.sounding -> AlarmLog.append(context, "fallback player: NOTHING would play, not even a tone")
            r.toneOnly -> AlarmLog.append(context, "fallback player: every sound failed — generated tone")
        }
        return r.sounding
    }

    fun stop() {
        handler.removeCallbacks(toneLoop)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { tone?.release() }
        tone = null
    }
}

/**
 * Thin wrapper over AlarmManager for the time signals eumeter schedules:
 * a metric alarm ringing, its snooze, a reminder coming due. Exact when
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

    /** A TIMER's countdown reaching zero. Told to the system as an alarm
     *  clock, like a ring: that is the one kind of signal Android neither
     *  defers in Doze nor rations, and the one whose arrival lets the ring
     *  service start from the background. */
    fun scheduleTimerDue(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_TIMER_DUE, metricId, atMs)

    fun cancelTimerDue(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_TIMER_DUE, metricId)

    fun scheduleAlarm(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_ALARM_FIRE, metricId, atMs)

    fun cancelAlarm(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_ALARM_FIRE, metricId)

    /** Returns how it was set, for the alarm log. */
    fun scheduleSnoozeRing(metricId: Long, atMs: Long): String =
        schedule(TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE, metricId, atMs)

    fun cancelSnoozeRing(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE, metricId)

    fun scheduleReminder(metricId: Long, atMs: Long) =
        schedule(TimeSignalReceiver.ACTION_REMINDER_FIRE, metricId, atMs)

    /** THE RING GUARD: a signal a little after a ring starts (and every
     *  minute while it should be sounding) that checks something IS
     *  sounding and starts the ring again if not. Exact and while-idle,
     *  never shown as "the next alarm". */
    fun scheduleRingGuard(metricId: Long, atMs: Long) {
        val pi = guardIntent(metricId)
        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        runCatching {
            if (canExact) alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            else alarmManager.setWindow(AlarmManager.RTC_WAKEUP, atMs, 30_000L, pi)
        }
    }

    fun cancelRingGuard(metricId: Long) {
        runCatching { alarmManager.cancel(guardIntent(metricId)) }
        GUARD_LADDER_MS.indices.forEach { step ->
            runCatching { alarmManager.cancel(guardIntent(metricId, "ring/$step")) }
        }
    }

    /**
     * THE LADDER: guard looks set UP FRONT, each its own signal, at
     * [GUARD_LADDER_MS] after a ring is due. The guard used to be a chain —
     * each look scheduled the next — so a process that died while handling
     * one signal (killed for memory as it started, say) left NOTHING armed:
     * the ring was simply gone (seen 2026-11-17). These are armed before
     * the ring is attempted and do not depend on any process surviving.
     * [kind] "ring" guards a ring or snooze that is due; "fire" guards an
     * alarm's own first signal. A look that finds all well does nothing.
     */
    fun scheduleGuardLadder(metricId: Long, dueAt: Long, kind: String) {
        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        GUARD_LADDER_MS.forEachIndexed { step, after ->
            val pi = guardIntent(metricId, "$kind/$step")
            runCatching {
                if (canExact) alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt + after, pi)
                else alarmManager.setWindow(AlarmManager.RTC_WAKEUP, dueAt + after, 30_000L, pi)
            }
        }
    }

    fun cancelFireLadder(metricId: Long) {
        GUARD_LADDER_MS.indices.forEach { step ->
            runCatching { alarmManager.cancel(guardIntent(metricId, "fire/$step")) }
        }
    }

    /** [rung] null = the chained look; else one rung of a ladder — told
     *  apart by the intent's data, so each is its own PendingIntent. */
    private fun guardIntent(metricId: Long, rung: String? = null): PendingIntent =
        PendingIntent.getBroadcast(
            context, RING_GUARD_REQUEST or (metricId.toInt() and 0x0FFFFFFF),
            Intent(context, TimeSignalReceiver::class.java)
                .setAction(TimeSignalReceiver.ACTION_ALARM_RING_GUARD)
                .apply { if (rung != null) data = android.net.Uri.parse("eumeter-guard://$rung") }
                .putExtra(TimeSignalReceiver.EXTRA_METRIC_ID, metricId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun cancelReminder(metricId: Long) =
        cancel(TimeSignalReceiver.ACTION_REMINDER_FIRE, metricId)

    /**
     * ROUTINES (docs/ROUTINES.md): ONE signal for the earliest time-triggered
     * routine due — RoutineEngine works out which routines it was for when
     * it arrives, then sets the next. Exact while idle when the system
     * allows it, a short window otherwise. Never an alarm clock: a routine
     * is not "the next alarm", and its own request code keeps it clear of
     * every metric's signals.
     */
    fun scheduleRoutine(atMs: Long): String {
        val pi = routineIntent()
        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        val ways = buildList<Pair<String, () -> Unit>> {
            if (canExact) add("exact" to { alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) })
            add("window" to { alarmManager.setWindow(AlarmManager.RTC_WAKEUP, atMs, 60_000L, pi) })
            add("inexact" to { alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) })
        }
        for ((name, set) in ways) if (runCatching(set).isSuccess) return name
        return "NOT SET"
    }

    fun cancelRoutine() { runCatching { alarmManager.cancel(routineIntent()) } }

    private fun routineIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            context, ROUTINE_REQUEST,
            Intent(context, TimeSignalReceiver::class.java).setAction(TimeSignalReceiver.ACTION_ROUTINE_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Sets one signal and says how ("alarm clock", "exact", "window"). A
     * refusal by the system is never allowed to end the caller — a snooze
     * that threw here was silenced with nothing to bring it back — so each
     * way falls to the next, and every refusal is written to the alarm log.
     */
    private fun schedule(action: String, metricId: Long, atMs: Long): String {
        val pi = pendingIntent(action, metricId)
        val canExact = Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()
        val isAlarm = action == TimeSignalReceiver.ACTION_ALARM_FIRE ||
            action == TimeSignalReceiver.ACTION_ALARM_SNOOZE_FIRE ||
            action == TimeSignalReceiver.ACTION_TIMER_DUE
        val ways = buildList<Pair<String, () -> Unit>> {
            if (canExact && isAlarm) add("alarm clock" to { setAsAlarmClock(atMs, pi) })
            if (canExact) add("exact" to { alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) })
            add("window" to { alarmManager.setWindow(AlarmManager.RTC_WAKEUP, atMs, 60_000L, pi) })
            add("inexact" to { alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) })
        }
        for ((name, set) in ways) {
            val r = runCatching(set)
            if (r.isSuccess) return name
            AlarmLog.append(context, "schedule: ${action.substringAfterLast('.')} for metric $metricId refused as $name: ${r.exceptionOrNull()}")
        }
        AlarmLog.append(context, "schedule: ${action.substringAfterLast('.')} for metric $metricId COULD NOT BE SET AT ALL")
        return "NOT SET"
    }

    private fun setAsAlarmClock(atMs: Long, pi: PendingIntent) {
        run {
            // AN ALARM IS TOLD TO THE SYSTEM AS AN ALARM CLOCK: that is what
            // puts the next ring on the lock screen and the alarm icon in
            // the status bar, as any clock app's. A ring and its snooze
            // and a timer's countdown — a reminder is not "the next alarm".
            // Same operation intent as before, so cancel still finds it.
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, alarmClockShowIntent()), pi)
        }
    }

    private fun cancel(action: String, metricId: Long) {
        runCatching { alarmManager.cancel(pendingIntent(action, metricId)) }
    }

    /** Where a tap on the system's "next alarm" lands: the app, on home.
     *  One intent for every alarm — it carries nothing, so nothing in it
     *  can go stale. */
    private fun alarmClockShowIntent(): PendingIntent =
        PendingIntent.getActivity(
            context, ALARM_CLOCK_SHOW_REQUEST,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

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

/** Request code of the alarm clock's show intent — odd, where a countdown's
 *  own MainActivity intent is always even, and clear of the reminder bit. */
private const val ALARM_CLOCK_SHOW_REQUEST = 0x30000001

/** When the ladder's looks come, after the moment a ring is due. */
internal val GUARD_LADDER_MS = longArrayOf(20_000L, 75_000L, 180_000L, 480_000L)

/** Request code of the routines' one signal — its own value, clear of every metric's codes. */
private const val ROUTINE_REQUEST = 0x70000001

/** Request-code space of the ring guard's broadcasts — its own high bits,
 *  so no metric's fire/snooze/reminder code can collide with it. */
private const val RING_GUARD_REQUEST = 0x50000000

/** Notification ids: distinct per metric, distinct per signal kind. */
internal fun notificationId(metricId: Long, alarm: Boolean): Int =
    ((metricId.toInt() and 0x3FFFFFFF) shl 1) or (if (alarm) 1 else 0)

fun postAlarmNotification(
    context: Context,
    metricId: Long,
    metricName: String,
    timeLabel: String,
    message: String? = null,
    snoozeMinutes: List<Int> = emptyList(),
) {
    val n = buildAlarmNotification(context, metricId, metricName, timeLabel, message, snoozeMinutes)
    runCatching { NotificationManagerCompat.from(context).notify(notificationId(metricId, true), n) }
}

/** The ringing alarm's notification — posted directly, or as the ring
 *  service's own foreground notification (AlarmRingService). */
fun buildAlarmNotification(
    context: Context,
    metricId: Long,
    metricName: String,
    timeLabel: String,
    message: String? = null,
    snoozeMinutes: List<Int> = emptyList(),
): android.app.Notification {
    ensureTimeChannel(context)
    val ringScreen = alarmScreenIntent(context, metricId)
    val builder = NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(metricName)
        // the clock hidden (eu-common HiddenClock): the WORDS only; nothing about how or when it rings changes
        .setContentText(message?.takeIf { it.isNotBlank() } ?: ("Alarm" + com.eumeter.common.HiddenClock.phrase(" $timeLabel")))
        .setContentIntent(ringScreen)
        .setFullScreenIntent(ringScreen, true)
        // A RINGING ALARM CANNOT BE SWIPED AWAY: it stays until Off, a
        // snooze, or "no response" — each cancels it.
        .setAutoCancel(false)
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        // NO ONE-TAP OFF OR SNOOZE ON A SOUNDING ALARM (James, 2026-11-17).
        // The buttons that used to sit here ("Off", "Snooze 10m") ended a
        // ring on a single stray tap, exactly what the alarm screen no
        // longer allows. The one button, like a tap on the notification
        // itself, opens the alarm screen, where the choice is a drag.
        // [snoozeMinutes] only says whether the label mentions snoozing.
        .addAction(0, if (snoozeMinutes.isEmpty()) "Open to turn off" else "Open to turn off or snooze", ringScreen)
    message?.takeIf { it.isNotBlank() }?.let {
        builder.setStyle(NotificationCompat.BigTextStyle().bigText("$it\n\nRang $timeLabel"))
    }
    return builder.build()
}

/** One at a time: the service plays one ring. Outside every [notificationId]
 *  (those are odd or even small numbers shifted from a metric's id). */
private const val RING_RETURN_NOTIFICATION_ID = 0x7E570001

/**
 * "STILL RINGING" — the way back to the alarm screen for someone who left
 * it (Home, another app) while the alarm sounds, posted when the screen
 * comes on again and the alarm screen is not what it shows. Posted NEW
 * each time, with the same full-screen intent as the ring: over the lock
 * screen Android opens the alarm screen itself; with the phone in use it
 * is a heads-up to tap. It ends nothing and carries no button that does.
 * Gone the moment the alarm screen is back in front or the ring ends.
 */
fun postRingReturnNotification(context: Context, metricId: Long, metricName: String) {
    ensureTimeChannel(context)
    val ringScreen = alarmScreenIntent(context, metricId)
    val n = NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(metricName)
        .setContentText("Still ringing. Open to turn off or snooze")
        .setContentIntent(ringScreen)
        .setFullScreenIntent(ringScreen, true)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .build()
    runCatching {
        val mgr = NotificationManagerCompat.from(context)
        mgr.cancel(RING_RETURN_NOTIFICATION_ID)
        mgr.notify(RING_RETURN_NOTIFICATION_ID, n)
    }
}

fun cancelRingReturnNotification(context: Context) {
    runCatching { NotificationManagerCompat.from(context).cancel(RING_RETURN_NOTIFICATION_ID) }
}

/** THE ALARM SCREEN (AlarmRingActivity), not the home grid: full screen
 *  over the lock screen, and where a tap on the heads-up lands. Opening
 *  it never responds — Off is the response. */
private fun alarmScreenIntent(context: Context, metricId: Long): PendingIntent =
    PendingIntent.getActivity(
        context, notificationId(metricId, true) or 0x10000000,
        Intent(context, com.eumeter.app.AlarmRingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/** OFF right on the SNOOZED notification only — the alarm is silent there.
 *  A sounding ring's notification has no such button (see
 *  [buildAlarmNotification]), and the receiver ignores this one if it is
 *  pressed at the very moment the snooze has begun to ring. */
private fun alarmOffIntent(context: Context, metricId: Long): PendingIntent =
    PendingIntent.getBroadcast(
        context, notificationId(metricId, true) or 0x08000000,
        Intent(context, TimeSignalReceiver::class.java)
            .setAction(TimeSignalReceiver.ACTION_ALARM_RESPOND)
            .putExtra(TimeSignalReceiver.EXTRA_METRIC_ID, metricId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/**
 * A SNOOZED ALARM STAYS IN SIGHT. Snoozing used to clear the ring's
 * notification and leave nothing: no sign it would ring again, nothing to
 * turn it off from. This one says when it comes back and carries the same
 * Off. Silent, no full-screen intent — it is a status, not a ring.
 *
 * It takes the RING notification's id on purpose: the ring that ends the
 * snooze takes its place, and everything that answers the alarm already
 * cancels that id.
 */
fun postSnoozedNotification(
    context: Context,
    metricId: Long,
    metricName: String,
    untilLabel: String,
    message: String? = null,
) {
    ensureTimeChannel(context)
    val builder = NotificationCompat.Builder(context, ALARM_SNOOZED_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(metricName)
        // the clock hidden (eu-common HiddenClock): the words only
        .setContentText("Snoozed" + com.eumeter.common.HiddenClock.phrase(" until $untilLabel"))
        .setContentIntent(alarmScreenIntent(context, metricId))
        // Like the ring it stands in for, it cannot be swiped away: it
        // goes when the alarm is answered or rings again.
        .setAutoCancel(false)
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .addAction(0, "Off", alarmOffIntent(context, metricId))
    message?.takeIf { it.isNotBlank() }?.let {
        builder.setStyle(NotificationCompat.BigTextStyle().bigText("$it\n\nSnoozed until $untilLabel"))
    }
    runCatching { NotificationManagerCompat.from(context).notify(notificationId(metricId, true), builder.build()) }
}

/**
 * "Alarm 07:10 did not ring" — loud, on its own channel, there until it is
 * seen (a tap opens the app; a swipe clears it). Never the ring's own
 * notification id: answering some later ring must not take this away.
 */
fun postAlarmFailedNotification(context: Context, metricId: Long, title: String, text: String) {
    ensureTimeChannel(context)
    val id = (metricId.toInt() and 0x00FFFFFF) or 0x60000000
    val open = PendingIntent.getActivity(
        context, id, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, ALARM_FAILED_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(open)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ERROR)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(id, n) }
}

fun cancelAlarmNotification(context: Context, metricId: Long) {
    cancelRingReturnNotification(context)
    NotificationManagerCompat.from(context).cancel(notificationId(metricId, true))
}

/** One notification per FIRING, id derived from the firing's uid so a
 *  duplicate delivery replaces rather than stacks. */
private fun reminderNotificationId(fireUid: String): Int =
    fireUid.hashCode() or 0x40000000

/** eumeter's own notifications changed (a reminder posted or answered):
 *  the home re-reads which reminder panels wear a dot. */
object OwnNotifications {
    val changed = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** The extra naming the reminder metric a notification belongs to. */
    const val EXTRA_METRIC = "com.eumeter.reminder.METRIC"
}

fun postReminderNotification(
    context: Context,
    metricId: Long,
    metricName: String,
    itemText: String,
    fireUid: String,
    timeLabel: String,
    /** A family link the reminder carries (eu://…): the tap also opens it. */
    link: String = "",
) {
    ensureTimeChannel(context)
    val id = reminderNotificationId(fireUid)
    // Body tap opens the app AND acknowledges (the response is the data);
    // the Done action acknowledges without opening anything.
    val open = PendingIntent.getActivity(
        context, id,
        com.eumeter.app.OwnIntents.sign(context, Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_RESPOND_REMINDER_UID, fireUid)
            .apply { if (link.isNotBlank()) putExtra(MainActivity.EXTRA_REMINDER_LINK, link) }),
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
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(itemText)
        // THE CLOCK HIDDEN (ui-core ClockHide, docs/ROUTINES.md §11.4): a reminder
        // still comes, without its time of day or the notification's own stamp.
        .setContentText(if (com.eumeter.ui.time.ClockHide.hidden) metricName else "$metricName · $timeLabel")
        .setShowWhen(!com.eumeter.ui.time.ClockHide.hidden)
        .setContentIntent(open)
        .addAction(0, "Done", done)
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        // Pre-channel Android reads this instead of the channel's importance.
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        // Which reminder it is: its dot goes on that reminder's panels.
        .addExtras(android.os.Bundle().apply { putLong(OwnNotifications.EXTRA_METRIC, metricId) })
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    OwnNotifications.changed.value = System.currentTimeMillis()
}

fun cancelReminderNotification(context: Context, fireUid: String) {
    NotificationManagerCompat.from(context).cancel(reminderNotificationId(fireUid))
    OwnNotifications.changed.value = System.currentTimeMillis()
}

/** "02:03", "1:02:03" — the one duration format used across panels and data views. */
fun formatDurationSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
