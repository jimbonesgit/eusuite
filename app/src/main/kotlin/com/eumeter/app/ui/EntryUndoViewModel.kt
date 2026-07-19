package com.eumeter.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** An entry the user is annotating from a chip's "＋ Annotate" action. */
data class AnnotateTarget(
    val entryId     : Long,
    val metricLabel : String,
    val existingNote: String,
)

/**
 * ViewModel scoped to the Activity that drives the undo/redo chips rendered
 * in EumeterRoot (above PulseOverlay). Per-chip expiry lives in
 * [EntryUndoStore]; this VM just translates UI taps into store mutations.
 */
@HiltViewModel
class EntryUndoViewModel @Inject constructor(
    private val store: EntryUndoStore,
    private val metricRepository: MetricRepository,
    private val annotationDao: AnnotationDao,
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
            // Deletes are tombstones, so redo just clears them — the rows (and
            // their original ids) never left the database.
            val ids = undone.entries.map { it.id }
            ids.forEach { metricRepository.restoreEntry(it) }
            store.replace(chipId) { it.copy(
                phase  = UndoChip.Phase.Pending(ids),
                isRedo = true,
            ) }
        }
    }

    fun dismiss(chipId: Long) {
        store.remove(chipId)
    }

    // ── Annotate ("＋ Annotate" beside Undo) ────────────────────────────────

    private val _annotateTarget = MutableStateFlow<AnnotateTarget?>(null)
    val annotateTarget: StateFlow<AnnotateTarget?> = _annotateTarget.asStateFlow()

    /** Opens the annotate dialog for the chip's most recent entry, prefilled
     *  with any existing annotation so a second pass edits rather than clobbers. */
    fun requestAnnotate(chipId: Long) {
        val chip    = store.chips.value.firstOrNull { it.id == chipId } ?: return
        val pending = chip.phase as? UndoChip.Phase.Pending ?: return
        val entryId = pending.entryIds.lastOrNull() ?: return
        viewModelScope.launch {
            // The chip's "＋ Annotate" is the generic annotation REGISTRY, not
            // the entry's own note field (that belongs to logging/editing).
            val existing = annotationDao
                .getFor(AnnotatedKind.METRIC_ENTRY.name, entryId)
                ?.takeIf { it.deletedAt == null }?.text ?: ""
            _annotateTarget.value = AnnotateTarget(entryId, chip.metricLabel, existing)
        }
    }

    fun saveAnnotation(text: String) {
        val target = _annotateTarget.value ?: return
        _annotateTarget.value = null
        viewModelScope.launch {
            annotationDao.setFor(
                AnnotatedKind.METRIC_ENTRY.name, target.entryId,
                text, null, System.currentTimeMillis(),
            )
        }
    }

    fun dismissAnnotate() {
        _annotateTarget.value = null
    }
}
