package com.eumeter.euclock.desktop

import com.eumeter.euclock.WatchHost
import com.eumeter.euclock.core.ClockTriggerOffers
import com.eumeter.euclock.core.WatchKeeper
import java.util.TimeZone

/**
 * THE STOPWATCHES ON THE DESKTOP (docs/EUCLOCK.md §8): the phone's
 * [WatchKeeper] over `~/.local/share/euclock/` (the same files, the same
 * migration from the old book), written at once and safely on every change.
 * A tied stopwatch's runs go to eumeter desktop over its family socket
 * (`clock-entry`, [DeskClocks.entry]); while eumeter isn't running they wait
 * on the stopwatch and go when it is.
 */
class DeskStore(private val prefs: DeskPrefs, private val clocks: DeskClocks) : WatchHost {
    override val keeper = WatchKeeper(
        read = DeskFiles::read,
        write = { name, text -> DeskFiles.write(name, text) },
        clock = DeskFiles::now,
        zoneMinAt = { TimeZone.getDefault().getOffset(it) / 60_000 },
        keepRuns = { prefs.keepRuns },
    )

    override val keepRuns: Boolean get() = prefs.keepRuns

    private fun nameOf(id: String) = keeper.book.value.watch(id)?.title ?: "Stopwatch"

    override fun start(id: String) {
        val run = keeper.start(id) ?: return
        // eumeter's routines (R2): sent only when a routine uses it
        com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.START, run, System.currentTimeMillis(), nameOf(id)))
    }

    override fun reset(id: String) {
        val name = nameOf(id)
        val ended = keeper.reset(id) ?: return
        com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.STOP, ended.id, ended.ended, name))
        flushSoon()
    }

    override fun flushSoon() {
        if (keeper.book.value.outbox.isEmpty()) return
        Thread({ keeper.flush { o -> clocks.entry(o) } }, "euclock-records").apply { isDaemon = true }.start()
    }
}
