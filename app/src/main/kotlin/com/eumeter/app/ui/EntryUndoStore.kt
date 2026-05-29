package com.eumeter.app.ui

import com.eumeter.app.domain.model.MetricEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed class EntryUndoPhase {
    /** "Saved · Undo" — the newly logged entry can still be deleted. */
    data class Pending(val entryId: Long, val isRedo: Boolean = false) : EntryUndoPhase()
    /** "Undone · tap to redo" — deleted entry held in memory for re-insertion. */
    data class Undone(val entry: MetricEntry) : EntryUndoPhase()
}

/**
 * Singleton state holder for the undo/redo chip shown after a metric entry is logged.
 * Written by HomeViewModel (Pending) and EntryUndoViewModel (Undone).
 * Read by EntryUndoViewModel, rendered in EumeterRoot above PulseOverlay.
 */
@Singleton
class EntryUndoStore @Inject constructor() {
    private val _phase = MutableStateFlow<EntryUndoPhase?>(null)
    val phase: StateFlow<EntryUndoPhase?> = _phase.asStateFlow()

    fun set(phase: EntryUndoPhase?) { _phase.value = phase }
}
