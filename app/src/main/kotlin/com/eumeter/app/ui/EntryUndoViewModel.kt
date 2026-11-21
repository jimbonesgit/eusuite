package com.eumeter.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.TagRepository
import kotlinx.coroutines.CoroutineScope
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
 *  annotation (edit houses annotate). [chip] is the chip it was opened from,
 *  off screen for the duration: its entry ids are what Undo and Discard
 *  delete, and it is what comes back when the sheet closes. */
data class AnnotateTarget(
    val chip        : UndoChip,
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
            // A delete taken back: the row is home again, nothing more to offer.
            if (chip.isDelete) { store.remove(chipId); return@launch }
            store.replace(chipId) { it.copy(
                phase  = UndoChip.Phase.Pending(ids),
                isRedo = true,
            ) }
        }
    }

    fun dismiss(chipId: Long) {
        store.remove(chipId)
    }

    // ── Edit ("✎ Edit" beside Undo) ─────────────────────────────────────────

    private val edit = ChipEdit(store, metricRepository, annotationDao, viewModelScope)
    val annotateTarget: StateFlow<AnnotateTarget?> = edit.target

    /** Opens the edit sheet for the chip's most recent entry, prefilled
     *  with any existing annotation so a second pass edits rather than clobbers. */
    fun requestAnnotate(chipId: Long) = edit.open(chipId)

    /** Full edit save (value/time/note/tags) through the identity-preserving
     *  repository path. */
    fun saveEdited(entry: com.eumeter.app.domain.model.MetricEntry) = edit.save(entry)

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

    /** "Discard observation" from the edit sheet. */
    fun discardObservation() = edit.discard()

    fun dismissAnnotate() = edit.dismiss()
}

/**
 * The round trip of an edit made from a chip: open, then save, discard or
 * dismiss. A plain class (its scope handed in) so the rules run in a JVM
 * test without a ViewModel.
 *
 * The chip leaves the screen while the sheet is open — its 4 s cannot run
 * out underneath the edit — and the target carries it, so every way out of
 * the sheet has what it needs without a live chip.
 */
internal class ChipEdit(
    private val store: EntryUndoStore,
    private val metricRepository: MetricRepository,
    private val annotationDao: AnnotationDao,
    private val scope: CoroutineScope,
) {
    private val _target = MutableStateFlow<AnnotateTarget?>(null)
    val target: StateFlow<AnnotateTarget?> = _target.asStateFlow()

    fun open(chipId: Long) {
        val chip    = store.chips.value.firstOrNull { it.id == chipId } ?: return
        val pending = chip.phase as? UndoChip.Phase.Pending ?: return
        val entryId = pending.entryIds.lastOrNull() ?: return
        store.remove(chipId)
        scope.launch {
            val entry  = metricRepository.getEntryById(entryId)
            val metric = entry?.let { metricRepository.getMetricById(it.metricId) }
            if (entry == null || metric == null) {
                store.restore(chip)
                return@launch
            }
            val existing = annotationDao
                .getFor(AnnotatedKind.METRIC_ENTRY.name, entryId)
                ?.takeIf { it.deletedAt == null }?.text ?: ""
            // One sheet at a time; a target it would replace gets its chip back.
            _target.value?.let { store.restore(it.chip) }
            _target.value = AnnotateTarget(chip, entry, metric, existing)
        }
    }

    /**
     * Saves, then raises a replacement chip marked saved, with a fresh 4 s:
     * it acknowledges the edit and keeps Edit and Undo in reach, in case
     * there is one more thing to change.
     */
    fun save(entry: MetricEntry) {
        val target = _target.value
        _target.value = null
        scope.launch {
            metricRepository.updateEntry(entry)
            target?.let { store.restore(it.chip.copy(isSaved = true, isRedo = false)) }
        }
    }

    /**
     * "Discard observation": the same deletion as Undo on the chip — the
     * whole observation is tossed (tombstoned), and an "Undone — tap to
     * redo" chip is raised so a slip is recoverable.
     */
    fun discard() {
        val target = _target.value ?: return
        _target.value = null
        val ids = (target.chip.phase as? UndoChip.Phase.Pending)?.entryIds.orEmpty()
        scope.launch {
            val entries = ids.mapNotNull { metricRepository.getEntryById(it) }
            entries.forEach { metricRepository.deleteEntry(it) }
            store.restore(target.chip.copy(phase = UndoChip.Phase.Undone(entries), isSaved = false))
        }
    }

    /** Closed without saving: as if Edit had not been tapped — the chip is
     *  back as it was, with a fresh 4 s. */
    fun dismiss() {
        val target = _target.value ?: return
        _target.value = null
        store.restore(target.chip)
    }
}
