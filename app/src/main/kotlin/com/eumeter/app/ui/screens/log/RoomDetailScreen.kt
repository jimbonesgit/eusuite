package com.eumeter.app.ui.screens.log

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.eumeter.app.domain.formatAtRecordedOffset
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
) : ViewModel() {

    val roomId: Long = checkNotNull(savedStateHandle["roomId"])

    data class MetricRow(val metric: Metric, val entryCount: Int, val latestTs: Long?)

    data class RoomData(
        val roomName    : String = "",
        val sessions    : List<RoomSessionEntity> = emptyList(),
        val metrics     : List<MetricRow> = emptyList(),
        /** Captures linked to a session — they live inside its record. */
        val captureCount: Int = 0,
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
        val sids = sessions.map { it.id }.toSet()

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
            .filter { it.id in ownedIds }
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
        val captureCount = pulsesAll.count { it.sessionId in sids } +
            notesAll.count { it.sessionId in sids } +
            huesAll.count { it.sessionId in sids } +
            audioAll.count { it.sessionId in sids }

        RoomData(
            roomName     = room?.name ?: "Room",
            sessions     = sessions,
            metrics      = metricRows,
            captureCount = captureCount,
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
    onOpenSession   : (Long) -> Unit,
    onOpenMetricData: (Long) -> Unit,
    viewModel       : RoomDetailViewModel = hiltViewModel(),
) {
    val data by viewModel.data.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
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
                    text  = "room — its own data space",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // ── Sessions — shown only when this room USES them. Free-mode
        // rooms are just as first-class: their record is the sections below.
        if (data.sessions.isNotEmpty()) {
            Text(
                text  = "Sessions — each one a data point; tap for its full record",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
        }
        data.sessions.forEachIndexed { i, sess ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            // the clock hidden (EuClock): the day and the length, not the times
            val start = com.eumeter.app.domain.showAtRecordedOffset(sess.startedAt, sess.tzOffsetMin, com.eumeter.common.EuDate.withTime())
                .substringBeforeLast(' ')
            val end = sess.endedAt?.takeIf { !com.eumeter.look.EuClock.hidden }?.let {
                formatAtRecordedOffset(it, sess.tzOffsetMin, "HH:mm").substringBeforeLast(' ')
            }
            val durMs = sess.endedAt?.let { (it - sess.startedAt - sess.pausedAccumMs).coerceAtLeast(0L) }
            val durText = durMs?.let {
                val m = it / 60_000
                if (m >= 60) "%dh %02dm".format(m / 60, m % 60) else "${m}m"
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier          = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenSession(sess.id) }
                    .padding(vertical = 9.dp),
            ) {
                Text(
                    text     = buildString {
                        append(start)
                        end?.let { append("  →  $it") } ?: append("  ·  running")
                        durText?.let { append("   ·   $it") }
                    },
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                // a row that leads somewhere (docs/FAMILY_UI.md §4): the icon, not a text glyph
                androidx.compose.material3.Icon(
                    com.eumeter.look.EuIcons.Into,
                    contentDescription = null,
                    tint     = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (data.captureCount > 0 && data.sessions.isNotEmpty()) {
            Text(
                text  = "${data.captureCount} capture(s) — pulses, notes, hues and audio live inside their session's record.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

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
                text  = "Captures" + (if (data.sessions.isNotEmpty()) " — outside sessions" else ""),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            if (!hasLoose) {
                Text(
                    text  = "No captures in this room yet — pulses, words, hues and audio land here.",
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
            text  = "Metrics in this room — the whole picture",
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
