package com.eumeter.euclock.desktop

import com.eumeter.euclock.core.Book
import com.eumeter.euclock.core.BookFiles
import com.eumeter.euclock.core.ClockTriggerOffers
import com.eumeter.euclock.core.Mark
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.TimeZone
import java.util.UUID

/**
 * THE STOPWATCHES ON THE DESKTOP: the phone's [Book] and its files
 * (core/BookFiles), written at once and safely on every change — the
 * phone's ClockStore without Android. Runs and laps are given to eumeter
 * metrics through eumeter desktop's capture door (DeskGive).
 */
class DeskStore {
    private val _book = MutableStateFlow(Book(
        live = BookFiles.readLive(DeskFiles.read("live.csv")),
        runs = BookFiles.readRuns(DeskFiles.read("runs.csv")),
        laps = BookFiles.readLaps(DeskFiles.read("laps.csv")),
        assigned = BookFiles.readAssigned(DeskFiles.read("assigned.csv")),
    ))
    val book: StateFlow<Book> = _book

    fun now(): Mark = DeskFiles.now()

    @Synchronized
    private fun apply(change: (Book) -> Book) {
        val before = _book.value
        val after = change(before)
        if (after == before) return
        if (after.live != before.live) DeskFiles.write("live.csv", BookFiles.writeLive(after.live))
        if (after.runs != before.runs) DeskFiles.write("runs.csv", BookFiles.writeRuns(after.runs))
        if (after.laps != before.laps) DeskFiles.write("laps.csv", BookFiles.writeLaps(after.laps))
        if (after.assigned != before.assigned) DeskFiles.write("assigned.csv", BookFiles.writeAssigned(after.assigned))
        _book.value = after
    }

    fun start(): String = UUID.randomUUID().toString().also { id ->
        val at = now()
        apply { it.start(id, at) }
        // eumeter's routines (R2): sent only when a routine uses it, never with the run's name
        com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.START, id, at.wall))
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
        if (running) com.eumeter.desk.DeskTriggers.fire(ClockTriggerOffers.fire(ClockTriggerOffers.STOP, id, at.wall))
    }
    fun label(id: String, name: String, tags: List<String>) = apply { it.label(id, name, tags) }
    fun delete(run: String) = apply { it.delete(run) }
    /** A run or lap given to an eumeter metric (the entry itself was added by eumeter's capture door). */
    fun assign(a: com.eumeter.euclock.core.Assigned) = apply { it.assign(a) }
}
