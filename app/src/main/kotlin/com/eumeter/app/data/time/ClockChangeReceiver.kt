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
 * THE CLOCK CHANGED UNDER THE ALARMS: the phone crossed into another time
 * zone, or its time was set.
 *
 * An alarm's signal is armed for an INSTANT, worked out from the wall clock
 * as it read when the alarm was last armed. Until 2026-12-13 nothing armed
 * it again when the zone changed: "07:00" set at home rang at home's seven
 * after a flight — three hours LATE after flying east (a wake-up missed),
 * at four in the morning after flying west — until some metric happened to
 * be saved. (eutime's own engine has always re-armed here, and its comment
 * said eumeter did too.) Reminders and routines' times of day are the same.
 *
 * Every schedule is worked out again from the clock as it now reads, by the
 * very calls a boot makes. Both broadcasts are the system's own, and both
 * may be declared in the manifest (they are exempt from the implicit-
 * broadcast limits); no permission.
 */
@AndroidEntryPoint
class ClockChangeReceiver : BroadcastReceiver() {

    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var reminderEngine: ReminderEngine
    @Inject lateinit var routineEngine: com.eumeter.app.data.routine.RoutineEngine

    override fun onReceive(context: Context, intent: Intent) {
        val zone = intent.action == Intent.ACTION_TIMEZONE_CHANGED
        if (!zone && intent.action != Intent.ACTION_TIME_CHANGED) return
        AlarmLog.append(
            context,
            if (zone) "clock: time zone changed to ${java.util.TimeZone.getDefault().id}: every alarm and reminder armed again for the clock as it now reads"
            else "clock: the time was set: every alarm and reminder armed again",
        )
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatching { alarmEngine.rescheduleAll() }.onFailure { AlarmLog.append(context, "clock: re-arming the alarms failed: $it") }
                runCatching { reminderEngine.rescheduleAll() }
                runCatching { routineEngine.rescheduleAll() }
                // an event keeps its own moment: eucalendar says what that is on this clock
                if (zone) com.eumeter.app.family.FamilySets.follow(context)
            } finally {
                pending.finish()
            }
        }
    }
}
