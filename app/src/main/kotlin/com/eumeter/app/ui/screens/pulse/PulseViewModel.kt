package com.eumeter.app.ui.screens.pulse

import androidx.lifecycle.ViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
    val noteTags: String? = null,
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
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
    private val mySessions: com.eumeter.app.family.MySessions,
    private val activeRoomStore: com.eumeter.app.ui.ActiveRoomStore,
    /** Process-owned recording session — survives sheets, navigation, screen-off. */
    val audioRecorder: com.eumeter.app.data.audio.AudioRecorderController,
) : ViewModel() {

    // ── THE ANNOTATION SHEET'S DRAFT (walkthrough 2026-11-21) ─────────────
    // Held here, not in the overlay's remember{}: a turn of the phone or a
    // theme switch rebuilds the screen, and what was typed into the sheet
    // (score, note, colour) and the entry it was for went with it. The
    // ViewModel outlives the rebuild; the overlay reads and writes these.
    var annotatingEntry by androidx.compose.runtime.mutableStateOf<PendingEntry?>(null)
    var annotationScoreText by androidx.compose.runtime.mutableStateOf("")
    var annotationNoteText by androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    var annotationColor by androidx.compose.runtime.mutableStateOf(androidx.compose.ui.graphics.Color.Transparent)
    var showWordSheet by androidx.compose.runtime.mutableStateOf(false)
    var showNoteSheet by androidx.compose.runtime.mutableStateOf(false)
    var returnToAnnotationSheet by androidx.compose.runtime.mutableStateOf(false)
    var showNoteEditSheet by androidx.compose.runtime.mutableStateOf(false)
    var noteEditText by androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    var annotationLastFocusedField by androidx.compose.runtime.mutableStateOf("note")

    /** Non-null while a room's homescreen is being viewed. */
    val activeRoomId = activeRoomStore.activeRoomId
    /** The drawer surface open on home, if any — the home button must leave it too. */
    val activeDrawerUid = activeRoomStore.activeDrawerUid

    /**
     * THE COLOUR OF WHERE THIS WILL LAND (Jim): while a capture made here
     * would belong to the room you are standing in, the controls that make
     * it wear the ROOM's colour — baseline colour means it goes to the
     * general record. The tint is derived from the SAME inputs as
     * [captureStamp] (active room + on-screen gate + that kind's scope), so
     * it can never disagree with where the capture actually goes: a tint
     * that lied about that would be worse than no tint at all.
     *
     * Keyed per kind because scopes are per kind — a room can keep its words
     * and leave its pulses general.
     */
    fun captureTintHex(kind: String): StateFlow<String?> =
        _captureTints.getOrPut(kind) {
            combine(
                activeRoomStore.activeRoomId,
                activeRoomStore.homeVisible,
                roomsRevision,
            ) { roomId, visible, _ -> roomId to visible }
                .map { (roomId, visible) ->
                    if (roomId == null || !visible) return@map null
                    val room = roomDao.getRoomById(roomId) ?: return@map null
                    if (com.eumeter.app.domain.roomCaptureScope(room.config, kind) == "general") {
                        return@map null
                    }
                    runCatching {
                        org.json.JSONObject(room.config).optString("bannerColorHex")
                            .takeIf { it.isNotBlank() }
                    }.getOrNull()
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        }

    private val _captureTints = mutableMapOf<String, StateFlow<String?>>()

    /** Bumped when room config changes so an open overlay re-reads scopes. */
    private val roomsRevision = com.eumeter.app.domain.SyncEvents.ingestTick

    /** The pulse button doubles as the way OUT of a room, back to the real home. */
    fun exitRoomToHome() {
        com.eumeter.app.FreezeWatch.note("room-exit (pulse button)")
        activeRoomStore.exitToHome()
    }

    private val _uiState = MutableStateFlow(PulseUiState())
    val uiState: StateFlow<PulseUiState> = _uiState.asStateFlow()

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val storageFolderUri: StateFlow<String?> = settings.storageFolderUri
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Chip-tap edit sheet: tags on an already-saved quick note/word. */
    fun updateNoteTags(noteId: Long, tags: String?) {
        viewModelScope.launch {
            noteDao.getById(noteId)?.let { noteDao.update(it.copy(tags = tags)) }
            _uiState.value = _uiState.value.copy(
                pendingEntries = _uiState.value.pendingEntries.map { e ->
                    if (e.noteId == noteId) e.copy(noteTags = tags) else e
                },
            )
        }
    }

    /**
     * Edit the observation's recorded time — the retroactive correction. The
     * WHOLE companion group moves together (pulse/note/hue/audio share one
     * origin moment; annotator links live on that timestamp), and the chip
     * follows. Recorded tz offsets stay put: correcting when, not where.
     */
    fun updateEntryTime(originTimestamp: Long, newTimestamp: Long) {
        viewModelScope.launch {
            val entry = _uiState.value.pendingEntries.find { it.originTimestamp == originTimestamp }
                ?: return@launch
            entry.pulseId?.let { id ->
                pulseRepository.getById(id)?.let { pulseRepository.update(it.copy(timestamp = newTimestamp)) }
            }
            entry.noteId?.let { id ->
                noteDao.getById(id)?.let { noteDao.update(it.copy(timestamp = newTimestamp)) }
            }
            entry.hueId?.let { id ->
                hueDao.getById(id)?.let { hueDao.update(it.copy(timestamp = newTimestamp)) }
            }
            entry.audioId?.let { id ->
                audioDao.getById(id)?.let { audioDao.update(it.copy(timestamp = newTimestamp)) }
            }
            _uiState.value = _uiState.value.copy(
                pendingEntries = _uiState.value.pendingEntries.map { e ->
                    if (e.originTimestamp == originTimestamp) e.copy(originTimestamp = newTimestamp) else e
                },
            )
        }
    }

    /** Session link for captures made INSIDE a room that opted in ("keep
     *  captures in this room"): those pulses/notes/hues/audio belong to the
     *  room's session, not the general stream. Rooms that didn't opt in — and
     *  captures outside any room — return null: general, as always. */
    /** Where a capture taken right now should live. Sessions are OPTIONAL:
     *  a free-mode room keeps its captures via roomId alone; a running
     *  session additionally links them to the sitting. */
    data class CaptureStamp(
        val roomId: Long? = null,
        val sessionId: Long? = null,
        val inRoomOnly: Boolean = false,
    )

    private suspend fun captureStamp(kind: String): CaptureStamp {
        val roomId = activeRoomStore.activeRoomId.value ?: return CaptureStamp()
        // The room's surface must ACTUALLY be on screen. activeRoomId is
        // "last viewed" and survives navigating to the log/settings/editors —
        // captures made there were silently room-stamped for weeks (Jim's
        // "my home quick notes vanished from the general backup").
        if (!activeRoomStore.homeVisible.value) return CaptureStamp()
        val room = roomDao.getRoomById(roomId) ?: return CaptureStamp()
        val scope = com.eumeter.app.domain.roomCaptureScope(room.config, kind)
        if (scope == "general") return CaptureStamp()
        val sessionId = mySessions.active(roomId)?.id // the person's own — never another person's session
        mySessions.recorded(sessionId)
        return CaptureStamp(
            roomId     = roomId,
            sessionId  = sessionId,
            inRoomOnly = scope == "room",
        )
    }

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    /** Pulse gesture → new PulseEntity, new chip. */
    fun logPulse(score: Int) {
        viewModelScope.launch {
            try {
                val stamp = captureStamp("pulses")
                val id = logPulseUseCase(
                    score,
                    sessionId  = stamp.sessionId,
                    roomId     = stamp.roomId,
                    inRoomOnly = stamp.inRoomOnly,
                )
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
    fun logNote(text: String, tags: String? = null) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val stamp = captureStamp("words")
            val id = noteDao.insert(NoteEntity(text = text, timestamp = ts, tags = tags, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
            addEntry(PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.NOTE,
                noteId          = id,
                noteText        = text,
                noteTags        = tags,
            ))
        }
    }

    /** Note icon drag-up → new NoteEntity (type=FREE_NOTE), new chip. */
    fun logFreeNote(text: String, tags: String? = null) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val stamp = captureStamp("notes")
            val id = noteDao.insert(NoteEntity(text = text, timestamp = ts, type = NoteType.FREE_NOTE.name, tags = tags, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
            addEntry(PendingEntry(
                originTimestamp = ts,
                originType      = EntryOrigin.FREE_NOTE,
                noteId          = id,
                noteText        = text,
                noteTags        = tags,
            ))
        }
    }

    /** Note icon drag-right → new AudioEntity, new chip. */
    fun logAudio(filePath: String, durationMs: Long, noteText: String? = null, tags: String? = null) {
        viewModelScope.launch {
            val ts  = System.currentTimeMillis()
            val text = noteText?.trim()?.ifBlank { null }
            val stamp = captureStamp("audio")
            val aid = audioDao.insert(AudioEntity(filePath = filePath, durationMs = durationMs, timestamp = ts, tags = tags, text = text, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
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
            val stamp = captureStamp("audio")
            audioDao.insert(AudioEntity(filePath = filePath, durationMs = durationMs, timestamp = timestamp, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
            transformEntry(timestamp) { entry ->
                entry.copy(audioDurationMs = (entry.audioDurationMs ?: 0L) + durationMs)
            }
        }
    }

    /** Hue gesture → new HueEntity, new chip. */
    fun logHue(colorArgb: Int) {
        viewModelScope.launch {
            val ts = System.currentTimeMillis()
            val stamp = captureStamp("hues")
            val id = hueDao.insert(HueEntity(colorArgb = colorArgb, timestamp = ts, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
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
                    val stamp = captureStamp("hues")
                    val id = hueDao.insert(HueEntity(colorArgb = colorArgb, timestamp = timestamp, sessionId = stamp.sessionId, roomId = stamp.roomId, inRoomOnly = stamp.inRoomOnly))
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
