package com.eumeter.app.ui.screens.log

import com.eumeter.app.ui.toPanelInputType
import com.eumeter.app.ui.toPanelEntry
import androidx.compose.ui.text.style.TextOverflow
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.components.EntryEditSheet
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * One room session's own record. A session IS an entry — the room is the
 * metric, and the metrics recorded inside are a tier below. This screen is
 * that tier: everything linked to the session (metric entries, pulses, notes,
 * hues, audio) in one place, with the same editing power as everywhere else.
 */
@HiltViewModel
class SessionDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    pulseRepository: PulseRepository,
    roomDao: RoomDao,
    noteDao: NoteDao,
    hueDao: HueDao,
    audioDao: AudioDao,
    tagRepository: TagRepository,
    private val phoneUseDao: com.eumeter.app.data.local.dao.PhoneUseDao,
    private val phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    val sessionId: Long = checkNotNull(savedStateHandle["sessionId"])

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
        val session     : RoomSessionEntity? = null,
        val roomName    : String = "",
        /** The room asked for the phone's side of its sessions (house rule "Show what the phone did"; off by default). */
        val sessionWindow: Boolean = false,
        /** Metric → its session-linked entries, newest first. */
        val metricGroups: List<Pair<Metric, List<MetricEntry>>> = emptyList(),
        val pulses      : List<Pulse> = emptyList(),
        val notes       : List<NoteEntity> = emptyList(),
        val hues        : List<HueEntity> = emptyList(),
        val audio       : List<AudioEntity> = emptyList(),
    )

    val data: StateFlow<SessionData> = combine(
        combine(roomDao.observeSessions(), roomDao.observeRooms()) { s, r -> s to r },
        combine(metricRepository.observeEntriesForSession(sessionId), metricRepository.observeAll()) { e, m -> e to m },
        combine(pulseRepository.observeAll(), noteDao.observeAll()) { p, n -> p to n },
        combine(hueDao.observeAll(), audioDao.observeAll()) { h, a -> h to a },
    ) { sessionsRooms, entriesMetrics, pulsesNotes, huesAudio ->
        val session = sessionsRooms.first.firstOrNull { it.id == sessionId }
        val room    = session?.let { s -> sessionsRooms.second.firstOrNull { it.id == s.roomId } }
        val (entries, metrics) = entriesMetrics
        val byMetric = entries
            .filter { it.sessionId == sessionId && !it.isReset && !it.isSummary }
            .groupBy { it.metricId }
        SessionData(
            session      = session,
            roomName     = room?.name ?: "Room",
            sessionWindow = room?.let { com.eumeter.common.HouseRules.of(it.config).sessionWindow } ?: false,
            metricGroups = metrics
                .filter { it.id in byMetric.keys }
                .map { m -> m to byMetric.getValue(m.id).sortedByDescending { it.timestamp } },
            pulses = pulsesNotes.first.filter { it.sessionId == sessionId },
            notes  = pulsesNotes.second.filter { it.sessionId == sessionId },
            hues   = huesAudio.first.filter { it.sessionId == sessionId },
            audio  = huesAudio.second.filter { it.sessionId == sessionId },
        )
    }
        // Off main: every entry, note, hue and pulse in the record passes
        // through this transform on each write, and a combine runs in its
        // collector's context — RoomDetail and the log already do this.
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SessionData())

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
    viewModel: SessionDetailViewModel = hiltViewModel(),
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
    val sess = data.session

    // THE ROWS BEHIND A FIGURE OF "During it" (2026-12-07): a tap on screen
    // time, unlocks, messages, or an app under More opens the stretches and
    // moments it was counted from, in this page's place (ui-core
    // SessionUse.behind chooses them, DataBehindPage shows them). Back closes
    // it first, and the page is where it was left.
    var useBehind by remember { mutableStateOf<com.eumeter.ui.data.DataBehind?>(null) }
    val pageScroll = rememberScrollState()
    val duringMore = remember { mutableStateOf(false) }
    useBehind?.let { behind ->
        val tz = sess?.tzOffsetMin
        com.eumeter.ui.data.DataBehindPage(
            behind = behind,
            duration = false,
            alarm = false,
            onBack = { useBehind = null },
            // on the session's own clock, as its header is
            whenText = { e -> com.eumeter.app.domain.showAtRecordedOffset(e.timestamp, tz, "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd").substringBeforeLast(' ') },
            modifier = Modifier.statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp),
            barModifier = Modifier.euBarBleed(),
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(pageScroll)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 112.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed().fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text  = data.roomName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "session",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (sess == null) {
            Text(
                text  = "This session no longer exists.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        // ── During it: phone use and messages, read now, never stored in the room ──
        val during by viewModel.during.collectAsStateWithLifecycle()
        // only for a room that asked for it (Jim, 2026-11-18: opt-in, never automatic)
        val windowOn = data.sessionWindow
        androidx.compose.runtime.LaunchedEffect(sess.startedAt, sess.endedAt, sess.pausedAccumMs, sess.pauseStartedAt, sess.pauses, windowOn) {
            if (windowOn) viewModel.loadDuring(sess.startedAt, sess.endedAt ?: System.currentTimeMillis(), sess.pausedAccumMs, sess.pauseStartedAt, sess.pauses)
        }

        // ── Header facts ─────────────────────────────────────────────────
        // the clock hidden (EuClock): the day and the length, not the times
        val started = com.eumeter.app.domain.showAtRecordedOffset(sess.startedAt, sess.tzOffsetMin, com.eumeter.common.EuDate.withTime())
            .substringBeforeLast(' ')
        val ended = sess.endedAt?.takeIf { !com.eumeter.look.EuClock.hidden }?.let {
            formatAtRecordedOffset(it, sess.tzOffsetMin, "HH:mm").substringBeforeLast(' ')
        }
        val durMs = sess.endedAt?.let { (it - sess.startedAt - sess.pausedAccumMs).coerceAtLeast(0L) }
        val durText = durMs?.let {
            val m = it / 60_000
            if (m >= 60) "%dh %02dm".format(m / 60, m % 60) else "${m}m"
        }
        Text(
            text  = buildString {
                append(started)
                ended?.let { append("  →  $it") }
                durText?.let { append("   ·   $it") }
                if (sess.endedAt == null) append("   ·   still running")
                if (sess.pausedAccumMs > 0) append("   ·   paused ${sess.pausedAccumMs / 60_000}m")
                if (sess.deletedAt != null) append("   ·   DISCARDED")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (windowOn) during?.takeIf { !it.isEmpty }?.let { d ->
            com.eumeter.ui.data.SessionDuringLine(d, viewModel::appLabel, duringMore) { f ->
                d.window?.let { w ->
                    useBehind = com.eumeter.ui.data.SessionUse.behind(f, w, viewModel::appLabel) { ts ->
                        com.eumeter.app.domain.showAtRecordedOffset(ts, sess.tzOffsetMin, "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd").substringBeforeLast(' ')
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()

        // ── Metric entries, grouped: the session's tier-below data ───────
        if (data.metricGroups.isEmpty() && data.pulses.isEmpty() &&
            data.notes.isEmpty() && data.hues.isEmpty() && data.audio.isEmpty()
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                text  = "Nothing was recorded in this session.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        data.metricGroups.forEach { (metric, entries) ->
            Spacer(Modifier.height(12.dp))
            // Metric header is a DOOR: tap through to the metric's full data
            // view — this session in the context of everything.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenMetricData(metric.id) },
            ) {
                Text(
                    text     = metric.name,
                    style    = MaterialTheme.typography.titleSmall,
                    color    = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text  = "Full view",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // leads somewhere (docs/FAMILY_UI.md §4): the icon, not a text glyph
                androidx.compose.material3.Icon(
                    com.eumeter.look.EuIcons.Into,
                    contentDescription = null,
                    tint     = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp).size(12.dp),
                )
            }
            if (metric.inputType.isNoteLike) {
                // Standing note IN a session: the session's END STATE is the
                // record (the piece as it stood when the session closed) —
                // the save-by-save trail is one tap away, never the default.
                val finalState = entries.firstOrNull { !it.valueText.isNullOrBlank() }
                var showAllEdits by remember(metric.id) { mutableStateOf(false) }
                var expanded     by remember(metric.id) { mutableStateOf(false) }
                var editFinal    by remember(metric.id) { mutableStateOf(false) }
                if (editFinal && finalState != null) {
                    EntryEditSheet(
                        metric        = metric,
                        entry         = finalState,
                        availableTags = availableTags,
                        onCreateTag   = { viewModel.addTag(it) },
                        onSave        = { viewModel.saveEntry(it) },
                        onDismiss     = { editFinal = false },
                        onDiscard     = { viewModel.deleteEntry(finalState) },
                    )
                }
                if (finalState != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text     = "end state  ·  ${captureTime(finalState.timestamp, finalState.tzOffsetMin)}" +
                                (finalState.note?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: ""),
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { editFinal = true }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector        = Icons.Outlined.Edit,
                                contentDescription = "Edit end state",
                                tint               = MaterialTheme.colorScheme.primary,
                                modifier           = Modifier.size(15.dp),
                            )
                        }
                    }
                    Text(
                        text     = finalState.valueText.orEmpty(),
                        style    = MaterialTheme.typography.bodyMedium,
                        color    = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) Int.MAX_VALUE else 10,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = !expanded },
                    )
                } else {
                    Text(
                        text  = "No content saved this session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entries.size > 1 || (entries.size == 1 && finalState == null)) {
                    TextButton(onClick = { showAllEdits = !showAllEdits }) {
                        Text(
                            text  = if (showAllEdits) "Hide edits"
                                    else "${entries.size} save${if (entries.size == 1) "" else "s"} this session — show all edits",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showAllEdits) {
                    entries.forEachIndexed { entryIdx, e ->
                        if (entryIdx > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                            )
                        }
                        SessionEntryRow(
                            metric        = metric,
                            entry         = e,
                            availableTags = availableTags,
                            onCreateTag   = { viewModel.addTag(it) },
                            onSave        = { viewModel.saveEntry(it) },
                            onDelete      = { viewModel.deleteEntry(it) },
                        )
                    }
                }
            } else {
                entries.forEachIndexed { entryIdx, e ->
                    if (entryIdx > 0) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                    }
                    SessionEntryRow(
                        metric        = metric,
                        entry         = e,
                        availableTags = availableTags,
                        onCreateTag   = { viewModel.addTag(it) },
                        onSave        = { viewModel.saveEntry(it) },
                        onDelete      = { viewModel.deleteEntry(it) },
                    )
                }
            }
        }

        // ── Captures: the button-bar stream kept in this room ────────────
        // THE HEADING STANDS EVEN WHEN NOTHING IS UNDER IT. Hiding the whole
        // section when a session happened to capture nothing meant the one
        // place that answers "did I capture anything here?" was missing
        // exactly when the answer was no — indistinguishable from the
        // feature not existing (Jim). The metrics section below has always
        // done this correctly with its own "No metrics" line.
        run {
            val noCaptures = data.pulses.isEmpty() && data.notes.isEmpty() &&
                data.hues.isEmpty() && data.audio.isEmpty()
            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Text(
                text  = "Captures",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (noCaptures) {
                Text(
                    text  = "No captures in this session — pulses, words, hues and audio land here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            data.pulses.sortedByDescending { it.timestamp }.forEach { p ->
                CaptureLine(
                    time = captureTime(p.timestamp, null),
                    body = "pulse ${p.score}" + (p.note?.takeIf { it.isNotBlank() }?.let { " · “$it”" } ?: ""),
                )
            }
            data.notes.sortedByDescending { it.timestamp }.forEach { n ->
                CaptureLine(time = captureTime(n.timestamp, n.tzOffsetMin), body = n.text)
            }
            data.hues.sortedByDescending { it.timestamp }.forEach { h ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    Text(
                        text     = captureTime(h.timestamp, h.tzOffsetMin),
                        style    = MaterialTheme.typography.labelSmall,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(h.colorArgb)),
                    )
                }
            }
            data.audio.sortedByDescending { it.timestamp }.forEach { a ->
                SessionAudioRow(a)
            }
        }
        Spacer(Modifier.height(48.dp))
    }
}

internal fun captureTime(ts: Long, tzOffsetMin: Int?): String =
    com.eumeter.look.EuClock.time(formatAtRecordedOffset(ts, tzOffsetMin, "HH:mm:ss").substringBeforeLast(' '))

@Composable
private fun SessionEntryRow(
    metric        : Metric,
    entry         : MetricEntry,
    availableTags : List<String>,
    onCreateTag   : (String) -> Unit,
    onSave        : (MetricEntry) -> Unit,
    onDelete      : (MetricEntry) -> Unit,
) {
    var showEdit by remember(entry.id) { mutableStateOf(false) }
    if (showEdit) {
        EntryEditSheet(
            metric        = metric,
            entry         = entry,
            availableTags = availableTags,
            onCreateTag   = onCreateTag,
            onSave        = onSave,
            onDismiss     = { showEdit = false },
            onDiscard     = { onDelete(entry) },
        )
    }
    val kind = metric.inputType.toPanelInputType()
    val value = com.eumeter.ui.data.saidEntry(kind, entry.toPanelEntry())
        ?: entry.valueNumeric?.toString()
        ?: entry.valueInt?.toString()
        ?: entry.valueBool?.let { if (it) "yes" else "no" }
        ?: entry.valueText.orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text     = captureTime(entry.timestamp, entry.tzOffsetMin),
            style    = MaterialTheme.typography.labelSmall,
            color    = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text  = value.ifBlank { "—" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            com.eumeter.ui.data.saidNote(kind, entry.note)?.let {
                Text(
                    text  = "“$it”",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = { showEdit = true }, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (entry.editLockedAt != null) Icons.Outlined.Lock else Icons.Outlined.Edit,
                contentDescription = "Edit entry",
                tint = if (entry.editLockedAt != null) MaterialTheme.colorScheme.onSurfaceVariant
                       else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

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

