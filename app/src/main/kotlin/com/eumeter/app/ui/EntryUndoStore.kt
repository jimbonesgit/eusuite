package com.eumeter.app.ui

import com.eumeter.app.domain.model.MetricEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class UndoChip(
    val id          : Long,
    val metricId    : Long,
    val metricLabel : String,
    val phase       : Phase,
    val isRedo      : Boolean = false,
    /** Back after an edit made from it was saved — the label says so. */
    val isSaved     : Boolean = false,
    /** Raised by a Delete in a history (the log, a metric's data page): the
     *  chip offers the row back ("Deleted — tap to undo") and goes once it
     *  is restored. */
    val isDelete    : Boolean = false,
) {
    sealed class Phase {
        /** "Saved · Undo" — these entries can still be deleted. */
        data class Pending(val entryIds: List<Long>) : Phase()
        /** "Undone · tap to redo" — deleted entries held in memory for re-insertion. */
        data class Undone (val entries : List<MetricEntry>) : Phase()
        /** A plain word about a metric, in the same chip as everything else
         *  logged ("Rings at 07:30 · in 7 h 32 min"). Nothing to undo. */
        data class Notice (val text: String) : Phase()
    }
}

/**
 * Singleton list of undo/redo chips. Multiple chips for different metrics
 * stack vertically; rapid logs of the same metric coalesce into one chip
 * (so a single undo reverts the whole burst).
 *
 * Owns its own 4 s per-chip auto-expiry. Written by HomeViewModel
 * (appendPending) and EntryUndoViewModel (undo/redo/dismiss/edit). Read &
 * rendered in EumeterRoot above PulseOverlay.
 */
@Singleton
class EntryUndoStore @Inject constructor() {
    private val _chips = MutableStateFlow<List<UndoChip>>(emptyList())
    val chips: StateFlow<List<UndoChip>> = _chips.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val expiryJobs = mutableMapOf<Long, Job>()
    private var nextId = 1L

    /**
     * Append a newly-logged entry. If a Pending chip already exists for this
     * metric, merge into it (resetting the expiry timer). Otherwise create a
     * new chip. Returns the chip id.
     */
    @Synchronized
    fun appendPending(metricId: Long, metricLabel: String, entryId: Long): Long {
        val current = _chips.value
        val existingIdx = current.indexOfFirst {
            it.metricId == metricId && it.phase is UndoChip.Phase.Pending
        }
        val id: Long
        if (existingIdx >= 0) {
            val existing = current[existingIdx]
            id = existing.id
            val merged = (existing.phase as UndoChip.Phase.Pending).entryIds + entryId
            val updated = existing.copy(
                phase  = UndoChip.Phase.Pending(merged),
                isRedo = false,
                // "Edit" now means the new entry, which nobody has edited.
                isSaved = false,
            )
            _chips.value = current.toMutableList().also { it[existingIdx] = updated }
        } else {
            id = nextId++
            _chips.value = current + UndoChip(
                id          = id,
                metricId    = metricId,
                metricLabel = metricLabel,
                phase       = UndoChip.Phase.Pending(listOf(entryId)),
            )
        }
        scheduleExpiry(id)
        return id
    }

    /**
     * A notice about [metricId] in the chip stack — the same place and look
     * as the chip a metric tap raises (Jim, 2026-09-24: the alarm's own
     * "patch" was a one-off unlike every other). A newer notice for the same
     * metric replaces the older one.
     */
    @Synchronized
    fun notice(metricId: Long, text: String): Long {
        val current = _chips.value
        val idx = current.indexOfFirst { it.metricId == metricId && it.phase is UndoChip.Phase.Notice }
        val id: Long
        if (idx >= 0) {
            id = current[idx].id
            _chips.value = current.toMutableList().also {
                it[idx] = it[idx].copy(metricLabel = text, phase = UndoChip.Phase.Notice(text))
            }
        } else {
            id = nextId++
            _chips.value = current + UndoChip(id, metricId, text, UndoChip.Phase.Notice(text))
        }
        scheduleExpiry(id)
        return id
    }

