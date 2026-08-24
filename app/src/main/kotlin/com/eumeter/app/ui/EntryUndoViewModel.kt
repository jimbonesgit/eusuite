package com.eumeter.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.TagRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** An entry being edited from a chip's "Edit" action — the full entry and
 *  its metric so the editor offers value/time/note/tags, plus the registry
 *  annotation (edit houses annotate). */
data class AnnotateTarget(
    val chipId      : Long,
    val entry       : com.eumeter.app.domain.model.MetricEntry,
    val metric      : com.eumeter.app.domain.model.Metric,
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
    tagRepository: TagRepository,
) : ViewModel() {

    private val tagRepo = tagRepository

    fun addTag(name: String) {
        viewModelScope.launch { tagRepo.insert(name) }
    }

    /** Managed tag names for the annotate dialog's tag picker. */
    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
            val entry  = metricRepository.getEntryById(entryId) ?: return@launch
            val metric = metricRepository.getMetricById(entry.metricId) ?: return@launch
            val existing = annotationDao
                .getFor(AnnotatedKind.METRIC_ENTRY.name, entryId)
                ?.takeIf { it.deletedAt == null }?.text ?: ""
            _annotateTarget.value = AnnotateTarget(chipId, entry, metric, existing)
        }
    }

    /** Full edit save (value/time/note/tags) through the identity-preserving
     *  repository path. */
    fun saveEdited(entry: com.eumeter.app.domain.model.MetricEntry) {
        _annotateTarget.value = null
        viewModelScope.launch { metricRepository.updateEntry(entry) }
    }

    /** Registry annotation text (the pencil layer). */
    fun saveAnnotationText(entryId: Long, text: String, hadExisting: Boolean) {
        if (text.isBlank() && !hadExisting) return
        viewModelScope.launch {
            annotationDao.setFor(
                AnnotatedKind.METRIC_ENTRY.name, entryId,
                text, null, System.currentTimeMillis(),
            )
        }
    }

    /**
     * "Discard observation" from the annotate dialog: identical to tapping
     * Undo on the chip — the whole observation is tossed (tombstoned; the
     * chip flips to "Undone — tap to redo" so a slip is recoverable).
     */
    fun discardObservation() {
        val target = _annotateTarget.value ?: return
        _annotateTarget.value = null
        undo(target.chipId)
    }

    fun dismissAnnotate() {
        _annotateTarget.value = null
    }
}
