package com.eumeter.eubooks

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyConflictException
import kotlin.reflect.KProperty

/**
 * A STATE THAT A WORKER CHANGES, and the page hears of it every time. A plain state written off the window's own thread
 * is lost to the page when the window gathers what has changed at that very moment: the value is there, and nothing is
 * drawn anew. (A note that came from the phone stayed unseen on the open page, once in some ten runs of its test,
 * 2026-12-30.) Here each change is made in a snapshot of its own, which is handed over whole.
 */
class Heard<T>(first: T) {
    private val state = mutableStateOf(first)
    operator fun getValue(of: Any?, p: KProperty<*>): T = state.value
    operator fun setValue(of: Any?, p: KProperty<*>, v: T) {
        // (two threads at one moment: the later one says it again)
        while (true) try { Snapshot.withMutableSnapshot { state.value = v }; return } catch (_: SnapshotApplyConflictException) {}
    }
}