    /**
     * A word after an act that is about no one metric ("Filed in Work",
     * "No app can open x.pdf"): the same chip stack, where every other app's
     * word goes too (docs/FAMILY_UI.md §14; these were system toasts). A
     * newer word replaces the older.
     */
    fun say(text: String): Long = notice(GENERAL, text)

    /**
     * Put [chip] back on screen with a fresh 4 s — the chip an edit sheet was
     * opened from, returning once the sheet closes (it is off screen while
     * the sheet is open, so it cannot run out underneath the edit).
     *
     * Same coalescing as [appendPending]: if the metric raised another
     * Pending chip meanwhile, that one absorbs these entries instead of a
     * second chip appearing. The returning entries go LAST, so "Edit" opens
     * the entry that was just being edited.
     */
    @Synchronized
    fun restore(chip: UndoChip): Long {
        val current = _chips.value
        val pending = chip.phase as? UndoChip.Phase.Pending
        val existingIdx = if (pending == null) -1 else current.indexOfFirst {
            it.metricId == chip.metricId && it.phase is UndoChip.Phase.Pending
        }
        val id: Long
        if (pending != null && existingIdx >= 0) {
            val existing = current[existingIdx]
            id = existing.id
            val others = (existing.phase as UndoChip.Phase.Pending).entryIds - pending.entryIds.toSet()
            _chips.value = current.toMutableList().also {
                it[existingIdx] = chip.copy(id = id, phase = UndoChip.Phase.Pending(others + pending.entryIds))
            }
        } else {
            id = nextId++
            _chips.value = current + chip.copy(id = id)
        }
        scheduleExpiry(id)
        return id
    }

    /**
     * A row deleted from a history (walkthrough 2026-11-21): deletes are
     * tombstones, so the row can come back — the same chip as an undone
     * log, worded for a delete. Before this, a mis-tapped Delete on the
     * data page or in the log was final.
     */
    @Synchronized
    fun deleted(metricId: Long, metricLabel: String, entry: MetricEntry): Long {
        val id = nextId++
        _chips.value = _chips.value + UndoChip(
            id = id, metricId = metricId, metricLabel = metricLabel,
            phase = UndoChip.Phase.Undone(listOf(entry)), isDelete = true,
        )
        scheduleExpiry(id, 6_000L)
        return id
    }

    /** Replace a chip in place via [transform]. Returning null removes it.
     *  Also (re)starts the 4 s expiry so undone chips auto-dismiss. */
    @Synchronized
    fun replace(chipId: Long, transform: (UndoChip) -> UndoChip?) {
        val current = _chips.value
        val idx = current.indexOfFirst { it.id == chipId }
        if (idx < 0) return
        val next = transform(current[idx])
        if (next == null) {
            cancelExpiry(chipId)
            _chips.value = current.filterIndexed { i, _ -> i != idx }
        } else {
            _chips.value = current.toMutableList().also { it[idx] = next }
            scheduleExpiry(chipId)
        }
    }

    @Synchronized
    fun remove(chipId: Long) {
        cancelExpiry(chipId)
        _chips.value = _chips.value.filterNot { it.id == chipId }
    }

    @Synchronized
    fun clear() {
        expiryJobs.values.forEach { it.cancel() }
        expiryJobs.clear()
        _chips.value = emptyList()
    }

    private fun scheduleExpiry(chipId: Long, ms: Long = 4_000L) {
        expiryJobs[chipId]?.cancel()
        expiryJobs[chipId] = scope.launch {
            delay(ms)
            remove(chipId)
        }
    }

    private fun cancelExpiry(chipId: Long) {
        expiryJobs.remove(chipId)?.cancel()
    }

    private companion object {
        /** The "metric" of [say]'s words: no metric has this id. */
        const val GENERAL = Long.MIN_VALUE
    }
}
