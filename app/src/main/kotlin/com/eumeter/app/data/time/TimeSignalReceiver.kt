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
 * Receives the exact-alarm signals eumeter schedules for itself: a countdown
 * reaching zero, or a metric alarm ringing. All real logic lives in
 * TimeKeeper/AlarmEngine — the receiver just wakes them, and both re-check
 * wall-clock time so a duplicate or late delivery can never double-log.
 */
@AndroidEntryPoint
class TimeSignalReceiver : BroadcastReceiver() {

    @Inject lateinit var timeKeeper: TimeKeeper
    @Inject lateinit var alarmEngine: AlarmEngine

    override fun onReceive(context: Context, intent: Intent) {
        val metricId = intent.getLongExtra(EXTRA_METRIC_ID, -1L)
        val action   = intent.action ?: return
        val pending  = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_COUNTDOWN_DUE        -> timeKeeper.completeDueCountdowns()
                    ACTION_ALARM_FIRE           -> if (metricId > 0) alarmEngine.onFired(metricId)
                    ACTION_ALARM_SNOOZE_FIRE    -> if (metricId > 0) alarmEngine.onSnoozeRing(metricId)
                    ACTION_ALARM_SNOOZE_REQUEST -> {
                        val mins = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 0)
                        if (metricId > 0 && mins > 0) alarmEngine.snooze(metricId, mins)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_COUNTDOWN_DUE        = "com.eumeter.app.COUNTDOWN_DUE"
        const val ACTION_ALARM_FIRE           = "com.eumeter.app.ALARM_FIRE"
        const val ACTION_ALARM_SNOOZE_FIRE    = "com.eumeter.app.ALARM_SNOOZE_FIRE"
        const val ACTION_ALARM_SNOOZE_REQUEST = "com.eumeter.app.ALARM_SNOOZE_REQUEST"
        const val EXTRA_METRIC_ID             = "metricId"
        const val EXTRA_SNOOZE_MINUTES        = "snoozeMinutes"
    }
}
