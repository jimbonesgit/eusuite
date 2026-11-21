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
 * EUCLOCK'S STOPWATCHES ON THE PHONE (docs/EUCLOCK.md §8): the shared
 * [WatchKeeper] over `files/clock/` — every change written at once, safely
 * (eu-common SafeFile), before the screen or the notifications hear of it,
 * so a process Android stops a moment later loses nothing. The first start
 * after the redesign migrates the old book there (core/WatchMigration).
 *
 * One per process: the screen and the notification buttons (ActionReceiver)
 * change the same stopwatches. A reset of a tied stopwatch sends its run to
 * eumeter at once, off the main thread ([flushSoon]); one eumeter couldn't
 * take waits on the stopwatch and goes the next time (opening euclock, the
 * next reset).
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

    override fun reset(id: String) {
        val name = nameOf(id)
        val ended = keeper.reset(id) ?: return
        ClockTriggers.fire(app, ClockTriggers.STOP, ended.id, ended.ended, name)
        flushSoon()
    }

    /** The queued runs to eumeter, on a thread of their own (a seam call may take seconds). */
    override fun flushSoon() {
        if (keeper.book.value.outbox.isEmpty()) return
        Thread({ flushNow() }, "euclock-records").apply { isDaemon = true }.start()
    }

    /** Blocking: what can go to eumeter now goes. */
    fun flushNow() {
        if (keeper.book.value.outbox.isEmpty()) return
        if (!runCatching { Eumeter.records(app) }.getOrDefault(false)) return
        keeper.flush { o -> Eumeter.entry(app, o) }
    }

    /** The general stopwatch (the notification's and a quick start's). */
    val general: String get() = Watch.GENERAL

    companion object {
        @Volatile private var one: ClockStore? = null
        fun get(ctx: Context): ClockStore =
            one ?: synchronized(this) { one ?: ClockStore(ctx.applicationContext).also { one = it } }
    }
}
