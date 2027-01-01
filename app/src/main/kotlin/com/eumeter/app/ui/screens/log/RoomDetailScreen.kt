package com.eumeter.app.ui.screens.log

import com.eumeter.look.EuTopBar
import androidx.compose.foundation.layout.size
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.ui.toPanelInputType
import com.eumeter.ui.room.sessionList
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * A room's own data space — the sub-app's front door in the log. The room is
 * the top level; its SESSIONS are the entries (tap one for its full record),
 * and its metrics are the tier below, each opening its normal data view.
 */
@HiltViewModel
class RoomDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    roomDao: RoomDao,
    panelDao: PanelDao,
    metricRepository: MetricRepository,
    pulseRepository: PulseRepository,
    noteDao: NoteDao,
    hueDao: HueDao,
    audioDao: AudioDao,
    reader: com.eumeter.app.domain.usecase.SessionReader,
) : ViewModel() {

    val roomId: Long = checkNotNull(savedStateHandle["roomId"])

    /** Each session as its page shows it: what tells one from another, and what the find looks through. */
    val records: StateFlow<List<com.eumeter.ui.room.SessionRecord>> = reader.observe(roomId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    data class MetricRow(val metric: Metric, val entryCount: Int, val latestTs: Long?)

    data class RoomData(
        val roomName    : String = "",
        val sessions    : List<RoomSessionEntity> = emptyList(),
        val metrics     : List<MetricRow> = emptyList(),
        /** Room-kept captures with NO session (free-mode rooms) — shown here. */
        val loosePulses : List<Pulse> = emptyList(),
        val looseNotes  : List<NoteEntity> = emptyList(),
        val looseHues   : List<HueEntity> = emptyList(),
        val looseAudio  : List<AudioEntity> = emptyList(),
    )

    val data: StateFlow<RoomData> = combine(
        combine(roomDao.observeRooms(), roomDao.observeSessions()) { r, s -> r to s },
        combine(panelDao.observeAll(), panelDao.observeAllPanelMetrics()) { p, pm -> p to pm },
        // Only counts and latest times are read here: the lite feed (no note
        // or to-do text, which is most of the table's weight) is enough
        // (docs/MEMORY_2026-12.md).
        combine(metricRepository.observeAll(), metricRepository.observeAllEntriesLite()) { m, e -> m to e },
        combine(
            combine(pulseRepository.observeAll(), noteDao.observeAll()) { p, n -> p to n },
            combine(hueDao.observeAll(), audioDao.observeAll()) { h, a -> h to a },
        ) { pn, ha -> listOf(pn.first, pn.second, ha.first, ha.second) },
    ) { roomsSessions, panelData, metricsEntries, capturesRaw ->
        val room     = roomsSessions.first.firstOrNull { it.id == roomId }
        val sessions = roomsSessions.second
            .filter { it.roomId == roomId && it.deletedAt == null }
            .sortedByDescending { it.startedAt }

        // Same ownership walk as everywhere: ANY panel in the room claims the
        // metric; super-room windows are general and excluded.
        val (panels, links) = panelData
        val byId = panels.associateBy { it.id }
        fun roomOfPanel(panelId: Long): Long? {
            var next = byId[panelId]
            var hops = 0
            while (true) {
                val cur = next ?: return null
                if (hops++ >= 12) return null
                val superWindow = runCatching {
                    org.json.JSONObject(cur.displayConfig).optBoolean("superRoom")
                }.getOrDefault(false)
                if (superWindow) return null
                cur.roomId?.let { return it }
                next = cur.parentPanelId?.let { byId[it] }
            }
        }
        val ownedIds = links.filter { roomOfPanel(it.panelId) == roomId }.map { it.metricId }.toSet()

        val (metrics, entries) = metricsEntries
        val entriesByMetric = entries
            .filter { it.metricId in ownedIds && !it.isReset && !it.isSummary }
            .groupBy { it.metricId }
        val metricRows = metrics
            // what the tile is, not how many entries it has: a widget holds nothing, a metric never used yet still shows (T80)
            .filter { it.id in ownedIds && it.inputType.toPanelInputType().holdsEntries }
            .map { m ->
                val es = entriesByMetric[m.id].orEmpty()
                MetricRow(m, es.size, es.maxOfOrNull { it.timestamp })
            }
            .sortedByDescending { it.latestTs ?: Long.MIN_VALUE }

        @Suppress("UNCHECKED_CAST")
        val pulsesAll = capturesRaw[0] as List<Pulse>
        @Suppress("UNCHECKED_CAST")
        val notesAll  = capturesRaw[1] as List<NoteEntity>
        @Suppress("UNCHECKED_CAST")
        val huesAll   = capturesRaw[2] as List<HueEntity>
        @Suppress("UNCHECKED_CAST")
        val audioAll  = capturesRaw[3] as List<AudioEntity>
        RoomData(
            roomName     = room?.name ?: "Room",
            sessions     = sessions,
            metrics      = metricRows,
            loosePulses  = pulsesAll.filter { it.roomId == roomId && it.sessionId == null },
            looseNotes   = notesAll.filter { it.roomId == roomId && it.sessionId == null },
            looseHues    = huesAll.filter { it.roomId == roomId && it.sessionId == null },
            looseAudio   = audioAll.filter { it.roomId == roomId && it.sessionId == null },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoomData())
}

@Composable
fun RoomDetailScreen(
    onBack          : () -> Unit,
    onOpenSession   : (id: Long, at: String?, find: String) -> Unit,
    onOpenMetricData: (Long) -> Unit,
    viewModel       : RoomDetailViewModel = hiltViewModel(),
) {
    val data by viewModel.data.collectAsStateWithLifecycle()
    val records by viewModel.records.collectAsStateWithLifecycle()
    var query by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    val hits = com.eumeter.ui.room.rememberSessionFind(records, query)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        // the family's bar (eu-look EuTopBar; A2, 2026-12-21)
        EuTopBar(data.roomName, onBack = onBack, modifier = Modifier.euBarBleed(16.dp, 16.dp), sub = "room: its own data space")
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            // ── Sessions, only when this room USES them: a room without is just as first-class, its record is below
            if (records.isNotEmpty()) item(key = "sessions") {
                Text("Sessions", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 12.dp))
            }
            if (records.isNotEmpty()) sessionList(records, query, { query = it }, hits) { key, at -> onOpenSession(key.toLong(), at, query) }
            if (query.isBlank()) item(key = "rest") { Column(Modifier.padding(bottom = 112.dp)) { RoomRest(data, onOpenMetricData) } }
        }
    }
}

