package com.eumeter.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel scoped to the Activity that drives the undo/redo chip rendered in
 * EumeterRoot (above PulseOverlay). Reads/writes state from [EntryUndoStore].
 */
@HiltViewModel
class EntryUndoViewModel @Inject constructor(
    private val store: EntryUndoStore,
    private val metricRepository: MetricRepository,
) : ViewModel() {

    val phase: StateFlow<EntryUndoPhase?> = store.phase

    private var undoneExpireJob: Job? = null

    fun undo() {
        val pending = store.phase.value as? EntryUndoPhase.Pending ?: return
        viewModelScope.launch {
            val entry = metricRepository.getEntryById(pending.entryId) ?: run {
                store.set(null)
                return@launch
            }
            metricRepository.deleteEntry(entry)
            store.set(EntryUndoPhase.Undone(entry))
            undoneExpireJob?.cancel()
            undoneExpireJob = viewModelScope.launch {
                delay(4_000L)
                store.set(null)
            }
        }
    }

    fun redo() {
        val undone = store.phase.value as? EntryUndoPhase.Undone ?: return
        undoneExpireJob?.cancel()
        viewModelScope.launch {
            val newId = metricRepository.insertEntry(undone.entry)
            store.set(EntryUndoPhase.Pending(newId, isRedo = true))
        }
    }

    fun dismiss() {
        undoneExpireJob?.cancel()
        store.set(null)
    }
}
