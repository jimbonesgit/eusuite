package com.eumeter.app.data.time

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Receives the exact-alarm signals eumeter schedules for itself: a metric
 * alarm ringing, a reminder coming due. All real logic lives in the engines
 * — the receiver just wakes them, and they re-check wall-clock time so a
 * duplicate or late delivery can never double-log.
 */
@AndroidEntryPoint
class TimeSignalReceiver : BroadcastReceiver() {

    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var timerEngine: TimerEngine
    @Inject lateinit var reminderEngine: ReminderEngine
    @Inject lateinit var routineEngine: com.eumeter.app.data.routine.RoutineEngine
    @Inject lateinit var quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase

    override fun onReceive(context: Context, intent: Intent) {
        val metricId = intent.getLongExtra(EXTRA_METRIC_ID, -1L)
        val action   = intent.action ?: return
        // EVERY RING SIGNAL IS WRITTEN DOWN THE MOMENT IT ARRIVES, before
        // anything can wait or fail: whether a signal reached the app at all
        // is the first thing to know about an alarm that did not ring.
        if (action == ACTION_ALARM_FIRE || action == ACTION_ALARM_SNOOZE_FIRE ||
            action == ACTION_TIMER_DUE || action == ACTION_ALARM_SNOOZE_REQUEST || action == ACTION_ALARM_RESPOND
        ) AlarmLog.append(context, "signal: ${action.substringAfterLast('.')} metric $metricId")
        // A SOUNDING ALARM IS NOT ANSWERED FROM A NOTIFICATION BUTTON (James,
        // 2026-11-17: any choice on a ringing alarm must be intentional — a
        // drag on the alarm screen). The ring's own notification no longer
        // has such buttons; what can still arrive is the SNOOZED
        // notification's "Off", pressed just as the snooze began to ring, or
        // a button on a notification posted by an older build. While this
        // process knows the alarm is sounding, that press does nothing.
        // Snoozed and silent — or in a fresh process that cannot know — Off
        // is Off, as before.
        if ((action == ACTION_ALARM_RESPOND || action == ACTION_ALARM_SNOOZE_REQUEST) &&
            metricId > 0 && AlarmRingService.playing(metricId)
        ) {
            AlarmLog.append(context, "signal ignored: a notification button while metric $metricId is sounding — a sounding alarm is answered on its screen")
            return
        }
        // OFF / SNOOZE SILENCE THE RING RIGHT HERE, synchronously, before
        // anything that could wait or fail (see AlarmRingService).
        if (action == ACTION_ALARM_RESPOND || action == ACTION_ALARM_SNOOZE_REQUEST) {
            AlarmRingService.stop(context)
            AlarmSoundPlayer.stop()
        }
        val pending  = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_ALARM_FIRE           -> if (metricId > 0) alarmEngine.onFired(metricId)
                    ACTION_TIMER_DUE            -> if (metricId > 0) timerEngine.onDue(metricId)
                    ACTION_TIMER_PAUSE          -> if (metricId > 0) timerEngine.pause(metricId)
                    ACTION_TIMER_RESUME         -> if (metricId > 0) timerEngine.resume(metricId)
                    ACTION_TIMER_STOP           -> if (metricId > 0) timerEngine.stop(metricId)
                    // the running-timer notification's Discard: the run let go, nothing recorded (TimerEngine.discard)
                    ACTION_TIMER_DISCARD        -> if (metricId > 0) timerEngine.discard(metricId)
                    ACTION_ALARM_SNOOZE_FIRE    -> if (metricId > 0) alarmEngine.onSnoozeRing(metricId)
                    ACTION_ALARM_RING_GUARD     -> if (metricId > 0) alarmEngine.onRingGuard(metricId)
                    ACTION_ALARM_SNOOZE_REQUEST -> {
                        val mins = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 0)
                        if (metricId > 0 && mins > 0) alarmEngine.snooze(metricId, mins)
                    }
                    ACTION_ALARM_RESPOND -> if (metricId > 0) alarmEngine.respond(metricId)
                    ACTION_REMINDER_FIRE -> if (metricId > 0) reminderEngine.onFired(metricId)
                    ACTION_ROUTINE_FIRE  -> runCatching { routineEngine.onTimeSignal() }
                    ACTION_REMINDER_DONE -> intent.getStringExtra(EXTRA_REMINDER_UID)
                        ?.takeIf { it.isNotBlank() }
                        ?.let {
                            reminderEngine.respond(it)
                            // DONE GOES OUT AT ONCE (James, 2026-11-30: "marking a notif reminder done on
                            // mobile, never seemed to sync back to desktop"): the Done button is pressed
                            // with eumeter closed, so nothing else would write the journal until the app
                            // was next opened or eusync's periodic pass asked.
                            runCatching { quickPush.request("reminder-done", force = true) }
                        }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ALARM_FIRE           = "com.eumeter.app.ALARM_FIRE"
        const val ACTION_TIMER_DUE            = "com.eumeter.app.TIMER_DUE"
        const val ACTION_TIMER_PAUSE          = "com.eumeter.app.TIMER_PAUSE"
        const val ACTION_TIMER_RESUME         = "com.eumeter.app.TIMER_RESUME"
        const val ACTION_TIMER_STOP           = "com.eumeter.app.TIMER_STOP"
        const val ACTION_TIMER_DISCARD        = "com.eumeter.app.TIMER_DISCARD"
        const val ACTION_ALARM_SNOOZE_FIRE    = "com.eumeter.app.ALARM_SNOOZE_FIRE"
        const val ACTION_ALARM_RING_GUARD     = "com.eumeter.app.ALARM_RING_GUARD"
        const val ACTION_ALARM_SNOOZE_REQUEST = "com.eumeter.app.ALARM_SNOOZE_REQUEST"
        const val ACTION_ALARM_RESPOND        = "com.eumeter.app.ALARM_RESPOND"
        const val ACTION_REMINDER_FIRE        = "com.eumeter.app.REMINDER_FIRE"
        const val ACTION_REMINDER_DONE        = "com.eumeter.app.REMINDER_DONE"
        const val ACTION_ROUTINE_FIRE         = "com.eumeter.app.ROUTINE_FIRE"
        const val EXTRA_METRIC_ID             = "metricId"
        const val EXTRA_SNOOZE_MINUTES        = "snoozeMinutes"
        const val EXTRA_REMINDER_UID          = "reminderUid"
    }
}
