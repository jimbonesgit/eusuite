package com.eumeter.euclock.desktop

import com.eumeter.euclock.WatchHost
import com.eumeter.euclock.core.ClockTriggerOffers
import com.eumeter.euclock.core.WatchKeeper
import java.util.TimeZone

/**
 * THE STOPWATCHES ON THE DESKTOP (docs/EUTIME.md §8): the phone's
 * [WatchKeeper] over `~/.local/share/eutime/` (the same files, the same
 * migration from the old book), written at once and safely on every change.
 * A linked stopwatch's recorded runs go to eumeter desktop over its family
 * socket (`clock-entry`, [DeskClocks.entry]); while eumeter isn't running
 * they wait on the stopwatch and go when it is. Reset never sends anything.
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

    /** Reset: the run ends and is recorded nowhere (linked or not); it stays as the stopwatch's last run. */
    override fun reset(id: String) {
        val name = nameOf(id)
        val ended = keeper.reset(id) ?: return
        com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.STOP, ended.id, ended.ended, name))
    }

    /** Record: the run ends and goes into the metric the stopwatch is linked to. */
    override fun record(id: String) {
        val name = nameOf(id)
        val ended = keeper.record(id) ?: return
        com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.STOP, ended.id, ended.ended, name))
        flushSoon()
    }

    override fun flushSoon() {
        if (!keeper.waiting || !clocks.records.value) return
        Thread({ keeper.flush(remove = { uid -> clocks.removeEntry(uid) }) { o -> clocks.entry(o) } }, "eutime-records").apply { isDaemon = true }.start()
    }
}
