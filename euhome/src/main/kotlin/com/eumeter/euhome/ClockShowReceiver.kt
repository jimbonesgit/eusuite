package com.eumeter.euhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** "Show the clock" on euhome's notification (ClockHiding): the cover lifts at once. Not exported: only euhome's own notification reaches it. */
class ClockShowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ClockHiding.ACTION_SHOW) return
        runCatching { ClockHiding.showAgain(context.applicationContext) }
    }
}
