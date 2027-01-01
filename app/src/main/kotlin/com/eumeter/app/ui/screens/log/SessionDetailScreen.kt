package com.eumeter.app.ui.screens.log

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.domain.usecase.SessionReader
import com.eumeter.app.ui.components.EntryEditSheet
import com.eumeter.look.euBarBleed
import com.eumeter.ui.room.SessionDoors
import com.eumeter.ui.room.SessionPage
import com.eumeter.ui.room.SessionRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * One room session's own record. The page is ui-core's SessionPage, the computer's too; here are its data
 * ([SessionReader]) and what only the phone has: the sheet that edits an entry, the recordings' player, what the
 * phone did meanwhile.
 */
@HiltViewModel
class SessionDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    roomDao: RoomDao,
    audioDao: AudioDao,
    tagRepository: TagRepository,
    private val reader: SessionReader,
    private val phoneUseDao: com.eumeter.app.data.local.dao.PhoneUseDao,
    private val phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    val sessionId: Long = checkNotNull(savedStateHandle["sessionId"])
    /** The words looked for and the place they were found, when a search opened the page. */
    val find: String = savedStateHandle.get<String>("find").orEmpty()
    val at: String? = savedStateHandle.get<String>("at")?.takeIf { it.isNotBlank() }

    /**
     * WHAT HAPPENED ON THE PHONE DURING IT — a window, read when shown: phone
     * use from eumeter's own phone-use table (when Phone use is on), messages
     * that arrived from eumessages (when it shares them). Nothing is written
     * into the room (Jim: rooms stay separate; a window is fine).
     */
    private val _during = kotlinx.coroutines.flow.MutableStateFlow<com.eumeter.ui.data.SessionUse.Summary?>(null)
    val during: StateFlow<com.eumeter.ui.data.SessionUse.Summary?> = _during

    /**
     * [pauseStartedAt]: the start of a pause in progress, left out of the
     * figures; [pauses]: the finished pauses with their times, left out too;
     * [pausedAccumMs]: their total, of which only what the times do not cover
     * (a session from before 2026-12-13) is still known only as a total
     * (SessionUse: the line says the figures include them).
     */
    fun loadDuring(from: Long, to: Long, pausedAccumMs: Long = 0L, pauseStartedAt: Long? = null, pauses: String? = null) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // The phone-use table was brought up to date only when the app's process started, so a session
            // shown hours later had no rows for its last hours (2026-12-08). Asked for here, before reading:
            // the import keeps its own quarter-hour throttle, passed over only for a session that reaches
            // into that last quarter of an hour. It does nothing where Phone use is off.
            runCatching { phoneUseImport.run(force = to > System.currentTimeMillis() - 15 * 60_000L) }
            val phone = runCatching { phoneUseDao.startingBetween(from - 12 * 3_600_000L, to) }.getOrDefault(emptyList())
                .map { com.eumeter.ui.data.SessionUse.Event(it.kind, it.pkg, it.start, it.end) }
            val msgs = com.eumeter.seam.EuSeam.call(appContext, com.eumeter.common.EuApps.EUMESSAGES, "use", "$from..$to", timeoutMs = 3_000)
                ?.getString("rows")?.let { com.eumeter.common.UseRows.parse(it) }
                ?.map { com.eumeter.ui.data.SessionUse.Event(it.kind, it.subject, it.start, it.end) }
            _during.value = com.eumeter.ui.data.SessionUse.summarise(phone, from, to, msgs,
                paused = com.eumeter.ui.data.SessionUse.pausedSpans(pauses, pauseStartedAt, to),
                pausedUnplaced = com.eumeter.ui.data.SessionUse.pausedUnplaced(pausedAccumMs, pauses))
        }
    }

    /** An app's name on this phone, for the list (its package when it's gone). */
    fun appLabel(pkg: String): String = runCatching {
        val pm = appContext.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    data class SessionData(
        val loaded      : Boolean = false,
        val record      : SessionRecord? = null,
        val roomName    : String = "",
        /** The room asked for the phone's side of its sessions (house rule "Show what the phone did"; off by default). */
        val sessionWindow: Boolean = false,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val data: StateFlow<SessionData> = combine(
        roomDao.observeSessions().map { all -> all.firstOrNull { it.id == sessionId }?.roomId }.distinctUntilChanged()
            .flatMapLatest { roomId -> if (roomId == null) kotlinx.coroutines.flow.flowOf(emptyList()) else reader.observe(roomId, only = sessionId).map { it.map { r -> roomId to r } } },
        roomDao.observeRooms(),
    ) { found, rooms ->
        val (roomId, record) = found.firstOrNull() ?: return@combine SessionData(loaded = true)
        val room = rooms.firstOrNull { it.id == roomId }
        SessionData(true, record, room?.name ?: "Room", room?.let { com.eumeter.common.HouseRules.of(it.config).sessionWindow } ?: false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SessionData())

    val audio: StateFlow<List<AudioEntity>> = audioDao.observeAll().map { all -> all.filter { it.sessionId == sessionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun versions(piece: com.eumeter.ui.room.NotePiece) = reader.versions(piece)

    /** The entry whose sheet is open. */
    private val _editing = kotlinx.coroutines.flow.MutableStateFlow<Pair<Metric, MetricEntry>?>(null)
    val editing: StateFlow<Pair<Metric, MetricEntry>?> = _editing
    fun edit(metricId: Long, entryId: Long) {
        viewModelScope.launch {
            val m = metricRepository.getMetricById(metricId) ?: return@launch
            _editing.value = m to (metricRepository.getEntryById(entryId) ?: return@launch)
        }
    }
    fun editDone() { _editing.value = null }

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val tagRepo = tagRepository
    fun addTag(name: String) {
        viewModelScope.launch { tagRepo.insert(name) }
    }

    fun saveEntry(entry: MetricEntry) {
        viewModelScope.launch { metricRepository.updateEntry(entry) }
    }

    fun deleteEntry(entry: MetricEntry) {
        viewModelScope.launch { metricRepository.deleteEntry(entry) }
    }
}

@Composable
fun SessionDetailScreen(
    onBack: () -> Unit,
    onOpenMetricData: (Long) -> Unit = {},
    /** A note's version in the note's own editor; what it saves goes into that version. */
    onOpenNoteVersion: (metricId: Long, entryId: Long) -> Unit = { _, _ -> },
    viewModel: SessionDetailViewModel = hiltViewModel(),
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val audio by viewModel.audio.collectAsStateWithLifecycle()
    val row = data.record?.row
    val tz = row?.tzOffsetMin

    // THE ROWS BEHIND A FIGURE OF "During it" (2026-12-07): a tap on screen time, unlocks, messages, or an app
    // under More opens the stretches and moments it was counted from, in this page's place. Back closes it first.
    var useBehind by remember { mutableStateOf<com.eumeter.ui.data.DataBehind?>(null) }
    val state = rememberLazyListState()
    val duringMore = remember { mutableStateOf(false) }
    fun exact(ts: Long) = com.eumeter.app.domain.showAtRecordedOffset(ts, tz, "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd").substringBeforeLast(' ')
    useBehind?.let { behind ->
        com.eumeter.ui.data.DataBehindPage(
            behind = behind,
            duration = false,
            alarm = false,
            onBack = { useBehind = null },
            whenText = { e -> exact(e.timestamp) },   // on the session's own clock, as its header is
            modifier = Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
            barModifier = Modifier.euBarBleed(16.dp, 16.dp),
        )
        return
    }
    val page = Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)
    if (data.loaded && row == null) {
        Column(page) {
            com.eumeter.look.EuTopBar("Session", onBack = onBack, modifier = Modifier.euBarBleed(16.dp, 16.dp))
            Text("This session no longer exists.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
        return
    }

    // ── During it: phone use and messages, read now, never stored in the room; only for a room that asked for it
    //    (Jim, 2026-11-18: opt-in, never automatic) ──
    val during by viewModel.during.collectAsStateWithLifecycle()
    if (row != null && data.sessionWindow) androidx.compose.runtime.LaunchedEffect(row.startedAt, row.endedAt, row.pausedAccumMs, row.pauseStartedAt, row.pauses) {
        viewModel.loadDuring(row.startedAt, row.endedAt ?: System.currentTimeMillis(), row.pausedAccumMs, row.pauseStartedAt, row.pauses)
    }

    val editing by viewModel.editing.collectAsStateWithLifecycle()
    editing?.let { (metric, entry) ->
        val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
        EntryEditSheet(
            metric        = metric,
            entry         = entry,
            availableTags = availableTags,
            onCreateTag   = { viewModel.addTag(it) },
            onSave        = { viewModel.saveEntry(it) },
            onDismiss     = { viewModel.editDone() },
            onDiscard     = { viewModel.deleteEntry(entry) },
        )
    }

    val doors = remember(audio) {
        SessionDoors(
            openNote = { metricId, version -> onOpenNoteVersion(metricId, version.toLong()) },
            versions = viewModel::versions,
            openMetric = onOpenMetricData,
            editEntry = { metricId, key -> viewModel.edit(metricId, key.toLong()) },
            audio = { key -> audio.firstOrNull { "a${it.id}" == key }?.let { SessionAudioRow(it) } },
        )
    }
    SessionPage(
        record = data.record, roomName = data.roomName, doors = doors, onBack = onBack,
        modifier = page, barModifier = Modifier.euBarBleed(16.dp, 16.dp), find = viewModel.find, at = viewModel.at, state = state,
        during = during?.takeIf { data.sessionWindow && !it.isEmpty }?.let { d -> {
            com.eumeter.ui.data.SessionDuringLine(d, viewModel::appLabel, duringMore) { f ->
                d.window?.let { w -> useBehind = com.eumeter.ui.data.SessionUse.behind(f, w, viewModel::appLabel, ::exact) }
            }
        } },
    )
}

internal fun captureTime(ts: Long, tzOffsetMin: Int?): String =
    com.eumeter.look.EuClock.time(formatAtRecordedOffset(ts, tzOffsetMin, "HH:mm:ss").substringBeforeLast(' '))

@Composable
internal fun CaptureLine(time: String, body: String) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text     = time,
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text  = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Minimal audio playback row — the recording stays right where it belongs. */
@Composable
internal fun SessionAudioRow(audio: AudioEntity) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var playing by remember(audio.id) { mutableStateOf(false) }
    val player = remember(audio.id) { android.media.MediaPlayer() }
    var prepared by remember(audio.id) { mutableStateOf(false) }
    DisposableEffect(audio.id) {
        onDispose { runCatching { player.release() } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text     = captureTime(audio.timestamp, audio.tzOffsetMin),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        IconButton(
            onClick = {
                if (playing) {
                    runCatching { player.pause() }
                    playing = false
                } else {
                    runCatching {
                        if (!prepared) {
                            if (audio.filePath.startsWith("content://")) {
                                player.setDataSource(context, android.net.Uri.parse(audio.filePath))
                            } else {
                                player.setDataSource(audio.filePath)
                            }
                            player.prepare()
                            player.setOnCompletionListener { playing = false }
                            prepared = true
                        }
                        player.start()
                        playing = true
                    }
                }
            },
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play recording",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text  = "audio · ${audio.durationMs / 60_000}:%02d".format((audio.durationMs / 1000) % 60),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            audio.text?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text  = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

