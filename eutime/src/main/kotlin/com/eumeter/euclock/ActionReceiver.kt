package com.eumeter.euclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The buttons on a stopwatch's notification (Notifier) and on an own timer's
 * (OwnEngine.showTimers). Not exported: only eutime's own notifications
 * reach it. [EXTRA_ID] is the stopwatch's id (the one you keep,
 * docs/EUTIME.md §8), or the own timer's run.
 *
 * [RESET] lets the run go: the stopwatch reads 0 and nothing is recorded,
 * linked or not. [RECORD] ends it into the metric it is linked to — sent to
 * eumeter at once (off this receiver's thread, [goAsync]), so a record from
 * the shade is like one from the screen. [STOP] is the old button's name: a
 * notification posted before the update still carries it, and it does what
 * its word said then ("Record" on a linked stopwatch, "Reset" on any other).
 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val store = ClockStore.get(ctx)
        when (intent.action) {
            LAP -> store.keeper.lap(id)
            PAUSE -> store.keeper.pause(id)
            RESUME -> store.keeper.resume(id)
            RESET -> store.reset(id)
            RECORD, STOP -> {
                val pending = goAsync()
                val name = store.keeper.book.value.watch(id)?.title ?: "Stopwatch"
                val ended = store.keeper.record(id)
                Thread({
                    runCatching {
                        if (ended != null) ClockTriggers.fire(ctx, ClockTriggers.STOP, ended.id, ended.ended, name)
                        store.flushNow()
                    }
                    pending.finish()
                }, "eutime-record").start()
            }
            // a countdown of eutime's own engine: pause, carry on, record, or let it go — without opening eutime
            TIMER_PAUSE, TIMER_RESUME, TIMER_CANCEL, TIMER_RECORD -> {
                val pending = goAsync()
                val act = when (intent.action) {
                    TIMER_PAUSE -> com.eumeter.common.FamilyClock.Act.PAUSE
                    TIMER_RESUME -> com.eumeter.common.FamilyClock.Act.RESUME
                    // Record: the run ends into the metric it is linked to (sent to eumeter off this thread, by the store)
                    TIMER_RECORD -> com.eumeter.common.FamilyClock.Act.STOP
                    else -> com.eumeter.common.FamilyClock.Act.DISCARD
                }
                Thread({
                    runCatching { kotlinx.coroutines.runBlocking { Ringing.get(ctx).ownTimer(act, id) } }
                    pending.finish()
                }, "eutime-timer").start()
                return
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
        /** The one button of before 2026-11-22 ("Reset", or "Record" on a linked stopwatch): still answered, as [RECORD]. */
        const val STOP = "com.eumeter.euclock.STOP"
        const val RESET = "com.eumeter.euclock.RESET"
        const val RECORD = "com.eumeter.euclock.RECORD"
        const val TIMER_PAUSE = "com.eumeter.euclock.TIMER_PAUSE"
        const val TIMER_RESUME = "com.eumeter.euclock.TIMER_RESUME"
        const val TIMER_CANCEL = "com.eumeter.euclock.TIMER_CANCEL"
        const val TIMER_RECORD = "com.eumeter.euclock.TIMER_RECORD"
    }
}
