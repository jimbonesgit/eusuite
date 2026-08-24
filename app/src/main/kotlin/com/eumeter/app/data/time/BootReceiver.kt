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
 * AlarmManager schedules die with a reboot; persisted runs and alarm specs do
 * not. Re-arm everything so a stopwatch keeps its wall-clock truth and the
 * next metric alarm still rings.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var timeKeeper: TimeKeeper
    @Inject lateinit var alarmEngine: AlarmEngine

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                timeKeeper.restore()
                alarmEngine.restore()
            } finally {
                pending.finish()
            }
        }
    }
}
