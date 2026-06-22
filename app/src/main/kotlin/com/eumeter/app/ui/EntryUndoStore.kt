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
) {
    sealed class Phase {
        /** "Saved · Undo" — these entries can still be deleted. */
        data class Pending(val entryIds: List<Long>) : Phase()
        /** "Undone · tap to redo" — deleted entries held in memory for re-insertion. */
        data class Undone (val entries : List<MetricEntry>) : Phase()
    }
}

/**
 * Singleton list of undo/redo chips. Multiple chips for different metrics
 * stack vertically; rapid logs of the same metric coalesce into one chip
 * (so a single undo reverts the whole burst).
 *
 * Owns its own 4 s per-chip auto-expiry. Written by HomeViewModel
 * (appendPending) and EntryUndoViewModel (undo/redo/dismiss). Read &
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
}