/** Under the sessions: what was captured outside them, and the room's metrics. */
@Composable
private fun RoomRest(data: RoomDetailViewModel.RoomData, onOpenMetricData: (Long) -> Unit) {
    Column {
        // ── Room-kept captures outside any session ───────────────────────
        val hasLoose = data.loosePulses.isNotEmpty() || data.looseNotes.isNotEmpty() ||
            data.looseHues.isNotEmpty() || data.looseAudio.isNotEmpty()
        // Shown when there is something, and when a room has NOTHING at all —
        // a brand-new room should say where captures will appear rather than
        // showing a blank page. Suppressed only in the one case where the
        // heading would mislead: a room with sessions but no loose captures,
        // where "outside sessions" describes an empty subset of a room that
        // is not empty.
        if (hasLoose || data.sessions.isEmpty()) {
            if (data.sessions.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text  = "Captures" + (if (data.sessions.isNotEmpty()) ", outside sessions" else ""),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            if (!hasLoose) {
                Text(
                    text  = "No captures in this room yet: pulses, words, hues and audio land here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            data.loosePulses.sortedByDescending { it.timestamp }.forEach { p ->
                CaptureLine(
                    time = captureTime(p.timestamp, null),
                    body = "pulse ${p.score}" +
                        (p.note?.takeIf { it.isNotBlank() }?.let { " · “$it”" } ?: ""),
                )
            }
            data.looseNotes.sortedByDescending { it.timestamp }.forEach { n ->
                CaptureLine(time = captureTime(n.timestamp, n.tzOffsetMin), body = n.text)
            }
            data.looseHues.sortedByDescending { it.timestamp }.forEach { h ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    Text(
                        text     = captureTime(h.timestamp, h.tzOffsetMin),
                        style    = MaterialTheme.typography.labelSmall,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                    Surface(
                        shape    = androidx.compose.foundation.shape.CircleShape,
                        color    = androidx.compose.ui.graphics.Color(h.colorArgb),
                        modifier = Modifier.height(18.dp).width(18.dp),
                    ) {}
                }
            }
            data.looseAudio.sortedByDescending { it.timestamp }.forEach { a ->
                SessionAudioRow(a)
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        // ── The room's metrics — a tier below ────────────────────────────
        Text(
            text  = "Metrics in this room: the whole picture",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = if (data.sessions.isEmpty()) "Each opens its full data view."
                    else "Each opens its full data view: every session and all outside time together.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        if (data.metrics.isEmpty()) {
            Text(
                text  = "No metrics in this room yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        data.metrics.forEach { row ->
            Surface(
                shape    = MaterialTheme.shapes.medium,
                color    = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { onOpenMetricData(row.metric.id) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier          = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text     = row.metric.name,
                            style    = MaterialTheme.typography.bodyLarge,
                            color    = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text  = row.metric.inputType.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text  = "${row.entryCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
