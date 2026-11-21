package com.eumeter.euclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The buttons on a stopwatch's notification (Notifier). Not exported: only
 * euclock's own notifications reach it. [EXTRA_ID] is the stopwatch's id
 * (the one you keep, docs/EUCLOCK.md §8). STOP is Reset: the run ends and
 * the stopwatch reads 0 — a tied one's run goes to eumeter at once (off this
 * receiver's thread, [goAsync]), so a reset from the shade is recorded like
 * one from the screen; nothing is left "waiting for a tap".
 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val store = ClockStore.get(ctx)
        when (intent.action) {
            LAP -> store.keeper.lap(id)
            PAUSE -> store.keeper.pause(id)
            RESUME -> store.keeper.resume(id)
            STOP -> {
                val pending = goAsync()
                val name = store.keeper.book.value.watch(id)?.title ?: "Stopwatch"
                val ended = store.keeper.reset(id)
                Thread({
                    runCatching {
                        if (ended != null) ClockTriggers.fire(ctx, ClockTriggers.STOP, ended.id, ended.ended, name)
                        store.flushNow()
                    }
                    pending.finish()
                }, "euclock-reset").start()
            }
        }
        // a button pressed on a notification the store no longer has (reset elsewhere): put the shade right
        Notifier.sync(ctx, store.keeper.book.value)
    }

    companion object {
        const val EXTRA_ID = "id"
        const val LAP = "com.eumeter.euclock.LAP"
        const val PAUSE = "com.eumeter.euclock.PAUSE"
        const val RESUME = "com.eumeter.euclock.RESUME"
        /** Reset (the button says "Reset", or "Record" on a tied stopwatch). */
        const val STOP = "com.eumeter.euclock.STOP"
    }
}
