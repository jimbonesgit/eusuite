package com.eumeter.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel scoped to the Activity that drives the undo/redo chips rendered
 * in EumeterRoot (above PulseOverlay). Per-chip expiry lives in
 * [EntryUndoStore]; this VM just translates UI taps into store mutations.
 */
@HiltViewModel
class EntryUndoViewModel @Inject constructor(
    private val store: EntryUndoStore,
    private val metricRepository: MetricRepository,
) : ViewModel() {

    val chips: StateFlow<List<UndoChip>> = store.chips

    fun undo(chipId: Long) {
        val chip = store.chips.value.firstOrNull { it.id == chipId } ?: return
        val pending = chip.phase as? UndoChip.Phase.Pending ?: return
        viewModelScope.launch {
            val entries = pending.entryIds.mapNotNull { metricRepository.getEntryById(it) }
            entries.forEach { metricRepository.deleteEntry(it) }
            store.replace(chipId) { it.copy(phase = UndoChip.Phase.Undone(entries)) }
        }
    }

    fun redo(chipId: Long) {
        val chip = store.chips.value.firstOrNull { it.id == chipId } ?: return
        val undone = chip.phase as? UndoChip.Phase.Undone ?: return
        viewModelScope.launch {
            val newIds = undone.entries.map { metricRepository.insertEntry(it) }
            store.replace(chipId) { it.copy(
                phase  = UndoChip.Phase.Pending(newIds),
                isRedo = true,
            ) }
        }
    }

    fun dismiss(chipId: Long) {
        store.remove(chipId)
    }
}
