package com.eumeter.euclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The buttons on a stopwatch's notification (Notifier). Not exported: only euclock's own notifications reach it. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val store = ClockStore.get(ctx)
        when (intent.action) {
            LAP -> store.lap(id)
            PAUSE -> store.pause(id)
            RESUME -> store.resume(id)
            STOP -> store.end(id)
        }
        // a button pressed on a notification the store no longer has (ended elsewhere): put the shade right
        Notifier.sync(ctx, store.book.value)
    }

    companion object {
        const val EXTRA_ID = "id"
        const val LAP = "com.eumeter.euclock.LAP"
        const val PAUSE = "com.eumeter.euclock.PAUSE"
        const val RESUME = "com.eumeter.euclock.RESUME"
        const val STOP = "com.eumeter.euclock.STOP"
    }
}
