package com.eumeter.euclock

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.eumeter.common.SafeFile
import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.BookFiles
import com.eumeter.euclock.core.Mark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.TimeZone
import java.util.UUID

/**
 * EUCLOCK'S STOPWATCHES ON THE PHONE: the [Book] in memory, its three files
 * in `files/clock/` (BookFiles), and the one way to change it. Every change
 * is written at once, safely (eu-common SafeFile: beside, flushed, moved
 * over), before the screen or the notifications hear of it — so a process
 * Android stops a moment later loses nothing.
 *
 * One per process: the screen and the notification buttons (ActionReceiver)
 * change the same book.
 */
class ClockStore private constructor(private val app: Context) {

    private val dir = File(app.filesDir, "clock").apply { mkdirs() }
    private val liveFile = File(dir, "live.csv")
    private val runsFile = File(dir, "runs.csv")
    private val lapsFile = File(dir, "laps.csv")
    private val assignedFile = File(dir, "assigned.csv")

    private val _book = MutableStateFlow(load())
    val book: StateFlow<Book> = _book

    private fun read(f: File): String? = runCatching { if (f.exists()) f.readText() else null }.getOrNull()

    private fun load() = Book(
        live = BookFiles.readLive(read(liveFile)),
        runs = BookFiles.readRuns(read(runsFile)),
        laps = BookFiles.readLaps(read(lapsFile)),
        assigned = BookFiles.readAssigned(read(assignedFile)),
    )

    /** This moment, by both clocks (core/Mark.kt says why both). */
    fun now(): Mark = Mark(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount())

    private fun bootCount(): Int =
        runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    @Synchronized
    private fun apply(change: (Book) -> Book) {
        val before = _book.value
        val after = change(before)
        if (after == before) return
        if (after.live != before.live) SafeFile.writeText(liveFile, BookFiles.writeLive(after.live))
        if (after.runs != before.runs) SafeFile.writeText(runsFile, BookFiles.writeRuns(after.runs))
        if (after.laps != before.laps) SafeFile.writeText(lapsFile, BookFiles.writeLaps(after.laps))
        if (after.assigned != before.assigned) SafeFile.writeText(assignedFile, BookFiles.writeAssigned(after.assigned))
        _book.value = after
        Notifier.sync(app, after)
    }

    fun start(): String {
        val id = UUID.randomUUID().toString()
        val at = now()
        apply { it.start(id, at) }
        // eumeter's routines (R2): sent only when a routine uses it, never with the run's name
        ClockTriggers.fire(app, ClockTriggers.START, id, at.wall)
        return id
    }

    fun lap(id: String) = apply { it.lap(id, now()) }
    fun pause(id: String) = apply { it.pause(id, now()) }
    fun resume(id: String) = apply { it.resume(id, now()) }

    fun end(id: String) {
        val running = _book.value.stopwatch(id) != null
        val at = now()
        apply { b ->
            val started = b.stopwatch(id)?.started?.wall ?: System.currentTimeMillis()
            b.end(id, at, TimeZone.getDefault().getOffset(started) / 60_000)
        }
        if (running) ClockTriggers.fire(app, ClockTriggers.STOP, id, at.wall)
    }

    fun label(id: String, name: String, tags: List<String>) = apply { it.label(id, name, tags) }
    fun delete(run: String) = apply { it.delete(run) }
    /** A run or lap given to an eumeter metric (the entry itself was added by eumeter's capture). */
    fun assign(a: com.eumeter.euclock.core.Assigned) = apply { it.assign(a) }

    companion object {
        @Volatile private var one: ClockStore? = null
        fun get(ctx: Context): ClockStore =
            one ?: synchronized(this) { one ?: ClockStore(ctx.applicationContext).also { one = it } }
    }
}
