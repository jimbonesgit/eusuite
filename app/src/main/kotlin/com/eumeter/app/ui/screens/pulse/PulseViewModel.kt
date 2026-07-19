package com.eumeter.app.ui.screens.pulse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.domain.usecase.LogPulseUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class EntryOrigin { PULSE, NOTE, HUE, FREE_NOTE, AUDIO }

/**
 * One pending entry per button press. Entries accumulate in the list;
 * each has its own chip. Annotation sheet edits one entry at a time,
 * creating sibling entities (same timestamp) for fields that were blank.
 */
data class PendingEntry(
    val originTimestamp: Long,
    val originType: EntryOrigin,
    val pulseId: Long? = null,
    val pulseScore: Int? = null,
    val noteId: Long? = null,
    val noteText: String? = null,
    val hueId: Long? = null,
    val hueColorArgb: Int? = null,
    val audioId: Long? = null,
    val audioFilePath: String? = null,
    val audioDurationMs: Long? = null,
    val hasBeenAnnotated: Boolean = false,
    val hasSaved: Boolean = false,
)

data class PulseUiState(
    val pendingEntries: List<PendingEntry> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class PulseViewModel @Inject constructor(
    private val logPulseUseCase: LogPulseUseCase,
    private val pulseRepository: PulseRepository,
    private val noteDao: NoteDao,
    private val hueDao: HueDao,
    private val audioDao: AudioDao,
    private val settings: SettingsDataStore,
    private val tagRepository: TagRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PulseUiState())
    val uiState: StateFlow<PulseUiState> = _uiState.asStateFlow()

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val storageFolderUri: StateFlow<String?> = settings.storageFolderUri
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    /** Pulse gesture → new PulseEntity, new chip. */
    fun logPulse(score: Int) {
        viewModelScope.launch {
            try {
                val id = logPulseUseCase(score)
                val ts = pulseRepository.getById(id)?.timestamp ?: System.currentTimeMillis()
                addEntry(PendingEntry(
                    originTimestamp = ts,
                    originType      = EntryOrigin.PULSE,
                    pulseId         = id,
                    pulseScore      = score,
                ))
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }

    /** Word button → new NoteEntity, new chip. */
    fun logNote(text: String) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val id = noteDao.insert(NoteEntity(text = text, timestamp = ts))
            addEntry(PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.NOTE,
                noteId          = id,
                noteText        = text,
            ))
        }
    }

    /** Note icon drag-up → new NoteEntity (type=FREE_NOTE), new chip. */
    fun logFreeNote(text: String, tags: String? = null) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val id = noteDao.insert(NoteEntity(text = text, timestamp = ts, type = NoteType.FREE_NOTE.name, tags = tags))
            addEntry(PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.FREE_NOTE,
                noteId          = id,
                noteText        = text,
            ))
        }
    }

    /** Note icon drag-right → new AudioEntity, new chip. */
    fun logAudio(filePath: String, durationMs: Long, noteText: String? = null, tags: String? = null) {
        viewModelScope.launch {
            val ts  = System.currentTimeMillis()
            val text = noteText?.trim()?.ifBlank { null }
            val aid = audioDao.insert(AudioEntity(filePath = filePath, durationMs = durationMs, timestamp = ts, tags = tags, text = text))
            val entry = PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.AUDIO,
                audioId         = aid,
                audioFilePath   = filePath,
                audioDurationMs = durationMs,
            )
            addEntry(entry)
        }
    }

    /**
     * Append a new audio segment to an existing entry.
     * Creates a new AudioEntity with the same timestamp (same-timestamp linking)
     * and accumulates the duration on the PendingEntry so the UI shows the total.
     */
    fun addAudioSegment(timestamp: Long, filePath: String, durationMs: Long) {
        viewModelScope.launch {
            audioDao.insert(AudioEntity(filePath = filePath, durationMs = durationMs, timestamp = timestamp))
            transformEntry(timestamp) { entry ->
                entry.copy(audioDurationMs = (entry.audioDurationMs ?: 0L) + durationMs)
            }
        }
    }

    /** Hue gesture → new HueEntity, new chip. */
    fun logHue(colorArgb: Int) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val id = hueDao.insert(HueEntity(colorArgb = colorArgb, timestamp = ts))
            addEntry(PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.HUE,
                hueId           = id,
                hueColorArgb    = colorArgb,
            ))
        }
    }

    /** Hide the "tap to annotate" chip when the annotation sheet opens. */
    fun markAnnotated(timestamp: Long) {
        transformEntry(timestamp) { it.copy(hasBeenAnnotated = true) }
    }

    /** Show the "Saved" chip briefly after annotation is saved. */
    fun markSaved(timestamp: Long) {
        transformEntry(timestamp) { it.copy(hasSaved = true) }
    }

    /** Remove an entry from the pending list (chip expired or annotation complete). */
    fun dismissEntry(timestamp: Long) {
        _uiState.value = _uiState.value.copy(
            pendingEntries = _uiState.value.pendingEntries.filter { it.originTimestamp != timestamp }
        )
    }

    /**
     * Delete all DB entities for this entry and remove it from the pending list.
     * Used by the annotator Discard button.
     */
    fun discardEntry(timestamp: Long) {
        viewModelScope.launch {
            val entry = _uiState.value.pendingEntries.find { it.originTimestamp == timestamp }
                ?: return@launch
            entry.pulseId?.let { id ->
                pulseRepository.getById(id)?.let { pulseRepository.delete(it) }
            }
            val now = System.currentTimeMillis()
            entry.noteId?.let { noteDao.deleteById(it, now) }
            entry.hueId?.let { hueDao.deleteById(it, now) }
            entry.audioId?.let { audioDao.deleteById(it, now) }
            dismissEntry(timestamp)
        }
    }

    /**
     * Save annotation fields against a specific pending entry.
     * For each non-null argument:
     *   - entity already exists for this entry → update it
     *   - otherwise → insert new entity with entry's originTimestamp (same-timestamp linking)
     * Null arguments are ignored.
     */
    fun saveAnnotation(timestamp: Long, score: Int?, noteText: String?, colorArgb: Int?) {
        viewModelScope.launch {
            var entry = _uiState.value.pendingEntries.find { it.originTimestamp == timestamp }
                ?: return@launch

            if (score != null) {
                val pid = entry.pulseId
                if (pid != null) {
                    val pulse = pulseRepository.getById(pid)
                    if (pulse != null) {
                        val graceMs = settings.pulseGraceMinutes.first().toLong() * 60_000L
                        if (pulse.editLockedAt == null &&
                            System.currentTimeMillis() - pulse.timestamp <= graceMs
                        ) {
                            pulseRepository.update(pulse.copy(score = score))
                            entry = entry.copy(pulseScore = score)
                        }
                    }
                } else {
                    val id = pulseRepository.insert(Pulse(score = score, timestamp = timestamp))
                    entry = entry.copy(pulseId = id, pulseScore = score)
                }
            }

            if (noteText != null) {
                val nid = entry.noteId
                if (nid != null) {
                    val note = noteDao.getById(nid)
                    if (note != null) {
                        noteDao.update(note.copy(text = noteText))
                        entry = entry.copy(noteText = noteText)
                    }
                } else {
                    val id = noteDao.insert(NoteEntity(text = noteText, timestamp = timestamp))
                    entry = entry.copy(noteId = id, noteText = noteText)
                }
            }

            if (colorArgb != null) {
                val hid = entry.hueId
                if (hid != null) {
                    val hue = hueDao.getById(hid)
                    if (hue != null) {
                        hueDao.update(hue.copy(colorArgb = colorArgb))
                        entry = entry.copy(hueColorArgb = colorArgb)
                    }
                } else {
                    val id = hueDao.insert(HueEntity(colorArgb = colorArgb, timestamp = timestamp))
                    entry = entry.copy(hueId = id, hueColorArgb = colorArgb)
                }
            }

            transformEntry(timestamp) { entry }
        }
    }

    /** Delete the hue entity for this entry and clear hue fields from the in-memory entry. */
    fun clearHue(timestamp: Long) {
        viewModelScope.launch {
            val entry = _uiState.value.pendingEntries.find { it.originTimestamp == timestamp } ?: return@launch
            val hid = entry.hueId ?: return@launch
            hueDao.deleteById(hid, System.currentTimeMillis())
            transformEntry(timestamp) { it.copy(hueId = null, hueColorArgb = null) }
        }
    }

    /** Delete the note entity for this entry and clear note fields from the in-memory entry. */
    fun clearNote(timestamp: Long) {
        viewModelScope.launch {
            val entry = _uiState.value.pendingEntries.find { it.originTimestamp == timestamp } ?: return@launch
            val nid = entry.noteId ?: return@launch
            noteDao.deleteById(nid, System.currentTimeMillis())
            transformEntry(timestamp) { it.copy(noteId = null, noteText = null) }
        }
    }

    /** Delete the pulse entity for this entry and clear score fields from the in-memory entry. */
    fun clearScore(timestamp: Long) {
        viewModelScope.launch {
            val entry = _uiState.value.pendingEntries.find { it.originTimestamp == timestamp } ?: return@launch
            val pid = entry.pulseId ?: return@launch
            val pulse = pulseRepository.getById(pid) ?: return@launch
            pulseRepository.delete(pulse)
            transformEntry(timestamp) { it.copy(pulseId = null, pulseScore = null) }
        }
    }

    private fun addEntry(entry: PendingEntry) {
        _uiState.value = _uiState.value.copy(
            pendingEntries = _uiState.value.pendingEntries + entry
        )
    }

    private fun transformEntry(timestamp: Long, f: (PendingEntry) -> PendingEntry) {
        _uiState.value = _uiState.value.copy(
            pendingEntries = _uiState.value.pendingEntries.map {
                if (it.originTimestamp == timestamp) f(it) else it
            }
        )
    }
}
