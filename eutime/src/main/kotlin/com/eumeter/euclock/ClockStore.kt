package com.eumeter.euclock

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.eumeter.common.SafeFile
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.Watch
import com.eumeter.euclock.core.WatchKeeper
import java.io.File
import java.util.TimeZone

/**
 * EUTIME'S STOPWATCHES ON THE PHONE (docs/EUTIME.md §8): the shared
 * [WatchKeeper] over `files/clock/` — every change written at once, safely
 * (eu-common SafeFile), before the screen or the notifications hear of it,
 * so a process Android stops a moment later loses nothing. The first start
 * after the redesign migrates the old book there (core/WatchMigration).
 *
 * One per process: the screen and the notification buttons (ActionReceiver)
 * change the same stopwatches. Record on a linked stopwatch sends its run to
 * eumeter at once, off the main thread ([flushSoon]); one eumeter couldn't
 * take waits on the stopwatch and goes the next time (opening eutime, the
 * next record). Reset never sends anything.
 */
class ClockStore private constructor(private val app: Context) : WatchHost {

    private val dir = File(app.filesDir, "clock").apply { mkdirs() }

    override val keeper = WatchKeeper(
        read = { name -> runCatching { File(dir, name).takeIf { it.exists() }?.readText() }.getOrNull() },
        write = { name, text -> SafeFile.writeText(File(dir, name), text) },
        clock = ::now,
        zoneMinAt = { TimeZone.getDefault().getOffset(it) / 60_000 },
        keepRuns = { Prefs(app).keepRuns },
    ).also { k -> k.onChange = { Notifier.sync(app, it) } }

    override val keepRuns: Boolean get() = Prefs(app).keepRuns

    /** This moment, by both clocks (core/Mark.kt says why both). */
    fun now(): Mark = Mark(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount())

    private fun bootCount(): Int =
        runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    private fun nameOf(id: String) = keeper.book.value.watch(id)?.title ?: "Stopwatch"

    override fun start(id: String) {
        val run = keeper.start(id) ?: return
        // eumeter's routines (R2): sent only when a routine uses it
        ClockTriggers.fire(app, ClockTriggers.START, run, System.currentTimeMillis(), nameOf(id))
    }

    /** Reset: the run ends and is recorded nowhere (linked or not); it stays as the stopwatch's last run. */
    override fun reset(id: String) {
        val name = nameOf(id)
        val ended = keeper.reset(id) ?: return
        ClockTriggers.fire(app, ClockTriggers.STOP, ended.id, ended.ended, name)
    }

    /** Record: the run ends and goes into the metric the stopwatch is linked to. */
    override fun record(id: String) {
        val name = nameOf(id)
        val ended = keeper.record(id) ?: return
        ClockTriggers.fire(app, ClockTriggers.STOP, ended.id, ended.ended, name)
        flushSoon()
    }

    /** What is queued for eumeter, on a thread of its own (a seam call may take seconds). */
    override fun flushSoon() {
        if (!keeper.waiting) return
        Thread({ flushNow() }, "eutime-records").apply { isDaemon = true }.start()
    }

    /** Blocking: what can go to eumeter now goes (runs to record, entries of runs deleted or moved here to take out). */
    fun flushNow() {
        if (!keeper.waiting) return
        if (!runCatching { Eumeter.records(app) }.getOrDefault(false)) return
        keeper.flush(remove = { uid -> Eumeter.removeEntry(app, uid) }) { o -> Eumeter.entry(app, o) }
    }

    /** The general stopwatch (the notification's and a quick start's). */
    val general: String get() = Watch.GENERAL

    companion object {
        @Volatile private var one: ClockStore? = null
        fun get(ctx: Context): ClockStore =
            one ?: synchronized(this) { one ?: ClockStore(ctx.applicationContext).also { one = it } }
    }
}
